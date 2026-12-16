package com.mailssenger.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.mailssenger.core.AccountStore;
import com.mailssenger.core.NotificationHelper;
import com.mailssenger.core.Prefs;
import com.mailssenger.core.SyncScheduler;
import com.mailssenger.mail.AccountConfig;
import com.mailssenger.mail.MailClient;
import com.mailssenger.mail.MailParser;
import com.mailssenger.mail.OutgoingMail;
import com.mailssenger.model.AttachmentInfo;
import com.mailssenger.model.ContactModel;
import com.mailssenger.model.Conversation;
import com.mailssenger.model.MailModel;
import com.mailssenger.util.TextUtil;

import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The single application-facing gateway to mail data:
 * network operations run on one background executor, results are posted back
 * to the main thread, and every successful operation leaves SQLite consistent.
 */
public class MailRepository {

    public static final String ERR_AUTH = "auth";
    public static final String ERR_NETWORK = "network";
    public static final String ERR_CONFIG = "config";
    public static final String ERR_STALE = "stale";
    public static final String ERR_SESSION = "session";
    public static final String ERR_UNKNOWN = "unknown";

    public interface Callback<T> {
        void onResult(T result);
    }

    public static class OpResult {
        public boolean success;
        public String code = "";
        public String detail = "";
    }

    public static class LoginResult extends OpResult {
    }

    public static class SyncResult extends OpResult {
        public int newInbox;
        public int newUnread;
        /** Newest incoming unread message from this sync, for notification tap-through. */
        public String newestUnreadNewMailId = "";
    }

    public static class SendResult extends OpResult {
        public String mailId = "";
        public boolean serverSaved = true;
    }

    public static class AttachmentResult extends OpResult {
        public File file;
        public String name = "";
        public String mimeType = "";
    }

    private final Context context;
    private final DbHelper dbHelper;
    private final MailDao mailDao;
    private final ContactDao contactDao;
    private final AccountStore accountStore;
    private final Prefs prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    /**
     * Guards short SQLite commits and the account generation counter. Network
     * calls never run while this is held. It is separate from the executor
     * because the WorkManager worker calls syncNow on its own thread.
     */
    private final Object dataLock = new Object();
    private long accountGeneration = 0;
    private long seenVersion = 0;

    public MailRepository(Context context) {
        this(context, new AccountStore(context));
    }

    /** Test seam: lets JVM tests supply an account store without Android Keystore. */
    MailRepository(Context context, AccountStore accountStore) {
        this.context = context.getApplicationContext();
        this.dbHelper = new DbHelper(this.context);
        this.mailDao = new MailDao(this.context, dbHelper);
        this.contactDao = new ContactDao(dbHelper);
        this.accountStore = accountStore;
        this.prefs = new Prefs(this.context);
    }

    public Prefs getPrefs() {
        return prefs;
    }

    public AccountConfig getAccount() {
        return accountStore.getAccount();
    }

    public boolean isLoggedIn() {
        return accountStore.isLoggedIn();
    }

    public String getAccountEmail() {
        return accountStore.getEmail();
    }

    // ---------------------------------------------------------------------
    // Login / logout
    // ---------------------------------------------------------------------

    public void loginAsync(AccountConfig config, Callback<LoginResult> callback) {
        executor.execute(() -> post(callback, loginBlocking(config)));
    }

    private LoginResult loginBlocking(AccountConfig config) {
        LoginResult result = new LoginResult();
        if (config == null || !config.isComplete() || config.getPassword().isEmpty()) {
            result.code = ERR_CONFIG;
            result.detail = "Missing email, password, server host or port";
            return result;
        }
        config.setEmail(config.getEmail().trim());
        try {
            // Verify before touching any existing local data: a typo must not
            // destroy a working account's cached mail.
            MailClient.verify(config);
            synchronized (dataLock) {
                accountGeneration++;
                seenVersion++;
                clearLocalDataLocked();
                if (!accountStore.saveAccount(config)) {
                    result.code = ERR_CONFIG;
                    result.detail = "Could not store the password securely";
                    return result;
                }
            }
            SyncScheduler.scheduleIfEnabled(context);
            result.success = true;
        } catch (Exception e) {
            result.code = MailClient.classifyError(e);
            result.detail = safeMessage(e);
        }
        return result;
    }

