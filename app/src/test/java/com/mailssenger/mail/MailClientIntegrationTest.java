package com.mailssenger.mail;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import com.mailssenger.model.AttachmentInfo;
import com.mailssenger.model.MailModel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

import javax.mail.Address;
import javax.mail.Folder;
import javax.mail.Message;
import javax.mail.Session;
import javax.mail.Store;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeMessage;

/**
 * Exercises the real IMAP/SMTP client against an in-process GreenMail server.
 * No Android runtime is involved; this is the integration contract the app's
 * repository relies on.
 */
public class MailClientIntegrationTest {

    private GreenMail greenMail;
    private AccountConfig alice;
    private AccountConfig bob;
    private AccountConfig carol;

    @Before
    public void setUp() throws Exception {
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
        bob = account("bob@example.com");
        carol = account("carol@example.com");
    }

    @After
    public void tearDown() {
        if (greenMail != null) {
            greenMail.stop();
        }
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
    public void verifyChecksBothServersAndRejectsWrongPassword() throws Exception {
        MailClient.verify(alice);

        AccountConfig wrong = account("alice@example.com");
        wrong.setPassword("wrong-password");
        try {
            MailClient.verify(wrong);
            fail("Expected authentication to fail");
        } catch (Exception expected) {
            assertEquals("auth", MailClient.classifyError(expected));
        }
    }

    @Test
    public void verifyRejectsUnreachableHostAsNetworkError() {
        AccountConfig unreachable = account("alice@example.com");
        unreachable.setImapHost("127.0.0.1");
        unreachable.setImapPort(1);
        try {
            MailClient.verify(unreachable);
            fail("Expected connection to be refused");
        } catch (Exception expected) {
            assertEquals("network", MailClient.classifyError(expected));
        }
    }

    @Test
    public void sendReceiveThreadHeadersBccPrivacyAttachmentSeenAndDelete() throws Exception {
        OutgoingMail mail = new OutgoingMail();
        mail.to = "Alice <alice@example.com>";
        mail.bcc = "carol@example.com";
        mail.subject = "项目计划 / Project plan";
        mail.body = "你好 Alice,\n\n请查看附件。\n";
        mail.attachments.add(new OutgoingMail.Attachment("计划.txt", "text/plain",
                "attached content".getBytes(StandardCharsets.UTF_8)));

        MailClient.SentMessage sent = MailClient.send(bob, mail);
        assertNotNull(sent.messageId);
        assertTrue(sent.messageId.startsWith("<"));
        assertTrue(sent.messageId.endsWith("@mailssenger.local>"));
        assertTrue(sent.time > 0);

        assertTrue(greenMail.waitForIncomingEmail(3000, 2));

        // Alice is the To recipient; the Bcc header must not be delivered to her.
        MailClient.FetchResult inbox = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, Collections.<String>emptySet());
        assertTrue(inbox.found);
        assertEquals("INBOX", inbox.folderName);
        assertEquals(1, inbox.fresh.size());
        MailModel received = inbox.fresh.get(0);

        assertEquals(sent.messageId, received.getId());
        assertEquals(sent.messageId, received.getMessageId());
        assertEquals("项目计划 / Project plan", received.getSubject());
        assertEquals("你好 Alice,\n\n请查看附件。\n", received.getContent());
        assertTrue(received.getHtml().isEmpty());
        assertFalse(received.isOutgoing());
        assertFalse(received.isSeen());
        assertEquals("bob@example.com", received.getPeerEmail());
        assertTrue(received.getFromWho().contains("bob@example.com"));
        assertTrue(received.getToWho().contains("alice@example.com"));
        assertTrue(received.getBccWho().isEmpty());
        assertTrue(received.getCcWho().isEmpty());
        assertTrue(received.getUid() > 0);

        assertEquals(1, received.getAttachments().size());
        AttachmentInfo attachment = received.getAttachments().get(0);
        assertEquals("计划.txt", attachment.name);
        assertEquals("text/plain", attachment.mimeType);
        assertEquals(0, attachment.index);

        // Carol received the Bcc copy, but the Bcc header itself is not present.
        MailClient.FetchResult carolInbox = MailClient.fetchFolder(carol,
                MailClient.FolderType.INBOX, 10, Collections.<String>emptySet());
        assertEquals(1, carolInbox.fresh.size());
        MailModel bccCopy = carolInbox.fresh.get(0);
        assertEquals("项目计划 / Project plan", bccCopy.getSubject());
        assertTrue(bccCopy.getBccWho().isEmpty());
        assertTrue(bccCopy.getToWho().contains("alice@example.com"));
        assertFalse(bccCopy.getToWho().contains("carol@example.com"));

        // A second fetch with the id known only returns lightweight state.
        Set<String> known = new HashSet<>();
        known.add(received.getId());
        MailClient.FetchResult second = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, known);
        assertTrue(second.fresh.isEmpty());
        assertEquals(1, second.states.size());
        assertEquals(received.getId(), second.states.get(0).id);
        assertEquals(received.getUid(), second.states.get(0).uid);
        assertFalse(second.states.get(0).seen);

