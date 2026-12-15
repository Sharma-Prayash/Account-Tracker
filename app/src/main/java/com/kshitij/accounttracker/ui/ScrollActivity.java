package com.kshitij.accounttracker.ui;

import android.os.Bundle;
import android.widget.LinearLayout;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;

/**
 * A screen with a toolbar and a scrolling column of cards. List screens re-render on every resume;
 * editor screens ({@link #renderOnce()} = true) build their form once so typed input survives.
 */
public abstract class ScrollActivity extends BaseActivity {
    protected LinearLayout content;
    protected FloatingActionButton fab;
    protected Snapshot snap;
    private boolean rendered;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scroll);
        content = findViewById(R.id.content);
        fab = findViewById(R.id.fab);
        setupToolbar(screenTitle(), true);
    }

    protected abstract String screenTitle();

    protected abstract void render(Snapshot s);

    protected boolean renderOnce() {
        return false;
    }

    @Override
    protected void onUnlockedResume() {
        if (renderOnce() && rendered) return;
        reload();
    }

    protected void reload() {
        Bg.run(this, () -> Snapshot.load(getApplicationContext()), s -> {
            snap = s;
            content.removeAllViews();
            rendered = true;
            render(s);
        });
    }

    /** True while a write started by {@link #save} is running: a second tap on Save is ignored. */
    private boolean saving;

    /** Runs a write in the background, then closes the screen (editors) or reloads. */
    protected void save(Bg.Work<?> work, boolean finishAfter) {
        save(work, finishAfter, null);
    }

    /**
     * Like {@link #save(Bg.Work, boolean)}; {@code onFail} handles a rejected write (e.g. to show
     * a validation message on the right field). Without it, the reason is shown in a dialog.
     */
    protected void save(Bg.Work<?> work, boolean finishAfter, Bg.Done<Exception> onFail) {
        if (saving) return;
        saving = true;
        Bg.run(this, () -> {
            work.run();
            return true;
        }, ok -> {
            saving = false;
            if (finishAfter) finish();
            else reload();
        }, e -> {
            saving = false;
            if (onFail != null) onFail.done(e);
            else Ui.info(this, "Couldn't save", String.valueOf(e.getMessage()));
        });
    }
}