    public void logoutAsync(Callback<OpResult> callback) {
        // Bump the generation while holding the data lock. An in-flight worker
        // sync will then discard its fetched result instead of writing after
        // logout or posting a notification for the old account.
        synchronized (dataLock) {
            accountGeneration++;
            seenVersion++;
            SyncScheduler.cancel(context);
            NotificationHelper.cancelNewMail(context);
        }
        executor.execute(() -> {
            OpResult result = new OpResult();
            try {
                clearLocalData();
                result.success = true;
            } catch (Exception e) {
                result.code = ERR_UNKNOWN;
                result.detail = safeMessage(e);
            }
            post(callback, result);
        });
    }

    /**
     * Removes the saved account, cached mails, contacts, folder epochs,
     * tombstones and downloaded attachment files.
     */
    private void clearLocalData() {
        synchronized (dataLock) {
            clearLocalDataLocked();
        }
    }

    private void clearLocalDataLocked() {
        accountStore.clear();
        mailDao.clear();
        contactDao.clear();
        mailDao.clearFolderStates();
        mailDao.clearTombstones();
        prefs.setLastSyncTime(0L);
        deleteRecursively(attachmentsRoot());
    }

    // ---------------------------------------------------------------------
    // Sync
    // ---------------------------------------------------------------------

    /**
     * Runs a full inbox + sent sync on the calling thread. {@link #syncNow} is
     * synchronized so a WorkManager sync and a pull-to-refresh never interleave
     * their database updates.
     */
    public void syncAsync(boolean notifyOnNew, Callback<SyncResult> callback) {
        executor.execute(() -> post(callback, syncNow(notifyOnNew)));
    }

    public synchronized SyncResult syncNow(boolean notifyOnNew) {
        long generation;
        synchronized (dataLock) {
            generation = accountGeneration;
        }
        SyncResult result = doSync(generation);
        if (result.success && notifyOnNew && result.newUnread > 0) {
            synchronized (dataLock) {
                // Logout/login may have happened while the network call ran.
                if (generation == accountGeneration && accountStore.isLoggedIn()) {
                    NotificationHelper.notifyNewMail(context, result.newUnread,
                            result.newestUnreadNewMailId);
                }
            }
        }
        return result;
    }

    private static SyncResult sessionChanged(SyncResult result) {
        result.success = false;
        result.code = ERR_SESSION;
        result.detail = "Account changed during sync";
        return result;
    }

    private SyncResult doSync(long generation) {
        SyncResult result = new SyncResult();
        AccountConfig account;
        Set<String> knownIds;
        long seenVersionAtStart;
        synchronized (dataLock) {
            if (generation != accountGeneration) {
                return sessionChanged(result);
            }
            account = accountStore.getAccount();
            if (account == null || account.getPassword().isEmpty()) {
                result.code = ERR_CONFIG;
                result.detail = "Not signed in";
                return result;
            }
            knownIds = new HashSet<>(mailDao.getAllIds());
            seenVersionAtStart = seenVersion;
        }
        try {
            MailClient.FetchResult inbox = MailClient.fetchFolder(account,
                    MailClient.FolderType.INBOX, MailClient.DEFAULT_INBOX_LIMIT, knownIds);
            synchronized (dataLock) {
                if (generation != accountGeneration) {
                    return sessionChanged(result);
                }
                // If the user marked mail read while we were fetching, keep
                // that local intent; the next sync reconciles with the server.
                boolean preserveSeen = seenVersion != seenVersionAtStart;
                processFetch(inbox, account, knownIds, MailClient.FolderType.INBOX,
                        result, preserveSeen);
            }

            try {
                MailClient.FetchResult sent = MailClient.fetchFolder(account,
                        MailClient.FolderType.SENT, MailClient.DEFAULT_SENT_LIMIT, knownIds);
                synchronized (dataLock) {
                    if (generation != accountGeneration) {
                        return sessionChanged(result);
                    }
                    processFetch(sent, account, knownIds, MailClient.FolderType.SENT,
                            result, false);
                }
            } catch (Exception ignored) {
                // A provider may expose no Sent folder / disallow selecting it.
                // The inbox sync is still valid and is not failed for this.
            }

            synchronized (dataLock) {
                if (generation != accountGeneration) {
                    return sessionChanged(result);
                }
                prefs.setLastSyncTime(System.currentTimeMillis());
            }
            result.success = true;
        } catch (Exception e) {
            result.code = MailClient.classifyError(e);
            result.detail = safeMessage(e);
        }
        return result;
    }

