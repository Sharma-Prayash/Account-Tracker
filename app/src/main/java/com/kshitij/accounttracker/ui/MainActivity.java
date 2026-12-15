package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.kshitij.accounttracker.R;

public class MainActivity extends BaseActivity {
    private static final String STATE_TAB = "tab";
    private static final int MENU_SCHEDULED = 1;
    private static final int MENU_ACCOUNTS = 2;
    private static final int MENU_CATEGORIES = 3;
    private static final int MENU_SETTINGS = 4;
    private static final int MENU_PEOPLE = 5;
    private static final int MENU_MASK = 6;

    private boolean prompting;
    private MenuItem maskItem;

    private BottomNavigationView nav;
    private FloatingActionButton fab;
    private MaterialToolbar toolbar;
    private int currentId = R.id.nav_dashboard;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        toolbar = setupToolbar("Dashboard", false);
        Menu m = toolbar.getMenu();
        MenuItem settings = m.add(0, MENU_SETTINGS, 10, "Settings");
        settings.setIcon(R.drawable.ic_settings);
        settings.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        m.add(0, MENU_PEOPLE, 0, "People & loans");
        m.add(0, MENU_SCHEDULED, 1, "Scheduled payments");
        m.add(0, MENU_ACCOUNTS, 2, "Accounts");
        m.add(0, MENU_CATEGORIES, 3, "Categories");
        maskItem = m.add(0, MENU_MASK, 4, com.kshitij.accounttracker.data.Settings.of(this).maskAmounts()
                ? "Show amounts" : "Hide amounts");
        toolbar.setOnMenuItemClickListener(this::onMenu);

        nav = findViewById(R.id.bottomNav);
        fab = findViewById(R.id.fab);
        fab.setOnClickListener(v -> {
            TabFragment t = current();
            if (t != null) t.onFab();
        });
        nav.setOnItemSelectedListener(item -> {
            show(item.getItemId());
            return true;
        });
        nav.setOnItemReselectedListener(item -> {
            TabFragment t = current();
            if (t != null) t.refresh();
        });
        if (savedInstanceState != null) currentId = savedInstanceState.getInt(STATE_TAB, R.id.nav_dashboard);
        show(currentId);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(STATE_TAB, currentId);
    }

    private boolean onMenu(MenuItem item) {
        switch (item.getItemId()) {
            case MENU_SETTINGS:
                startActivity(new Intent(this, SettingsActivity.class));
                return true;
            case MENU_PEOPLE:
                startActivity(new Intent(this, PeopleActivity.class));
                return true;
            case MENU_SCHEDULED:
                startActivity(new Intent(this, RecurringActivity.class));
                return true;
            case MENU_ACCOUNTS:
                startActivity(new Intent(this, AccountsActivity.class));
                return true;
            case MENU_CATEGORIES:
                startActivity(new Intent(this, CategoriesActivity.class));
                return true;
            case MENU_MASK:
                toggleMask();
                return true;
            default:
                return false;
        }
    }

    @Override
    protected void onUnlockedResume() {
        TabFragment t = current();
        if (t != null) t.refresh();
        askAboutDuePayments();
    }

    /**
     * On unlock, ask whether each "ask me first" subscription/salary instalment that fell due
     * actually happened: every missed due date, each exactly once.
     */
    private void askAboutDuePayments() {
        if (prompting) return;
        prompting = true;
        ScheduleActions.promptAll(this, () -> {
            prompting = false;
            TabFragment cur = current();
            if (cur != null) cur.refresh();
        });
    }

    private void toggleMask() {
        com.kshitij.accounttracker.data.Settings st = com.kshitij.accounttracker.data.Settings.of(this);
        st.setMaskAmounts(!st.maskAmounts());
        com.kshitij.accounttracker.domain.Money.setMasked(st.maskAmounts());
        maskItem.setTitle(st.maskAmounts() ? "Show amounts" : "Hide amounts");
        TabFragment cur = current();
        if (cur != null) cur.refresh();
    }

    public void selectTab(int id) {
        nav.setSelectedItemId(id);
    }

    private TabFragment current() {
        Fragment f = getSupportFragmentManager().findFragmentByTag(tag(currentId));
        return f instanceof TabFragment ? (TabFragment) f : null;
    }

    private static String tag(int id) {
        return "tab_" + id;
    }

    private TabFragment create(int id) {
        if (id == R.id.nav_budgets) return new BudgetsFragment();
        if (id == R.id.nav_invest) return new InvestFragment();
        if (id == R.id.nav_analytics) return new AnalyticsFragment();
        if (id == R.id.nav_transactions) return new TransactionsFragment();
        return new DashboardFragment();
    }

    private void show(int id) {
        FragmentManager fm = getSupportFragmentManager();
        FragmentTransaction tx = fm.beginTransaction();
        for (Fragment f : fm.getFragments()) {
            if (f instanceof TabFragment && !tag(id).equals(f.getTag())) tx.hide(f);
        }
        Fragment target = fm.findFragmentByTag(tag(id));
        boolean fresh = target == null;
        if (fresh) {
            target = create(id);
            tx.add(R.id.container, target, tag(id));
        } else {
            tx.show(target);
        }
        tx.commitNow();
        currentId = id;
        TabFragment t = (TabFragment) target;
        toolbar.setTitle(t.title());
        fab.setVisibility(t.hasFab() ? View.VISIBLE : View.GONE);
        if (!fresh && com.kshitij.accounttracker.App.lock(this).isUnlocked()) t.refresh();
    }
}
