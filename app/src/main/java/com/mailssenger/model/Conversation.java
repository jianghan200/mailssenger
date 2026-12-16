package com.mailssenger.model;

/**
 * A derived chat-style conversation row: all mail with one contact collapsed
 * into one entry. Never persisted; rebuilt from {@link MailModel} rows.
 */
public class Conversation {
    private String peerEmail = "";
    private String peerName = "";
    private String lastSubject = "";
    private String snippet = "";
    private long lastTime = 0;
    private int unreadCount = 0;
    private boolean lastOutgoing = false;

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

    public String getDisplayName() {
        String n = getPeerName().trim();
        return n.isEmpty() ? getPeerEmail() : n;
    }

    public String getLastSubject() {
        return lastSubject == null ? "" : lastSubject;
    }

    public void setLastSubject(String lastSubject) {
        this.lastSubject = lastSubject;
    }

    public String getSnippet() {
        return snippet == null ? "" : snippet;
    }

    public void setSnippet(String snippet) {
        this.snippet = snippet;
    }

    public long getLastTime() {
        return lastTime;
    }

    public void setLastTime(long lastTime) {
        this.lastTime = lastTime;
    }

    public int getUnreadCount() {
        return unreadCount;
    }

    public void setUnreadCount(int unreadCount) {
        this.unreadCount = unreadCount;
    }

    public boolean isLastOutgoing() {
        return lastOutgoing;
    }

    public void setLastOutgoing(boolean lastOutgoing) {
        this.lastOutgoing = lastOutgoing;
    }
}