    /**
     * Persists one folder fetch and updates {@code sync} counts. Must be called
     * while holding {@link #dataLock}.
     */
    private void processFetch(MailClient.FetchResult fetch, AccountConfig account,
                              Set<String> knownIds, MailClient.FolderType type,
                              SyncResult sync, boolean preserveSeen) {
        if (fetch == null || !fetch.found) {
            return;
        }
        String accountKey = account.getEmail().trim().toLowerCase(Locale.ROOT);
        long previousValidity = mailDao.getFolderUidValidity(accountKey, fetch.folderName);
        if (previousValidity > 0 && fetch.uidValidity > 0
                && previousValidity != fetch.uidValidity) {
            // UIDs from the previous epoch point at different messages now.
            // Message-ID-keyed rows keep their content and get fresh UIDs from
            // the states below; rows outside the window remain uid=-1.
            mailDao.invalidateFolderUids(accountKey, fetch.folderName);
        }
        if (fetch.uidValidity > 0) {
            mailDao.saveFolderUidValidity(accountKey, fetch.folderName, fetch.uidValidity);
        }

        boolean sentFetch = type == MailClient.FolderType.SENT;
        boolean inboxFetch = type == MailClient.FolderType.INBOX;

        for (MailClient.MailState state : fetch.states) {
            if (state.id == null || state.id.isEmpty()) {
                continue;
            }
            if (mailDao.isTombstoned(state.id)) {
                knownIds.add(state.id);
                continue;
            }
            MailModel existing = mailDao.findById(state.id);
            if (existing == null) {
                continue;
            }
            boolean localSentPlaceholder = existing.isOutgoing()
                    && existing.getUid() < 0 && "SENT".equals(existing.getFolder());
            boolean folderMatches = existing.getFolder().equals(fetch.folderName);
            boolean adoptable = folderMatches || (localSentPlaceholder && sentFetch);
            if (!adoptable) {
                // Same Message-ID exists in another folder copy; leave it alone.
                continue;
            }
            boolean changed = false;
            if (existing.getUid() != state.uid) {
                existing.setUid(state.uid);
                changed = true;
            }
            if (existing.getUidValidity() != fetch.uidValidity) {
                existing.setUidValidity(fetch.uidValidity);
                changed = true;
            }
            if (!folderMatches) {
                existing.setFolder(fetch.folderName);
                changed = true;
            }
            if (!existing.isServerSaved()) {
                existing.setServerSaved(true);
                changed = true;
            }
            if (!existing.isOutgoing() && !preserveSeen
                    && existing.isSeen() != state.seen) {
                existing.setSeen(state.seen);
                changed = true;
            }
            if (changed) {
                mailDao.save(existing);
            }
        }

        for (MailModel fresh : fetch.fresh) {
            if (fresh.getId().isEmpty()) {
                continue;
            }
            if (mailDao.isTombstoned(fresh.getId())) {
                // A locally deleted server copy must not resurrect. Remember it
                // for the rest of this sync so it is not fetched repeatedly.
                knownIds.add(fresh.getId());
                continue;
            }
            MailModel existing = mailDao.findById(fresh.getId());
            if (existing != null) {
                boolean localSentPlaceholder = existing.isOutgoing()
                        && existing.getUid() < 0 && "SENT".equals(existing.getFolder());
                if (localSentPlaceholder && sentFetch) {
                    existing.setUid(fresh.getUid());
                    existing.setUidValidity(fetch.uidValidity);
                    existing.setFolder(fetch.folderName);
                    existing.setServerSaved(true);
                    mailDao.save(existing);
                }
                knownIds.add(fresh.getId());
                continue;
            }
            fresh.setAccount(account.getEmail());
            fresh.setFolder(fetch.folderName);
            fresh.setServerSaved(true);
            mailDao.save(fresh);
            knownIds.add(fresh.getId());
            upsertContactFor(fresh, account.getEmail());
            if (inboxFetch && !fresh.isOutgoing()) {
                sync.newInbox++;
                if (!fresh.isSeen()) {
                    sync.newUnread++;
                    sync.newestUnreadNewMailId = fresh.getId();
                }
            }
        }
    }

