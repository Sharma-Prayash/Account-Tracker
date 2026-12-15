package com.kshitij.accounttracker.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;

/**
 * SharedPreferences whose values are encrypted with a Keystore key. A copied prefs file is useless
 * off the device: e.g. the PIN hash can't be brute-forced offline.
 */
public final class SecurePrefs {
    private static final String FILE = "secure";
    private static final String ALIAS = "at_prefs_v1";

    private final SharedPreferences p;

    private SecurePrefs(Context c) {
        p = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static SecurePrefs of(Context c) {
        return new SecurePrefs(c);
    }

    /** True if a value is stored, whether or not it can be decrypted right now. */
    public boolean has(String key) {
        return p.contains(key);
    }

    /** Returns null if the key is absent OR can't be decrypted; use {@link #has} to tell which. */
    public String get(String key) {
        String v = p.getString(key, null);
        if (v == null) return null;
        try {
            byte[] plain = KeystoreCipher.decrypt(ALIAS, Base64.decode(v, Base64.NO_WRAP));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public void put(String key, String value) {
        try {
            byte[] ct = KeystoreCipher.encrypt(ALIAS, value.getBytes(StandardCharsets.UTF_8));
            // commit(): security state must be on disk before we continue.
            p.edit().putString(key, Base64.encodeToString(ct, Base64.NO_WRAP)).commit();
        } catch (Exception e) {
            throw new IllegalStateException("Keystore unavailable", e);
        }
    }

    public void remove(String key) {
        p.edit().remove(key).commit();
    }
}
