package com.mailssenger.mail;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Well-known IMAP/SMTP settings.
 *
 * <p>Presets only fill in server addresses; the user still authenticates with
 * an app password / authorization code. Providers that require OAuth (for
 * example Microsoft 365 and iCloud with two-factor authentication) will reject
 * that login. That limitation is documented in README.md; manual server
 * settings remain available for any account that supports password login.</p>
 */
public final class ProviderPresets {

    private ProviderPresets() {
    }

    public static final class Preset {
        public final String providerName;
        public final String imapHost;
        public final int imapPort;
        public final AccountConfig.Security imapSecurity;
        public final String smtpHost;
        public final int smtpPort;
        public final AccountConfig.Security smtpSecurity;
        public final boolean localPartUsernames;

        public Preset(String providerName,
                      String imapHost, int imapPort, AccountConfig.Security imapSecurity,
                      String smtpHost, int smtpPort, AccountConfig.Security smtpSecurity,
                      boolean localPartUsernames) {
            this.providerName = providerName;
            this.imapHost = imapHost;
            this.imapPort = imapPort;
            this.imapSecurity = imapSecurity;
            this.smtpHost = smtpHost;
            this.smtpPort = smtpPort;
            this.smtpSecurity = smtpSecurity;
            this.localPartUsernames = localPartUsernames;
        }
    }

    private static final Map<String, Preset> BY_DOMAIN = new HashMap<>();

    private static void register(Preset preset, String... domains) {
        for (String domain : domains) {
            BY_DOMAIN.put(domain, preset);
        }
    }

    static {
        register(new Preset("Gmail",
                        "imap.gmail.com", 993, AccountConfig.Security.SSL,
                        "smtp.gmail.com", 465, AccountConfig.Security.SSL, false),
                "gmail.com", "googlemail.com");

        Preset netease = new Preset("NetEase Mail",
                "imap.163.com", 993, AccountConfig.Security.SSL,
                "smtp.163.com", 465, AccountConfig.Security.SSL, false);
        register(netease, "163.com");

        register(new Preset("NetEase 126 Mail",
                        "imap.126.com", 993, AccountConfig.Security.SSL,
                        "smtp.126.com", 465, AccountConfig.Security.SSL, false),
                "126.com");

        register(new Preset("NetEase Yeah Mail",
                        "imap.yeah.net", 993, AccountConfig.Security.SSL,
                        "smtp.yeah.net", 465, AccountConfig.Security.SSL, false),
                "yeah.net");

        Preset qq = new Preset("QQ Mail",
                "imap.qq.com", 993, AccountConfig.Security.SSL,
                "smtp.qq.com", 465, AccountConfig.Security.SSL, false);
        register(qq, "qq.com", "foxmail.com");

        register(new Preset("Outlook / Microsoft 365",
                        "outlook.office365.com", 993, AccountConfig.Security.SSL,
                        "smtp.office365.com", 587, AccountConfig.Security.STARTTLS, false),
                "outlook.com", "hotmail.com", "live.com", "msn.com");

        register(new Preset("iCloud Mail",
                        "imap.mail.me.com", 993, AccountConfig.Security.SSL,
                        "smtp.mail.me.com", 587, AccountConfig.Security.STARTTLS, false),
                "icloud.com", "me.com", "mac.com");

        register(new Preset("Yahoo Mail",
                        "imap.mail.yahoo.com", 993, AccountConfig.Security.SSL,
                        "smtp.mail.yahoo.com", 465, AccountConfig.Security.SSL, false),
                "yahoo.com", "ymail.com");

        Preset bham = new Preset("University of Birmingham (legacy mail server)",
                "mail.bham.ac.uk", 993, AccountConfig.Security.SSL,
                "auth-smtp.bham.ac.uk", 465, AccountConfig.Security.SSL, true);
        register(bham, "bham.ac.uk", "student.bham.ac.uk");
    }

    /** Returns the preset for the address domain, or {@code null} for an unknown domain. */
    public static Preset lookup(String email) {
        if (email == null) {
            return null;
        }
        String trimmed = email.trim();
        int at = trimmed.lastIndexOf('@');
        if (at < 0 || at == trimmed.length() - 1) {
            return null;
        }
        String domain = trimmed.substring(at + 1).toLowerCase(Locale.ROOT);
        return BY_DOMAIN.get(domain);
    }
}
