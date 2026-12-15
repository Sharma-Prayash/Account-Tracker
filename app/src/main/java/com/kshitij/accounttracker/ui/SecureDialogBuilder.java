package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Dialogs get their own window, which does NOT inherit the activity's FLAG_SECURE. Without this,
 * pickers showing balances or the backup-password dialog could be screenshotted or recorded.
 * Every dialog in the app is built with this class.
 */
public class SecureDialogBuilder extends MaterialAlertDialogBuilder {
    public SecureDialogBuilder(@NonNull Context context) {
        super(context);
    }

    @NonNull
    @Override
    public AlertDialog create() {
        AlertDialog d = super.create();
        secure(d);
        return d;
    }

    public static void secure(android.app.Dialog d) {
        if (d.getWindow() != null) {
            d.getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        }
    }
}
