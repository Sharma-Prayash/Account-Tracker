package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kshitij.accounttracker.App;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.AppDatabase;
import com.kshitij.accounttracker.data.AutoBackup;
import com.kshitij.accounttracker.data.MaintenanceRunner;
import com.kshitij.accounttracker.data.Settings;
import com.kshitij.accounttracker.security.DbKeyManager;
import com.kshitij.accounttracker.security.PinManager;

import java.util.Locale;

/**
 * Launcher screen. Creates the PIN on first run, unlocks the app, and changes the PIN
 * ({@link #EXTRA_CHANGE}). With {@link #EXTRA_RETURN} it just finishes after unlocking, so the
 * user lands back where they were.
 */
public class LockActivity extends BaseActivity {
    public static final String EXTRA_RETURN = "return";
    public static final String EXTRA_CHANGE = "change";

    private enum Stage { VERIFY, NEW, CONFIRM }

    private PinManager pins;
    private Settings settings;
    private Stage stage;
    private final StringBuilder entry = new StringBuilder();
    private String firstPin;
    private boolean returnMode;
    private boolean changeMode;
    private boolean busy;
    private boolean biometricShown;
    private CountDownTimer timer;
    private BiometricPrompt biometricPrompt;

    private TextView title;
    private TextView message;
    private TextView dots;
    private TextView forgot;
    private GridLayout keypad;

    @Override
    protected boolean requiresUnlock() {
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lock);
        pins = PinManager.of(this);
        settings = Settings.of(this);
        returnMode = getIntent().getBooleanExtra(EXTRA_RETURN, false);
        changeMode = getIntent().getBooleanExtra(EXTRA_CHANGE, false);

        title = findViewById(R.id.title);
        message = findViewById(R.id.message);
        dots = findViewById(R.id.dots);
        forgot = findViewById(R.id.forgot);
        keypad = findViewById(R.id.keypad);

        // Already unlocked and just launched again from the home screen: go straight in.
        if (!changeMode && !returnMode && App.lock(this).isUnlocked() && pins.hasPin()) {
            proceed();
            return;
        }

