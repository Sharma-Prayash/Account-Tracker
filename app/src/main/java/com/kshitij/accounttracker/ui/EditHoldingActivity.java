package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.text.InputType;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.HoldingType;
import com.kshitij.accounttracker.domain.Money;

import java.math.BigDecimal;
import java.time.LocalDate;

public class EditHoldingActivity extends ScrollActivity {
    public static final String EXTRA_ID = "id";

    private Holding h;
    private boolean editing;
    private HoldingType type = HoldingType.MUTUAL_FUND;
    private Long accountId;
    private LocalDate start;
    private LocalDate maturity;

    @Override
    protected String screenTitle() {
        return getIntent().getLongExtra(EXTRA_ID, 0) != 0 ? "Edit investment" : "New investment";
    }

    @Override
    protected boolean renderOnce() {
        return true;
    }

    @Override
    protected void render(Snapshot s) {
        long id = getIntent().getLongExtra(EXTRA_ID, 0);
        h = id == 0 ? null : s.holdingById.get(id);
        if (id != 0 && h == null) {
            finish();
            return;
        }
        editing = h != null;
        if (!editing) {
            h = new Holding();
            if (!s.activeAccounts().isEmpty()) accountId = s.activeAccounts().get(0).id;
            start = AppClock.today();
        } else {
            type = h.type;
            accountId = h.accountId;
            start = h.startDate;
            maturity = h.maturityDate;
        }

        Form f = new Form(this, content);
        Form.Field typeF = f.picker("Type", null);
        typeF.set(type.emoji + "  " + type.label);
        Form.Field name = f.text("Name (e.g. Parag Parikh Flexi Cap, SBI RD)");
        if (editing) name.set(h.name);
        Form.Field inst = f.text("Bank / AMC / broker (optional)");
        if (h.institution != null) inst.set(h.institution);
        Form.Field acc = f.picker("Usually paid from", v -> {});
        acc.set(Pickers.accountLabel(s, accountId));
        acc.edit.setOnClickListener(v -> Pickers.account(this, s, "Paid from", null, a -> {
            accountId = a.id;
            acc.set(Pickers.accountLabel(s, a.id));
        }));

        f.section("Amounts");
        Form.Field opening = f.amount("Invested before using this app", false);
        if (h.openingInvested > 0) opening.set(Money.toInput(h.openingInvested));
        f.help("Money you put in before today. It counts as invested but isn't taken from any account now.");
        Form.Field value = f.amount("Current value today (optional)", false);
        if (editing) {
            value.show(false);
            f.help("To record what it's worth now, use \"Update current value\" on the investment's page.");
        } else {
            f.help("Leave blank to show it at the invested amount (or an interest-based estimate for RD/FD/PPF).");
        }

        f.section("Dates & interest");
        Form.Field rate = f.text("Interest rate % per year (RD/FD/PPF)", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (h.rateBp > 0) rate.set(new BigDecimal(h.rateBp).movePointLeft(2).stripTrailingZeros().toPlainString());
        Form.Field startF = f.picker("Start date", v -> {});
        startF.set(start == null ? "" : Ui.date(start));
        startF.edit.setOnClickListener(v -> Ui.pickDate(this, start, d -> {
            start = d;
            startF.set(Ui.date(d));
        }));
        Form.Field matF = f.picker("Maturity date (optional)", v -> {});
        matF.set(maturity == null ? "" : Ui.date(maturity));
        matF.edit.setOnClickListener(v -> Ui.pickDate(this, maturity == null ? AppClock.today().plusYears(1) : maturity, d -> {
            maturity = d;
            matF.set(Ui.date(d));
        }));
        Form.Field note = f.text("Note (optional)");
        if (h.note != null) note.set(h.note);
        Form.Switch closed = f.toggleSwitch("Closed / matured", "Keeps history; hides it from the active list.");
        closed.set(h.closed);
        closed.show(editing);

        Runnable vis = () -> rate.show(type.hasInterest());
        vis.run();
        typeF.edit.setOnClickListener(v -> {
            HoldingType[] all = HoldingType.values();
            CharSequence[] items = new CharSequence[all.length];
            for (int i = 0; i < all.length; i++) items[i] = all[i].emoji + "  " + all[i].label;
            Ui.pick(this, "Type", items, w -> {
                type = all[w];
                typeF.set(type.emoji + "  " + type.label);
                vis.run();
            });
        });

        f.button(editing ? "Save changes" : "Add investment", true, v -> {
            if (name.text().isEmpty()) {
                name.error("Give it a name");
                return;
            }
            Long op = opening.amountOrZero();
            if (op == null) return;
            Long val = null;
            if (!editing && !value.text().isEmpty()) {
                val = value.amount();
                if (val == null) return;
            }
            int bp = 0;
            if (type.hasInterest() && !rate.text().isEmpty()) {
                try {
                    BigDecimal r = new BigDecimal(rate.text());
                    if (r.signum() < 0 || r.compareTo(new BigDecimal(50)) > 0) throw new NumberFormatException();
                    bp = r.movePointRight(2).intValue();
                } catch (NumberFormatException e) {
                    rate.error("Enter a rate like 7.25");
                    return;
                }
            }
            if (maturity != null && start != null && maturity.isBefore(start)) {
                matF.error("Maturity must be after the start date");
                return;
            }
            h.name = name.text();
            h.type = type;
            h.institution = inst.text().isEmpty() ? null : inst.text();
            h.accountId = accountId;
            h.openingInvested = op;
            // v0.3: values are dated valuations (never touched by money flows); the old
            // currentValue column is left exactly as it was, for the record.
            final Long newValue = val;
            h.rateBp = bp;
            h.startDate = start;
            h.maturityDate = maturity;
            h.note = note.text().isEmpty() ? null : note.text();
            h.closed = closed.on();
            Bg.run(this, () -> Repository.of(getApplicationContext()).saveHolding(h, newValue, AppClock.today()), newId -> {
                if (editing || !(type == HoldingType.MUTUAL_FUND || type == HoldingType.RD || type == HoldingType.PPF
                        || type == HoldingType.NPS)) {
                    finish();
                    return;
                }
                new SecureDialogBuilder(this)
                        .setTitle("Set up the monthly instalment?")
                        .setMessage("If this is a SIP or RD, add its schedule so each instalment is deducted automatically "
                                + "from the right account and fund.")
                        .setPositiveButton("Set up now", (d, w) -> {
                            Intent i = new Intent(this, EditRecurringActivity.class);
                            i.putExtra(EditRecurringActivity.EXTRA_HOLDING, (long) newId);
                            startActivity(i);
                            finish();
                        })
                        .setNegativeButton("Later", (d, w) -> finish())
                        .setCancelable(false)
                        .show();
            });
        });

        if (editing) {
            f.dangerButton("Delete investment", v -> Bg.run(this, () -> Repository.of(getApplicationContext()).deleteHolding(h), ok -> {
                if (ok) {
                    Ui.toast(this, "Deleted");
                    finish();
                } else {
                    Ui.info(this, "Can't delete", "This investment has history. Mark it as Closed instead so past entries stay correct.");
                }
            }));
        }
    }
}
