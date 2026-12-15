package com.kshitij.accounttracker.ui;

import android.content.Context;

import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.AuditEvent;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

/**
 * The local security log: sensitive actions (backup, restore, CSV export, erase, identity
 * checks) and automatic corrections (rollover repairs, upgrade). Stored inside the encrypted
 * database; it never contains a password, PIN or file content.
 */
public class SecurityLogActivity extends ScrollActivity {
    private List<AuditEvent> events;

    @Override
    protected String screenTitle() {
        return "Security log";
    }

    @Override
    protected void reload() {
        Context app = getApplicationContext();
        Bg.run(this, () -> Repository.of(app).auditLog(300), list -> {
            events = list;
            super.reload();
        });
    }

    @Override
    protected void render(Snapshot s) {
        Cards.Card card = Cards.add(content, "Recent events", "Newest first", null);
        if (events == null || events.isEmpty()) {
            Cards.note(card.body, "Nothing recorded yet.");
            return;
        }
        DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        for (AuditEvent e : events) {
            String title = label(e.action) + " · " + e.outcome.replace('_', ' ');
            String sub = fmt.format(new Date(e.at)) + (e.detail == null || e.detail.isEmpty() ? "" : "\n" + e.detail);
            Cards.row(card.body, icon(e), Palette.SLATE, title, sub, null, 0, null);
        }
    }

    private static String icon(AuditEvent e) {
        if ("failed".equals(e.outcome) || "wrong_pin".equals(e.outcome) || "blocked".equals(e.outcome)) return "⚠️";
        if (e.action.startsWith("rollover")) return "↻";
        return "🔒";
    }

    private static String label(String action) {
        switch (action) {
            case "backup":
                return "Backup";
            case "backup_key":
                return "Backup password";
            case "restore":
                return "Restore";
            case "csv_export":
                return "CSV export";
            case "erase":
                return "Erase all data";
            case "rollover_repair":
                return "End-of-cycle move recalculated";
            case "rollover":
                return "End-of-cycle move";
            case "upgrade":
                return "App upgrade";
            case "account_close":
                return "Account closed";
            case "account_reopen":
                return "Account reopened";
            case "schedule":
                return "Scheduled payment";
            case "settings":
                return "Cycle settings";
            default:
                return action;
        }
    }
}