        stage = pins.hasPin() ? Stage.VERIFY : Stage.NEW;
        // BiometricPrompt must be created in onCreate (it registers with the lifecycle).
        biometricPrompt = new BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        unlockAndGo();
                    }
                });
        buildKeypad();
        forgot.setOnClickListener(v -> forgotPin());
        render(null);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (changeMode) finish();
                else finishAffinity();
            }
        });
    }

    @Override
    protected void onUnlockedResume() {
        if (stage == null) return;
        if (stage == Stage.VERIFY) startLockoutIfNeeded();
        if (!biometricShown && biometricAvailable()) {
            biometricShown = true;
            keypad.post(this::showBiometric);
        }
    }

    @Override
    protected void onDestroy() {
        if (timer != null) timer.cancel();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ keypad

    private void buildKeypad() {
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "bio", "0", "del"};
        for (String k : keys) {
            View v;
            if (k.equals("del") || k.equals("bio")) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER);
                if (k.equals("del")) {
                    iv.setImageResource(R.drawable.ic_backspace);
                    iv.setContentDescription("Delete");
                    iv.setOnClickListener(x -> {
                        if (entry.length() > 0 && !busy) entry.setLength(entry.length() - 1);
                        renderDots();
                    });
                    iv.setOnLongClickListener(x -> {
                        entry.setLength(0);
                        renderDots();
                        return true;
                    });
                } else {
                    iv.setImageResource(R.drawable.ic_lock);
                    iv.setContentDescription("Use biometrics");
                    iv.setTag("bio");
                    iv.setOnClickListener(x -> showBiometric());
                }
                v = iv;
            } else {
                TextView tv = new TextView(this);
                tv.setText(k);
                tv.setGravity(Gravity.CENTER);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
                tv.setTextColor(Ui.color(this, R.color.text_primary));
                tv.setOnClickListener(x -> press(k));
                v = tv;
            }
            TypedValue tvBg = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tvBg, true);
            v.setBackgroundResource(tvBg.resourceId);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = Ui.dp(this, 72);
            keypad.addView(v, lp);
        }
    }

    private void press(String digit) {
        if (busy || pins.lockoutRemainingMs() > 0 && stage == Stage.VERIFY) return;
        if (entry.length() >= PinManager.LENGTH) return;
        entry.append(digit);
        renderDots();
        if (entry.length() == PinManager.LENGTH) keypad.postDelayed(this::submit, 120);
    }

    private void renderDots() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < PinManager.LENGTH; i++) sb.append(i < entry.length() ? '●' : '○');
        dots.setText(sb);
    }

    private void render(String msg) {
        switch (stage) {
            case VERIFY:
                title.setText(changeMode ? "Enter current PIN" : "Enter your PIN");
                break;
            case NEW:
                title.setText(changeMode ? "Choose a new PIN" : "Create a 6-digit PIN");
                break;
            case CONFIRM:
                title.setText("Confirm your PIN");
                break;
        }
        if (msg != null) message.setText(msg);
        else if (stage == Stage.NEW && !changeMode) {
            message.setText("It protects your money data. A forgotten PIN can't be recovered, only reset by erasing data, so keep encrypted backups.");
        } else {
            message.setText("");
        }
        forgot.setVisibility(stage == Stage.VERIFY && !changeMode ? View.VISIBLE : View.GONE);
        View bio = keypad.findViewWithTag("bio");
        if (bio != null) bio.setVisibility(biometricAvailable() ? View.VISIBLE : View.INVISIBLE);
        entry.setLength(0);
        renderDots();
    }

    // ------------------------------------------------------------------ flow

    private void submit() {
        final String p = entry.toString();
        if (p.length() != PinManager.LENGTH) return;
        switch (stage) {
            case VERIFY:
                busy = true;
                message.setText("Checking…");
                Bg.run(this, () -> pins.verify(p), r -> {
                    busy = false;
                    if (r == PinManager.Result.OK) {
                        onVerified();
                    } else if (r == PinManager.Result.LOCKED) {
                        render(null);
                        startLockoutIfNeeded();
                    } else if (r == PinManager.Result.ERROR) {
                        render("Secure storage didn't respond. Restart your phone and try again.");
                    } else {
                        int left = Math.max(0, 5 - pins.failedAttempts());
                        dots.animate().translationX(24).setDuration(60).withEndAction(() ->
                                dots.animate().translationX(0).setDuration(60).start()).start();
                        render("Wrong PIN. " + left + (left == 1 ? " try" : " tries") + " left before a lockout.");
                    }
                });
                break;
            case NEW:
                if (p.chars().distinct().count() == 1 || "123456".equals(p) || "654321".equals(p)) {
                    render("That PIN is too easy to guess. Pick another.");
                    return;
                }
                firstPin = p;
                stage = Stage.CONFIRM;
                render(null);
                break;
            case CONFIRM:
                if (!p.equals(firstPin)) {
                    firstPin = null;
                    stage = Stage.NEW;
                    render("PINs didn't match. Try again.");
                    return;
                }
                busy = true;
                Bg.run(this, () -> {
                    pins.setPin(p);
                    return true;
                }, ok -> {
                    busy = false;
                    firstPin = null;
                    if (changeMode) {
                        Ui.toast(this, "PIN changed");
                        finish();
                    } else {
                        unlockAndGo();
                    }
                });
                break;
        }
    }

    private void onVerified() {
        if (changeMode) {
            stage = Stage.NEW;
            render(null);
        } else {
            unlockAndGo();
        }
    }

    private void unlockAndGo() {
        App.lock(this).unlock();
        busy = true;
        message.setText("Opening…");
        Bg.run(this, () -> MaintenanceRunner.run(getApplicationContext()), res -> {
            busy = false;
            if (res.failedRules > 0) {
                Ui.toast(this, res.failedRules + " scheduled payment(s) couldn't be recorded. See Settings → Security log.");
            } else if (res.rolloverBlocked) {
                Ui.toast(this, "A Savings correction is waiting because it would change a closed account. It's kept; the Dashboard says which account to reopen.");
            } else if (res.backlogLeft) {
                Ui.toast(this, "Many past instalments were recorded; the rest follow on the next unlock.");
            }
            // A verified backup, if one is due (runs in the background, never blocks opening).
            AutoBackup.runIfDue(getApplicationContext());
            proceed();
        }, this::databaseError);
    }

    private void proceed() {
        if (returnMode) {
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        Intent i = new Intent(this, settings.setupDone() ? MainActivity.class : SetupActivity.class);
        startActivity(i);
        finish();
    }

    private void startLockoutIfNeeded() {
        long ms = pins.lockoutRemainingMs();
        if (ms <= 0) return;
        if (timer != null) timer.cancel();
        keypad.setAlpha(0.35f);
        timer = new CountDownTimer(ms, 1000) {
            @Override
            public void onTick(long left) {
                long s = left / 1000 + 1;
                message.setText(String.format(Locale.ENGLISH, "Too many wrong tries. Try again in %d:%02d", s / 60, s % 60));
            }

            @Override
            public void onFinish() {
                keypad.setAlpha(1f);
                message.setText("");
            }
        }.start();
    }

    // ------------------------------------------------------------------ biometrics

    private boolean biometricAvailable() {
        return stage == Stage.VERIFY && !changeMode && settings.biometric() && pins.hasPin()
                && BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                == BiometricManager.BIOMETRIC_SUCCESS;
    }

    private void showBiometric() {
        if (!biometricAvailable() || busy || biometricPrompt == null) return;
        BiometricPrompt prompt = biometricPrompt;
        BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Account Tracker")
                .setSubtitle("Use your fingerprint or face")
                .setNegativeButtonText("Use PIN")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build();
        prompt.authenticate(info);
    }

    // ------------------------------------------------------------------ recovery

    private void forgotPin() {
        new SecureDialogBuilder(this)
                .setTitle("Forgot your PIN?")
                .setMessage("The PIN can't be recovered: that's what keeps your data safe. You can erase "
                        + "all data in this app and start again, then restore an encrypted backup if you have one.\n\n"
                        + "This permanently deletes every account and transaction on this phone.")
                .setPositiveButton("Erase everything", (d, w) -> eraseAndRestart())
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** True only when the database key itself is gone or wrong, the one case where erasing helps. */
    private static boolean isKeyProblem(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String m = String.valueOf(t.getMessage());
            String cls = t.getClass().getName();
            if (m.contains("Database key unavailable") || m.contains("file is not a database")
                    || cls.endsWith("KeyPermanentlyInvalidatedException") || cls.endsWith("UnrecoverableKeyException")
                    || cls.endsWith("AEADBadTagException")) {
                return true;
            }
            if (t.getCause() == t) break;
        }
        return false;
    }

    private void databaseError(Exception e) {
        busy = false;
        if (!isKeyProblem(e)) {
            // An ordinary error (e.g. while posting a schedule): never steer the user to erase data.
            new SecureDialogBuilder(this)
                    .setTitle("Something went wrong")
                    .setMessage("Scheduled payments or the cycle rollover couldn't be processed this time. "
                            + "Nothing was changed; it will be retried on the next unlock.\n\nDetails: " + e.getMessage())
                    .setPositiveButton("Continue", (d, w) -> proceed())
                    .setNegativeButton("Close app", (d, w) -> {
                        App.lock(this).lock();
                        finishAffinity();
                    })
                    .setCancelable(false)
                    .show();
            return;
        }
        App.lock(this).lock();
        new SecureDialogBuilder(this)
                .setTitle("Can't open your data")
                .setMessage("The encryption key for this app's data isn't available on this phone any more "
                        + "(this can happen after a system restore or a security reset).\n\nYou can erase the "
                        + "unreadable data and start again, then restore an encrypted backup.\n\nDetails: " + e.getMessage())
                .setPositiveButton("Erase and start over", (d, w) -> eraseAndRestart())
                .setNegativeButton("Close app", (d, w) -> finishAffinity())
                .setCancelable(false)
                .show();
    }

    private void eraseAndRestart() {
        busy = true;
        Bg.run(this, () -> {
            AppDatabase.closeInstance();
            deleteDatabase(AppDatabase.NAME);
            DbKeyManager.destroy(getApplicationContext());
            pins.clear();
            settings.resetData();
            settings.setSetupDone(false);
            settings.setBiometric(false);
            return true;
        }, ok -> {
            busy = false;
            App.lock(this).lock();
            stage = Stage.NEW;
            changeMode = false;
            returnMode = false;
            Intent i = new Intent(this, LockActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            finish();
        });
    }
}
