package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.LinearLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.biometric.BiometricManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.kshitij.accounttracker.App;
import com.kshitij.accounttracker.BuildConfig;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.BackupManager;
import com.kshitij.accounttracker.data.CsvExporter;
import com.kshitij.accounttracker.data.MaintenanceRunner;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Settings;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.security.BackupCrypto;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDate;
import java.util.Arrays;

public class SettingsActivity extends ScrollActivity {
    private static final int MAX_BACKUP_BYTES = 100 * 1024 * 1024;

    private ActivityResultLauncher<String> createBackup;
    private ActivityResultLauncher<String[]> openBackup;
    private ActivityResultLauncher<String> createCsv;
    private char[] pendingPassword;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        createBackup = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/octet-stream"), this::writeBackup);
        openBackup = registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::readBackup);
        createCsv = registerForActivityResult(new ActivityResultContracts.CreateDocument("text/csv"), this::writeCsv);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected String screenTitle() {
        return "Settings";
    }

    @Override
    protected void render(Snapshot s) {
        Settings st = Settings.of(this);

        Cards.Card cycle = Cards.add(content, "Salary cycle", "Current: " + s.currentCycle().label(), null);
        item(cycle.body, "Cycle starts on", Ui.ordinal(st.cycleStartDay()) + " of each month", () -> {
            CharSequence[] items = new CharSequence[28];
            for (int i = 0; i < 28; i++) items[i] = Ui.ordinal(i + 1);
            Ui.pick(this, "Salary day", items, w -> {
                st.setCycleStartDay(w + 1);
                // Restart rollover tracking from the new current cycle.
                st.setLastClosedEnd(null);
                save(() -> {
                    MaintenanceRunner.run(getApplicationContext());
                    return null;
                }, false);
            });
        });
        item(cycle.body, "Cycle starts when salary is credited", st.earlySalary() ? "On: if it comes up to 6 days early or late" : "Off: always on the set day", () -> {
            st.setEarlySalary(!st.earlySalary());
            reload();
        });
        item(cycle.body, "Unspent money at cycle end",
                Settings.ROLLOVER_SAVINGS.equals(st.rollover()) ? "Moved to Savings automatically" : "Carried forward", () ->
                        Ui.pick(this, "At the end of each cycle", new CharSequence[]{"Move unspent Monthly money to Savings", "Carry it forward"}, w -> {
                            st.setRollover(w == 0 ? Settings.ROLLOVER_SAVINGS : Settings.ROLLOVER_CARRY);
                            st.setLastClosedEnd(null);
                            save(() -> {
                                MaintenanceRunner.run(getApplicationContext());
                                return null;
                            }, false);
                        }));

        Cards.Card disp = Cards.add(content, "Display", null, null);
        item(disp.body, "Currency symbol", st.currency(), () -> Ui.askText(this, "Currency symbol", "Symbol", st.currency(),
                InputType.TYPE_CLASS_TEXT, v -> {
                    if (v.isEmpty() || v.length() > 4) {
                        Ui.toast(this, "Use 1–4 characters");
                        return;
                    }
                    st.setCurrency(v);
                    reload();
                }));

        Cards.Card sec = Cards.add(content, "Security", "No internet permission: your data never leaves this phone.", null);
        item(sec.body, "Change PIN", null, () -> {
            Intent i = new Intent(this, LockActivity.class);
            i.putExtra(LockActivity.EXTRA_CHANGE, true);
            startActivity(i);
        });
        boolean bioOk = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                == BiometricManager.BIOMETRIC_SUCCESS;
        item(sec.body, "Fingerprint / face unlock", !bioOk ? "Not available on this phone" : st.biometric() ? "On" : "Off", () -> {
            if (!bioOk) {
                Ui.info(this, "Biometrics", "Set up a fingerprint or strong face unlock in Android settings first.");
                return;
            }
            st.setBiometric(!st.biometric());
            reload();
        });
        int sec0 = st.autoLockSeconds();
        String lockLabel = sec0 == 0 ? "Immediately" : sec0 < 60 ? sec0 + " seconds" : (sec0 / 60) + " minute" + (sec0 >= 120 ? "s" : "");
        item(sec.body, "Lock after leaving the app", lockLabel, () -> {
            int[] vals = {0, 30, 60, 300};
            Ui.pick(this, "Lock after", new CharSequence[]{"Immediately", "30 seconds", "1 minute", "5 minutes"}, w -> {
                st.setAutoLockSeconds(vals[w]);
                reload();
            });
        });
        item(sec.body, "Lock now", null, () -> {
            App.lock(this).lock();
            Intent i = new Intent(this, LockActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
        });

        Cards.Card data = Cards.add(content, "Data", null, null);
        item(data.body, "Accounts", s.accounts.size() + " accounts", () -> startActivity(new Intent(this, AccountsActivity.class)));
        item(data.body, "Categories", null, () -> startActivity(new Intent(this, CategoriesActivity.class)));
        item(data.body, "Scheduled payments", s.rules.size() + " schedules", () -> startActivity(new Intent(this, RecurringActivity.class)));
        item(data.body, "Create encrypted backup", "Password-protected file you can keep anywhere", this::startBackup);
        item(data.body, "Restore from backup", "Replaces everything in the app", () -> Ui.confirm(this, "Restore a backup?",
                "Everything currently in the app will be replaced by the backup's contents.", "Choose file", () -> {
                    expectExternal();
                    openBackup.launch(new String[]{"*/*"});
                }));
        item(data.body, "Export transactions (CSV)", "For Excel / Sheets. Not encrypted.", () -> Ui.confirm(this, "Export as CSV?",
                "The CSV file is NOT encrypted: anyone who gets it can read your transactions. Keep it somewhere private "
                        + "and delete it when you're done.", "Export", () -> {
                    expectExternal();
                    createCsv.launch("account-tracker-" + LocalDate.now() + ".csv");
                }));
        item(data.body, "Erase all data", "Deletes accounts, entries, budgets, investments", this::eraseAll);

        Cards.Card about = Cards.add(content, "About", null, null);
        Cards.note(about.body, "Account Tracker " + BuildConfig.VERSION_NAME + "\n"
                + "Offline only · Encrypted database (SQLCipher AES-256, key in Android Keystore) · Screenshots blocked.");
    }

    private void item(LinearLayout parent, String title, String value, Runnable onClick) {
        Cards.row(parent, null, 0, title, value, null, 0, v -> onClick.run());
    }

    // ------------------------------------------------------------------ backup

    private void startBackup() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, 0, p, 0);
        Form f = new Form(this, box);
        Form.Field pw = f.text("Backup password (min 8 characters)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Form.Field pw2 = f.text("Repeat password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        f.help("You'll need this password to restore. It can't be recovered.");
        AlertDialog dlg = new SecureDialogBuilder(this)
                .setTitle("Encrypted backup")
                .setView(box)
                .setPositiveButton("Continue", null)
                .setNegativeButton("Cancel", null)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            char[] a = chars(pw.edit), b = chars(pw2.edit);
            if (a.length < 8) {
                pw.error("At least 8 characters");
                return;
            }
            if (!Arrays.equals(a, b)) {
                pw2.error("Passwords don't match");
                Arrays.fill(b, '\0');
                return;
            }
            Arrays.fill(b, '\0');
            pendingPassword = a;
            dlg.dismiss();
            expectExternal();
            createBackup.launch("account-tracker-" + LocalDate.now() + ".atbk");
        }));
        dlg.show();
    }

    private static char[] chars(TextInputEditText e) {
        android.text.Editable ed = e.getText();
        if (ed == null) return new char[0];
        char[] out = new char[ed.length()];
        ed.getChars(0, ed.length(), out, 0);
        return out;
    }

    private void writeBackup(Uri uri) {
        char[] pw = pendingPassword;
        pendingPassword = null;
        if (uri == null || pw == null) {
            if (pw != null) Arrays.fill(pw, '\0');
            return;
        }
        Ui.toast(this, "Encrypting backup…");
        Bg.run(this, () -> {
            try {
                byte[] file = BackupCrypto.encrypt(BackupManager.exportJson(getApplicationContext()), pw);
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new java.io.IOException("Can't write to that location");
                    out.write(file);
                }
                return true;
            } finally {
                Arrays.fill(pw, '\0');
            }
        }, ok -> Ui.info(this, "Backup saved", "Keep the file and its password safe. Restore it from Settings → Restore from backup."),
                e -> Ui.info(this, "Backup failed", String.valueOf(e.getMessage())));
    }

    private void readBackup(Uri uri) {
        if (uri == null) return;
        askPassword(uri);
    }

    private void askPassword(Uri uri) {
        android.view.View v = getLayoutInflater().inflate(R.layout.field_text, null, false);
        TextInputLayout til = (TextInputLayout) v;
        TextInputEditText e = v.findViewById(R.id.edit);
        til.setHint("Backup password");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout box = new LinearLayout(this);
        int p = Ui.dp(this, 20);
        box.setPadding(p, 0, p, 0);
        box.addView(v);
        new SecureDialogBuilder(this)
                .setTitle("Restore backup")
                .setView(box)
                .setPositiveButton("Restore", (d, w) -> restore(uri, chars(e)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void restore(Uri uri, char[] pw) {
        Ui.toast(this, "Decrypting…");
        Bg.run(this, () -> {
            try {
                byte[] bytes;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException("Can't read that file");
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] chunk = new byte[16384];
                    int n;
                    while ((n = in.read(chunk)) > 0) {
                        buf.write(chunk, 0, n);
                        if (buf.size() > MAX_BACKUP_BYTES) throw new java.io.IOException("File is too large to be a backup");
                    }
                    bytes = buf.toByteArray();
                }
                String json;
                try {
                    json = BackupCrypto.decrypt(bytes, pw);
                } catch (java.security.GeneralSecurityException ex) {
                    throw new IllegalArgumentException("Wrong password, or the file isn't an Account Tracker backup / was modified.");
                }
                BackupManager.restoreJson(getApplicationContext(), json);
                MaintenanceRunner.run(getApplicationContext());
                return true;
            } finally {
                Arrays.fill(pw, '\0');
            }
        }, ok -> {
            Ui.info(this, "Restored", "Your data has been restored from the backup.");
            reload();
        }, e -> Ui.info(this, "Restore failed", String.valueOf(e.getMessage())));
    }

    private void writeCsv(Uri uri) {
        if (uri == null) return;
        Bg.run(this, () -> {
            Snapshot s = Snapshot.load(getApplicationContext());
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new java.io.IOException("Can't write to that location");
                return CsvExporter.write(s, out);
            }
        }, n -> Ui.toast(this, "Exported " + n + " transactions"), e -> Ui.info(this, "Export failed", String.valueOf(e.getMessage())));
    }

    // ------------------------------------------------------------------ erase

    private void eraseAll() {
        Ui.askText(this, "Erase all data?", "Type ERASE to confirm", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, v -> {
            if (!"ERASE".equals(v)) {
                Ui.toast(this, "Not erased.");
                return;
            }
            Bg.run(this, () -> {
                Repository.of(getApplicationContext()).wipeAll();
                Settings.of(getApplicationContext()).resetData();
                MaintenanceRunner.run(getApplicationContext());
                return true;
            }, ok -> {
                Ui.toast(this, "All data erased. Your PIN is unchanged.");
                reload();
            });
        });
    }
}