    private void upsertContactFor(MailModel mail, String selfEmail) {
        String peer = mail.getPeerEmail();
        if (peer == null || peer.trim().isEmpty()) {
            return;
        }
        if (selfEmail != null && peer.equalsIgnoreCase(selfEmail.trim())) {
            return;
        }
        contactDao.upsertAuto(peer, mail.getPeerName());
    }

    // ---------------------------------------------------------------------
    // Sending
    // ---------------------------------------------------------------------

    public void sendAsync(OutgoingMail mail, Callback<SendResult> callback) {
        executor.execute(() -> post(callback, sendBlocking(mail)));
    }

    private SendResult sendBlocking(OutgoingMail mail) {
        SendResult result = new SendResult();
        AccountConfig account = accountStore.getAccount();
        if (account == null || account.getPassword().isEmpty()) {
            result.code = ERR_CONFIG;
            result.detail = "Not signed in";
            return result;
        }
        try {
            MailClient.SentMessage sent = MailClient.send(account, mail);
            MailModel stored = buildSentModel(account, mail, sent);
            synchronized (dataLock) {
                mailDao.save(stored);
                upsertContactFor(stored, account.getEmail());
            }
            result.success = true;
            result.mailId = stored.getId();
            result.serverSaved = sent.serverSaved;
        } catch (Exception e) {
            result.code = MailClient.classifyError(e);
            result.detail = safeMessage(e);
        }
        return result;
    }

    private MailModel buildSentModel(AccountConfig account, OutgoingMail mail,
                                     MailClient.SentMessage sent) {
        MailModel model = new MailModel();
        String self = account.getEmail().trim();
        String to = cleanHeader(mail.to);
        String cc = cleanHeader(mail.cc);
        String bcc = cleanHeader(mail.bcc);
        String peer = MailParser.primaryRecipient(to, cc, self);
        String peerName = MailParser.personalForRecipient(to, peer);
        if (peerName.isEmpty()) {
            peerName = MailParser.personalForRecipient(cc, peer);
        }
        if (peerName.isEmpty()) {
            ContactModel existing = contactDao.findById(peer);
            if (existing != null && !existing.getDisplayName().equalsIgnoreCase(peer)) {
                peerName = existing.getDisplayName();
            }
        }

        model.setId(sent.messageId);
        model.setMessageId(sent.messageId);
        model.setAccount(self);
        boolean savedOnServer = sent.serverSaved;
        model.setFolder(savedOnServer && !sent.folderName.isEmpty()
                ? sent.folderName : "SENT");
        model.setUid(savedOnServer ? sent.uid : -1);
        model.setUidValidity(savedOnServer ? sent.uidValidity : 0);
        model.setServerSaved(savedOnServer);
        model.setFromWho(self);
        model.setToWho(to);
        model.setCcWho(cc);
        model.setBccWho(bcc);
        model.setSubject(mail.subject == null ? "" : mail.subject.trim());
        model.setContent(mail.body == null ? "" : mail.body);
        model.setHtml("");
        model.setTime(sent.time);
        model.setSeen(true);
        model.setOutgoing(true);
        model.setPeerEmail(peer.toLowerCase(Locale.ROOT));
        model.setPeerName(peerName);
        model.setInReplyTo(cleanHeader(mail.inReplyTo));
        model.setReferences(cleanHeader(mail.references));

        List<AttachmentInfo> infos = new ArrayList<>();
        if (mail.attachments != null) {
            for (int i = 0; i < mail.attachments.size(); i++) {
                OutgoingMail.Attachment attachment = mail.attachments.get(i);
                if (attachment == null || attachment.data == null) {
                    continue;
                }
                AttachmentInfo info = new AttachmentInfo();
                info.name = sanitizeFileName(attachment.name, i + 1);
                info.mimeType = attachment.mimeType == null || attachment.mimeType.trim().isEmpty()
                        ? "application/octet-stream" : attachment.mimeType.trim();
                info.size = attachment.data.length;
                info.index = i;
                info.localPath = saveAttachmentBytes(sent.messageId, i, info.name, attachment.data);
                infos.add(info);
            }
        }
        model.setAttachments(infos);
        return model;
    }

