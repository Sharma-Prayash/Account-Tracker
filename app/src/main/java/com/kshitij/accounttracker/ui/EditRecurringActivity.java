package com.kshitij.accounttracker.ui;

import android.text.InputType;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.domain.Freq;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.Recurrence;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.List;

/**
 * Create/edit a schedule. The first payment date also sets the day of month. If that date is in
 * the past, the user chooses whether to record the missed instalments (only when their balances
 * don't include them yet) or to start from the next one.
 */
public class EditRecurringActivity extends ScrollActivity {
    public static final String EXTRA_ID = "id";
    public static final String EXTRA_HOLDING = "holding";

    private static final TxType[] KINDS = {TxType.EXPENSE, TxType.INVEST, TxType.INCOME, TxType.TRANSFER};

    private RecurringRule r;
    private boolean editing;
    private TxType kind = TxType.EXPENSE;
    private Freq freq = Freq.MONTHLY;
    private Long accountId;
    private Long toAccountId;
    private Long categoryId;
    private Long holdingId;
    private LocalDate start;
    private LocalDate endDate;

    @Override
    protected String screenTitle() {
        return getIntent().getLongExtra(EXTRA_ID, 0) != 0 ? "Edit schedule" : "New scheduled payment";
    }

    @Override
    protected boolean renderOnce() {
        return true;
    }

