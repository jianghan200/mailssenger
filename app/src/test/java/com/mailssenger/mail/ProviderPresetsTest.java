package com.mailssenger.mail;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ProviderPresetsTest {

    @Test
    public void knownDomainsResolveWithExpectedPortsAndSecurity() {
        ProviderPresets.Preset gmail = ProviderPresets.lookup("alice@gmail.com");
        assertNotNull(gmail);
        assertEquals("imap.gmail.com", gmail.imapHost);
        assertEquals(993, gmail.imapPort);
        assertEquals(AccountConfig.Security.SSL, gmail.imapSecurity);
        assertEquals("smtp.gmail.com", gmail.smtpHost);
        assertEquals(465, gmail.smtpPort);
        assertEquals(AccountConfig.Security.SSL, gmail.smtpSecurity);
        assertFalse(gmail.localPartUsernames);

        ProviderPresets.Preset outlook = ProviderPresets.lookup("Alice@Outlook.COM");
        assertNotNull(outlook);
        assertEquals("outlook.office365.com", outlook.imapHost);
        assertEquals(AccountConfig.Security.STARTTLS, outlook.smtpSecurity);

        ProviderPresets.Preset icloud = ProviderPresets.lookup("a@icloud.com");
        assertNotNull(icloud);
        assertEquals(587, icloud.smtpPort);
        assertEquals(AccountConfig.Security.STARTTLS, icloud.smtpSecurity);
    }

    @Test
    public void chineseProvidersAndUniversityPreset() {
        assertEquals("imap.163.com", ProviderPresets.lookup("a@163.com").imapHost);
        assertEquals("smtp.163.com", ProviderPresets.lookup("a@163.com").smtpHost);
        assertEquals("imap.126.com", ProviderPresets.lookup("a@126.com").imapHost);
        ProviderPresets.Preset qq = ProviderPresets.lookup("12345@qq.com");
        assertNotNull(qq);
        assertEquals("imap.qq.com", qq.imapHost);
        assertEquals("smtp.qq.com", qq.smtpHost);

        ProviderPresets.Preset bham = ProviderPresets.lookup("ab123@student.bham.ac.uk");
        assertNotNull(bham);
        assertEquals("mail.bham.ac.uk", bham.imapHost);
        assertEquals("auth-smtp.bham.ac.uk", bham.smtpHost);
        assertTrue(bham.localPartUsernames);
    }

    @Test
    public void unknownOrMalformedAddressesHaveNoPreset() {
        assertNull(ProviderPresets.lookup("a@example.com"));
        assertNull(ProviderPresets.lookup("not-an-email"));
        assertNull(ProviderPresets.lookup("trailing@"));
        assertNull(ProviderPresets.lookup(""));
        assertNull(ProviderPresets.lookup(null));
    }
}