    // ---------------------------------------------------------------------
    // Read / state changes
    // ---------------------------------------------------------------------

    public List<Conversation> getConversations() {
        List<MailModel> mails = mailDao.listRecent(1000);
        Map<String, Conversation> byPeer = new LinkedHashMap<>();
        String self = accountStore.getEmail();
        for (MailModel mail : mails) {
            String peer = mail.getPeerEmail().trim().toLowerCase(Locale.ROOT);
            if (peer.isEmpty() || peer.equalsIgnoreCase(self)) {
                continue;
            }
            Conversation conversation = byPeer.get(peer);
            if (conversation == null) {
                conversation = new Conversation();
                conversation.setPeerEmail(peer);
                ContactModel contact = contactDao.findById(peer);
                String name = contact != null ? contact.getDisplayName()
                        : (!mail.getPeerName().trim().isEmpty() ? mail.getPeerName().trim() : peer);
                conversation.setPeerName(name);
                conversation.setLastSubject(mail.getSubject());
                conversation.setSnippet(TextUtil.preview(mail, 160));
                conversation.setLastTime(mail.getTime());
                conversation.setLastOutgoing(mail.isOutgoing());
                conversation.setUnreadCount(0);
                byPeer.put(peer, conversation);
            }
            if (!mail.isOutgoing() && !mail.isSeen()) {
                conversation.setUnreadCount(conversation.getUnreadCount() + 1);
            }
        }
        return new ArrayList<>(byPeer.values());
    }

    public List<MailModel> getThread(String peerEmail) {
        return mailDao.listByPeer(peerEmail);
    }

    public MailModel getMail(String mailId) {
        return mailDao.findById(mailId);
    }

    public List<ContactModel> getContacts() {
        List<ContactModel> all = contactDao.listAll();
        String self = accountStore.getEmail();
        List<ContactModel> filtered = new ArrayList<>();
        for (ContactModel contact : all) {
            if (self != null && !self.isEmpty() && contact.getEmail().equalsIgnoreCase(self.trim())) {
                continue;
            }
            filtered.add(contact);
        }
        return filtered;
    }

    public ContactModel getContact(String email) {
        return contactDao.findById(email);
    }

    public List<MailModel> searchMails(String query) {
        return mailDao.search(query, 100);
    }

    public List<ContactModel> searchContacts(String query) {
        return contactDao.search(query);
    }

