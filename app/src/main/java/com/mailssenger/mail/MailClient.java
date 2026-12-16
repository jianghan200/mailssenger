package com.mailssenger.mail;

import com.mailssenger.model.MailModel;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import javax.activation.DataHandler;
import javax.mail.Address;
import javax.mail.AuthenticationFailedException;
import javax.mail.FetchProfile;
import javax.mail.Flags;
import javax.mail.Folder;
import javax.mail.Message;
import javax.mail.MessagingException;
import javax.mail.Multipart;
import javax.mail.Session;
import javax.mail.Store;
import javax.mail.Transport;
import javax.mail.UIDFolder;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import javax.mail.internet.MimeUtility;
import javax.mail.util.ByteArrayDataSource;

import com.sun.mail.imap.IMAPFolder;

/**
 * Direct IMAP/SMTP implementation. Pure Java (no Android classes) so the same
 * code can be exercised against GreenMail in JVM tests.
 *
 * <p>Design choices kept deliberately small:</p>
 * <ul>
 *   <li>One connection per operation; no shared mutable session.</li>
 *   <li>Only INBOX and the Sent folder are synchronized.</li>
 *   <li>For known messages only envelope/flags are fetched; full content is
 *       downloaded for messages that are new to the local database.</li>
 *   <li>Bodies and attachment metadata are stored, attachment bytes are fetched
 *       on demand.</li>
 * </ul>
 */
public class MailClient {

    public enum FolderType {
        INBOX, SENT
    }

    public static final int DEFAULT_INBOX_LIMIT = 50;
    public static final int DEFAULT_SENT_LIMIT = 30;

    private static final int CONNECT_TIMEOUT_MS = 20000;
    private static final int READ_TIMEOUT_MS = 30000;

    private MailClient() {
    }

    public static class MailState {
        public String id;
        public long uid;
        public boolean seen;
    }

    public static class FetchResult {
        public String folderName = "";
        public boolean found = true;
        public final List<MailState> states = new ArrayList<>();
        public final List<MailModel> fresh = new ArrayList<>();
    }

    public static class SentMessage {
        public String messageId;
        public long time;
    }

    // ---------------------------------------------------------------------
    // Verification
    // ---------------------------------------------------------------------

    /**
     * Checks both the IMAP and the SMTP login. Throws the underlying JavaMail /
     * network exception so callers can classify it for the UI.
     */
    public static void verify(AccountConfig config) throws Exception {
        verifyImap(config);
        verifySmtp(config);
    }

    private static void verifyImap(AccountConfig config) throws Exception {
        Store store = null;
        Folder inbox = null;
        try {
            store = connectImap(config);
            inbox = store.getFolder("INBOX");
            if (!inbox.exists()) {
                throw new MessagingException("INBOX folder does not exist");
            }
            inbox.open(Folder.READ_ONLY);
            inbox.getMessageCount();
        } finally {
            closeQuietly(inbox, store);
        }
    }

