package com.mailssenger.mail;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AccountConfigTest {

    private static AccountConfig valid() {
        AccountConfig config = new AccountConfig();
        config.setEmail("alice@example.com");
        config.setPassword("secret");
        config.setImapHost("imap.example.com");
        config.setImapPort(993);
        config.setImapSecurity(AccountConfig.Security.SSL);
        config.setSmtpHost("smtp.example.com");
        config.setSmtpPort(465);
        config.setSmtpSecurity(AccountConfig.Security.SSL);
        return config;
    }

    @Test
    public void completeConfigIsAccepted() {
        assertTrue(valid().isComplete());
    }

    @Test
    public void missingOrOutOfRangeFieldsAreRejected() {
        AccountConfig missingHost = valid();
        missingHost.setImapHost(" ");
        assertFalse(missingHost.isComplete());

        AccountConfig badPort = valid();
        badPort.setSmtpPort(70000);
        assertFalse(badPort.isComplete());

        AccountConfig noAt = valid();
        noAt.setEmail("alice.example.com");
        assertFalse(noAt.isComplete());
    }

    @Test
    public void localPartUsernamesAreOptional() {
        AccountConfig config = valid();
        assertEquals("alice@example.com", config.getImapUsername());
        assertEquals("alice@example.com", config.getSmtpUsername());

        config.setLocalPartUsernames(true);
        assertEquals("alice", config.getImapUsername());
        assertEquals("alice", config.getSmtpUsername());
    }
}
