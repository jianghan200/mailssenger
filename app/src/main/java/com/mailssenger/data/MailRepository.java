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
    }

    public static class SendResult extends OpResult {
        public String mailId = "";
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

    public MailRepository(Context context) {
        this.context = context.getApplicationContext();
        this.dbHelper = new DbHelper(this.context);
        this.mailDao = new MailDao(this.context, dbHelper);
        this.contactDao = new ContactDao(dbHelper);
        this.accountStore = new AccountStore(this.context);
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
            clearLocalData();
            if (!accountStore.saveAccount(config)) {
                result.code = ERR_CONFIG;
                result.detail = "Could not store the password securely";
                return result;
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
        SyncScheduler.cancel(context);
        NotificationHelper.cancelNewMail(context);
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
     * Removes the saved account, cached mails, contacts and downloaded
     * attachment files. Used on logout and before saving a new account.
     */
    private void clearLocalData() {
        accountStore.clear();
        mailDao.clear();
        contactDao.clear();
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
        SyncResult result = doSync();
        if (result.success && notifyOnNew && result.newUnread > 0) {
            NotificationHelper.notifyNewMail(context, result.newUnread);
        }
        return result;
    }

    private SyncResult doSync() {
        SyncResult result = new SyncResult();
        AccountConfig account = accountStore.getAccount();
        if (account == null || account.getPassword().isEmpty()) {
            result.code = ERR_CONFIG;
            result.detail = "Not signed in";
            return result;
        }
        Set<String> knownIds = new HashSet<>(mailDao.getAllIds());
        try {
            MailClient.FetchResult inbox = MailClient.fetchFolder(account,
                    MailClient.FolderType.INBOX, MailClient.DEFAULT_INBOX_LIMIT, knownIds);
            int[] counts = processFetch(inbox, account, knownIds);
            result.newInbox = counts[0];
            result.newUnread = counts[1];

            try {
                MailClient.FetchResult sent = MailClient.fetchFolder(account,
                        MailClient.FolderType.SENT, MailClient.DEFAULT_SENT_LIMIT, knownIds);
                processFetch(sent, account, knownIds);
            } catch (Exception ignored) {
                // A provider may expose no Sent folder / disallow selecting it.
                // The inbox sync is still valid and is not failed for this.
            }

            prefs.setLastSyncTime(System.currentTimeMillis());
            result.success = true;
        } catch (Exception e) {
            result.code = MailClient.classifyError(e);
            result.detail = safeMessage(e);
        }
        return result;
    }

    /**
     * Persists one folder fetch. Returns {new inbox message count, new unread
     * inbox count}; the second value is only meaningful for INBOX.
     */
    private int[] processFetch(MailClient.FetchResult fetch, AccountConfig account,
                               Set<String> knownIds) {
        int[] counts = new int[2];
        if (fetch == null || !fetch.found) {
            return counts;
        }
        for (MailClient.MailState state : fetch.states) {
            MailModel existing = mailDao.findById(state.id);
            if (existing == null) {
                continue;
            }
            boolean folderMatches = existing.getFolder().equals(fetch.folderName);
            boolean localSentPlaceholder = existing.isOutgoing()
                    && "SENT".equals(existing.getFolder()) && existing.getUid() < 0;
            boolean inboxCase = "INBOX".equalsIgnoreCase(fetch.folderName)
                    && "INBOX".equalsIgnoreCase(existing.getFolder());
            if (!folderMatches && !localSentPlaceholder && !inboxCase) {
                // Same Message-ID exists in another folder copy; leave that copy alone.
                continue;
            }
            boolean changed = false;
            if (existing.getUid() != state.uid) {
                existing.setUid(state.uid);
                changed = true;
            }
            if (!folderMatches) {
                existing.setFolder(fetch.folderName);
                changed = true;
            }
            if (!existing.isOutgoing() && existing.isSeen() != state.seen) {
                existing.setSeen(state.seen);
                changed = true;
            }
            if (changed) {
                mailDao.save(existing);
            }
        }
        for (MailModel fresh : fetch.fresh) {
            fresh.setAccount(account.getEmail());
            fresh.setFolder(fetch.folderName);
            mailDao.save(fresh);
            knownIds.add(fresh.getId());
            upsertContactFor(fresh, account.getEmail());
            if (!fresh.isOutgoing()) {
                counts[0]++;
                if (!fresh.isSeen()) {
                    counts[1]++;
                }
            }
        }
        return counts;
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
            mailDao.save(stored);
            upsertContactFor(stored, account.getEmail());
            result.success = true;
            result.mailId = stored.getId();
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
        model.setFolder("SENT");
        model.setUid(-1);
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
        List<MailModel> mails = mailDao.listByPeer(peerEmail);
        if (mails.isEmpty()) {
            return;
        }
        AccountConfig account = accountStore.getAccount();
        List<MailModel> toSync = new ArrayList<>();
        for (MailModel mail : mails) {
            if (mail.isOutgoing() || mail.isSeen()) {
                continue;
            }
            mail.setSeen(true);
            mailDao.save(mail);
            if (mail.getUid() >= 0) {
                toSync.add(mail);
            }
        }
        if (toSync.isEmpty() || account == null || account.getPassword().isEmpty()) {
            return;
        }
        final AccountConfig finalAccount = account;
        executor.execute(() -> {
            for (MailModel mail : toSync) {
                try {
                    MailClient.setSeen(finalAccount, mail.getFolder(), mail.getUid(), true);
                } catch (Exception ignored) {
                    // Next sync reconciles from the server.
                }
            }
        });
    }

    /**
     * Marks a received message read/unread locally immediately and sends the
     * flag update in the background. Outgoing/local-only messages are ignored.
     */
    public void markSeen(String mailId, boolean seen) {
        MailModel mail = mailDao.findById(mailId);
        if (mail == null || mail.isOutgoing()) {
            return;
        }
        if (mail.isSeen() != seen) {
            mail.setSeen(seen);
            mailDao.save(mail);
        }
        if (mail.getUid() < 0) {
            return;
        }
        AccountConfig account = accountStore.getAccount();
        if (account == null || account.getPassword().isEmpty()) {
            return;
        }
        final String folder = mail.getFolder();
        final long uid = mail.getUid();
        executor.execute(() -> {
            try {
                MailClient.setSeen(account, folder, uid, seen);
            } catch (Exception ignored) {
                // A later sync will reconcile the flag from the server.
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
        if (mail.getUid() >= 0) {
            AccountConfig account = accountStore.getAccount();
            if (account != null && !account.getPassword().isEmpty()) {
                try {
                    MailClient.deleteMessage(account, mail.getFolder(), mail.getUid());
                } catch (Exception e) {
                    result.code = MailClient.classifyError(e);
                    result.detail = safeMessage(e);
                    return result;
                }
            }
        }
        mailDao.delete(mailId);
        deleteRecursively(attachmentDir(mailId));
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
                    mail.getFolder(), mail.getUid(), index);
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
