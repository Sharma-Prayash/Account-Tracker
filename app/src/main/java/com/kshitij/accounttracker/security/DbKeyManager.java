package com.kshitij.accounttracker.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * The database key: 32 random bytes from {@link SecureRandom}, generated on first launch and
 * stored only wrapped (AES-GCM) by a Keystore key. It's handed to SQLCipher in raw-key form
 * ({@code x'…'}), which skips SQLCipher's own PBKDF2 step since the key is already full-entropy.
 */
public final class DbKeyManager {
    private static final String FILE = "dbkey";
    private static final String PREF = "wrapped";
    private static final String ALIAS = "at_dbkey_v1";

    private DbKeyManager() {}

    public static synchronized byte[] sqlcipherKey(Context c) {
        SharedPreferences p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        byte[] raw;
        try {
            String wrapped = p.getString(PREF, null);
            if (wrapped == null) {
                raw = new byte[32];
                new SecureRandom().nextBytes(raw);
                byte[] ct = KeystoreCipher.encrypt(ALIAS, raw);
                if (!p.edit().putString(PREF, Base64.encodeToString(ct, Base64.NO_WRAP)).commit()) {
                    throw new IllegalStateException("Could not store database key");
                }
            } else {
                raw = KeystoreCipher.decrypt(ALIAS, Base64.decode(wrapped, Base64.NO_WRAP));
            }
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("Database key unavailable", e);
        }
        String hex = toHex(raw);
        Arrays.fill(raw, (byte) 0);
        return ("x'" + hex + "'").getBytes(StandardCharsets.US_ASCII);
    }

    /** Forgets the key; the old database becomes unreadable. Only used by "Erase everything". */
    public static synchronized void destroy(Context c) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().commit();
        KeystoreCipher.deleteKey(ALIAS);
    }

    private static String toHex(byte[] b) {
        char[] digits = "0123456789ABCDEF".toCharArray();
        char[] out = new char[b.length * 2];
        for (int i = 0; i < b.length; i++) {
            out[i * 2] = digits[(b[i] >> 4) & 0xF];
            out[i * 2 + 1] = digits[b[i] & 0xF];
        }
        return new String(out);
    }
}
