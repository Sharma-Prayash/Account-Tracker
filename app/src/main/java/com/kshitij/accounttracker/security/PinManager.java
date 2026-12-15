package com.kshitij.accounttracker.security;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.KeySpec;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * 6-digit app PIN.
 * <ul>
 *   <li>Stored as PBKDF2-HMAC-SHA256 (120k iterations, 16-byte random salt), and that hash is
 *       itself encrypted by {@link SecurePrefs} with a Keystore key.</li>
 *   <li>Compared in constant time ({@link MessageDigest#isEqual}).</li>
 *   <li>After 5 wrong tries: lockout of 30 s, doubling each further miss, capped at 1 hour.
 *       The lockout is enforced on BOTH the wall clock and the monotonic clock (same boot), so
 *       moving the phone's time forward doesn't end it early.</li>
 *   <li>Fails closed: if the stored PIN exists but can't be read (Keystore error), the result is
 *       {@link Result#ERROR}, never "no PIN set" (which would let anyone create a new PIN).</li>
 * </ul>
 * Call {@link #verify} off the main thread: the hash takes a few hundred ms on purpose.
 */
public final class PinManager {
    public static final int LENGTH = 6;
    private static final int ITERATIONS = 120_000;
    private static final int FREE_TRIES = 5;
    private static final long BASE_LOCKOUT_MS = 30_000;
    private static final long MAX_LOCKOUT_MS = 60 * 60_000;

    public enum Result { OK, WRONG, LOCKED, ERROR }

    private final Context app;
    private final SecurePrefs prefs;

    private PinManager(Context c) {
        app = c.getApplicationContext();
        prefs = SecurePrefs.of(c);
    }

    public static PinManager of(Context c) {
        return new PinManager(c);
    }

    /** Based on whether the hash is stored at all, not whether it decrypts. */
    public boolean hasPin() {
        return prefs.has("pin_hash");
    }

    public void setPin(String pin) {
        if (pin == null || !pin.matches("\\d{" + LENGTH + "}")) throw new IllegalArgumentException("PIN must be 6 digits");
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] hash = hash(pin, salt, ITERATIONS);
        prefs.put("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP));
        prefs.put("pin_hash", Base64.encodeToString(hash, Base64.NO_WRAP));
        prefs.put("pin_iter", String.valueOf(ITERATIONS));
        resetFailures();
    }

    /** Milliseconds until another try is allowed; 0 = now. */
    public long lockoutRemainingMs() {
        long wall = parseLong(prefs.get("pin_until")) - System.currentTimeMillis();
        long mono = 0;
        if (bootCount() == parseLong(prefs.get("pin_boot"))) {
            mono = parseLong(prefs.get("pin_until_rt")) - SystemClock.elapsedRealtime();
        }
        long remaining = Math.max(wall, mono);
        // An unreadable lockout record while failures exist counts as locked (fail closed).
        if (prefs.has("pin_until") && prefs.get("pin_until") == null) remaining = BASE_LOCKOUT_MS;
        return Math.max(0, Math.min(remaining, MAX_LOCKOUT_MS));
    }

    public Result verify(String pin) {
        if (lockoutRemainingMs() > 0) return Result.LOCKED;
        String saltB = prefs.get("pin_salt");
        String hashB = prefs.get("pin_hash");
        if (saltB == null || hashB == null) return hasPin() ? Result.ERROR : Result.WRONG;
        if (pin == null) return Result.WRONG;
        int iter = (int) Math.max(10_000, parseLong(prefs.get("pin_iter")));
        byte[] expected = Base64.decode(hashB, Base64.NO_WRAP);
        byte[] actual = hash(pin, Base64.decode(saltB, Base64.NO_WRAP), iter);
        if (MessageDigest.isEqual(expected, actual)) {
            resetFailures();
            return Result.OK;
        }
        long fails = parseLong(prefs.get("pin_fail")) + 1;
        prefs.put("pin_fail", String.valueOf(fails));
        if (fails >= FREE_TRIES) {
            long exp = Math.min(fails - FREE_TRIES, 7);
            long lock = Math.min(MAX_LOCKOUT_MS, BASE_LOCKOUT_MS << exp);
            prefs.put("pin_until", String.valueOf(System.currentTimeMillis() + lock));
            prefs.put("pin_until_rt", String.valueOf(SystemClock.elapsedRealtime() + lock));
            prefs.put("pin_boot", String.valueOf(bootCount()));
            return Result.LOCKED;
        }
        return Result.WRONG;
    }

    public int failedAttempts() {
        return (int) parseLong(prefs.get("pin_fail"));
    }

    private void resetFailures() {
        prefs.put("pin_fail", "0");
        prefs.put("pin_until", "0");
        prefs.put("pin_until_rt", "0");
        prefs.put("pin_boot", "-1");
    }

    public void clear() {
        for (String k : new String[]{"pin_salt", "pin_hash", "pin_iter", "pin_fail", "pin_until", "pin_until_rt", "pin_boot"}) {
            prefs.remove(k);
        }
    }

    private long bootCount() {
        try {
            return Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT);
        } catch (Settings.SettingNotFoundException e) {
            return -2;
        }
    }

    static byte[] hash(String pin, byte[] salt, int iterations) {
        char[] chars = pin.toCharArray();
        try {
            KeySpec spec = new PBEKeySpec(chars, salt, iterations, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            java.util.Arrays.fill(chars, '\0');
        }
    }

    private static long parseLong(String s) {
        if (s == null) return 0;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
