# Account Tracker: User Manual (v0.3)

A private, offline money manager for Android. It keeps your **salary, savings and investments
separate even when they all sit in the same bank account**, and it tracks your spending one
**salary cycle** at a time.

---

## Updating from v0.1 or v0.2: your data stays

v0.3 installs **on top of** the app already on your phone. The first time it opens, it upgrades
the database in place (adding the new tables and columns) and keeps every account, entry, budget,
investment, schedule and setting. Then, once, inside a single all-or-nothing step, it:
* moves your cycle settings into the encrypted database;
* links old end-of-cycle moves to their cycle;
* turns each investment's "current value" into a dated value (see §8);
* marks for review any entry dated after today.

No amount is changed and nothing is deleted.

**Already tried an earlier v0.3 test build?** That's fine. The database now upgrades to schema 5 from
v0.1, v0.2, or any earlier v0.3 test build. Only missing columns are added, and anything already
stored in them is kept. Older test builds stored the same-day order of investment entries as
"before / after" answers. Those are turned into an explicit order once, and the entries are listed
under *Entries to review after the update*.

To make sure of that:
1. **Take an encrypted backup first** (Settings → Create encrypted backup). It's your safety net.
2. **Install over the old app. Don't uninstall it.** Uninstalling deletes the app's data and its
   encryption key.
3. **Build it the same way as last time.** Android only lets an update install if it's signed with
   the same key:
   * last time you pressed **Run ▶** (debug) → press **Run ▶** again, from the same computer;
   * last time you made a **signed release** → sign this one with the **same keystore**.
   If Android says *"App not installed"* or *"signatures don't match"*, stop. Don't uninstall:
   build it with the original key instead.

**New in v0.3 (mostly correctness and safety):**
* **Balances are as of today.** Entries dated in the future are *planned*: listed, but they change
  no balance until their date (§5).
* **Close an account** instead of deleting it. Its balance moves to another account and its history
  stays (§4). Only an unused account can be deleted.
* **Investment values are dated** and kept apart from the money you put in. Correcting an old
  purchase changes the cost, never the value you entered (§8).
* **Withdrawals ask what's left** (everything, an amount, or "I don't know"). An investment whose
  value can't be worked out shows **Value unknown** and is left out of totals, never shown as a
  wrong number (§8).
* **Several investment entries on one day** keep the order you choose (§8).
* **Only salary that has arrived moves a cycle.** A planned salary shows in forecasts only (§1).
* **Corrections are never lost.** If a fix to an old cycle's move to Savings is blocked by a closed
  account, it's kept and applied when you reopen that account (§4, §7).
* **Editing an old entry fixes the end-of-cycle move.** If the entry is in a finished cycle, you see
  the correction to the amount moved to Savings first, then confirm (§7).
* **Backups are checked before they count.** Each file is decrypted and re-read before it's kept.
  Optional automatic backups go to a folder you choose, keeping several dated copies. A restore is
  fully checked first and reports problems clearly (§15).
* **Automatic schedules are marked "unverified"** until you confirm them. A confirmation for a
  schedule that changed or moved on meanwhile saves nothing and says so. Optional reminders show no
  names or amounts (§9).
* **Privacy mode** hides amounts and charts. Backup, restore, CSV export and erase now ask for your
  PIN, and there's a security log (§14).
* The Transactions tab loads entries a page at a time, with new *Planned* and *To check* filters (§12).

v0.2 added **People & loans** (§9a), **others' money in your accounts** (§9b), **ask-first
subscriptions and salary** (§9), and cycles that follow a **late** salary as well as an early one (§1).

---