        // Attachment is fetched lazily by traversal index.
        OutgoingMail.Attachment downloaded = MailClient.fetchAttachment(
                alice, "INBOX", received.getUid(), 0);
        assertNotNull(downloaded);
        assertEquals("计划.txt", downloaded.name);
        assertArrayEquals("attached content".getBytes(StandardCharsets.UTF_8), downloaded.data);
        assertNull(MailClient.fetchAttachment(alice, "INBOX", received.getUid(), 9));

        // Seen flag round-trips.
        MailClient.setSeen(alice, "INBOX", received.getUid(), true);
        MailClient.FetchResult afterSeen = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, known);
        assertTrue(afterSeen.fresh.isEmpty());
        assertTrue(afterSeen.states.get(0).seen);

        // Deleting expunges the message on the server.
        MailClient.deleteMessage(alice, "INBOX", received.getUid());
        MailClient.FetchResult afterDelete = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, Collections.<String>emptySet());
        assertTrue(afterDelete.fresh.isEmpty());
        assertTrue(afterDelete.states.isEmpty());
    }

    @Test
    public void sendAppendsToSentFolderAndCarriesUidValidity() throws Exception {
        createSentFolder(bob);

        OutgoingMail mail = new OutgoingMail();
        mail.to = "alice@example.com";
        mail.subject = "Saved on server";
        mail.body = "Hello from Sent APPEND";
        MailClient.SentMessage sent = MailClient.send(bob, mail);

        assertTrue(sent.saveError, sent.serverSaved);
        assertEquals("Sent", sent.folderName);
        assertTrue(sent.uid > 0);
        assertTrue(sent.uidValidity > 0);
        assertEquals("", sent.saveError);

        MailClient.FetchResult sentBox = MailClient.fetchFolder(bob,
                MailClient.FolderType.SENT, 10, Collections.<String>emptySet());
        assertTrue(sentBox.found);
        assertEquals("Sent", sentBox.folderName);
        assertTrue(sentBox.uidValidity > 0);
        assertEquals(1, sentBox.fresh.size());
        MailModel saved = sentBox.fresh.get(0);
        assertEquals(sent.messageId, saved.getId());
        assertEquals("Saved on server", saved.getSubject());
        assertTrue(saved.isOutgoing());
        assertTrue(saved.isServerSaved());
        assertTrue(saved.isSeen());
        assertEquals(sent.uid, saved.getUid());
        assertEquals(sent.uidValidity, saved.getUidValidity());
        assertEquals("alice@example.com", saved.getPeerEmail());

        Set<String> known = new HashSet<>();
        known.add(saved.getId());
        MailClient.FetchResult again = MailClient.fetchFolder(bob,
                MailClient.FolderType.SENT, 10, known);
        assertTrue(again.fresh.isEmpty());
        assertEquals(1, again.states.size());
        assertEquals(sent.uid, again.states.get(0).uid);
    }

    @Test
    public void existingSentCopyWithSameMessageIdIsNotDuplicated() throws Exception {
        createSentFolder(bob);
        Session session = Session.getInstance(new Properties());
        MimeMessage alreadySaved = new MimeMessage(session);
        alreadySaved.setFrom(new InternetAddress("bob@example.com"));
        alreadySaved.setRecipients(Message.RecipientType.TO, "alice@example.com");
        alreadySaved.setSubject("Auto-saved copy");
        alreadySaved.setText("saved by provider", "UTF-8");
        alreadySaved.saveChanges();
        // saveChanges() generates its own Message-ID; set ours afterwards,
        // just like the app does for outgoing messages.
        alreadySaved.setHeader("Message-ID", "<dedupe-test@example.com>");
        appendToFolder(bob, "Sent", alreadySaved);

        MailClient.FetchResult beforeSend = MailClient.fetchFolder(bob,
                MailClient.FolderType.SENT, 10, Collections.<String>emptySet());
        assertEquals(1, beforeSend.fresh.size());
        assertEquals("<dedupe-test@example.com>", beforeSend.fresh.get(0).getId());

        OutgoingMail mail = new OutgoingMail();
        mail.to = "alice@example.com";
        mail.subject = "Auto-saved copy";
        mail.body = "sent via SMTP";
        mail.messageId = "<dedupe-test@example.com>";
        MailClient.SentMessage sent = MailClient.send(bob, mail);

        assertTrue(sent.serverSaved);
        assertEquals("Sent", sent.folderName);
        assertTrue(sent.uid > 0);

        MailClient.FetchResult sentBox = MailClient.fetchFolder(bob,
                MailClient.FolderType.SENT, 10, Collections.<String>emptySet());
        StringBuilder ids = new StringBuilder();
        for (MailModel model : sentBox.fresh) {
            ids.append(model.getId()).append(" / ");
        }
        assertEquals("sending must reuse the existing Sent copy: " + ids,
                1, sentBox.fresh.size());
        assertEquals(sent.uid, sentBox.fresh.get(0).getUid());
        assertEquals("<dedupe-test@example.com>", sentBox.fresh.get(0).getId());
    }

    @Test
    public void staleUidValidityIsRejectedBeforeChangingFlags() throws Exception {
        OutgoingMail mail = new OutgoingMail();
        mail.to = "alice@example.com";
        mail.subject = "Validity check";
        mail.body = "body";
        MailClient.send(bob, mail);
        assertTrue(greenMail.waitForIncomingEmail(3000, 1));

        MailClient.FetchResult inbox = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, Collections.<String>emptySet());
        assertTrue(inbox.uidValidity > 0);
        MailModel received = inbox.fresh.get(0);
        assertFalse(received.isSeen());

        try {
            MailClient.setSeen(alice, "INBOX", received.getUid(), true,
                    inbox.uidValidity + 1);
            fail("Expected a stale UIDVALIDITY epoch to be rejected");
        } catch (MailClient.StaleFolderException expected) {
            assertEquals("stale", MailClient.classifyError(expected));
        }
        MailClient.FetchResult unchanged = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, Collections.<String>emptySet());
        assertFalse("stale operation must not modify the message",
                unchanged.states.get(0).seen);

        MailClient.setSeen(alice, "INBOX", received.getUid(), true, inbox.uidValidity);
        MailClient.FetchResult seen = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, Collections.<String>emptySet());
        assertTrue(seen.states.get(0).seen);
    }

    @Test
    public void replyToHeaderIsParsed() throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress("bob@example.com"));
        message.setReplyTo(new Address[]{new InternetAddress("team@example.com"),
                new InternetAddress("bob@example.com")});
        message.setRecipients(Message.RecipientType.TO, "alice@example.com");
        message.setSubject("Reply-To test");
        message.setText("please reply to the team", "UTF-8");
        message.saveChanges();

        Transport transport = session.getTransport("smtp");
        try {
            transport.connect("127.0.0.1", greenMail.getSmtp().getPort(),
                    "bob@example.com", "secret");
            transport.sendMessage(message, message.getAllRecipients());
        } finally {
            transport.close();
        }
        assertTrue(greenMail.waitForIncomingEmail(3000, 1));

        MailClient.FetchResult inbox = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, Collections.<String>emptySet());
        assertEquals(1, inbox.fresh.size());
        MailModel received = inbox.fresh.get(0);
        assertEquals("team@example.com, bob@example.com", received.getReplyTo());
    }

    private void createSentFolder(AccountConfig account) throws Exception {
        Store store = null;
        try {
            Session session = Session.getInstance(new Properties());
            store = session.getStore("imap");
            store.connect("127.0.0.1", greenMail.getImap().getPort(),
                    account.getEmail(), account.getPassword());
            Folder sent = store.getFolder("Sent");
            if (!sent.exists()) {
                sent.create(Folder.HOLDS_MESSAGES);
            }
        } finally {
            if (store != null) {
                try {
                    store.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void appendToFolder(AccountConfig account, String folderName, MimeMessage message)
            throws Exception {
        Store store = null;
        Folder folder = null;
        try {
            Session session = Session.getInstance(new Properties());
            store = session.getStore("imap");
            store.connect("127.0.0.1", greenMail.getImap().getPort(),
                    account.getEmail(), account.getPassword());
            folder = store.getFolder(folderName);
            if (!folder.exists()) {
                folder.create(Folder.HOLDS_MESSAGES);
            }
            folder.open(Folder.READ_WRITE);
            folder.appendMessages(new Message[]{message});
        } finally {
            if (folder != null) {
                try {
                    if (folder.isOpen()) {
                        folder.close(false);
                    }
                } catch (Exception ignored) {
                }
            }
            if (store != null) {
                try {
                    store.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    @Test
    public void serverWithoutSentFolderIsReportedAsNotFound() throws Exception {
        MailClient.FetchResult sent = MailClient.fetchFolder(alice,
                MailClient.FolderType.SENT, 10, Collections.<String>emptySet());
        assertFalse(sent.found);
    }

    @Test
    public void sendsReplyHeadersAndLimitReturnsNewestMessages() throws Exception {
        OutgoingMail first = new OutgoingMail();
        first.to = "alice@example.com";
        first.subject = "first";
        first.body = "one";
        first.inReplyTo = "<original@example.com>";
        first.references = "<root@example.com> <original@example.com>";
        MailClient.SentMessage firstSent = MailClient.send(bob, first);

        OutgoingMail second = new OutgoingMail();
        second.to = "alice@example.com";
        second.subject = "second";
        second.body = "two";
        MailClient.send(bob, second);
        assertTrue(greenMail.waitForIncomingEmail(3000, 2));

        MailClient.FetchResult limited = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 1, Collections.<String>emptySet());
        assertEquals(1, limited.fresh.size());
        assertEquals("second", limited.fresh.get(0).getSubject());

        MailClient.FetchResult all = MailClient.fetchFolder(alice,
                MailClient.FolderType.INBOX, 10, Collections.<String>emptySet());
        assertEquals(2, all.fresh.size());
        MailModel reply = null;
        for (MailModel model : all.fresh) {
            if (model.getId().equals(firstSent.messageId)) {
                reply = model;
            }
        }
        assertNotNull(reply);
        assertEquals("<original@example.com>", reply.getInReplyTo());
        assertEquals("<root@example.com> <original@example.com>", reply.getReferences());
    }
}
