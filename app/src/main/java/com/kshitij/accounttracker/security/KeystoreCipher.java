package com.kshitij.accounttracker.security;

import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.security.keystore.StrongBoxUnavailableException;

import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AES-256-GCM with a key that lives inside the Android Keystore (TEE, or StrongBox when the phone
 * has one). The key material can never be read out by the app, by root or by a backup; it can only
 * be used, on this device, by this app. Output format: 12-byte IV ‖ ciphertext ‖ 16-byte GCM tag.
 */
public final class KeystoreCipher {
    private static final String PROVIDER = "AndroidKeyStore";
    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;

    private KeystoreCipher() {}

    private static synchronized SecretKey key(String alias) throws GeneralSecurityException {
        try {
            KeyStore ks = KeyStore.getInstance(PROVIDER);
            ks.load(null);
            if (ks.containsAlias(alias)) {
                KeyStore.Entry e = ks.getEntry(alias, null);
                if (e instanceof KeyStore.SecretKeyEntry) return ((KeyStore.SecretKeyEntry) e).getSecretKey();
            }
        } catch (java.io.IOException e) {
            throw new GeneralSecurityException(e);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generate(alias, true);
            } catch (StrongBoxUnavailableException ignored) {
                // No StrongBox chip: fall back to the TEE.
            }
        }
        return generate(alias, false);
    }

    private static SecretKey generate(String alias, boolean strongBox) throws GeneralSecurityException {
        KeyGenParameterSpec.Builder b = new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setKeySize(256);
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) b.setIsStrongBoxBacked(true);
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        kg.init(b.build());
        return kg.generateKey();
    }

    public static byte[] encrypt(String alias, byte[] plain) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance(TRANSFORM);
        c.init(Cipher.ENCRYPT_MODE, key(alias));
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(plain);
        byte[] out = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ct, 0, out, iv.length, ct.length);
        return out;
    }

    public static byte[] decrypt(String alias, byte[] blob) throws GeneralSecurityException {
        if (blob == null || blob.length <= IV_LEN) throw new GeneralSecurityException("bad blob");
        Cipher c = Cipher.getInstance(TRANSFORM);
        c.init(Cipher.DECRYPT_MODE, key(alias), new GCMParameterSpec(TAG_BITS, blob, 0, IV_LEN));
        return c.doFinal(blob, IV_LEN, blob.length - IV_LEN);
    }

    public static void deleteKey(String alias) {
        try {
            KeyStore ks = KeyStore.getInstance(PROVIDER);
            ks.load(null);
            ks.deleteEntry(alias);
        } catch (Exception ignored) {
            // nothing to delete
        }
    }
}