## Contents
1. [The two ideas behind the app](#1-the-two-ideas-behind-the-app)
2. [Installing the app](#2-installing-the-app)
3. [First launch](#3-first-launch)
4. [Accounts and funds](#4-accounts-and-funds)
5. [Adding transactions](#5-adding-transactions)
6. [The salary cycle card](#6-the-salary-cycle-card)
7. [End of a cycle (rollover)](#7-end-of-a-cycle-rollover)
8. [Investments (SIP, RD, FD, stocks…)](#8-investments)
9. [Scheduled payments (SIPs, RDs, subscriptions, bills, salary)](#9-scheduled-payments)
   * 9a. [People & loans (money you lent)](#9a-people--loans)
   * 9b. [Others' money in your accounts](#9b-others-money-in-your-accounts)
10. [Budgets](#10-budgets)
11. [Analytics](#11-analytics)
12. [Transactions tab](#12-transactions-tab)
13. [Categories](#13-categories)
14. [Security](#14-security)
15. [Backup, restore and CSV export](#15-backup-restore-and-csv-export)
16. [Worked example: a month with salary on the 5th](#16-worked-example)
17. [Known limitations](#17-known-limitations)
18. [Testing checklist (for your feedback)](#18-testing-checklist)

---

## 1. The two ideas behind the app

### Idea 1: every account is split into three funds

Your bank shows one number. The app keeps that same total, but divides it by purpose:

| Fund | What it's for | Used by default for |
|---|---|---|
| **Monthly** | This cycle's salary and other income | Expenses, SIP debits |
| **Savings** | Money you've put aside | Nothing. You must pick it deliberately |
| **Invest reserve** | Money kept in the account for investing later | Nothing, unless you choose it |
| **Others' money** (v0.2) | Money in your account that belongs to someone else | Nothing. Only through People (§9b) |

```
HDFC Salary account = ₹2,77,000  (matches the bank app)
 ├─ Monthly          ₹62,000   ← expenses come out of here
 ├─ Savings        ₹2,00,000   ← untouched unless you choose it
 └─ Invest reserve   ₹15,000   ← earmarked for investing
```

So an expense **never silently eats into your savings**. If you do pay from Savings, the app
asks you to confirm and shows it separately.

### Idea 2: spending is tracked per salary cycle

If your salary arrives on the **5th**, a cycle runs **5th → 4th of next month**. For each
cycle the app shows how much of the money you had was:

* **Spent** (expenses paid from Monthly)
* **Invested** (SIPs/RDs from Monthly, plus money you moved to the Invest reserve)
* **Saved** (money moved from Monthly to Savings, including the automatic rollover)
* **Left** (what you can still spend, plus a "per day" figure)

The cycle follows the day your salary **actually** arrives, if that's within 6 days of the usual date:
* **Early** (Friday the 3rd because the 5th is a Sunday): the new cycle starts on the 3rd.
* **Late** (credited on the 8th): the 5th–7th still belong to the old cycle, and the new one
  starts on the 8th, so your new salary is never charged for spending that happened before it came.

Record or **mark** the salary on the day it's credited (§9) and the dates sort themselves out.

**Only salary that has arrived counts.** A cycle boundary moves only for a salary dated today or
earlier. An automatic salary entry counts once you confirm it (*It happened*). A salary you enter
ahead of time (say, expected on the 4th while today is the 2nd) appears in forecasts such as
"Cash after N planned", but doesn't change which cycle today belongs to. Until the salary arrives,
the cycle follows the usual payday. If it then arrives within 6 days, the boundary moves to that
day. The days before it go back to the previous cycle, and no day ever belongs to two cycles.
Every screen, the Transactions tab and the rollover all use this one rule.

---

## 2. Installing the app

### Option A: Android Studio (recommended for you)
1. Open Android Studio → **File → Open** → select the `Account Tracker` folder.
2. Let Gradle sync finish. It uses Gradle 9.8.1 and AGP 9.4.1, both already on your machine.
3. Turn on **Developer options → USB debugging** on your phone and connect it.
4. Pick your phone in the device dropdown → **Run ▶**.

### Option B: install the prebuilt APK with adb
```bash
adb install -r "app/build/outputs/apk/debug/app-debug.apk"
```

> The **debug** build is for testing. For daily use, build a signed release
> (**Build → Generate Signed App Bundle / APK**). The release build is shrunk and obfuscated with R8.
> Keep the signing keystore safe: you need the same key to install updates over your data.

**Requirements:** Android 8.0 (API 26) or newer.

---

## 3. First launch

1. **Create a 6-digit PIN** and confirm it. Very easy PINs (`000000`, `123456`) are rejected.
   ⚠️ A forgotten PIN can't be recovered. The only way out is to erase the data and restore a backup.
2. **Setup screen:**
   * *My salary usually arrives on*: the cycle start day (1st–28th).
   * *Start the cycle on the day salary actually arrives*: on by default (early or late, see §1).
   * *Money left unspent at the end of a cycle*: **Move to Savings** (default) or **Carry forward**.
   * *Currency symbol*: ₹ by default.
   * *Unlock with fingerprint / face*: shown if your phone supports strong biometrics.
3. You land on the **Dashboard**. Tap **Add account** to begin.

---

## 4. Accounts and funds

### Add an account
Dashboard → **Add account** (or ⋮ menu → **Accounts** → **+**).

* **Name**: e.g. "HDFC Salary", "SBI Savings", "Cash", "ICICI Credit Card", "Paytm".
* **Icon**: any emoji. **Type**: Bank, Cash, Credit card, E-wallet/UPI, Other. **Colour**.
* **What's in it right now:** split today's balance:
  * *Monthly money*: what's left of this cycle's salary.
  * *Savings*: what you consider saved.
  * *Invest reserve*: what's kept for investing.
  * For a **credit card**, you enter *Amount you owe* instead. It's stored as a negative balance.

There is **no limit** on the number of accounts.

### Account page
Tap any account on the Dashboard:
* Total balance **today**, a coloured bar showing the fund split, and each fund's balance. If the
  account has planned (future-dated) entries, you also see the balance once they happen.
* **Tap a fund** to correct today's balance (e.g. to match your bank app). The app records the
  difference as an *Adjustment*, so your history stays honest. Planned entries never count here,
  so a future entry can't turn into a wrong correction.
* **Add entry**: a new transaction, with this account already selected.
* **Move between funds**: e.g. Monthly → Savings inside the same account.
* **Edit account**: rename, change the icon or colour, **archive**, **close** or **delete**.

### Archive, close or delete?
| | What happens | Use it when |
|---|---|---|
| **Archive** | Hidden from the dashboard and pickers. Nothing else changes; undo any time | You want it out of the way for now |
| **Close** | Today's balance moves to an account you pick, as ordinary transfers (each person's money you hold moves too). Schedules using it end today. It takes no new entries, and its history stays searchable. You can reopen it | The bank account or card is really closed |
| **Delete** | Removed permanently | **Only** for an account with no entries and no schedules (e.g. created by mistake) |

An account with any entries can't be deleted, because removing its transfers would silently change
other accounts' balances. Close it instead. Example: SBI had ₹20,000 and sent ₹5,000 to HDFC.
Closing SBI into Axis moves SBI's remaining ₹15,000 to Axis. HDFC stays at ₹10,000, and the transfer
is still in its history.

An account can't be closed while it has entries dated after today. Move or delete those first. It also
can't be closed while the previous salary cycle is still waiting for a late salary (up to 6 days);
record the salary or try again a few days later.

Once closed, an account's entries are frozen: reopen it to change them. If you change an older
entry in **another** account and that would alter a closed account's end-of-cycle move, the app
refuses and explains: reopen the closed account, make the change, then close it again (its
balance is settled afresh). This keeps every fund of a closed account at exactly zero.

**When an automatic payment needs such a correction:** sometimes an automatic payment for an
earlier cycle is recorded after an account was closed, and the correction would change the
closed account. The payment itself is still recorded. The app also **remembers the correction**:

* The Dashboard shows *A Savings correction is waiting*, naming the closed account.
* The reminder is kept across restarts and backups.
* **Reopening** that account applies the correction straight away.

Then check each fund on its page before closing it again: a total of zero can hide, for example,
+₹400 Monthly and −₹400 Savings. Closing settles each fund separately.

---

## 5. Adding transactions

Tap the **+** button (Dashboard or Transactions tab). Choose the type at the top:

| Type | Use it for | Key fields |
|---|---|---|
| **Expense** | Anything you pay for | Account, **Pay from** (fund), Category |
| **Income** | Salary, freelance, interest, refunds | Account, **Add to** (fund), Category |
| **Transfer** | Moving money between accounts or funds | From account + fund → To account + fund |
| **Invest** | Money going into a SIP / RD / FD / stocks | Account, From fund, Investment |

Two more types are created from other screens:
* **Withdraw / redeem** (from an investment's page): money coming back from an investment.
* **Adjustment** (from an account's fund): a balance correction.

### Common situations

| Situation | How to record it |
|---|---|
| Salary credited | **Income** → category **Salary** → Add to **Monthly** |
| Grocery bill by UPI | **Expense** → Groceries → Pay from **Monthly** |
| Emergency paid from savings | **Expense** → Pay from **Savings** (you'll be asked to confirm) |
| Put ₹10,000 of salary aside | **Transfer** → same account → Monthly → **Savings** |
| Keep ₹5,000 aside for investing | **Transfer** → same account → Monthly → **Invest reserve** |
| Pay the credit-card bill | **Transfer** → from Bank (Monthly) → to the Card (Monthly) |
| One-off mutual fund purchase | **Invest** → pick the investment → From **Monthly** or **Invest reserve** |
| Spend on the credit card | **Expense** → Account = the card. It counts as spending today; paying the bill later is a transfer, so it isn't counted twice |

Tap any transaction anywhere in the app to **edit** or **delete** it. Balances are always
recomputed from the full history, so edits are always consistent.

### Dates in the future (planned entries)
You can date an entry ahead, e.g. rent due on the 1st. Until that day it is **planned**:
* it's listed (marked *planned*, with its own *Planned* filter in Transactions);
* it changes **no** current balance, the cycle card, budgets or a balance correction;
* the Dashboard and account page show the balance *after* planned entries separately.

Example: on 15 Dec you have ₹20,000 and enter a ₹5,000 purchase dated 20 Dec and a ₹30,000 salary
dated 1 Jan. Today's balance stays ₹20,000. It becomes ₹15,000 on 20 Dec and ₹45,000 on 1 Jan.

### Every save is checked
The same rules apply whether you save in the editor, a schedule posts, an account is closed or a
backup is restored. For example: an amount can't be zero, a closed account takes no new entries,
and you can't give back more of someone's money than you hold **on that day**. Money you receive for
someone tomorrow can't pay for something today, and a receipt can't be moved to after its payout.
Notes can be up to 2,000 characters and names up to 200. If something's wrong, the field is
highlighted with the reason and **nothing** is saved.

---

## 6. The salary cycle card

At the top of the Dashboard (and in Analytics, for any cycle):

```
This salary cycle        5 Nov – 4 Dec 2026 · 25 days left
 (donut 62% used)   Left to spend  ₹23,400
                    ₹936 per day
                    of ₹62,000 available
 ● Spent     ₹28,600 · 46%
 ● Invested  ₹10,000 · 16%
 ● Saved          ₹0 · 0%
 ● Left      ₹23,400 · 38%
 Carried over ₹2,000 + income ₹60,000
```

* **Available** = money carried over from the last cycle + income into Monthly (+ anything moved
  into Monthly from Savings or the Invest reserve).
* **Left** always equals the total of all Monthly funds **today**. Planned entries later in the cycle
  are listed under the card ("not counted until their date").
* **Warnings** appear if you paid anything from Savings or the Invest reserve, or overspent.
* If no salary has been recorded in the current cycle yet, the card reminds you to add it.

---

## 7. End of a cycle (rollover)

When a cycle ends, the app (next time you unlock it) handles the money still in Monthly:

* **Move to Savings** (default): a transfer *Monthly → Savings* dated the last day of the cycle,
  marked ↻. It shows as **Saved** in that cycle.
* **Carry forward**: the money stays in Monthly and shows as *Carried over* in the next cycle.

Notes:
* Only the **net** leftover is moved. If your bank's Monthly is +₹20,000 but your credit card's
  Monthly is −₹5,000 (spent, bill not paid yet), only ₹15,000 moves to Savings.
* **Changing a finished cycle corrects its move.** Adding, editing or deleting an entry dated in a
  cycle that already ended recalculates how much was moved to Savings, from that cycle onwards.
  You see the change before it's saved. For example: *"Cycle ending 4 Jan 2027, HDFC: ₹5,000 → ₹3,000"*.
  **Cancel** leaves both your entry and the moves untouched.
  * The move is **updated in place**; doing it again changes nothing.
  * Your own transfers are never touched.
  * Each correction is written to the security log (§14).
  * The automatic move itself can't be edited by hand. To take money back out, add a transfer
    Savings → Monthly.
* A late salary that moves a cycle boundary is handled the same way.
* Changing the cycle day, the salary setting or the rollover rule restarts tracking from the
  current cycle. Earlier cycles keep what they already moved.
  * If a **Savings correction is waiting** (§4), it's applied first, under the old settings.
  * If a closed account still blocks it, the settings **aren't changed**. The message names the
    account and offers *Open accounts*: reopen it (the correction applies), then change the settings.
* If salary hasn't been recorded yet, the rollover **waits up to 6 days** past the usual salary
  day, because a late salary would move the cycle's end. A salary entered ahead of time doesn't
  end the wait; it counts from the day it arrives (§1).
* If a correction can't be applied because it would change a closed account, it isn't lost: see
  §4, *When an automatic payment needs such a correction*.
* Others' money (§9b) is never swept. Only your Monthly money is.
* Change the rule in **Settings → Unspent money at cycle end**.

---

## 8. Investments

**Invest** tab → **+** to add an investment (a "holding").

| Field | Meaning |
|---|---|
| Type | Mutual fund / SIP, RD, FD, Stocks, PPF, NPS, EPF, Gold, Other |
| Usually paid from | Default account for its instalments |
| Invested before using this app | Money you'd already put in. It counts as invested **without** debiting any account today |
| Current value today | Optional, when adding it. Later, use *Update current value* on its page |
| Interest rate, start and maturity dates | For RD / FD / PPF. Used to estimate the value and maturity amount (quarterly compounding; yearly for PPF) |

The **Invest tab** shows:
* the portfolio's current value, total invested, withdrawn, and gain/loss (₹ and %);
* **monthly SIP/RD commitments**, cash sitting in the Invest reserve, and how much you invested
  from salary this cycle;
* the allocation by type, and each holding with its gain.

**Investment page:** *Add money*, *Withdraw / redeem*, *Update current value*, *Set up SIP / RD
instalment*, *Edit details*, and the full history.

### How value works
The **cost** and the **value** of an investment are kept apart.

* **Cost** = invested before the app + every *Add money* − every *Withdraw*. Editing or deleting one
  of those changes the cost (and the cash in your account), never a value you entered.
* **Value** comes from the values you enter, plus the money added or withdrawn since:
  * **Update current value** (with its date) is the value at the **end of that day**. It includes
    everything that happened that day.
  * Money added or withdrawn **after** the latest value is added on top and labelled an
    **estimate**, until you enter a newer value.
  * With no value entered, the investment is shown at cost, or at the interest estimate for
    RD/FD/PPF.
* **Gain** = value + withdrawn − invested.

Example: invest ₹10,000, then enter a value of ₹14,000. If you later correct the purchase to
₹9,000, the value stays ₹14,000, the cost becomes ₹9,000 and the gain is ₹5,000.

The investment page lists the **Value history**; tap a value to delete it. *Stop tracking value*
removes them all. Values from v0.2 were carried over; if money moved after a value was typed in, it
shows as *"carried over (exact date unknown)"*. A carried-over **negative** value is kept as it was
and flagged on the Dashboard: enter the real value to fix it.

### Withdrawing
*Withdraw / redeem* asks **"Did you withdraw everything?"** Your answer is saved as the value
**right after that withdrawal**, tied to it:

| You choose | Value after the withdrawal | Example (cost ₹8,000, last value ₹8,000) |
|---|---|---|
| **Everything** | ₹0, confirmed | Withdraw ₹10,000 → value ₹0, gain ₹2,000 (₹4,000 if the cost had been ₹6,000) |
| **Only part**, and enter what's left | What you entered | Withdraw ₹8,000, ₹7,000 left → value ₹7,000 |
| **Only part → I don't know** | An estimate from your last value, **only if it stays above ₹0**; otherwise **Value unknown** | Withdraw ₹6,000 → ₹2,000 (estimate). Withdraw ₹8,000 or ₹10,000 → *Value unknown* (part is left, so ₹0 or less can't be right) |

* Deleting the withdrawal (undo) removes the value saved with it, so the investment goes back to
  exactly what it was. Editing the withdrawal's date moves that value with it.
* Earlier values always stay in the history.

### Several entries on the same day
When you add, withdraw, move or edit an entry on a day that already has entries for that
investment, the app lists them in order (*"#1 Added ₹1,000 · SBI, #2 Withdrew ₹10,000 · …"*) and
asks where this one goes: **first**, **between** any two, or **last**.

* Example: +₹1,000 at 10 AM, everything withdrawn at noon, +₹3,000 at 3 PM, even if you enter the
  withdrawal last. Put it between #1 and #2: the value is ₹3,000 and the gain ₹1,000.
* Only that entry moves; every other entry keeps its place. Deleting one changes nobody else's
  place.
* The order is saved with the entries and kept through restarts and restores. If the day's
  entries changed while you were choosing, nothing is saved and you're asked again with the
  current list.
* A value entered with **Update current value** is the end-of-day value, so it comes after all of
  them. The exception: if you entered it *before* recording a same-day withdrawal's value, it
  describes the position before that withdrawal.

### Value unknown
An investment shows **Value unknown** when the app can't work out what's left:
* you withdrew part of it, said *I don't know*, and there's no estimate above zero; or
* more was withdrawn since your last value than that value was worth: it must have grown by an
  amount the app can't know.

While the value is unknown:
* It's **never shown as a number**: not negative, and not silently ₹0. **No gain** is shown for it.
* It's **left out** of the portfolio total and net worth, and both say they're incomplete.
* The Dashboard asks you to enter its value.
* Money you add or withdraw later is still recorded as cash and cost, but **can't make the value
  known again**.

Only a new value makes it known again: *Update current value*, or a later withdrawal where you say
what's left (including *Everything*).

---

## 9. Scheduled payments

⋮ menu → **Scheduled payments** (or the Dashboard card). Add each SIP, RD, rent, EMI,
subscription, bill, salary or standing transfer **once**:

* **Kind:** Bill (expense) · SIP/RD (invest) · Income · Transfer.
* **First / next payment date:** its day of month is reused every period. A schedule on the 31st
  runs on the last day of short months.
* **Repeats:** weekly, monthly, quarterly, yearly.
* **Ends:** never, after N payments (use this for an RD's remaining tenure), or on a date.
* **Record automatically, don't ask**:
  * **On** (default for SIP/RD and transfers): posted on its date with no action needed. A due date
    isn't proof the debit went through, so each automatic entry is marked **unverified**. The
    Dashboard lists them under *Recorded automatically: please check*:
    * tap one → *It happened*, *It didn't happen: remove it* (it then changes no balance), or *Edit*;
    * **All of these happened** confirms them all;
    * editing and saving one also confirms it.
  * **Off** (default for subscriptions, bills and salary): the app **asks you** instead (below).
* Each due date is recorded **at most once**. A payment marked late settles the instalment that was
  due, never the next one. Running maintenance twice, or editing the schedule, can't duplicate it.

### Ask-first subscriptions and salary (v0.2)
Subscription charges and salary don't always land on the same day, or with the same amount. For
these schedules:

1. **On the due date**, when you open the app, it asks: *"Netflix (₹649) was due today. Have the
   charges been deducted?"* (for salary: *"Has it been credited?"*)
   * **Yes**: enter the real amount and date (defaults: the usual amount, today). It's recorded
     with the time you marked it, and the schedule moves to its next date. It settles exactly the
     instalment the question was about: a second tap, or an old screen, records nothing more and
     says so ("already recorded" / "already moved on"). If the schedule was **edited** while the
     question was open (another amount or account), nothing is recorded: the app says it changed
     and asks again with the new details.
   * **Not yet**: nothing is recorded and the app stops asking for that date.
   * **Cancelled** (subscriptions) / **Skip this one** (others).
2. **When it actually happens later**, open **Scheduled payments** (⋮ menu, or the Dashboard card).
   The **Waiting for confirmation** card at the top has buttons for each item:
   **Deducted / Credited** (records it with that day's date and time), **Skip**, and **Cancelled / Stop**.
3. **Tap any schedule** for every action: *Mark as deducted / credited* (also works **early**, if it's
   charged before the due date), *Skip*, ***Subscription cancelled: end it today***, *Edit*.

**Cancelling** a subscription sets its end date to today. Nothing more is recorded or asked, and
past entries stay in your history. If the schedule was edited after the dialog opened, nothing is ended,
and the app says so. Deleting a schedule works the same way. It then appears under *Finished or paused* as "Ended <date>".

**Dates in the past:** if the first date you pick is already past, the app asks whether to
**Start from next** (usual when you're setting up: your balances already include those payments)
or **Record them** (only if they're missing from your balances). *Record them* saves the schedule
and all its past payments together. If anything fails, nothing is saved: no schedule and no
payments. Fix the problem and save again; you'll get exactly one schedule.

**Editing a schedule while it moves on:** if an instalment was recorded or skipped after you
opened the edit screen, saving is refused ("this schedule changed after you opened it"). Close
the screen and open it again, so the newer progress is never overwritten.

Schedules are processed every time you unlock the app, and the app never needs the internet. If
the app stayed closed across several due dates, the first unlock asks about **every** missed
date, oldest first, each exactly once ("3 instalments of this schedule are due; this is the
oldest"). A very large backlog of automatic instalments is recorded in chunks over the next unlocks.

### Reminders (optional, v0.3)
**Settings → Reminders → Due-date reminders.** On a day something is due, you get a notification
that says only *"Something may be due today. Open the app to confirm or skip it."* It never shows a
name or an amount. Only the due **days** are stored outside the encrypted database. Nothing is
recorded until you unlock the app. Reminders come back after a reboot. If you deny notification
permission there are no reminders, but everything is still asked about when you unlock.

---

## 9a. People & loans

⋮ menu → **People & loans** (or the Dashboard card). Add anyone, a friend or someone you don't know
well, with **+**. Open a person to see what they owe you, what of theirs you hold, and their full history.

### Lend money
Person → **Lend money**:
* **Giving it now**: the amount leaves the chosen **account and fund** today (e.g. from Monthly:
  it shows as *Lent* in the salary cycle; from Savings: it doesn't touch the cycle).
* **Given before using the app**: owed to you, but **not** taken from any account now.
* **Interest**:

| Option | How it's calculated |
|---|---|
| None | They owe exactly what you gave |
| % per year | Simple interest on what's still outstanding, counted day by day |
| % per month | Same, for informal "2% a month" deals (stored as 24% a year) |
| Fixed ₹ | An extra amount agreed up front (lend ₹10,000, get ₹11,000 back) |

* **Due back by** (optional): shows *Overdue* once the date passes.

### Repayments and the loan card
Tap a loan → **Record a repayment** (choose the account and fund it goes into), **Lend more on this
loan**, **Edit loan**, or **Close** (settled, or written off if they'll never pay).

**Repayments pay interest first, then principal.** The loan card shows given, repaid, interest due,
total due, overdue status and overpayment. The People screen shows **interest received so far**,
which is your actual earnings.

### Where it shows up
* **Dashboard → Total balance**: *Lent out (to get back)*. It's added to **Net worth**, because it's still your money.
* **Salary cycle card**: lending from Monthly appears as **Lent**, and repayments into Monthly add to *Available*.

---

## 9b. Others' money in your accounts

Sometimes someone else's money sits in your account: a friend's share, family money you're
keeping, money collected for a trip. You don't need a separate account for it. The account total
stays exactly what the bank shows, but that part is kept apart as **Others' money**, per person.

From a person's page:

| Button | When | Effect |
|---|---|---|
| **I received their money** | New money of theirs comes into your account | Account total goes up; it's theirs, not yours |
| **Mark money already in my account as theirs** | Money that's *already* there (e.g. in your Savings) is actually theirs | Moves that amount from your fund to *Others' money*. Total unchanged |
| **Give back / pay for them** | You return it, or spend it on their behalf | Account total goes down |
| **Their money becomes mine** | They let you keep it, or it settles something | Moves it back into one of your funds |

You can also start from an **account page → "Mark part of this balance as someone else's"**.
You can't give back more than you hold for that person in that account; the app checks.

**Where it shows:**
* **Account page**: *Others' money* with the amount per person, and *Your own money here*.
* **Dashboard → Total balance**: *Others' money in your accounts*. It's **excluded from Net worth**.
* It never touches your Monthly money, your cycle numbers or the rollover.

---

## 10. Budgets

**Budgets** tab → **+**.

* **Limit**, one or more **categories** (subcategories are included automatically; none = all
  expenses), and a **period**: *every salary cycle* or *custom dates* (a trip, a festival).
* Each budget shows spent / limit, money left, **₹ per day** for the days remaining, and a
  **forecast** ("at this pace: ₹X by 4 Dec") when you're heading over.
* Bar colour: green under 80%, orange 80–100%, red over the limit.
* The top card warns you if your cycle budgets add up to more than the cycle's money.

---

## 11. Analytics

* **‹ dates ›**: step through past and future cycles. Tap the dates to jump back to the current one.
* **Salary cycle card** for the chosen cycle.
* **Compared with the previous cycle**: income, spent, invested, saved, with % change, plus your
  **savings rate** = (saved + invested) ÷ income.
* **Expenses by category**: a donut, plus a bar per category with its share.
* **Last 6 cycles**: income vs spent.
* **Biggest expenses** in the cycle.

---

## 12. Transactions tab

* **‹ dates ›** to change the cycle. Tap the dates for **All time**.
* Filters: **All / Expenses / Income / Transfers / Investments / People / Planned / To check**,
  an **account** picker (closed accounts included), and **search**. Search matches notes,
  categories, accounts, investment names and people; type a number to find that exact amount.
* Grouped by day, with an income/expense total for **everything** filtered. Entries load 200 at a
  time; **Show more** continues exactly where the list stopped. Typing a new search drops the
  results of the previous one.

---

## 13. Categories

⋮ menu → **Categories**. Defaults are tuned for India: Food & Drinks (Groceries, Restaurants,
Tea & Snacks, Food delivery), Housing (Rent, Electricity…), Bills & Recharges, Transport (Fuel,
Cab & Auto, Metro…), Subscriptions (OTT…), Health, Education, EMI & Loans, Insurance, and more.
Income: Salary, Freelance, Interest & Dividends, Refunds & Cashback, Gifts, Other.

* Tap a category to rename it, change its emoji or colour, move it under another category, or
  mark an income category as **salary**.
* **Delete** removes a category only if it's unused. Otherwise it's **archived** (hidden from
  pickers, kept in history). Archived categories can be restored.

---

## 14. Security

| Protection | What it means for you |
|---|---|
| **No internet permission** | The app cannot send your data anywhere. There's nothing to hack over the network |
| **Encrypted database** | All data is encrypted with SQLCipher (AES-256). The key is random, and is itself locked by your phone's hardware **Android Keystore** |
| **PIN** (6 digits) | Stored only as a salted PBKDF2 hash (120,000 iterations), itself Keystore-encrypted |
| **Lockout** | After 5 wrong PINs: 30 s, then 1 min, 2 min… (up to 1 hour) |
| **Biometrics** | Optional fingerprint / face (strong biometrics only). The PIN always works |
| **Auto-lock** | Locks when you leave the app (immediately, 30 s, 1 min or 5 min: Settings) |
| **Screenshots blocked** | Screens can't be captured or recorded, and the Recents preview is blank |
| **Overlay protection** | Taps are ignored while another app draws over this one (anti-tapjacking) |
| **No cloud/device-transfer backup** | Android won't copy the data off the phone. Use the encrypted backup instead |
| **PIN again for sensitive actions** (v0.3) | Backup, restore, CSV export, erase and saving the backup password each ask for your PIN (or fingerprint) right then. The approval is used once for that action. Leaving the app while it's asking cancels it |
| **Privacy mode** (v0.3) | ⋮ menu → **Hide amounts** (or Settings → Display). Every amount shows as ₹•••••, charts and the fund bar are hidden, and screen readers hear the hidden text too. Exports are never masked |
| **Security log** (v0.3) | Settings → Security → **Security log** lists backups, restores, exports, erases, identity checks and automatic corrections, with time and outcome. It's stored in the encrypted database. It records only what kind of action happened, when, and whether it worked: never names, amounts, error text, a password, a PIN or file content. *Erase all data* clears it too |
| **Generic reminders** (v0.3) | Notifications never show names or amounts (§9) |

The app has no "copy" buttons, so nothing financial is ever put on the clipboard by the app.

**Forgot PIN?** On the lock screen, tap *Forgot PIN?* → *Erase everything*. This wipes the app's
data. Then restore your latest encrypted backup.

---

## 15. Backup, restore and CSV export

Backups are in **Settings → Backups**; CSV export and erase are in **Settings → Data**. Each asks for
your PIN first.

### Encrypted backup (do this regularly!)
Your data lives only on this phone. If the phone is lost or reset, the backup is your only copy.
1. **Create encrypted backup** → choose a password (8+ characters) → pick where to save the
   `.atbk` file (Downloads, Google Drive through the file picker, a pen drive…).
2. The file is encrypted with AES-256-GCM using a key derived from your password
   (PBKDF2, 210,000 iterations). Without the password it's unreadable, and any tampering is detected.
3. **It's verified before it counts.** After encrypting, the app decrypts the file again, reads it
   with the restore checker, and compares it with your data **field by field**: every note, name,
   date, link and setting, not just totals. Text is never shortened: if something is longer than
   the app allows, the backup stops and tells you what to shorten. After saving, it reads the file back
   byte for byte. If anything fails (e.g. the storage is full), the new file is deleted and you see
   why; other backup files are never touched.

### Automatic backups (optional)
Settings → Backups:
1. **Backup folder**: pick a folder (a local folder, SD card, or a cloud folder shown in the picker).
2. **Backup password on this phone**: set the password once. Only the key derived from it is kept,
   encrypted by the phone's Keystore; the password itself is never stored. The files still restore
   with the password alone, on any phone.
3. **Automatic backups: On**, then choose **How often** and **Copies to keep**.

When a backup is due, it runs right after you unlock. Each one is a new dated file
(`account-tracker-YYYYMMDD-HHMMSS.atbk`), verified like above. Only after a new one is verified are
the oldest copies beyond your limit removed, and only copies **this phone's app made and verified**.
Any other file in the folder (another phone's backups, an older install's, files you copied there)
is never deleted.
Settings shows when the last verified backup was made. If one fails (folder access removed,
storage full…), the reason shows in Settings and on the Dashboard. *Back up to the folder now* runs
one immediately. Only encrypted backup files go to the folder, never the live database.

### Restore
**Restore from backup** → pick the `.atbk` file → enter its password → **Check file**. Nothing is
changed yet: the whole file is decrypted and checked first.
* **A wrong password or a damaged file** → a clear error. Your data is untouched.
* **A structural problem** (e.g. an entry on an account that isn't in the file) → a specific reason
  such as *"Entry 123 (Expense, dated 2026-05-02): Pick an account"*. Your data is untouched.
* **Fixable issues from older versions** (e.g. an investment value that went negative in v0.2)
  are **listed for review**. They're restored exactly as recorded, never replaced with zero, and
  flagged in the app.

You then see what the file contains and confirm. **Everything in the app is replaced** in one step:
entries and cycle settings together, so you get either your old data or the backup's, never a mix.
Your PIN stays the same. Backups from v0.1 and v0.2 restore too.

### CSV export
**Export transactions (CSV)** creates a spreadsheet of every entry (date, type, amount, account,
fund, category, subcategory, investment, person, note). ⚠️ The CSV is **not encrypted**, so delete it once
you're done. Notes starting with `= + - @` are escaped so spreadsheets don't run them as formulas.

### Erase all data
Type `ERASE` to confirm. Deletes all accounts, entries, budgets, investments, schedules, people and the
**security log**, and restores the default categories. Your PIN and settings are kept. ⚠️ Backup files
and CSV exports saved **outside** the app are not deleted: remove them yourself if they should go too.

---

## 16. Worked example

Salary ₹60,000 on the **5th** in **HDFC Salary**. That account also holds ₹2,00,000 of savings.
There's a ₹5,000 SIP on the 7th and a ₹649 Netflix subscription on the 12th.

**Setup (once):**
1. Settings: cycle day **5th**, rollover **Move to Savings**.
2. Add account **HDFC Salary**: Monthly ₹2,000 (left from last cycle), Savings ₹2,00,000.
3. Invest → **+** → "Parag Parikh Flexi Cap", Mutual fund, paid from HDFC Salary, invested before
   ₹1,20,000 → *Set up now* → ₹5,000 monthly, next payment on the 7th, from **Monthly**, automatic.
4. Scheduled payments → **+** → Bill "Netflix", ₹649, category Subscriptions › OTT, the 12th
   (leave *Record automatically* **off**, so it asks you).
5. Scheduled payments → **+** → Income "Salary", ₹60,000, category Salary, the 5th (asks you too).

**During the cycle (5 Nov – 4 Dec):**
* 5 Nov: the app asks *"Has your salary been credited?"* → **Yes** → *Available* = ₹2,000 + ₹60,000 = ₹62,000.
  (If it only arrives on the 7th: answer **Not yet**, then on the 7th press **Credited** in Scheduled payments.
  The cycle then starts on the 7th.)
* 7 Nov: SIP posted → *Invested* ₹5,000.
* 12 Nov: *"Netflix: have the charges been deducted?"* → **Yes** → *Spent* ₹649.
* You add expenses as they happen. On 20 Nov you move ₹10,000 Monthly → Savings → *Saved* ₹10,000.
* The Dashboard shows *Left to spend* and *₹ per day* at all times.

**4 Dec:** say ₹6,300 is left. On your first unlock after the cycle ends, it moves to Savings
automatically. The cycle ends with Spent / Invested / Saved / Left (0) adding up to the ₹62,000.
The new cycle starts on 5 Dec with the next salary.

---

## 17. Known limitations

* **No import yet.** Importing your Trackwallet history is planned for the next version, together
  with **bank/UPI SMS parsing**.
* **One currency.** You can change the symbol, but there's no conversion between currencies.
* **Investment values are manual.** No live NAV or stock prices (that would need the internet).
* **No units or prices per investment.** The app tracks money in, money out and the values you
  enter, not units. So after a partial withdrawal it can't work out what's left by itself: enter
  it, or it shows *Value unknown*. The order of same-day entries is the order you choose, not a
  clock time.
* **Schedules are recorded only inside the unlocked app.** Optional reminders (§9) just nudge you.
  There are no widgets.
* **Automatic backups run after an unlock**, not in the background while the phone is locked.
* **Performance with very large histories hasn't been measured yet.** The Transactions tab pages
  from the database, but the Dashboard and Analytics still read the whole history. Debug builds log
  timings (`adb logcat -s AT-Perf`) so this can be measured on your phone before anything is cached.
* **One salary cycle for all accounts.**
* **Borrowing** (money *you* owe others) isn't a separate feature yet. Use *I received their money*
  for money you're holding, or an expense category such as EMI & Loans.
* **Loan interest is simple interest.** There's no compounding.
* **The RD/FD maturity is an estimate.** Banks round per quarter and deduct TDS.
* **Biometric unlock gates the app UI.** It doesn't separately encrypt the database key (planned hardening).
* **v0.3 hasn't been compiled or run yet.** It was written and checked by reading only, through
  several rounds of review fixes. The first build in Android Studio is the first compile.
  * Unit tests (`testDebugUnitTest`) and device tests (`connectedDebugAndroidTest`) were written
    for every rule. They haven't run yet.
  * Run the device tests **on an emulator, never your own phone**.
  * After the first build, keep the generated database schema file `app/schemas/.../5.json`.

---

## 18. Testing checklist

Please try these and note anything that crashes, looks wrong, or feels clumsy:

**Setup and security**
- [ ] First launch: create the PIN, confirm it, and reach the setup screen; a mismatched confirmation is rejected
- [ ] Wrong PIN 5 times → lockout countdown; the correct PIN works after it ends
- [ ] Turn on fingerprint in Settings → it's offered on the next lock
- [ ] Leave the app for more than 30 s → it asks for the PIN again; a quick switch doesn't
- [ ] Screenshot attempt is blocked; the Recents preview is blank
- [ ] Change PIN works; *Lock now* works

**Accounts and funds**
- [ ] Bank account with all three funds; credit card with an amount owed (shows negative)
- [ ] Correct a fund balance from the account page
- [ ] Archive and unarchive an account; delete an unused account; an account with entries can only be closed

**Transactions**
- [ ] Expense from Monthly, and from Savings (confirmation + dashboard warning)
- [ ] Salary income → *Available* goes up; the "no salary yet" hint disappears
- [ ] Transfer Monthly → Savings in the same account; transfer bank → card (bill payment)
- [ ] Edit and delete entries; balances update everywhere

**Cycles**
- [ ] The cycle dates on the dashboard match your salary day
- [ ] Record a salary 2–3 days before the cycle day → the new cycle starts that day
- [ ] (Change the phone date forward past the cycle end) → rollover entry ↻ appears, and the money moves to Savings

**Investments and schedules**
- [ ] Add an SIP with "invested before" plus a schedule; the next instalment posts on its date
- [ ] An RD with interest rate, maturity and "after N payments" → estimated maturity shows
- [ ] Update a current value → gain/loss shows; the next SIP shows on top of it as an estimate
- [ ] A bill with *Record automatically* off → waits on the dashboard → Pay / Skip work
- [ ] A schedule with a past start date → the "already due" question appears and both choices behave correctly

**New in v0.2**
- [ ] Install over v0.1 **without uninstalling** → all old data is still there
- [ ] Add a person → lend ₹1,000 from Monthly with no interest → *Lent* shows in the cycle card; Net worth unchanged
- [ ] Lend with 2% per month and an earlier date → interest due grows; a repayment clears interest first
- [ ] "Given before using the app" → owed, but no account balance changes
- [ ] *I received their money* ₹5,000 → account total +₹5,000; *Others' money* shows it; Net worth unchanged
- [ ] *Mark money already in my account as theirs* from Savings → Savings down, Others' money up, total unchanged
- [ ] *Give back* more than you hold → blocked with a clear message
- [ ] A subscription (ask first) due today → the question appears on unlock; *Not yet* → it waits under Scheduled payments
- [ ] Press **Deducted** a day later → entry dated that day; the schedule moves to next month
- [ ] Tap a subscription → *Subscription cancelled: end it today* → shows "Ended <date>", no more questions
- [ ] Salary marked 3 days late → the cycle starts that day; the earlier days stay in the previous cycle
- [ ] Backup → restore with people and loans → everything is back

**New in v0.3**
- [ ] Install over v0.2 **without uninstalling** → all data is still there; cycle settings unchanged
- [ ] An entry dated next week → today's balances don't change; *Planned* filter lists it; dashboard shows "after planned"
- [ ] Correct a fund balance while a future entry exists → the adjustment uses today's balance
- [ ] Delete an account that has a transfer → refused, offers *Close*; close it into another account → the other account's balance and the old transfer are unchanged
- [ ] A closed account isn't offered in pickers; *Reopen* brings it back
- [ ] Investment: enter a value, then edit an old purchase → the value stays; only cost and gain change
- [ ] Add a SIP after entering a value → value shows as an estimate (+ the SIP)
- [ ] Add an expense dated in last cycle → the "recalculate" preview appears; *Cancel* changes nothing; *Save* corrects the move to Savings
- [ ] Open the automatic move ↻ → read-only, with the Savings → Monthly shortcut
- [ ] An automatic SIP posts → listed under *Recorded automatically*; *It didn't happen* removes it
- [ ] Leave an ask-first schedule unanswered for 3 months (or move the phone date) → 3 questions, oldest first
- [ ] Reminders on (allow notifications) → generic notification on the due day, no names/amounts
- [ ] Privacy mode → every amount and chart is hidden; switch back
- [ ] Backup / restore / CSV / erase ask for the PIN; leaving the app during the PIN prompt cancels it
- [ ] Manual backup → "saved and verified"; restore it → "file is valid", contents shown, then restored
- [ ] Automatic backups to a folder: set password + folder → *Back up to the folder now* → new dated file; with *Copies to keep* = 3, the 4th removes the oldest
- [ ] Revoke the folder (choose another app's folder / remove access) → failure reason shown in Settings and Dashboard
- [ ] Restore a backup made by v0.2 → works; anything needing review is listed
- [ ] Security log lists the above actions (no names or amounts in it)
- [ ] Someone's money: a receipt dated tomorrow can't fund a payout today
- [ ] Tap *Deducted* twice quickly → recorded once; the second says "already recorded"
- [ ] A note of 2,000 characters survives backup → restore exactly
- [ ] Erase all data → the security log shows only the erase
- [ ] Salary expected on the 4th, entered on the 2nd → today's cycle doesn't change; on the 4th the new cycle starts that day, with no day in two cycles
- [ ] An automatic salary → the cycle moves only after *It happened*
- [ ] Close account A after its leftover moved to Savings; add an automatic bill on B dated in that cycle → payment recorded, Dashboard says a correction is waiting and names A; restart → still there; reopen A → the move is corrected once; check A's funds before closing again
- [ ] Withdraw everything from an investment for more than its last value → value ₹0, gain = money out − money in; delete the withdrawal → the earlier value is back
- [ ] Withdraw part and tap *I don't know* when more than the last value was withdrawn → "Value unknown", totals marked incomplete
- [ ] A SIP with 6 past payments → *Record them* → one schedule, 6 entries; if it fails, no schedule is left
- [ ] Open a payment question, edit that schedule's amount in another screen, then answer → nothing saved, asked again with the new amount
- [ ] While a Savings correction is waiting, change the cycle day → refused, names the account, nothing changed; reopen it → change works
- [ ] Withdraw part of an investment with no value entered, *I don't know* → "Value unknown", left out of totals; enter a value → back in totals
- [ ] Add ₹1,000 and ₹3,000 on one day, then enter a full ₹10,000 withdrawal and place it between them → value ₹3,000, gain ₹1,000; also try first / last and equal amounts
- [ ] Add a second ₹500 withdrawal (₹2,500 left), then delete it → back to ₹3,000, same order, same bank balance; reopen the app → still so
- [ ] Withdraw more than the last value, then add money the next day → still "Value unknown"; enter a value → known again
- [ ] Last value ₹8,000; withdraw ₹8,000 with *Only part → I don't know* → "Value unknown" (not ₹0); with *Everything* → ₹0
- [ ] Install over an earlier v0.3 test build (if you had one) → data is all there

**Budgets, analytics, data**
- [ ] A cycle budget and a custom-date budget; per-day and forecast make sense
- [ ] Analytics: step to previous cycles; the comparison and bar chart look right
- [ ] Transactions: filters, account picker, search
- [ ] Create an encrypted backup → Erase all data → restore → everything is back
- [ ] Restore with the wrong password → clear error, nothing changed
- [ ] CSV export opens correctly in Excel / Sheets (₹ shows properly)
- [ ] Dark mode looks right

Send feedback as **screen → what you did → what you expected → what happened** (screenshots are
blocked inside the app, so describe it, or temporarily use a debug build with FLAG_SECURE off).
