package com.kshitij.accounttracker.ui;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.text.format.DateUtils;
import android.widget.LinearLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.biometric.BiometricManager;
import androidx.core.content.ContextCompat;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.kshitij.accounttracker.App;
import com.kshitij.accounttracker.BuildConfig;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.AutoBackup;
import com.kshitij.accounttracker.data.BackupManager;
import com.kshitij.accounttracker.data.CsvExporter;
import com.kshitij.accounttracker.data.MaintenanceRunner;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Settings;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.FinanceConfig;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.reminder.Reminders;
import com.kshitij.accounttracker.security.BackupCrypto;
import com.kshitij.accounttracker.security.BackupKeyStore;

import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.util.Arrays;

public class SettingsActivity extends ScrollActivity {
    private static final int MAX_BACKUP_BYTES = 100 * 1024 * 1024;

    private ActivityResultLauncher<String> createBackup;
    private ActivityResultLauncher<String[]> openBackup;
    private ActivityResultLauncher<String> createCsv;
    private ActivityResultLauncher<Uri> pickFolder;
    private ActivityResultLauncher<String> notifPermission;
    private SensitiveAuth auth;
    private char[] pendingPassword;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        createBackup = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/octet-stream"), this::writeBackup);
        openBackup = registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::readBackup);
        createCsv = registerForActivityResult(new ActivityResultContracts.CreateDocument("text/csv"), this::writeCsv);
        pickFolder = registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), this::folderPicked);
        notifPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), this::notificationAnswer);
        super.onCreate(savedInstanceState);
        auth = new SensitiveAuth(this);
    }

    @Override
    protected String screenTitle() {
        return "Settings";
    }

    @Override
    protected void render(Snapshot s) {
        Settings st = Settings.of(this);
        FinanceConfig cfg = s.config;
        Context app = getApplicationContext();

        Cards.Card cycle = Cards.add(content, "Salary cycle", "Current: " + s.currentCycle().label(), null);
        item(cycle.body, "Cycle starts on", Ui.ordinal(cfg.cycleStartDay) + " of each month", () -> {
            CharSequence[] items = new CharSequence[28];
            for (int i = 0; i < 28; i++) items[i] = Ui.ordinal(i + 1);
            Ui.pick(this, "Salary day", items, w -> save(() -> {
                Repository.of(app).setCycleSettings(w + 1, cfg.salaryDriven, cfg.rollover);
                MaintenanceRunner.run(app);
                return null;
            }, false, this::cycleChangeRefused));
        });
        item(cycle.body, "Cycle starts when salary is credited",
                cfg.salaryDriven ? "On: if it comes up to 6 days early or late" : "Off: always on the set day", () -> save(() -> {
                    Repository.of(app).setCycleSettings(cfg.cycleStartDay, !cfg.salaryDriven, cfg.rollover);
                    MaintenanceRunner.run(app);
                    return null;
                }, false, this::cycleChangeRefused));
        item(cycle.body, "Unspent money at cycle end",
                cfg.sweeps() ? "Moved to Savings automatically" : "Carried forward", () ->
                        Ui.pick(this, "At the end of each cycle", new CharSequence[]{"Move unspent Monthly money to Savings", "Carry it forward"},
                                w -> save(() -> {
                                    Repository.of(app).setCycleSettings(cfg.cycleStartDay, cfg.salaryDriven,
                                            w == 0 ? FinanceConfig.ROLLOVER_SAVINGS : FinanceConfig.ROLLOVER_CARRY);
                                    MaintenanceRunner.run(app);
                                    return null;
                                }, false, this::cycleChangeRefused)));
        Cards.note(cycle.body, "Changing these starts the end-of-cycle tracking afresh from the current cycle; earlier "
                + "cycles keep what they already moved. A Savings correction that's still waiting is applied first; if a "
                + "closed account blocks it, the settings stay as they are until you reopen that account.");

        Cards.Card disp = Cards.add(content, "Display", null, null);
        item(disp.body, "Currency symbol", cfg.currency, () -> Ui.askText(this, "Currency symbol", "Symbol", cfg.currency,
                InputType.TYPE_CLASS_TEXT, v -> {
                    if (v.isEmpty() || v.length() > 4) {
                        Ui.toast(this, "Use 1–4 characters");
                        return;
                    }
                    save(() -> {
                        Repository.of(app).setCurrency(v);
                        return null;
                    }, false);
                }));
        item(disp.body, "Hide amounts (privacy mode)", st.maskAmounts() ? "On: amounts and charts are hidden" : "Off", () -> {
            st.setMaskAmounts(!st.maskAmounts());
            Money.setMasked(st.maskAmounts());
            reload();
        });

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
        item(sec.body, "Security log", "Backups, restores, exports, automatic corrections",
                () -> startActivity(new Intent(this, SecurityLogActivity.class)));
        item(sec.body, "Lock now", null, () -> {
            App.lock(this).lock();
            Intent i = new Intent(this, LockActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
        });

        Cards.Card rem = Cards.add(content, "Reminders", null, null);
        String remState = !st.reminders() ? "Off"
                : Reminders.allowed(this) ? "On: a generic notification on due days" : "On, but notifications are blocked";
        item(rem.body, "Due-date reminders", remState, this::toggleReminders);
        Cards.note(rem.body, "The notification never shows a name or an amount. Entries are only recorded inside the "
                + "unlocked app: on unlock, anything due is shown for you to confirm, skip or leave waiting.");

        backups(s, st);

        Cards.Card data = Cards.add(content, "Data", null, null);
        item(data.body, "Accounts", s.accounts.size() + " accounts", () -> startActivity(new Intent(this, AccountsActivity.class)));
        item(data.body, "Categories", null, () -> startActivity(new Intent(this, CategoriesActivity.class)));
        item(data.body, "Scheduled payments", s.rules.size() + " schedules", () -> startActivity(new Intent(this, RecurringActivity.class)));
        item(data.body, "Export transactions (CSV)", "For Excel / Sheets. Not encrypted.", () -> Ui.confirm(this, "Export as CSV?",
                "The CSV file is NOT encrypted and leaves the app's protected storage: anyone who gets it can read your "
                        + "transactions. Keep it somewhere private and delete it when you're done.", "Continue",
                () -> auth.require("csv_export", "export your transactions as CSV", () -> {
                    expectExternal();
                    createCsv.launch("account-tracker-" + AppClock.today() + ".csv");
                })));
        item(data.body, "Erase all data", "Deletes accounts, entries, budgets, investments", this::eraseAll);

        Cards.Card about = Cards.add(content, "About", null, null);
        Cards.note(about.body, "Account Tracker " + BuildConfig.VERSION_NAME + "\n"
                + "Offline only · Encrypted database (SQLCipher AES-256, key in Android Keystore) · Screenshots blocked.");
    }

    private void item(LinearLayout parent, String title, String value, Runnable onClick) {
        Cards.row(parent, null, 0, title, value, null, 0, v -> onClick.run());
    }

    // ------------------------------------------------------------------ reminders

    private void toggleReminders() {
        Settings st = Settings.of(this);
        if (st.reminders()) {
            st.setReminders(false);
            Reminders.update(this, java.util.Collections.emptyList());
            reload();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }
        enableReminders();
    }

    private void notificationAnswer(Boolean granted) {
        if (Boolean.TRUE.equals(granted)) {
            enableReminders();
        } else {
            Ui.info(this, "Notifications are off", "Without notification permission there are no reminders. Anything due "
                    + "is still shown for you to confirm each time you unlock the app.");
        }
    }

    private void enableReminders() {
        Settings.of(this).setReminders(true);
        if (snap != null) Reminders.update(this, MaintenanceRunner.upcomingDays(snap.rules, snap.today));
        reload();
    }

    // ------------------------------------------------------------------ backups

    private void backups(Snapshot s, Settings st) {
        Cards.Card card = Cards.add(content, "Backups", null, null);
        long ok = st.lastBackupOkAt();
        String last = ok == 0 ? "No verified backup yet"
                : "Last verified backup: " + DateUtils.getRelativeTimeSpanString(ok, AppClock.nowMillis(), DateUtils.MINUTE_IN_MILLIS);
        Cards.note(card.body, last + (st.lastBackupName() != null && ok != 0 ? " (" + st.lastBackupName() + ")" : ""));
        if (st.lastBackupError() != null) Cards.warning(card.body, "⚠ Last automatic backup failed: " + st.lastBackupError());

        item(card.body, "Create encrypted backup", "Choose where to save one password-protected file",
                () -> auth.require("backup", "create a backup", this::startBackup));
        item(card.body, "Restore from backup", "Replaces everything in the app", () -> Ui.confirm(this, "Restore a backup?",
                "Everything currently in the app will be replaced by the backup's contents, after the file has been "
                        + "checked.", "Choose file",
                () -> auth.require("restore", "restore a backup", () -> {
                    expectExternal();
                    openBackup.launch(new String[]{"*/*"});
                })));

        Context app = getApplicationContext();
        item(card.body, "Automatic backups", st.autoBackup() ? "On: every " + st.backupEveryDays() + " day(s), keeps "
                + st.backupKeep() + " copies" : "Off", () -> {
            if (st.autoBackup()) {
                st.setAutoBackup(false);
                reload();
                return;
            }
            String block = AutoBackup.blocker(this);
            if (block != null) {
                Ui.info(this, "Set up automatic backups", block + "\n\nChoose a backup folder and save a backup password "
                        + "first (both below).");
                return;
            }
            st.setAutoBackup(true);
            AutoBackup.runIfDue(this);
            reload();
        });
        String folder = st.backupFolder();
        item(card.body, "Backup folder", folder == null ? "Not chosen" : folderLabel(folder), () -> {
            expectExternal();
            pickFolder.launch(null);
        });
        item(card.body, "Backup password on this phone", BackupKeyStore.has(this) ? "Saved (only the derived key, encrypted)" : "Not saved",
                () -> auth.require("backup_key", "set the automatic backup password", this::askBackupPassword));
        item(card.body, "How often", "Every " + st.backupEveryDays() + " day(s)", () -> {
            int[] vals = {1, 3, 7, 14, 30};
            Ui.pick(this, "Back up every", new CharSequence[]{"Day", "3 days", "Week", "2 weeks", "Month"}, w -> {
                st.setBackupEveryDays(vals[w]);
                reload();
            });
        });
        item(card.body, "Copies to keep", String.valueOf(st.backupKeep()), () -> {
            int[] vals = {3, 5, 10, 20};
            Ui.pick(this, "Keep the newest", new CharSequence[]{"3 copies", "5 copies", "10 copies", "20 copies"}, w -> {
                st.setBackupKeep(vals[w]);
                reload();
            });
        });
        item(card.body, "Back up to the folder now", null, () -> {
            String block = AutoBackup.blocker(this);
            if (block != null) {
                Ui.info(this, "Can't back up yet", block);
                return;
            }
            Ui.toast(this, "Backing up…");
            Bg.run(this, () -> AutoBackup.runNow(app), name -> {
                Ui.info(this, "Backup saved and verified", name + " was written, read back and checked.");
                reload();
            }, e -> {
                Settings.of(app).recordBackupError(String.valueOf(e.getMessage()));
                Ui.info(this, "Backup failed", e.getMessage() + "\n\nEarlier backup copies are untouched.");
                reload();
            });
        });
        Cards.note(card.body, "Automatic backups run after you unlock, when one is due. Each is a new dated file, checked "
                + "before it counts; older copies are removed only after a new one is verified. Only encrypted backup files "
                + "go to the folder, never the live database.");
    }

    private static String folderLabel(String uri) {
        try {
            String id = DocumentsContract.getTreeDocumentId(Uri.parse(uri));
            int colon = id.indexOf(':');
            return colon >= 0 ? id.substring(colon + 1) : id;
        } catch (RuntimeException e) {
            return "Chosen";
        }
    }

    private void folderPicked(Uri uri) {
        if (uri == null) return;
        Settings st = Settings.of(this);
        try {
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            getContentResolver().takePersistableUriPermission(uri, flags);
            String old = st.backupFolder();
            if (old != null && !old.equals(uri.toString())) {
                try {
                    getContentResolver().releasePersistableUriPermission(Uri.parse(old), flags);
                } catch (SecurityException ignored) {
                    // already gone
                }
            }
            st.setBackupFolder(uri.toString());
        } catch (SecurityException e) {
            Ui.info(this, "Can't use that folder", "The app couldn't keep access to it. Choose another folder.");
        }
        reload();
    }

    private LinearLayout passwordBox(Form.Field[] out) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, 0, p, 0);
        Form f = new Form(this, box);
        out[0] = f.text("Backup password (min 8 characters)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        out[1] = f.text("Repeat password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        f.help("You'll need this password to restore. It can't be recovered.");
        return box;
    }

    /** Shows a password + repeat dialog; on a valid entry calls back with the password chars. */
    private void askNewPassword(String title, java.util.function.Consumer<char[]> onOk) {
        Form.Field[] fields = new Form.Field[2];
        LinearLayout box = passwordBox(fields);
        AlertDialog dlg = new SecureDialogBuilder(this)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("Continue", null)
                .setNegativeButton("Cancel", null)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            char[] a = chars(fields[0].edit), b = chars(fields[1].edit);
            if (a.length < 8) {
                fields[0].error("At least 8 characters");
                Arrays.fill(a, '\0');
                Arrays.fill(b, '\0');
                return;
            }
            if (!Arrays.equals(a, b)) {
                fields[1].error("Passwords don't match");
                Arrays.fill(a, '\0');
                Arrays.fill(b, '\0');
                return;
            }
            Arrays.fill(b, '\0');
            dlg.dismiss();
            onOk.accept(a);
        }));
        dlg.show();
    }

    private void startBackup() {
        askNewPassword("Encrypted backup", pw -> {
            pendingPassword = pw;
            expectExternal();
            createBackup.launch("account-tracker-" + AppClock.today() + ".atbk");
        });
    }

    private void askBackupPassword() {
        askNewPassword("Password for automatic backups", pw -> {
            Context app = getApplicationContext();
            Ui.toast(this, "Saving…");
            Bg.run(this, () -> {
                try {
                    BackupKeyStore.remember(app, pw);
                    Repository.of(app).audit("backup_key", "ok", "automatic backup password set");
                    return true;
                } finally {
                    Arrays.fill(pw, '\0');
                }
            }, ok -> {
                Ui.toast(this, "Saved. Automatic backups can use it now.");
                reload();
            }, e -> Ui.info(this, "Couldn't save the password", String.valueOf(e.getMessage())));
        });
    }

    private static char[] chars(TextInputEditText e) {
        android.text.Editable ed = e.getText();
        if (ed == null) return new char[0];
        char[] out = new char[ed.length()];
        ed.getChars(0, ed.length(), out, 0);
        return out;
    }

    /**
     * Builds the backup, proves it restores (decrypt → parse → validate → compare), writes it, then
     * reads it back. If any step fails, the new file is deleted; other backups are never touched.
     */
    private void writeBackup(Uri uri) {
        char[] pw = pendingPassword;
        pendingPassword = null;
        if (uri == null || pw == null) {
            if (pw != null) Arrays.fill(pw, '\0');
            return;
        }
        Ui.toast(this, "Encrypting and checking the backup…");
        Context app = getApplicationContext();
        Bg.run(this, () -> {
            try {
                byte[] file = AutoBackup.buildVerified(app, json -> BackupCrypto.encrypt(json, pw),
                        bytes -> BackupCrypto.decrypt(bytes, pw));
                AutoBackup.writeAndCheck(getContentResolver(), uri, file);
                // Logged only: the folder's "last verified" time (which schedules automatic
                // backups) is about copies in that folder.
                Repository.of(app).audit("backup", "ok", "manual");
                return true;
            } catch (Exception e) {
                try {
                    DocumentsContract.deleteDocument(getContentResolver(), uri);
                } catch (Exception ignored) {
                    // best effort: never leave a half-written file that looks like a backup
                }
                try {
                    Repository.of(app).audit("backup", "failed", "manual backup");
                } catch (Exception ignored) {
                    // ignore
                }
                throw e;
            } finally {
                Arrays.fill(pw, '\0');
            }
        }, ok -> {
            Ui.info(this, "Backup saved and verified", "The file was checked: it decrypts and restores to exactly your current data. "
                    + "Keep it and its password safe. Restore it from Settings → Restore from backup.");
            reload();
        }, e -> Ui.info(this, "Backup failed", e.getMessage() + "\n\nNothing was kept from this attempt; earlier backup files are untouched."));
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
                .setPositiveButton("Check file", (d, w) -> stageRestore(uri, chars(e)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Step 1: decrypt and check everything in memory. The app's data is not touched. */
    private void stageRestore(Uri uri, char[] pw) {
        Ui.toast(this, "Decrypting and checking…");
        Context app = getApplicationContext();
        Bg.run(this, () -> {
            try {
                byte[] bytes = AutoBackup.readAll(getContentResolver(), uri, MAX_BACKUP_BYTES);
                String json;
                try {
                    json = BackupCrypto.decrypt(bytes, pw);
                } catch (GeneralSecurityException ex) {
                    throw new IllegalArgumentException("Wrong password, or the file isn't an Account Tracker backup / was modified.");
                }
                return BackupManager.stage(json);
            } finally {
                Arrays.fill(pw, '\0');
            }
        }, this::confirmRestore, e -> {
            Bg.run(this, () -> {
                Repository.of(app).audit("restore", "failed", "backup not restored");
                return true;
            }, ok -> { }, x -> { });
            Ui.info(this, "Restore failed", e.getMessage() + "\n\nYour current data is unchanged.");
        });
    }

    /** Step 2: show what will be restored (and anything to review), then replace everything at once. */
    private void confirmRestore(BackupManager.Staged st) {
        StringBuilder msg = new StringBuilder("The file is valid. It contains ").append(st.summary)
                .append(".\n\nEverything currently in the app will be replaced.");
        if (st.needsReview()) {
            msg.append("\n\nTo review after restoring (restored as recorded, nothing replaced):");
            for (String r : st.review) msg.append("\n• ").append(r);
        }
        Context app = getApplicationContext();
        new SecureDialogBuilder(this)
                .setTitle(st.needsReview() ? "Restore and review?" : "Restore this backup?")
                .setMessage(msg.toString())
                .setPositiveButton("Restore", (d, w) -> Bg.run(this, () -> {
                    BackupManager.apply(app, st);
                    MaintenanceRunner.run(app);
                    return true;
                }, ok -> {
                    Ui.info(this, "Restored", st.needsReview()
                            ? "Your data has been restored. Please review the items listed before (also in Settings → Security log)."
                            : "Your data has been restored from the backup.");
                    reload();
                }, e -> Ui.info(this, "Restore failed", e.getMessage() + "\n\nYour current data is unchanged.")))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void writeCsv(Uri uri) {
        if (uri == null) return;
        Context app = getApplicationContext();
        Bg.run(this, () -> {
            Snapshot s = Snapshot.load(app);
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new java.io.IOException("Can't write to that location");
                int n = CsvExporter.write(s, out);
                Repository.of(app).audit("csv_export", "ok", n + " rows");
                return n;
            }
        }, n -> Ui.toast(this, "Exported " + n + " transactions"), e -> Ui.info(this, "Export failed", String.valueOf(e.getMessage())));
    }

    // ------------------------------------------------------------------ erase

    private void eraseAll() {
        auth.require("erase", "erase all data", () -> Ui.confirm(this, "Erase all data?",
                "Deletes every account, entry, budget, investment, schedule, person and the security log inside the app. "
                        + "Your PIN and settings stay.\n\nBackup files and CSV exports you saved outside the app are NOT "
                        + "deleted: remove them yourself if they should go too.", "Continue",
                () -> Ui.askText(this, "Erase all data?", "Type ERASE to confirm", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, v -> {
                    if (!"ERASE".equals(v)) {
                        Ui.toast(this, "Not erased.");
                        return;
                    }
                    Context app = getApplicationContext();
                    Bg.run(this, () -> {
                        Repository.of(app).wipeAll();
                        Settings.of(app).resetData();
                        MaintenanceRunner.run(app);
                        return true;
                    }, ok -> {
                        Ui.toast(this, "All data erased. Your PIN is unchanged.");
                        reload();
                    });
                })));
    }

    @Override
    protected void onDestroy() {
        if (pendingPassword != null) Arrays.fill(pendingPassword, '\0');
        pendingPassword = null;
        super.onDestroy();
    }

    /** R14: the change was refused (e.g. a waiting correction needs a closed account reopened). */
    private void cycleChangeRefused(Exception e) {
        SecureDialogBuilder b = new SecureDialogBuilder(this);
        b.setTitle("Settings not changed").setMessage(String.valueOf(e.getMessage())).setNegativeButton("Close", null);
        if (e instanceof com.kshitij.accounttracker.domain.TxnValidator.Problem) {
            b.setPositiveButton("Open accounts", (d, w) -> startActivity(new android.content.Intent(this, AccountsActivity.class)));
        }
        b.show();
    }
}
