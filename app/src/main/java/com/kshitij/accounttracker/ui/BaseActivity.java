package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.kshitij.accounttracker.App;
import com.kshitij.accounttracker.R;

/**
 * Every screen:
 * <ul>
 *   <li>sets FLAG_SECURE: no screenshots, no screen recording, blank thumbnail in Recents;</li>
 *   <li>ignores touches when another app draws over it (tapjacking);</li>
 *   <li>bounces to the lock screen when the app is locked, and only loads data once unlocked
 *       ({@link #onUnlockedResume()});</li>
 *   <li>pads its content for system bars and keyboard (edge-to-edge is enforced on new Android).</li>
 * </ul>
 */
public abstract class BaseActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override
    public void setContentView(int layoutResID) {
        super.setContentView(layoutResID);
        prepareRoot();
    }

    @Override
    public void setContentView(View view) {
        super.setContentView(view);
        prepareRoot();
    }

    private void prepareRoot() {
        View content = findViewById(android.R.id.content);
        View root = ((android.view.ViewGroup) content).getChildAt(0);
        if (root == null) return;
        root.setFilterTouchesWhenObscured(true);
        final int l = root.getPaddingLeft(), t = root.getPaddingTop(), r = root.getPaddingRight(), b = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(l + bars.left, t + bars.top, r + bars.right, b + Math.max(bars.bottom, ime.bottom));
            return WindowInsetsCompat.CONSUMED;
        });
    }

    protected boolean requiresUnlock() {
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (requiresUnlock() && !App.lock(this).isUnlocked()) {
            Intent i = new Intent(this, LockActivity.class);
            i.putExtra(LockActivity.EXTRA_RETURN, true);
            startActivity(i);
            overridePendingTransition(0, 0);
            return;
        }
        onUnlockedResume();
    }

    /** Load and render data here. Only called while the app is unlocked. */
    protected void onUnlockedResume() {}

    protected MaterialToolbar setupToolbar(String title, boolean back) {
        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setTitle(title);
        if (back) {
            tb.setNavigationIcon(R.drawable.ic_arrow_back);
            tb.setNavigationContentDescription("Back");
            tb.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        }
        return tb;
    }

    /** Before launching the system file picker: returning from it shouldn't relock the app. */
    protected void expectExternal() {
        App.lock(this).expectExternalActivity();
    }
}
