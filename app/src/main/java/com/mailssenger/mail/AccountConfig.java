package com.mailssenger.mail;

import java.io.Serializable;

/**
 * All information needed to talk to one mailbox over IMAP and SMTP.
 * Pure Java so it can be tested and shared with JavaMail without Android dependencies.
 */
public class AccountConfig implements Serializable {

    public enum Security {
        /** Implicit TLS: IMAPS on 993 / SMTPS on 465. */
        SSL,
        /** Upgrade a plain connection with STARTTLS: 143 / 587. */
        STARTTLS,
        /** No transport encryption. Only for local test servers or a trusted LAN. */
        NONE
    }

    private String email = "";
    private String password = "";
    private String imapHost = "";
    private int imapPort = 993;
    private Security imapSecurity = Security.SSL;
    private String smtpHost = "";
    private int smtpPort = 465;
    private Security smtpSecurity = Security.SSL;
    /**
     * Some university systems use only the local part of the address as the
     * IMAP/SMTP login name. The legacy Birmingham preset does this.
     */
    private boolean localPartUsernames = false;

    public String getEmail() {
        return email == null ? "" : email.trim();
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password == null ? "" : password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getImapHost() {
        return imapHost == null ? "" : imapHost.trim();
    }

    public void setImapHost(String imapHost) {
        this.imapHost = imapHost;
    }

    public int getImapPort() {
        return imapPort;
    }

    public void setImapPort(int imapPort) {
        this.imapPort = imapPort;
    }

    public Security getImapSecurity() {
        return imapSecurity == null ? Security.SSL : imapSecurity;
    }

    public void setImapSecurity(Security imapSecurity) {
        this.imapSecurity = imapSecurity;
    }

    public String getSmtpHost() {
        return smtpHost == null ? "" : smtpHost.trim();
    }

    public void setSmtpHost(String smtpHost) {
        this.smtpHost = smtpHost;
    }

    public int getSmtpPort() {
        return smtpPort;
    }

    public void setSmtpPort(int smtpPort) {
        this.smtpPort = smtpPort;
    }

    public Security getSmtpSecurity() {
        return smtpSecurity == null ? Security.SSL : smtpSecurity;
    }

    public void setSmtpSecurity(Security smtpSecurity) {
        this.smtpSecurity = smtpSecurity;
    }

    public boolean isLocalPartUsernames() {
        return localPartUsernames;
    }

    public void setLocalPartUsernames(boolean localPartUsernames) {
        this.localPartUsernames = localPartUsernames;
    }

    public String getImapUsername() {
        return usernameFor(getEmail());
    }

    public String getSmtpUsername() {
        return usernameFor(getEmail());
    }

    private String usernameFor(String address) {
        if (!localPartUsernames) {
            return address;
        }
        int at = address.indexOf('@');
        return at > 0 ? address.substring(0, at) : address;
    }

    /** True when the configuration has the minimum fields required to connect. */
    public boolean isComplete() {
        return !getEmail().isEmpty()
                && getEmail().indexOf('@') > 0
                && !getImapHost().isEmpty()
                && getImapPort() > 0 && getImapPort() < 65536
                && !getSmtpHost().isEmpty()
                && getSmtpPort() > 0 && getSmtpPort() < 65536;
    }
}
