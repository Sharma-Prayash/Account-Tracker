package com.kshitij.accounttracker.security;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Backup file encryption, independent of this phone (so a backup can be restored after a reset or
 * on a new phone).
 *
 * <pre>
 * file = "ATBK" ‖ version(1) ‖ salt(16) ‖ iv(12) ‖ AES-256-GCM( gzip(json) )
 * key  = PBKDF2-HMAC-SHA256(password, salt, 210 000 iterations)
 * </pre>
 * The header is passed to GCM as associated data, so any change to the file, even the
 * version byte, makes decryption fail instead of returning garbage.
 */
public final class BackupCrypto {
    private static final byte[] MAGIC = {'A', 'T', 'B', 'K'};
    private static final byte VERSION = 1;
    private static final int SALT = 16;
    private static final int IV = 12;
    private static final int ITERATIONS = 210_000;
    private static final int HEADER = MAGIC.length + 1 + SALT + IV;
    /** Refuse absurdly large inputs (zip bombs / wrong file picked). */
    private static final int MAX_PLAIN = 64 * 1024 * 1024;

    private BackupCrypto() {}

    public static byte[] encrypt(String json, char[] password) throws GeneralSecurityException, IOException {
        byte[] salt = random(SALT);
        return encryptWithKey(json, derive(password, salt), salt);
    }

    /**
     * Same file format, with a key derived earlier ({@link #deriveKey}) from the password and this
     * salt. Used by automatic backups so the password itself is never stored: the file still
     * restores with the password alone.
     */
    public static byte[] encryptWithKey(String json, SecretKeySpec key, byte[] salt) throws GeneralSecurityException, IOException {
        if (salt.length != SALT) throw new GeneralSecurityException("Bad salt");
        byte[] iv = random(IV);
        byte[] header = new byte[HEADER];
        System.arraycopy(MAGIC, 0, header, 0, MAGIC.length);
        header[MAGIC.length] = VERSION;
        System.arraycopy(salt, 0, header, MAGIC.length + 1, SALT);
        System.arraycopy(iv, 0, header, MAGIC.length + 1 + SALT, IV);

        ByteArrayOutputStream zipped = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(zipped)) {
            gz.write(json.getBytes(StandardCharsets.UTF_8));
        }
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        c.updateAAD(header);
        byte[] ct = c.doFinal(zipped.toByteArray());
        byte[] out = new byte[HEADER + ct.length];
        System.arraycopy(header, 0, out, 0, HEADER);
        System.arraycopy(ct, 0, out, HEADER, ct.length);
        return out;
    }

    /** @throws GeneralSecurityException on a wrong password or a modified/corrupt file */
    public static String decrypt(byte[] file, char[] password) throws GeneralSecurityException, IOException {
        checkHeader(file);
        byte[] salt = Arrays.copyOfRange(file, MAGIC.length + 1, MAGIC.length + 1 + SALT);
        return decryptWithKey(file, derive(password, salt));
    }

    /** Decrypts with a key derived from the password and the file's salt. */
    public static String decryptWithKey(byte[] file, SecretKeySpec key) throws GeneralSecurityException, IOException {
        checkHeader(file);
        byte[] header = Arrays.copyOfRange(file, 0, HEADER);
        byte[] iv = Arrays.copyOfRange(file, MAGIC.length + 1 + SALT, HEADER);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        c.updateAAD(header);
        byte[] zipped = c.doFinal(file, HEADER, file.length - HEADER);

        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(zipped))) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = gz.read(buf)) > 0) {
                plain.write(buf, 0, n);
                if (plain.size() > MAX_PLAIN) throw new IOException("Backup is too large");
            }
        }
        return new String(plain.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void checkHeader(byte[] file) throws GeneralSecurityException {
        if (file == null || file.length <= HEADER + 16) throw new GeneralSecurityException("Not an Account Tracker backup");
        for (int i = 0; i < MAGIC.length; i++) {
            if (file[i] != MAGIC[i]) throw new GeneralSecurityException("Not an Account Tracker backup");
        }
        if (file[MAGIC.length] != VERSION) throw new GeneralSecurityException("Unsupported backup version");
    }

    public static byte[] newSalt() {
        return random(SALT);
    }

    /** The file key for a password and salt (PBKDF2, same parameters as every backup). */
    public static SecretKeySpec deriveKey(char[] password, byte[] salt) throws GeneralSecurityException {
        return derive(password, salt);
    }

    private static SecretKeySpec derive(char[] password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try {
            byte[] k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return new SecretKeySpec(k, "AES");
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        new SecureRandom().nextBytes(b);
        return b;
    }
}