    private static void verifySmtp(AccountConfig config) throws Exception {
        Session session = buildSmtpSession(config);
        Transport transport = null;
        try {
            transport = session.getTransport(smtpProtocol(config));
            transport.connect(config.getSmtpHost(), config.getSmtpPort(),
                    config.getSmtpUsername(), config.getPassword());
        } finally {
            if (transport != null) {
                try {
                    transport.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Fetching
    // ---------------------------------------------------------------------

    /**
     * Fetches up to {@code limit} newest messages from INBOX or the Sent folder.
     * Messages whose id is in {@code knownIds} are returned only as lightweight
     * states (uid + seen flag); unknown messages are returned in full.
     */
    public static FetchResult fetchFolder(AccountConfig config, FolderType type, int limit,
                                          Set<String> knownIds) throws Exception {
        Store store = null;
        Folder folder = null;
        try {
            store = connectImap(config);
            String folderName;
            if (type == FolderType.INBOX) {
                folder = store.getFolder("INBOX");
                folderName = "INBOX";
            } else {
                folder = findSentFolder(store);
                if (folder == null) {
                    FetchResult missing = new FetchResult();
                    missing.found = false;
                    return missing;
                }
                folderName = folder.getFullName();
            }

            FetchResult result = new FetchResult();
            result.folderName = folderName;
            if (!folder.exists()) {
                if (type == FolderType.SENT) {
                    result.found = false;
                    return result;
                }
                throw new MessagingException("Mail folder not found: " + folderName);
            }
            folder.open(Folder.READ_ONLY);
            int total = folder.getMessageCount();
            if (total <= 0) {
                return result;
            }
            int effectiveLimit = Math.max(1, limit);
            int start = Math.max(1, total - effectiveLimit + 1);
            Message[] messages = folder.getMessages(start, total);

            FetchProfile profile = new FetchProfile();
            profile.add(FetchProfile.Item.ENVELOPE);
            profile.add(FetchProfile.Item.FLAGS);
            profile.add("References");
            profile.add("In-Reply-To");
            try {
                folder.fetch(messages, profile);
            } catch (Exception ignored) {
                // Some servers reject header fetch profiles; the per-message
                // getters below still work, just less efficiently.
            }

            UIDFolder uidFolder = (UIDFolder) folder;
            for (Message message : messages) {
                long uid = uidFolder.getUID(message);
                String rawMessageId = MailParser.normalizeMessageId(safeMessageId(message));
                String id = rawMessageId.isEmpty() ? syntheticId(folderName, uid) : rawMessageId;

                boolean seen = isSeen(message);
                MailState state = new MailState();
                state.id = id;
                state.uid = uid;
                state.seen = seen;
                result.states.add(state);

                if (knownIds != null && knownIds.contains(id)) {
                    continue;
                }
                MailModel model = parseFull(message, config, type, folderName, uid, id, rawMessageId, seen);
                result.fresh.add(model);
            }
            return result;
        } finally {
            closeQuietly(folder, store);
        }
    }

    private static MailModel parseFull(Message message, AccountConfig config, FolderType type,
                                       String folderName, long uid, String id,
                                       String rawMessageId, boolean seen) throws Exception {
        Address[] from = safeFrom(message);
        Address[] to = safeRecipients(message, Message.RecipientType.TO);
        Address[] cc = safeRecipients(message, Message.RecipientType.CC);
        Address[] bcc = safeRecipients(message, Message.RecipientType.BCC);

        String own = config.getEmail();
        boolean outgoing = type == FolderType.SENT;

        Address[] peerCandidates;
        Address[] secondary;
        if (outgoing) {
            peerCandidates = to.length > 0 ? to : cc;
            secondary = to.length > 0 ? cc : new Address[0];
        } else {
            // A mail the user sent to themselves keeps the recipient as the peer.
            boolean selfSender = MailParser.isSelf(from, own);
            peerCandidates = selfSender ? (to.length > 0 ? to : cc) : from;
            secondary = selfSender ? from : to;
        }
        String peerEmail = MailParser.firstNonSelfAddress(peerCandidates, own);
        if (peerEmail.isEmpty()) {
            peerEmail = MailParser.firstNonSelfAddress(secondary, own);
        }
        if (peerEmail.isEmpty()) {
            peerEmail = MailParser.firstAddress(MailParser.displayAddresses(peerCandidates));
        }
        String peerName = MailParser.personalFor(peerCandidates, peerEmail);
        if (peerName.isEmpty()) {
            peerName = MailParser.personalFor(secondary, peerEmail);
        }

        Date sentDate = null;
        try {
            sentDate = message.getSentDate();
        } catch (Exception ignored) {
        }
        long time = sentDate != null ? sentDate.getTime() : System.currentTimeMillis();

        MailParser.ParsedContent body = MailParser.parseContent(message);
        long size = message.getSize();

        MailModel model = new MailModel();
        model.setId(id);
        model.setAccount(own);
        model.setFolder(folderName);
        model.setUid(uid);
        model.setMessageId(rawMessageId);
        model.setFromWho(firstNonEmpty(MailParser.displayAddresses(from), own));
        model.setToWho(MailParser.displayAddresses(to));
        model.setCcWho(MailParser.displayAddresses(cc));
        model.setBccWho(MailParser.displayAddresses(bcc));
        model.setSubject(safeString(message.getSubject()));
        model.setContent(body.plain);
        model.setHtml(body.html);
        model.setTime(time);
        model.setSeen(seen);
        model.setOutgoing(outgoing);
        model.setPeerEmail(normalizeEmail(peerEmail));
        model.setPeerName(peerName == null ? "" : peerName.trim());
        model.setAttachments(body.attachments);
        model.setInReplyTo(MailParser.normalizeMessageId(singleHeader(message, "In-Reply-To")));
        model.setReferences(joinHeader(message, "References"));
        if (size > 0) {
            // Not persisted separately, kept out of the model on purpose.
        }
        return model;
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    // ---------------------------------------------------------------------
    // State changes
    // ---------------------------------------------------------------------

    public static void setSeen(AccountConfig config, String folderName, long uid, boolean seen)
            throws Exception {
        Store store = null;
        Folder folder = null;
        try {
            store = connectImap(config);
            folder = store.getFolder(folderName);
            if (!folder.exists()) {
                throw new MessagingException("Folder not found: " + folderName);
            }
            folder.open(Folder.READ_WRITE);
            Message message = ((UIDFolder) folder).getMessageByUID(uid);
            if (message == null) {
                throw new MessagingException("Message is no longer on the server");
            }
            message.setFlag(Flags.Flag.SEEN, seen);
        } finally {
            closeQuietly(folder, store);
        }
    }

    public static void deleteMessage(AccountConfig config, String folderName, long uid)
            throws Exception {
        Store store = null;
        Folder folder = null;
        boolean expunge = false;
        try {
            store = connectImap(config);
            folder = store.getFolder(folderName);
            if (!folder.exists()) {
                throw new MessagingException("Folder not found: " + folderName);
            }
            folder.open(Folder.READ_WRITE);
            Message message = ((UIDFolder) folder).getMessageByUID(uid);
            if (message == null) {
                return;
            }
            message.setFlag(Flags.Flag.DELETED, true);
            expunge = true;
        } finally {
            if (folder != null) {
                try {
                    if (folder.isOpen()) {
                        folder.close(expunge);
                        expunge = false;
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

    /**
     * Downloads one attachment by its traversal index. Returns null when the
     * message or attachment no longer exists.
     */
    public static OutgoingMail.Attachment fetchAttachment(AccountConfig config, String folderName,
                                                          long uid, int index) throws Exception {
        Store store = null;
        Folder folder = null;
        try {
            store = connectImap(config);
            folder = store.getFolder(folderName);
            if (!folder.exists()) {
                throw new MessagingException("Folder not found: " + folderName);
            }
            folder.open(Folder.READ_ONLY);
            Message message = ((UIDFolder) folder).getMessageByUID(uid);
            if (message == null) {
                return null;
            }
            return MailParser.extractAttachment(message, index);
        } finally {
            closeQuietly(folder, store);
        }
    }

    // ---------------------------------------------------------------------
    // Sending
    // ---------------------------------------------------------------------

    public static SentMessage send(AccountConfig config, OutgoingMail mail) throws Exception {
        if (mail.to == null || mail.to.trim().isEmpty()) {
            throw new MessagingException("No recipient");
        }
        Session session = buildSmtpSession(config);
        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress(config.getEmail()));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(mail.to, true));
        if (mail.cc != null && !mail.cc.trim().isEmpty()) {
            message.setRecipients(Message.RecipientType.CC, InternetAddress.parse(mail.cc, true));
        }
        if (mail.bcc != null && !mail.bcc.trim().isEmpty()) {
            message.setRecipients(Message.RecipientType.BCC, InternetAddress.parse(mail.bcc, true));
        }
        message.setSubject(mail.subject == null ? "" : mail.subject, "UTF-8");

        String body = mail.body == null ? "" : mail.body;
        if (mail.attachments == null || mail.attachments.isEmpty()) {
            message.setText(body, "UTF-8");
        } else {
            MimeMultipart multipart = new MimeMultipart("mixed");
            MimeBodyPart textPart = new MimeBodyPart();
            textPart.setText(body, "UTF-8");
            multipart.addBodyPart(textPart);
            for (OutgoingMail.Attachment attachment : mail.attachments) {
                if (attachment == null || attachment.data == null) {
                    continue;
                }
                MimeBodyPart part = new MimeBodyPart();
                String mime = attachment.mimeType == null || attachment.mimeType.trim().isEmpty()
                        ? "application/octet-stream" : attachment.mimeType;
                String name = attachment.name == null || attachment.name.trim().isEmpty()
                        ? "attachment" : attachment.name;
                part.setDataHandler(new DataHandler(new ByteArrayDataSource(attachment.data, mime)));
                part.setFileName(MimeUtility.encodeText(name, "UTF-8", null));
                multipart.addBodyPart(part);
            }
            message.setContent(multipart);
        }

        Date now = new Date();
        message.setSentDate(now);
        message.saveChanges();

        // Set threading headers after saveChanges so JavaMail does not replace
        // or drop them. Message-ID is generated locally so the sent copy can be
        // matched to the copy that appears later in the server's Sent folder.
        String messageId = "<" + UUID.randomUUID().toString() + "@mailssenger.local>";
        message.setHeader("Message-ID", messageId);
        if (mail.inReplyTo != null && !mail.inReplyTo.trim().isEmpty()) {
            message.setHeader("In-Reply-To", mail.inReplyTo.trim());
        }
        if (mail.references != null && !mail.references.trim().isEmpty()) {
            message.setHeader("References", mail.references.trim());
        }

        Address[] recipients = message.getAllRecipients();
        if (recipients == null || recipients.length == 0) {
            throw new MessagingException("No valid recipients");
        }
        // Bcc recipients stay in the SMTP envelope but must not appear in the
        // delivered headers.
        try {
            message.removeHeader("Bcc");
        } catch (Exception ignored) {
        }

        Transport transport = null;
        try {
            transport = session.getTransport(smtpProtocol(config));
            transport.connect(config.getSmtpHost(), config.getSmtpPort(),
                    config.getSmtpUsername(), config.getPassword());
            transport.sendMessage(message, recipients);
        } finally {
            if (transport != null) {
                try {
                    transport.close();
                } catch (Exception ignored) {
                }
            }
        }

        SentMessage sent = new SentMessage();
        sent.messageId = messageId;
        sent.time = now.getTime();
        return sent;
    }

    // ---------------------------------------------------------------------
    // Sessions and protocol helpers
    // ---------------------------------------------------------------------

    private static String imapProtocol(AccountConfig config) {
        return config.getImapSecurity() == AccountConfig.Security.SSL ? "imaps" : "imap";
    }

    private static String smtpProtocol(AccountConfig config) {
        return config.getSmtpSecurity() == AccountConfig.Security.SSL ? "smtps" : "smtp";
    }

    private static Properties imapProperties(AccountConfig config) {
        String protocol = imapProtocol(config);
        String prefix = protocol.equals("imaps") ? "mail.imaps." : "mail.imap.";
        Properties props = new Properties();
        props.setProperty("mail.store.protocol", protocol);
        props.setProperty(prefix + "host", config.getImapHost());
        props.setProperty(prefix + "port", String.valueOf(config.getImapPort()));
        props.setProperty(prefix + "connectiontimeout", String.valueOf(CONNECT_TIMEOUT_MS));
        props.setProperty(prefix + "timeout", String.valueOf(READ_TIMEOUT_MS));
        props.setProperty(prefix + "writetimeout", String.valueOf(READ_TIMEOUT_MS));
        if (config.getImapSecurity() == AccountConfig.Security.SSL) {
            props.setProperty("mail.imaps.ssl.enable", "true");
            props.setProperty("mail.imaps.ssl.checkserveridentity", "true");
        } else if (config.getImapSecurity() == AccountConfig.Security.STARTTLS) {
            props.setProperty("mail.imap.starttls.enable", "true");
            props.setProperty("mail.imap.starttls.required", "true");
            props.setProperty("mail.imap.ssl.checkserveridentity", "true");
        }
        return props;
    }

    private static Store connectImap(AccountConfig config) throws Exception {
        Session session = Session.getInstance(imapProperties(config));
        Store store = session.getStore(imapProtocol(config));
        store.connect(config.getImapHost(), config.getImapPort(),
                config.getImapUsername(), config.getPassword());
        return store;
    }

    private static Properties smtpProperties(AccountConfig config) {
        boolean ssl = config.getSmtpSecurity() == AccountConfig.Security.SSL;
        String prefix = ssl ? "mail.smtps." : "mail.smtp.";
        Properties props = new Properties();
        props.setProperty("mail.transport.protocol", smtpProtocol(config));
        props.setProperty(prefix + "host", config.getSmtpHost());
        props.setProperty(prefix + "port", String.valueOf(config.getSmtpPort()));
        props.setProperty(prefix + "auth", "true");
        props.setProperty(prefix + "connectiontimeout", String.valueOf(CONNECT_TIMEOUT_MS));
        props.setProperty(prefix + "timeout", String.valueOf(READ_TIMEOUT_MS));
        props.setProperty(prefix + "writetimeout", String.valueOf(READ_TIMEOUT_MS));
        if (ssl) {
            props.setProperty("mail.smtps.ssl.enable", "true");
            props.setProperty("mail.smtps.ssl.checkserveridentity", "true");
        } else if (config.getSmtpSecurity() == AccountConfig.Security.STARTTLS) {
            props.setProperty("mail.smtp.starttls.enable", "true");
            props.setProperty("mail.smtp.starttls.required", "true");
            props.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        }
        return props;
    }

    private static Session buildSmtpSession(AccountConfig config) {
        return Session.getInstance(smtpProperties(config));
    }

    // ---------------------------------------------------------------------
    // Folder discovery and small helpers
    // ---------------------------------------------------------------------

    private static Folder findSentFolder(Store store) {
        String[] candidates = {
                "[Gmail]/Sent Mail",
                "Sent",
                "Sent Messages",
                "Sent Items",
                "Sent Mail",
                "INBOX.Sent",
                "已发送"
        };
        for (String candidate : candidates) {
            try {
                Folder folder = store.getFolder(candidate);
                if (folder.exists()) {
                    return folder;
                }
            } catch (Exception ignored) {
            }
        }
        try {
            Folder root = store.getDefaultFolder();
            Folder[] folders = root.list("*");
            if (folders != null) {
                for (Folder folder : folders) {
                    if (folder instanceof IMAPFolder) {
                        try {
                            String[] attributes = ((IMAPFolder) folder).getAttributes();
                            if (attributes != null) {
                                for (String attribute : attributes) {
                                    if ("\\Sent".equalsIgnoreCase(attribute)) {
                                        return folder;
                                    }
                                }
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String syntheticId(String folderName, long uid) {
        return "noid:" + folderName + ":" + uid + "@mailssenger.local";
    }

    private static boolean isSeen(Message message) {
        try {
            return message.isSet(Flags.Flag.SEEN);
        } catch (Exception e) {
            return false;
        }
    }

    private static String safeMessageId(Message message) {
        try {
            String[] values = message.getHeader("Message-ID");
            if (values != null && values.length > 0) {
                return values[0];
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    private static String safeString(String value) {
        return value == null ? "" : value;
    }

    private static String firstNonEmpty(String first, String second) {
        return first == null || first.isEmpty() ? (second == null ? "" : second) : first;
    }

    private static Address[] safeFrom(Message message) {
        try {
            Address[] from = message.getFrom();
            return from == null ? new Address[0] : from;
        } catch (Exception e) {
            return new Address[0];
        }
    }

    private static Address[] safeRecipients(Message message, Message.RecipientType type) {
        try {
            Address[] addresses = message.getRecipients(type);
            return addresses == null ? new Address[0] : addresses;
        } catch (Exception e) {
            return new Address[0];
        }
    }

    private static String singleHeader(Message message, String name) {
        try {
            String[] values = message.getHeader(name);
            if (values == null || values.length == 0) {
                return "";
            }
            return values[0] == null ? "" : values[0].trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String joinHeader(Message message, String name) {
        try {
            String[] values = message.getHeader(name);
            if (values == null || values.length == 0) {
                return "";
            }
            StringBuilder builder = new StringBuilder();
            for (String value : values) {
                if (value == null || value.trim().isEmpty()) {
                    continue;
                }
                if (builder.length() > 0) {
                    builder.append(' ');
                }
                builder.append(value.trim());
            }
            return builder.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static void closeQuietly(Folder folder, Store store) {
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

    // ---------------------------------------------------------------------
    // Error classification (shared with MailRepository / UI)
    // ---------------------------------------------------------------------

    public static String classifyError(Throwable error) {
        Throwable root = error;
        while (root != null && root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        Throwable cause = root == null ? error : root;
        if (cause instanceof AuthenticationFailedException) {
            return "auth";
        }
        if (cause instanceof UnknownHostException || cause instanceof ConnectException
                || cause instanceof SocketTimeoutException || cause instanceof SocketException
                || cause instanceof NoRouteToHostException) {
            return "network";
        }
        if (cause instanceof IOException) {
            return "network";
        }
        if (cause instanceof MessagingException) {
            String text = String.valueOf(cause.getMessage()).toLowerCase(java.util.Locale.ROOT);
            if (text.contains("authentication") || text.contains("login") || text.contains("password")
                    || text.contains("auth") || text.contains("credentials")) {
                return "auth";
            }
            if (text.contains("connect") || text.contains("timeout") || text.contains("unknown host")
                    || text.contains("network") || text.contains("unreachable")) {
                return "network";
            }
        }
        return "unknown";
    }
}
