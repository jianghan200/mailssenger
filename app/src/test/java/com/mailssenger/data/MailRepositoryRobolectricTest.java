package com.mailssenger.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Looper;

import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import com.mailssenger.core.AccountStore;
import com.mailssenger.mail.AccountConfig;
import com.mailssenger.mail.MailClient;
import com.mailssenger.mail.OutgoingMail;
import com.mailssenger.model.Conversation;
import com.mailssenger.model.MailModel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.mail.Folder;
import javax.mail.Message;
import javax.mail.Session;
import javax.mail.Store;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeMessage;

/**
 * End-to-end repository tests: Robolectric SQLite + real GreenMail sockets.
 * Uses a plain AccountStore so the test does not depend on Android Keystore
 * (Keystore encryption is covered by on-device verification).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class MailRepositoryRobolectricTest {

    private Context context;
    private GreenMail greenMail;
    private FakeAccountStore accountStore;
    private MailRepository repository;
    private AccountConfig alice;
    private int messageCounter = 0;

    @Before
    public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DbHelper.DB_NAME);
        ServerSetup smtp = new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP)
                .dynamicPort();
        ServerSetup imap = new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAP)
                .dynamicPort();
        greenMail = new GreenMail(new ServerSetup[]{smtp, imap});
        greenMail.start();
        greenMail.setUser("alice@example.com", "alice@example.com", "secret");
        greenMail.setUser("bob@example.com", "bob@example.com", "secret");
        greenMail.setUser("carol@example.com", "carol@example.com", "secret");

        alice = account("alice@example.com");
        accountStore = new FakeAccountStore(context);
        accountStore.setConfig(alice);
        repository = new MailRepository(context, accountStore);
    }

    @After
    public void tearDown() {
        if (greenMail != null) {
            greenMail.stop();
        }
        context.deleteDatabase(DbHelper.DB_NAME);
    }

    private AccountConfig account(String email) {
        AccountConfig config = new AccountConfig();
        config.setEmail(email);
        config.setPassword("secret");
        config.setImapHost("127.0.0.1");
        config.setImapPort(greenMail.getImap().getPort());
        config.setImapSecurity(AccountConfig.Security.NONE);
        config.setSmtpHost("127.0.0.1");
        config.setSmtpPort(greenMail.getSmtp().getPort());
        config.setSmtpSecurity(AccountConfig.Security.NONE);
        return config;
    }

    @Test
    public void syncStoresUnreadThreadsAndMarksReadOnServer() throws Exception {
        deliver("<one@example.com>", "First", "first body");
        deliver("<two@example.com>", "Second", "second body");
        assertTrue(greenMail.waitForIncomingEmail(3000, 2));

        MailRepository.SyncResult first = repository.syncNow(false);
        assertTrue(first.success);
        assertEquals(2, first.newInbox);
        assertEquals(2, first.newUnread);
        assertEquals("<two@example.com>", first.newestUnreadNewMailId);

        List<Conversation> conversations = repository.getConversations();
        assertEquals(1, conversations.size());
        Conversation bobConversation = conversations.get(0);
        assertEquals("bob@example.com", bobConversation.getPeerEmail());
        assertEquals(2, bobConversation.getUnreadCount());
        assertEquals("Second", bobConversation.getLastSubject());

        MailRepository.SyncResult second = repository.syncNow(false);
        assertTrue(second.success);
        assertEquals(0, second.newInbox);
        assertEquals(0, second.newUnread);
        assertEquals(2, repository.getThread("bob@example.com").size());

        repository.markThreadSeen("bob@example.com");
        assertEquals(0, repository.getConversations().get(0).getUnreadCount());
        // markThreadSeen queues the server flag update on the repository
        // executor; a following sync (also on that executor) drains it first.
        MailRepository.SyncResult afterRead = awaitSyncAsync();
        assertTrue(afterRead.success);

        MailClient.FetchResult server = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, Collections.<String>emptySet());
        assertEquals(2, server.fresh.size());
        for (MailModel model : server.fresh) {
            assertTrue(model.isSeen());
        }
    }

    @Test
    public void incomingReplyToHeaderSurvivesRepositorySync() throws Exception {
        deliverWithReplyTo("<replyto@example.com>", "Reply-To", "team@example.com");
        assertTrue(greenMail.waitForIncomingEmail(3000, 1));

        assertTrue(repository.syncNow(false).success);
        List<MailModel> thread = repository.getThread("bob@example.com");
        assertEquals(1, thread.size());
        assertEquals("team@example.com", thread.get(0).getReplyTo());
    }

    @Test
    public void sendWithoutSentFolderIsLocalOnlyAndDeleteIsTombstoned() throws Exception {
        MailRepository.SendResult sent = awaitSend("bob@example.com", "No Sent folder");
        assertTrue(sent.success);
        assertFalse("GreenMail has no Sent folder yet", sent.serverSaved);
        MailModel local = repository.getMail(sent.mailId);
        assertNotNull(local);
        assertFalse(local.isServerSaved());
        assertEquals(-1, local.getUid());
        assertEquals("SENT", local.getFolder());
        assertEquals("bob@example.com", local.getPeerEmail());
        assertEquals("No Sent folder", repository.getConversations().get(0).getLastSubject());

        MailRepository.OpResult deleted = awaitDelete(sent.mailId);
        assertTrue(deleted.success);
        assertNull(repository.getMail(sent.mailId));

        // Simulate a server that auto-saves the message after the local delete.
        createFolder(alice, "Sent");
        MimeMessage serverCopy = new MimeMessage(Session.getInstance(new Properties()));
        serverCopy.setFrom(new InternetAddress("alice@example.com"));
        serverCopy.setRecipients(Message.RecipientType.TO, "bob@example.com");
        serverCopy.setSubject("No Sent folder");
        serverCopy.setText("Hello", "UTF-8");
        serverCopy.saveChanges();
        serverCopy.setHeader("Message-ID", sent.mailId);
        appendToFolder(alice, "Sent", serverCopy);

        MailRepository.SyncResult after = repository.syncNow(false);
        assertTrue(after.success);
        assertNull("tombstone must block resurrection", repository.getMail(sent.mailId));
    }

    @Test
    public void sentSyncAdoptsLocalPlaceholderAndExistingServerCopyIsNotDuplicated() throws Exception {
        createFolder(alice, "Sent");
        MailRepository.SendResult sent = awaitSend("bob@example.com", "Server copy");
        assertTrue(sent.success);
        assertTrue(sent.serverSaved);
        MailModel saved = repository.getMail(sent.mailId);
        assertNotNull(saved);
        assertTrue(saved.isServerSaved());
        assertEquals("Sent", saved.getFolder());
        assertTrue(saved.getUid() > 0);

        MailClient.FetchResult sentBox = MailClient.fetchFolder(alice,
                MailClient.FolderType.SENT, 10, Collections.<String>emptySet());
        assertEquals("send should create exactly one Sent copy", 1, sentBox.fresh.size());
        assertEquals(sent.mailId, sentBox.fresh.get(0).getId());

        // Now mimic a server copy that appeared for a local-only placeholder:
        // insert a placeholder, append the matching Sent message, then sync.
        DbHelper helper = new DbHelper(context);
        MailDao dao = new MailDao(context, helper);
        MailModel placeholder = new MailModel();
        placeholder.setId("<placeholder@example.com>");
        placeholder.setMessageId("<placeholder@example.com>");
        placeholder.setAccount("alice@example.com");
        placeholder.setFolder("SENT");
        placeholder.setUid(-1);
        placeholder.setServerSaved(false);
        placeholder.setOutgoing(true);
        placeholder.setFromWho("alice@example.com");
        placeholder.setToWho("bob@example.com");
        placeholder.setSubject("Placeholder");
        placeholder.setContent("local content");
        placeholder.setTime(1234L);
        placeholder.setPeerEmail("bob@example.com");
        placeholder.setPeerName("Bob");
        dao.save(placeholder);
        helper.close();

        MimeMessage serverCopy = new MimeMessage(Session.getInstance(new Properties()));
        serverCopy.setFrom(new InternetAddress("alice@example.com"));
        serverCopy.setRecipients(Message.RecipientType.TO, "bob@example.com");
        serverCopy.setSubject("Placeholder");
        serverCopy.setText("local content", "UTF-8");
        serverCopy.saveChanges();
        serverCopy.setHeader("Message-ID", "<placeholder@example.com>");
        appendToFolder(alice, "Sent", serverCopy);

        assertTrue(repository.syncNow(false).success);
        MailModel adopted = repository.getMail("<placeholder@example.com>");
        assertNotNull(adopted);
        assertTrue(adopted.isServerSaved());
        assertEquals("Sent", adopted.getFolder());
        assertTrue(adopted.getUid() > 0);
        assertTrue(adopted.getUidValidity() > 0);
    }

    @Test
    public void sendWithAttachmentSavesBytesAndAppendsSentCopy() throws Exception {
        createFolder(alice, "Sent");
        OutgoingMail mail = new OutgoingMail();
        mail.to = "bob@example.com";
        mail.subject = "Attachment";
        mail.body = "see attached";
        mail.attachments.add(new OutgoingMail.Attachment("note.txt", "text/plain",
                "attachment-body".getBytes(StandardCharsets.UTF_8)));
        MailRepository.SendResult sent = awaitSend(mail);
        assertTrue(sent.success);
        assertTrue(sent.serverSaved);

        MailModel stored = repository.getMail(sent.mailId);
        assertNotNull(stored);
        assertEquals(1, stored.getAttachments().size());
        assertFalse(stored.getAttachments().get(0).localPath.isEmpty());

        MailClient.FetchResult sentBox = MailClient.fetchFolder(alice,
                MailClient.FolderType.SENT, 10, Collections.<String>emptySet());
        assertEquals(1, sentBox.fresh.size());
        assertEquals(1, sentBox.fresh.get(0).getAttachments().size());
        assertEquals("note.txt", sentBox.fresh.get(0).getAttachments().get(0).name);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void deliver(String messageId, String subject, String body) throws Exception {
        deliverWithReplyTo(messageId, subject, "", body);
    }

    private void deliverWithReplyTo(String messageId, String subject, String replyTo)
            throws Exception {
        deliverWithReplyTo(messageId, subject, replyTo, "body of " + subject);
    }

    private void deliverWithReplyTo(String messageId, String subject, String replyTo, String body)
            throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("bob@example.com", "Bob Smith", "UTF-8"));
        message.setRecipients(Message.RecipientType.TO, "alice@example.com");
        // Reply-To is optional; message.setHeader after saveChanges below.
        message.setSubject(subject, "UTF-8");
        if (replyTo != null && !replyTo.isEmpty()) {
            message.setReplyTo(new javax.mail.Address[]{new InternetAddress(replyTo)});
        }
        message.setText(body, "UTF-8");
        // Second-granularity Date gives deterministic ordering for assertions.
        message.setSentDate(new Date(1700000000000L + (++messageCounter) * 1000L));
        message.saveChanges();
        message.setHeader("Message-ID", messageId);
        Transport transport = session.getTransport("smtp");
        try {
            transport.connect("127.0.0.1", greenMail.getSmtp().getPort(),
                    "bob@example.com", "secret");
            transport.sendMessage(message, message.getAllRecipients());
        } finally {
            transport.close();
        }
    }

    private MailRepository.SendResult awaitSend(String to, String subject) throws Exception {
        OutgoingMail mail = new OutgoingMail();
        mail.to = to;
        mail.subject = subject;
        mail.body = "Hello";
        return awaitSend(mail);
    }

    private MailRepository.SendResult awaitSend(OutgoingMail mail) throws Exception {
        AtomicReference<MailRepository.SendResult> ref = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        repository.sendAsync(mail, result -> {
            ref.set(result);
            latch.countDown();
        });
        pumpUntil(latch);
        return ref.get();
    }

    private MailRepository.OpResult awaitDelete(String mailId) throws Exception {
        AtomicReference<MailRepository.OpResult> ref = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        repository.deleteAsync(mailId, result -> {
            ref.set(result);
            latch.countDown();
        });
        pumpUntil(latch);
        return ref.get();
    }

    private MailRepository.SyncResult awaitSyncAsync() throws Exception {
        AtomicReference<MailRepository.SyncResult> ref = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        repository.syncAsync(false, result -> {
            ref.set(result);
            latch.countDown();
        });
        pumpUntil(latch);
        return ref.get();
    }

    private void pumpUntil(CountDownLatch latch) throws Exception {
        long deadline = System.currentTimeMillis() + 10000;
        while (latch.getCount() > 0 && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue("operation timed out", latch.await(1, TimeUnit.SECONDS));
    }

    private void createFolder(AccountConfig account, String name) throws Exception {
        Store store = null;
        try {
            store = Session.getInstance(new Properties()).getStore("imap");
            store.connect("127.0.0.1", greenMail.getImap().getPort(),
                    account.getEmail(), account.getPassword());
            Folder folder = store.getFolder(name);
            if (!folder.exists()) {
                folder.create(Folder.HOLDS_MESSAGES);
            }
        } finally {
            if (store != null) {
                store.close();
            }
        }
    }

    private void appendToFolder(AccountConfig account, String folderName, MimeMessage message)
            throws Exception {
        Store store = null;
        Folder folder = null;
        try {
            store = Session.getInstance(new Properties()).getStore("imap");
            store.connect("127.0.0.1", greenMail.getImap().getPort(),
                    account.getEmail(), account.getPassword());
            folder = store.getFolder(folderName);
            if (!folder.exists()) {
                folder.create(Folder.HOLDS_MESSAGES);
            }
            folder.open(Folder.READ_WRITE);
            folder.appendMessages(new Message[]{message});
        } finally {
            if (folder != null && folder.isOpen()) {
                folder.close(false);
            }
            if (store != null) {
                store.close();
            }
        }
    }

    private static final class FakeAccountStore extends AccountStore {
        private AccountConfig config;

        FakeAccountStore(Context context) {
            super(context);
        }

        void setConfig(AccountConfig config) {
            this.config = config;
        }

        @Override
        public boolean isLoggedIn() {
            return config != null && !config.getPassword().isEmpty();
        }

        @Override
        public String getEmail() {
            return config == null ? "" : config.getEmail();
        }

        @Override
        public AccountConfig getAccount() {
            return config;
        }

        @Override
        public boolean saveAccount(AccountConfig config) {
            this.config = config;
            return true;
        }

        @Override
        public void clear() {
            this.config = null;
        }
    }
}