    @Override
    protected void render(Snapshot s) {
        long id = getIntent().getLongExtra(EXTRA_ID, 0);
        r = null;
        for (RecurringRule x : s.rules) if (x.id == id) r = x;
        if (id != 0 && r == null) {
            finish();
            return;
        }
        editing = r != null;
        if (editing) {
            kind = r.kind;
            freq = r.freq;
            accountId = r.accountId;
            toAccountId = r.toAccountId;
            categoryId = r.categoryId;
            holdingId = r.holdingId;
            start = r.startDate;
            endDate = r.endDate;
        } else {
            r = new RecurringRule();
            if (!s.activeAccounts().isEmpty()) accountId = s.activeAccounts().get(0).id;
            long h = getIntent().getLongExtra(EXTRA_HOLDING, 0);
            if (h != 0 && s.holdingById.get(h) != null) {
                Holding hold = s.holdingById.get(h);
                kind = TxType.INVEST;
                holdingId = h;
                if (hold.accountId != null) accountId = hold.accountId;
                r.name = (hold.type == com.kshitij.accounttracker.domain.HoldingType.RD ? "RD · " : "SIP · ") + hold.name;
            }
            start = AppClock.today().plusDays(1);
        }
        if (s.activeAccounts().isEmpty()) {
            Cards.Card e = Cards.add(content, "Add an account first", null, null);
            Cards.note(e.body, "A schedule needs an account to pay from.");
            return;
        }

        Form f = new Form(this, content);
        Form.Toggle kindT = f.toggle(null, "Bill", "SIP / RD", "Income", "Transfer");
        for (int i = 0; i < KINDS.length; i++) if (KINDS[i] == kind) kindT.select(i);
        Form.Field name = f.text("Name (e.g. Netflix, Rent, Axis Bluechip SIP)");
        if (r.name != null && !r.name.isEmpty()) name.set(r.name);
        Form.Field amount = f.amount("Amount", true);
        if (editing) amount.set(Money.toInput(r.amount));

        Form.Field acc = f.picker("Account", v -> {});
        acc.set(Pickers.accountLabel(s, accountId));
        acc.edit.setOnClickListener(v -> Pickers.account(this, s, "Account", null, a -> {
            accountId = a.id;
            acc.set(Pickers.accountLabel(s, a.id));
        }));
        Form.Toggle fund = f.toggle("Pay from", Pickers.FUND_LABELS);
        fund.select(r.fund.ordinal());

        Form.Field cat = f.picker("Category", v -> {});
        cat.set(Pickers.categoryLabel(s, categoryId));
        cat.edit.setOnClickListener(v -> Pickers.category(this, s, kind == TxType.INCOME ? TxType.INCOME : TxType.EXPENSE, false, k -> {
            categoryId = k.id;
            cat.set(Pickers.categoryLabel(s, k.id));
        }));
        Form.Field hold = f.picker("Investment", v -> {});
        hold.set(Pickers.holdingLabel(s, holdingId));
        hold.edit.setOnClickListener(v -> Pickers.holding(this, s, h -> {
            holdingId = h.id;
            hold.set(Pickers.holdingLabel(s, h.id));
            if (name.text().isEmpty()) name.set("SIP · " + h.name);
        }));
        Form.Field toAcc = f.picker("To account", v -> {});
        if (toAccountId == null) toAccountId = accountId;
        toAcc.set(Pickers.accountLabel(s, toAccountId));
        toAcc.edit.setOnClickListener(v -> Pickers.account(this, s, "To account", null, a -> {
            toAccountId = a.id;
            toAcc.set(Pickers.accountLabel(s, a.id));
        }));
        Form.Toggle toFund = f.toggle("Into fund", Pickers.FUND_LABELS);
        toFund.select(r.toFund != null ? r.toFund.ordinal() : Fund.SAVINGS.ordinal());

        f.section("Schedule");
        Form.Field freqF = f.picker("Repeats", v -> {});
        freqF.set(freq.label);
        freqF.edit.setOnClickListener(v -> {
            Freq[] all = Freq.values();
            CharSequence[] items = new CharSequence[all.length];
            for (int i = 0; i < all.length; i++) items[i] = all[i].label;
            Ui.pick(this, "Repeats", items, w -> {
                freq = all[w];
                freqF.set(freq.label);
            });
        });
        Form.Field startF = f.picker(editing ? "Schedule started on" : "First / next payment date", v -> {});
        startF.set(Ui.date(start));
        startF.edit.setOnClickListener(v -> Ui.pickDate(this, start, d -> {
            start = d;
            startF.set(Ui.date(d));
        }));
        f.help("The day of this date is used every period (a 31st falls back to the last day in short months).");
        if (editing && r.active) f.help("Next due: " + Ui.date(r.nextDue));

        Form.Toggle endT = f.toggle("Ends", "Never", "After N payments", "On a date");
        Form.Field count = f.text("Number of payments left", InputType.TYPE_CLASS_NUMBER);
        Form.Field endF = f.picker("End date", v -> {});
        endF.set(endDate == null ? "" : Ui.date(endDate));
        endF.edit.setOnClickListener(v -> Ui.pickDate(this, endDate == null ? AppClock.today().plusYears(1) : endDate, d -> {
            endDate = d;
            endF.set(Ui.date(d));
        }));
        if (r.remaining != null) {
            endT.select(1);
            count.set(String.valueOf(r.remaining));
        } else if (endDate != null) {
            endT.select(2);
        }
        Runnable endVis = () -> {
            count.show(endT.selected() == 1);
            endF.show(endT.selected() == 2);
        };
        endT.onChange(i -> endVis.run());
        endVis.run();
        f.help("For an RD, choose \"After N payments\" and enter the instalments left in its tenure.");

        Form.Switch auto = f.toggleSwitch("Record automatically, don't ask",
                "Off (recommended for subscriptions and salary): on the due date the app asks whether it happened. "
                        + "If not yet, it waits under Scheduled payments with a button to mark it on the real date.");
        auto.set(editing ? r.autoPost : (kind == TxType.INVEST || kind == TxType.TRANSFER));
        Form.Switch active = f.toggleSwitch("Active", null);
        active.set(!editing || r.active);
        active.show(editing);

        Runnable vis = () -> {
            boolean catNeeded = kind == TxType.EXPENSE || kind == TxType.INCOME;
            cat.show(catNeeded);
            cat.layout.setHint(kind == TxType.INCOME ? "Income category" : "Category");
            hold.show(kind == TxType.INVEST);
            toAcc.show(kind == TxType.TRANSFER);
            toFund.show(kind == TxType.TRANSFER);
            ((android.widget.TextView) ((android.widget.LinearLayout) fund.root).getChildAt(0))
                    .setText(kind == TxType.INCOME ? "Add to" : "Pay from");
        };
        kindT.onChange(i -> {
            kind = KINDS[i];
            if (!editing) auto.set(kind == TxType.INVEST || kind == TxType.TRANSFER);
            Category k = s.category(categoryId);
            if (k != null && k.kind != kind) {
                categoryId = null;
                cat.set("");
            }
            if (kind == TxType.INCOME && categoryId == null) {
                for (Long sid : s.salaryCategoryIds) {
                    Category sc = s.category(sid);
                    if (sc != null && sc.parentId == null) {
                        categoryId = sid;
                        cat.set(Pickers.categoryLabel(s, sid));
                        break;
                    }
                }
            }
            vis.run();
        });
        vis.run();

        f.button(editing ? "Save changes" : "Save schedule", true, v -> {
            if (name.text().isEmpty()) {
                name.error("Give it a name");
                return;
            }
            Long amt = amount.amount();
            if (amt == null) return;
            if (amt == 0) {
                amount.error("Amount must be more than zero");
                return;
            }
            if (accountId == null) {
                acc.error("Pick an account");
                return;
            }
            if ((kind == TxType.EXPENSE || kind == TxType.INCOME) && categoryId == null) {
                cat.error("Pick a category");
                return;
            }
            if (kind == TxType.INVEST && holdingId == null) {
                hold.error("Pick an investment (create it in the Invest tab first)");
                return;
            }
            Fund from = Pickers.fund(fund.selected());
            Fund to = Pickers.fund(toFund.selected());
            if (kind == TxType.TRANSFER && (toAccountId == null || (toAccountId.equals(accountId) && to == from))) {
                toAcc.error("Choose a different account or fund");
                return;
            }
            Integer remaining = null;
            LocalDate end = null;
            if (endT.selected() == 1) {
                try {
                    remaining = Integer.parseInt(count.text());
                    if (remaining < 1 || remaining > 1200) throw new NumberFormatException();
                } catch (NumberFormatException e) {
                    count.error("Enter a number from 1 to 1200");
                    return;
                }
            } else if (endT.selected() == 2) {
                if (endDate == null || endDate.isBefore(start)) {
                    endF.error("Pick an end date after the start");
                    return;
                }
                end = endDate;
            }
            // Decide what changed BEFORE touching r (r is the live object; a cancelled dialog must
            // not leave it half-updated so that the next Save thinks nothing changed).
            boolean scheduleChanged = !editing || r.freq != freq || !r.startDate.equals(start);
            boolean reactivated = editing && !r.active && active.on();
            r.name = name.text();
            r.kind = kind;
            r.amount = amt;
            r.accountId = accountId;
            r.fund = from;
            r.categoryId = (kind == TxType.EXPENSE || kind == TxType.INCOME) ? categoryId : null;
            r.holdingId = kind == TxType.INVEST ? holdingId : null;
            r.toAccountId = kind == TxType.TRANSFER ? toAccountId : null;
            r.toFund = kind == TxType.TRANSFER ? to : null;
            r.freq = freq;
            r.anchorDay = start.getDayOfMonth();
            r.startDate = start;
            r.remaining = remaining;
            r.endDate = end;
            r.autoPost = auto.on();
            r.active = active.on();

            if (editing) {
                // Existing schedule: its earlier instalments are already in the ledger, and a paused
                // one shouldn't post its whole backlog. Continue from the next date after today.
                if (scheduleChanged || reactivated) persist(true, true);
                else persist(false, false);
                return;
            }
            LocalDate first = Recurrence.firstDue(start, freq, r.anchorDay);
            if (!first.isAfter(AppClock.today())) {
                RecurringRule probe = new RecurringRule();
                probe.nextDue = first;
                probe.freq = freq;
                probe.anchorDay = r.anchorDay;
                probe.endDate = end;
                // "Payments left" counts from the NEXT payment, so it doesn't limit the past ones.
                probe.remaining = null;
                List<LocalDate> past = Recurrence.dueUpTo(probe, AppClock.today(), 1200);
                if (!past.isEmpty()) {
                    askAboutPast(past);
                    return;
                }
            }
            persist(true, false);
        });

        if (editing) {
            f.dangerButton("Delete schedule", v -> Ui.confirm(this, "Delete this schedule?",
                    "Entries it already posted stay in your history.", "Delete", () -> save(() -> {
                        Repository.of(getApplicationContext()).deleteRule(r);
                        return null;
                    }, true)));
        }
    }

