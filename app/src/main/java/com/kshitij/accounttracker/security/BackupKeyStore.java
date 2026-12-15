package com.kshitij.accounttracker.security;

import android.content.Context;
import android.util.Base64;

import java.security.GeneralSecurityException;

import javax.crypto.spec.SecretKeySpec;

/**
 * For automatic backups: keeps the backup FILE KEY (derived from your backup password with
 * PBKDF2) on this phone, encrypted by the Android Keystore. The password itself is never stored.
 * Every automatic backup still restores with the password alone, on any phone.
 */
public final class BackupKeyStore {
    private static final String SALT = "bk_salt";
    private static final String KEY = "bk_key";

    private BackupKeyStore() {}

    public static final class Key {
        public final SecretKeySpec key;
        public final byte[] salt;

        Key(SecretKeySpec key, byte[] salt) {
            this.key = key;
            this.salt = salt;
        }
    }

    /** Derives and stores the key. Call off the main thread (PBKDF2 is slow on purpose). */
    public static void remember(Context c, char[] password) throws GeneralSecurityException {
        byte[] salt = BackupCrypto.newSalt();
        SecretKeySpec k = BackupCrypto.deriveKey(password, salt);
        SecurePrefs p = SecurePrefs.of(c);
        p.put(SALT, Base64.encodeToString(salt, Base64.NO_WRAP));
        p.put(KEY, Base64.encodeToString(k.getEncoded(), Base64.NO_WRAP));
    }

    public static boolean has(Context c) {
        SecurePrefs p = SecurePrefs.of(c);
        return p.has(SALT) && p.has(KEY);
    }

    /** The stored key, or null if none is stored or it can't be decrypted any more. */
    public static Key load(Context c) {
        SecurePrefs p = SecurePrefs.of(c);
        String s = p.get(SALT);
        String k = p.get(KEY);
        if (s == null || k == null) return null;
        try {
            return new Key(new SecretKeySpec(Base64.decode(k, Base64.NO_WRAP), "AES"), Base64.decode(s, Base64.NO_WRAP));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static void forget(Context c) {
        SecurePrefs p = SecurePrefs.of(c);
        p.remove(SALT);
        p.remove(KEY);
    }
}
