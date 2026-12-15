package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.text.InputType;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Settings;
import com.kshitij.accounttracker.security.PinManager;

/**
 * A fresh check that it's really you, right before a sensitive action (backup, restore, CSV
 * export, erase). The approval is bound to that one action: it runs once, immediately, and is
 * never reused. Leaving the app while the check is open cancels it, so returning needs a new
 * check. Every request is recorded in the security log (action, time, outcome), never the PIN.
 *
 * <p>Create it in {@code onCreate} (the biometric prompt must be registered early).
 */
public final class SensitiveAuth implements DefaultLifecycleObserver {
    private final AppCompatActivity a;
    private final BiometricPrompt prompt;
    private AlertDialog dialog;
    private Runnable pending;
    private String pendingAction;
    private boolean checking;

    public SensitiveAuth(AppCompatActivity activity) {
        a = activity;
        prompt = new BiometricPrompt(a, ContextCompat.getMainExecutor(a), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                approved();
            }
        });
        a.getLifecycle().addObserver(this);
    }

    /**
     * Asks for the PIN (or fingerprint/face if enabled) and runs {@code onApproved} once, only if
     * confirmed. Cancelling does nothing at all.
     *
     * @param action short id for the security log, e.g. "backup"
     * @param what   what is being confirmed, e.g. "create a backup"
     */
    public void require(String action, String what, Runnable onApproved) {
        cancel(null);
        pending = onApproved;
        pendingAction = action;
        checking = false;

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(a, 20);
        box.setPadding(p, 0, p, 0);
        Form f = new Form(a, box);
        Form.Field pin = f.text("App PIN", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        SecureDialogBuilder b = new SecureDialogBuilder(a);
        b.setTitle("Confirm it's you")
                .setMessage("Enter your PIN to " + what + ".")
                .setView(box)
                .setPositiveButton("Confirm", null)
                .setNegativeButton("Cancel", null);
        boolean bio = biometricAvailable(a);
        if (bio) b.setNeutralButton("Use fingerprint", null);
        AlertDialog dlg = b.create();
        dialog = dlg;
        dlg.setOnShowListener(x -> {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> checkPin(pin));
            dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> cancel("cancelled"));
            if (bio) dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> showBiometric());
        });
        dlg.setOnCancelListener(x -> cancel("cancelled"));
        dlg.show();
    }

    private void checkPin(Form.Field field) {
        String pin = field.text();
        if (checking || pending == null) return;
        if (pin.length() != PinManager.LENGTH) {
            field.error("Enter your " + PinManager.LENGTH + "-digit PIN");
            return;
        }
        checking = true;
        Context app = a.getApplicationContext();
        Bg.run(a, () -> PinManager.of(app).verify(pin), r -> {
            checking = false;
            if (pending == null) return; // cancelled meanwhile (e.g. app left)
            switch (r) {
                case OK:
                    approved();
                    break;
                case LOCKED:
                    field.error("Too many wrong tries. Try again later.");
                    break;
                case ERROR:
                    field.error("Secure storage didn't respond. Try again.");
                    break;
                default:
                    field.error("Wrong PIN");
                    log(pendingAction, "wrong_pin");
            }
        }, e -> {
            checking = false;
            field.error("Couldn't check the PIN");
        });
    }

    private static boolean biometricAvailable(Context c) {
        return Settings.of(c).biometric() && BiometricManager.from(c).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS;
    }

    private void showBiometric() {
        if (pending == null) return;
        BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("Confirm it's you")
                .setNegativeButtonText("Use PIN")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build();
        prompt.authenticate(info);
    }

    private void approved() {
        Runnable r = pending;
        String action = pendingAction;
        pending = null;
        pendingAction = null;
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        dialog = null;
        if (r == null) return;
        log(action, "approved");
        r.run();
    }

    /** Drops the pending action. {@code why} != null records it in the security log. */
    private void cancel(String why) {
        if (pending != null && why != null) log(pendingAction, why);
        pending = null;
        pendingAction = null;
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        dialog = null;
        try {
            prompt.cancelAuthentication();
        } catch (RuntimeException ignored) {
            // nothing was showing
        }
    }

    @Override
    public void onStop(@NonNull LifecycleOwner owner) {
        // Backgrounding during the check expires it: a new check is needed on return.
        if (pending != null) cancel("expired");
    }

    private void log(String action, String outcome) {
        if (action == null) return;
        Context app = a.getApplicationContext();
        Bg.run(a, () -> {
            Repository.of(app).audit(action, outcome, "identity check");
            return true;
        }, ok -> { }, e -> { });
    }
}