    private void askAboutPast(List<LocalDate> past) {
        String range = past.size() == 1 ? Ui.date(past.get(0))
                : Ui.shortDate(past.get(0)) + " – " + Ui.shortDate(past.get(past.size() - 1));
        new SecureDialogBuilder(this)
                .setTitle(past.size() + (past.size() == 1 ? " payment is" : " payments are") + " already due")
                .setMessage("Due " + range + ".\n\nIf the balances you entered in the app already reflect these payments "
                        + "(usual when you're just setting things up), start from the next one. Record them only if they're "
                        + "missing from your balances.")
                .setPositiveButton("Start from next", (d, w) -> persist(true, true))
                .setNegativeButton("Record them", (d, w) -> persistAndRecordPast(past.size()))
                .setNeutralButton("Cancel", null)
                .show();
    }

    /**
     * "Record them": save the schedule and post each missed instalment on its own due date (even
     * for ask-first schedules, which the automatic runner never posts), all in ONE transaction
     * (R11): if anything fails, neither the schedule nor any instalment is kept, and the form is
     * unchanged, so trying again can't create a second schedule or count the past ones twice.
     */
    private void persistAndRecordPast(int pastCount) {
        save(() -> {
            Repository.of(getApplicationContext()).createRuleWithPast(r, pastCount, AppClock.today());
            return null;
        }, true);
    }

    private void persist(boolean scheduleChanged, boolean skipPast) {
        save(() -> {
            Repository repo = Repository.of(getApplicationContext());
            if (skipPast) {
                LocalDate today = AppClock.today();
                LocalDate d = Recurrence.firstDue(r.startDate, r.freq, r.anchorDay);
                int skipped = 0;
                while (!d.isAfter(today) && skipped < 1200) {
                    d = Recurrence.next(d, r.freq, r.anchorDay);
                    skipped++;
                }
                // "Payments left" was entered as counted from the next payment, so it isn't reduced here.
                r.nextDue = d;
                repo.saveRule(r, false);
            } else {
                repo.saveRule(r, scheduleChanged);
                com.kshitij.accounttracker.data.MaintenanceRunner.run(getApplicationContext());
            }
            return null;
        }, true);
    }
}