    public boolean addContact(String name, String email) {
        if (email == null || email.trim().isEmpty()) {
            return false;
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        String displayName = name == null ? "" : name.trim();
        if (displayName.isEmpty()) {
            displayName = normalized;
        }
        contactDao.save(new ContactModel(normalized, displayName, true));
        return true;
    }

    /**
     * Opening a chat marks all unread incoming mail from that contact as read
     * (locally now, on the server in the background).
     */
    public void markThreadSeen(String peerEmail) {
        AccountConfig account;
        List<MailModel> toSync = new ArrayList<>();
        synchronized (dataLock) {
            List<MailModel> mails = mailDao.listByPeer(peerEmail);
            if (mails.isEmpty()) {
                return;
            }
            boolean changed = false;
            for (MailModel mail : mails) {
                if (mail.isOutgoing() || mail.isSeen()) {
                    continue;
                }
                mail.setSeen(true);
                mailDao.save(mail);
                changed = true;
                if (mail.getUid() >= 0) {
                    toSync.add(mail);
                }
            }
            if (changed) {
                seenVersion++;
            }
            account = accountStore.getAccount();
        }
        if (toSync.isEmpty() || account == null || account.getPassword().isEmpty()) {
            return;
        }
        final AccountConfig finalAccount = account;
        executor.execute(() -> {
            for (MailModel mail : toSync) {
                try {
                    MailClient.setSeen(finalAccount, mail.getFolder(), mail.getUid(), true,
                            mail.getUidValidity());
                } catch (Exception ignored) {
                    // Stale UIDs and offline failures reconcile on next sync.
                }
            }
        });
    }

    /**
     * Marks a received message read/unread locally immediately and sends the
     * flag update in the background. Outgoing/local-only messages are ignored.
     */
    public void markSeen(String mailId, boolean seen) {
        AccountConfig account;
        String folder;
        long uid;
        long uidValidity;
        synchronized (dataLock) {
            MailModel mail = mailDao.findById(mailId);
            if (mail == null || mail.isOutgoing()) {
                return;
            }
            if (mail.isSeen() != seen) {
                mail.setSeen(seen);
                mailDao.save(mail);
                seenVersion++;
            }
            if (mail.getUid() < 0) {
                return;
            }
            account = accountStore.getAccount();
            folder = mail.getFolder();
            uid = mail.getUid();
            uidValidity = mail.getUidValidity();
        }
        if (account == null || account.getPassword().isEmpty()) {
            return;
        }
        final AccountConfig finalAccount = account;
        executor.execute(() -> {
            try {
                MailClient.setSeen(finalAccount, folder, uid, seen, uidValidity);
            } catch (Exception ignored) {
                // A later sync reconciles the flag from the server.
            }
        });
    }

    public void deleteAsync(String mailId, Callback<OpResult> callback) {
        executor.execute(() -> post(callback, deleteBlocking(mailId)));
    }

    private OpResult deleteBlocking(String mailId) {
        OpResult result = new OpResult();
        MailModel mail = mailDao.findById(mailId);
        if (mail == null) {
            result.success = true;
            return result;
        }
        AccountConfig account = accountStore.getAccount();
        if (mail.getUid() >= 0) {
            if (account != null && !account.getPassword().isEmpty()) {
                try {
                    MailClient.deleteMessage(account, mail.getFolder(), mail.getUid(),
                            mail.getUidValidity());
                } catch (Exception e) {
                    result.code = MailClient.classifyError(e);
                    result.detail = safeMessage(e);
                    return result;
                }
            }
        } else if (mail.isOutgoing() && account != null && !account.getPassword().isEmpty()) {
            // A local-only outgoing copy may still exist in the server Sent
            // folder (providers that auto-save SMTP submissions). Best effort:
            // the tombstone below covers anything that appears later.
            try {
                MailClient.deleteFromSentByMessageId(account, mail.getMessageId());
            } catch (Exception ignored) {
            }
        }
        synchronized (dataLock) {
            boolean accountAvailable = account != null && !account.getPassword().isEmpty();
            if (mail.getUid() < 0 || !accountAvailable) {
                // No server UID to expunge. Remember the Message-ID so a later
                // sync cannot resurrect a just-deleted local/server copy.
                mailDao.addTombstone(mailId);
            }
            mailDao.delete(mailId);
            deleteRecursively(attachmentDir(mailId));
        }
        result.success = true;
        return result;
    }

    // ---------------------------------------------------------------------
    // Attachments
    // ---------------------------------------------------------------------

    public void fetchAttachmentAsync(String mailId, int index, Callback<AttachmentResult> callback) {
        executor.execute(() -> post(callback, fetchAttachmentBlocking(mailId, index)));
    }

    private AttachmentResult fetchAttachmentBlocking(String mailId, int index) {
        AttachmentResult result = new AttachmentResult();
        MailModel mail = mailDao.findById(mailId);
        if (mail == null) {
            result.code = ERR_CONFIG;
            result.detail = "Message not found";
            return result;
        }
        AttachmentInfo target = null;
        for (AttachmentInfo info : mail.getAttachments()) {
            if (info.index == index) {
                target = info;
                break;
            }
        }
        if (target == null) {
            result.code = ERR_CONFIG;
            result.detail = "Attachment not found";
            return result;
        }
        File cached = new File(target.localPath == null ? "" : target.localPath);
        if (!target.localPath.isEmpty() && cached.exists() && cached.length() > 0) {
            result.success = true;
            result.file = cached;
            result.name = target.name;
            result.mimeType = target.mimeType;
            return result;
        }
        if (mail.getUid() < 0) {
            result.code = ERR_CONFIG;
            result.detail = "Attachment is not stored on the server";
            return result;
        }
        AccountConfig account = accountStore.getAccount();
        if (account == null || account.getPassword().isEmpty()) {
            result.code = ERR_CONFIG;
            result.detail = "Not signed in";
            return result;
        }
        try {
            OutgoingMail.Attachment attachment = MailClient.fetchAttachment(account,
                    mail.getFolder(), mail.getUid(), index, mail.getUidValidity());
            if (attachment == null || attachment.data == null) {
                result.code = ERR_CONFIG;
                result.detail = "Attachment no longer exists on the server";
                return result;
            }
            String name = sanitizeFileName(attachment.name, index + 1);
            String path = saveAttachmentBytes(mailId, index, name, attachment.data);
            if (path.isEmpty()) {
                result.code = ERR_UNKNOWN;
                result.detail = "Could not save the attachment";
                return result;
            }
            target.localPath = path;
            target.name = name;
            target.mimeType = attachment.mimeType;
            target.size = attachment.data.length;
            mailDao.save(mail);
            result.success = true;
            result.file = new File(path);
            result.name = name;
            result.mimeType = attachment.mimeType;
        } catch (Exception e) {
            result.code = MailClient.classifyError(e);
            result.detail = safeMessage(e);
        }
        return result;
    }

    private File attachmentsRoot() {
        return new File(context.getFilesDir(), "attachments");
    }

    private File attachmentDir(String mailId) {
        return new File(attachmentsRoot(), hash(mailId));
    }

    private String saveAttachmentBytes(String mailId, int index, String name, byte[] data) {
        try {
            File dir = attachmentDir(mailId);
            if (!dir.exists() && !dir.mkdirs()) {
                return "";
            }
            File file = new File(dir, (index + 1) + "_" + sanitizeFileName(name, index + 1));
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(data);
            }
            return file.getAbsolutePath();
        } catch (Exception e) {
            return "";
        }
    }

    private static String sanitizeFileName(String name, int fallbackIndex) {
        String clean = name == null ? "" : name.trim();
        clean = clean.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        if (clean.isEmpty() || clean.equals(".") || clean.equals("..")) {
            clean = "attachment_" + fallbackIndex;
        }
        if (clean.length() > 80) {
            clean = clean.substring(clean.length() - 80);
        }
        return clean;
    }

    private static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(String.valueOf(value).getBytes("UTF-8"));
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                builder.append(String.format(Locale.ROOT, "%02x", bytes[i]));
            }
            return builder.toString();
        } catch (Exception e) {
            return Integer.toHexString(String.valueOf(value).hashCode());
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static String cleanHeader(String value) {
        return value == null ? "" : value.trim();
    }

    private static String safeMessage(Throwable error) {
        String message = error == null ? "" : String.valueOf(error.getMessage());
        if (message.length() > 240) {
            message = message.substring(0, 240);
        }
        return message;
    }

    private <T> void post(Callback<T> callback, T result) {
        if (callback == null) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            callback.onResult(result);
        } else {
            mainHandler.post(() -> callback.onResult(result));
        }
    }
}
