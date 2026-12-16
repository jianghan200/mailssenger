package com.mailssenger.model;

import java.util.ArrayList;
import java.util.List;

/**
 * One stored email. This is the single source of truth for both the inbox list
 * and chat-style threads; conversations and contacts are derived from it.
 *
 * <p>{@link #id} is the local primary key (usually the RFC Message-ID,
 * {@link #messageId}). For messages without a Message-ID header, {@code id}
 * is a deterministic synthetic key and {@code messageId} stays empty. The
 * {@code folder}/{@code uid}/{@code uidValidity} identify the copy on the IMAP
 * server. Local sent mail has {@code uid == -1} and {@code serverSaved == false}
 * until the copy is confirmed in the server Sent folder.</p>
 */
public class MailModel {

    private String id = "";
    private String account = "";
    private String folder = "";
    private long uid = -1;
    /** IMAP UIDVALIDITY epoch for {@link #uid}; 0 when not known. */
    private long uidValidity = 0;
    /** Whether this sent message is known to exist in the server Sent folder. */
    private boolean serverSaved = false;

    private String messageId = "";
    private String fromWho = "";
    private String replyTo = "";
    private String toWho = "";
    private String ccWho = "";
    private String bccWho = "";
    private String subject = "";
    /** Plain-text body; may be empty when the message is HTML-only. */
    private String content = "";
    /** HTML body; may be empty. */
    private String html = "";
    private long time = 0;
    private boolean seen = false;
    private boolean outgoing = false;
    /** The other participant used to group messages into a chat thread. */
    private String peerEmail = "";
    private String peerName = "";
    private List<AttachmentInfo> attachments = new ArrayList<>();
    private String inReplyTo = "";
    private String references = "";

    public String getId() {
        return id == null ? "" : id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getAccount() {
        return account == null ? "" : account;
    }

    public void setAccount(String account) {
        this.account = account;
    }

    public String getFolder() {
        return folder == null ? "" : folder;
    }

    public void setFolder(String folder) {
        this.folder = folder;
    }

    public long getUid() {
        return uid;
    }

    public void setUid(long uid) {
        this.uid = uid;
    }

    public long getUidValidity() {
        return uidValidity;
    }

    public void setUidValidity(long uidValidity) {
        this.uidValidity = uidValidity;
    }

    public boolean isServerSaved() {
        return serverSaved;
    }

    public void setServerSaved(boolean serverSaved) {
        this.serverSaved = serverSaved;
    }

    public String getMessageId() {
        return messageId == null ? "" : messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getFromWho() {
        return fromWho == null ? "" : fromWho;
    }

    public void setFromWho(String fromWho) {
        this.fromWho = fromWho;
    }

    public String getReplyTo() {
        return replyTo == null ? "" : replyTo;
    }

    public void setReplyTo(String replyTo) {
        this.replyTo = replyTo;
    }

    public String getToWho() {
        return toWho == null ? "" : toWho;
    }

    public void setToWho(String toWho) {
        this.toWho = toWho;
    }

    public String getCcWho() {
        return ccWho == null ? "" : ccWho;
    }

    public void setCcWho(String ccWho) {
        this.ccWho = ccWho;
    }

    public String getBccWho() {
        return bccWho == null ? "" : bccWho;
    }

    public void setBccWho(String bccWho) {
        this.bccWho = bccWho;
    }

    public String getSubject() {
        return subject == null ? "" : subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getContent() {
        return content == null ? "" : content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getHtml() {
        return html == null ? "" : html;
    }

    public void setHtml(String html) {
        this.html = html;
    }

    public long getTime() {
        return time;
    }

    public void setTime(long time) {
        this.time = time;
    }

    public boolean isSeen() {
        return seen;
    }

    public void setSeen(boolean seen) {
        this.seen = seen;
    }

    public boolean isOutgoing() {
        return outgoing;
    }

    public void setOutgoing(boolean outgoing) {
        this.outgoing = outgoing;
    }

    public String getPeerEmail() {
        return peerEmail == null ? "" : peerEmail;
    }

    public void setPeerEmail(String peerEmail) {
        this.peerEmail = peerEmail;
    }

    public String getPeerName() {
        return peerName == null ? "" : peerName;
    }

    public void setPeerName(String peerName) {
        this.peerName = peerName;
    }

    public List<AttachmentInfo> getAttachments() {
        if (attachments == null) {
            attachments = new ArrayList<>();
        }
        return attachments;
    }

    public void setAttachments(List<AttachmentInfo> attachments) {
        this.attachments = attachments;
    }

    public String getInReplyTo() {
        return inReplyTo == null ? "" : inReplyTo;
    }

    public void setInReplyTo(String inReplyTo) {
        this.inReplyTo = inReplyTo;
    }

    public String getReferences() {
        return references == null ? "" : references;
    }

    public void setReferences(String references) {
        this.references = references;
    }

    /** The text a list row should show, falling back to the HTML body, then the subject. */
    public String previewText() {
        String preview = Util.previewText(getContent(), getHtml());
        if (preview.isEmpty()) {
            preview = getSubject();
        }
        return preview;
    }

    /** Tiny nested helper so the model needs no Android classes. */
    public static final class Util {
        private Util() {
        }

        public static String previewText(String plain, String html) {
            String text = plain == null ? "" : plain;
            if (text.trim().isEmpty() && html != null && !html.trim().isEmpty()) {
                text = html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ")
                        .replaceAll("(?s)<[^>]+>", " ");
                text = text.replace("&nbsp;", " ").replace("&amp;", "&")
                        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"");
            }
            return text.replaceAll("\\s+", " ").trim();
        }
    }
}
