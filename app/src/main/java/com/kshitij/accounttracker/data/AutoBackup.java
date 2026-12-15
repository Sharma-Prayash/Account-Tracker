package com.kshitij.accounttracker.data;

import android.content.ContentResolver;
import android.content.Context;
import android.content.UriPermission;
import android.net.Uri;
import android.provider.DocumentsContract;

import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.security.BackupCrypto;
import com.kshitij.accounttracker.security.BackupKeyStore;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Verified backups.
 * <ul>
 *   <li>Every backup (manual or automatic) is built from a consistent snapshot, encrypted, then
 *       decrypted and staged again with the restore parser and compared with what was exported
 *       ({@link #buildVerified}). Only a file that passes is written.</li>
 *   <li>After writing, the file is read back and compared byte for byte ({@link #writeAndCheck}),
 *       which catches a full disk or a revoked folder.</li>
 *   <li>Automatic backups go to a folder you choose, each as a NEW dated file; a failed one is
 *       deleted and older copies are never touched. Only after a verified write are copies beyond
 *       your chosen number removed, oldest first.</li>
 *   <li>They run after you unlock, when one is due. The live database is never copied to the
 *       folder (two copies of a database file can diverge): only encrypted backup files are.</li>
 * </ul>
 */
public final class AutoBackup {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);
    private static final int MAX_FILE = 100 * 1024 * 1024;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "auto-backup");
        t.setDaemon(true);
        return t;
    });

    private AutoBackup() {}

    public interface Encrypt {
        byte[] apply(String json) throws Exception;
    }

    public interface Decrypt {
        String apply(byte[] file) throws Exception;
    }

    /** Export → encrypt → decrypt → stage → compare. Returns the file only if it would restore. */
    public static byte[] buildVerified(Context c, Encrypt enc, Decrypt dec) throws Exception {
        long t0 = Perf.start();
        BackupManager.Export ex = BackupManager.export(c);
        byte[] file = enc.apply(ex.json);
        BackupManager.verifyRoundTrip(dec.apply(file), ex);
        Perf.log("backup-build", t0, ex.summary.txns + " entries");
        return file;
    }

    /** Writes the bytes and reads them back; throws if what's stored differs. */
    public static void writeAndCheck(ContentResolver r, Uri uri, byte[] file) throws IOException {
        try (OutputStream out = r.openOutputStream(uri, "wt")) {
            if (out == null) throw new IOException("Can't write to that location.");
            out.write(file);
            out.flush();
        }
        byte[] back = readAll(r, uri, file.length + 1);
        if (!Arrays.equals(file, back)) {
            throw new IOException("The saved file doesn't match what was written (is the storage full?).");
        }
    }

    public static byte[] readAll(ContentResolver r, Uri uri, int limit) throws IOException {
        try (InputStream in = r.openInputStream(uri)) {
            if (in == null) throw new IOException("Can't read that file.");
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > Math.min(limit, MAX_FILE)) throw new IOException("The file is larger than expected.");
            }
            return buf.toByteArray();
        }
    }

    // ------------------------------------------------------------------ folder backups

    public static boolean hasAccess(Context c, Uri tree) {
        for (UriPermission p : c.getContentResolver().getPersistedUriPermissions()) {
            if (p.getUri().equals(tree) && p.isReadPermission() && p.isWritePermission()) return true;
        }
        return false;
    }

    /** Due: enabled and the last verified backup is older than the chosen interval. */
    public static boolean isDue(Context c) {
        Settings st = Settings.of(c);
        if (!st.autoBackup()) return false;
        long every = st.backupEveryDays() * 86_400_000L;
        return AppClock.nowMillis() - st.lastBackupOkAt() >= every;
    }

    /** A short reason the automatic backup can't run, or null if it can. */
    public static String blocker(Context c) {
        Settings st = Settings.of(c);
        if (st.backupFolder() == null) return "No backup folder chosen.";
        if (!hasAccess(c, Uri.parse(st.backupFolder()))) return "Access to the backup folder was removed. Choose it again.";
        if (!BackupKeyStore.has(c)) return "No backup password saved on this phone.";
        return null;
    }

    /** Writes one verified backup to the folder now. @return the file name */
    public static String runNow(Context c) throws Exception {
        Settings st = Settings.of(c);
        String block = blocker(c);
        if (block != null) throw new IllegalStateException(block);
        BackupKeyStore.Key k = BackupKeyStore.load(c);
        if (k == null) throw new IllegalStateException("The saved backup password can't be read any more. Set it again.");
        byte[] file = buildVerified(c, json -> BackupCrypto.encryptWithKey(json, k.key, k.salt),
                bytes -> BackupCrypto.decryptWithKey(bytes, k.key));

        ContentResolver r = c.getContentResolver();
        Uri tree = Uri.parse(st.backupFolder());
        Uri dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String name = "account-tracker-" + STAMP.format(LocalDateTime.now(AppClock.clock())) + ".atbk";
        Uri doc = DocumentsContract.createDocument(r, dir, "application/octet-stream", name);
        if (doc == null) throw new IOException("Couldn't create a file in the backup folder.");
        try {
            writeAndCheck(r, doc, file);
        } catch (Exception e) {
            try {
                DocumentsContract.deleteDocument(r, doc); // never leave a half-written copy behind
            } catch (Exception ignored) {
                // best effort
            }
            throw e;
        }
        // Verified: record it as ours BEFORE pruning, so only known, verified, owned copies count.
        List<String[]> owned = st.backupOwned();
        owned.add(new String[]{String.valueOf(st.nextBackupSeq()), DocumentsContract.getDocumentId(doc)});
        st.setBackupOwned(owned);
        try {
            st.setBackupOwned(prune(r, tree, owned, st.backupKeep()));
        } catch (Exception ignored) {
            // Old copies stay if they can't be removed; the new one is safe.
        }
        st.recordBackupOk(AppClock.nowMillis(), name);
        Repository.of(c).audit("backup", "ok", "automatic backup");
        return name;
    }

    /**
     * Removes OUR copies beyond {@code keep}, oldest first (by sequence, not by clock or name).
     * Files this installation didn't write and verify are never touched, even if their names look
     * like backups (another phone or an older install sharing the folder).
     *
     * @param owned this installation's copies, oldest first
     * @return the owned list after pruning
     */
    static List<String[]> prune(ContentResolver r, Uri tree, List<String[]> owned, int keep) {
        List<String[]> left = new ArrayList<>(owned);
        int excess = left.size() - keep;
        for (int i = 0; i < excess; i++) {
            String[] oldest = left.get(0);
            boolean gone;
            try {
                gone = DocumentsContract.deleteDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, oldest[1]));
            } catch (java.io.FileNotFoundException missing) {
                gone = true; // already removed by hand: forget it
            } catch (Exception e) {
                break; // can't delete now: keep it (and the rest) for next time
            }
            if (!gone) break;
            left.remove(0);
        }
        return left;
    }

    /** After unlock: if a backup is due, make one in the background; failures are recorded. */
    public static void runIfDue(Context context) {
        Context c = context.getApplicationContext();
        if (!isDue(c)) return;
        IO.execute(() -> {
            try {
                runNow(c);
            } catch (Exception e) {
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                Settings.of(c).recordBackupError(reason);
                try {
                    Repository.of(c).audit("backup", "failed", "automatic backup"); // no exception text in the log
                } catch (Exception ignored) {
                    // the database itself may be the problem
                }
            }
        });
    }
}
