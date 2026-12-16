package com.mailssenger.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.mailssenger.mail.AccountConfig;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Persists the single active mailbox configuration.
 *
 * <p>The password is encrypted with an AES-256/GCM key that lives in the
 * Android Keystore and never leaves it. A malformed or undecryptable value
 * (for example after a backup restore) is treated as a missing password, so
 * the app asks the user to sign in again instead of silently sending garbage.</p>
 */
public class AccountStore {

    private static final String FILE = "mailssenger_account";
    private static final String KEY_ALIAS = "mailssenger_account_key";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    private static final String K_EMAIL = "email";
    private static final String K_PASSWORD = "password_enc";
    private static final String K_IMAP_HOST = "imap_host";
    private static final String K_IMAP_PORT = "imap_port";
    private static final String K_IMAP_SECURITY = "imap_security";
    private static final String K_SMTP_HOST = "smtp_host";
    private static final String K_SMTP_PORT = "smtp_port";
    private static final String K_SMTP_SECURITY = "smtp_security";
    private static final String K_LOCAL_PART = "local_part_usernames";

    private final Context appContext;
    private final SharedPreferences sp;

    public AccountStore(Context context) {
        appContext = context.getApplicationContext();
        sp = appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public boolean isLoggedIn() {
        AccountConfig config = getAccount();
        return config != null && !config.getPassword().isEmpty();
    }

    public String getEmail() {
        return sp.getString(K_EMAIL, "");
    }

    /**
     * Returns the saved account (password decrypted), or {@code null} when no
     * email was ever saved. If decryption fails the password is empty and the
     * caller must sign in again.
     */
    public AccountConfig getAccount() {
        String email = sp.getString(K_EMAIL, "");
        if (email == null || email.trim().isEmpty()) {
            return null;
        }
        AccountConfig config = new AccountConfig();
        config.setEmail(email);
        config.setPassword(decrypt(sp.getString(K_PASSWORD, "")));
        config.setImapHost(sp.getString(K_IMAP_HOST, ""));
        config.setImapPort(sp.getInt(K_IMAP_PORT, 993));
        config.setImapSecurity(parseSecurity(sp.getString(K_IMAP_SECURITY, "SSL")));
        config.setSmtpHost(sp.getString(K_SMTP_HOST, ""));
        config.setSmtpPort(sp.getInt(K_SMTP_PORT, 465));
        config.setSmtpSecurity(parseSecurity(sp.getString(K_SMTP_SECURITY, "SSL")));
        config.setLocalPartUsernames(sp.getBoolean(K_LOCAL_PART, false));
        return config;
    }

    /**
     * Saves the account, encrypting the password. Returns false when the
     * Keystore encryption failed, in which case nothing is written.
     */
    public boolean saveAccount(AccountConfig config) {
        String encrypted;
        try {
            encrypted = encrypt(config.getPassword());
        } catch (Exception e) {
            return false;
        }
        boolean committed = sp.edit()
                .putString(K_EMAIL, config.getEmail().trim())
                .putString(K_PASSWORD, encrypted)
                .putString(K_IMAP_HOST, config.getImapHost())
                .putInt(K_IMAP_PORT, config.getImapPort())
                .putString(K_IMAP_SECURITY, config.getImapSecurity().name())
                .putString(K_SMTP_HOST, config.getSmtpHost())
                .putInt(K_SMTP_PORT, config.getSmtpPort())
                .putString(K_SMTP_SECURITY, config.getSmtpSecurity().name())
                .putBoolean(K_LOCAL_PART, config.isLocalPartUsernames())
                .commit();
        return committed;
    }

    public void clear() {
        sp.edit().clear().commit();
    }

    private static AccountConfig.Security parseSecurity(String value) {
        try {
            return AccountConfig.Security.valueOf(value);
        } catch (Exception e) {
            return AccountConfig.Security.SSL;
        }
    }

    private String encrypt(String plain) throws Exception {
        if (plain == null || plain.isEmpty()) {
            return "";
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        byte[] iv = cipher.getIV();
        byte[] cipherText = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                + Base64.encodeToString(cipherText, Base64.NO_WRAP);
    }

    private String decrypt(String stored) {
        if (stored == null || stored.isEmpty()) {
            return "";
        }
        try {
            int colon = stored.indexOf(':');
            if (colon <= 0) {
                return "";
            }
            byte[] iv = Base64.decode(stored.substring(0, colon), Base64.NO_WRAP);
            byte[] cipherText = Base64.decode(stored.substring(colon + 1), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) {
            KeyStore.Entry entry = keyStore.getEntry(KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build();
        generator.init(spec);
        return generator.generateKey();
    }
}
