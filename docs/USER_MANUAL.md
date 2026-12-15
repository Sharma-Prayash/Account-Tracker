# Account Tracker: User Manual (v0.2)

A private, offline money manager for Android. It keeps your **salary, savings and investments
separate even when they all sit in the same bank account**, and it tracks your spending one
**salary cycle** at a time.

---

## Updating from v0.1: your data stays

v0.2 installs **on top of** the app already on your phone. The first time it opens, it upgrades
the database in place (adding the new tables and columns) and keeps every account, entry, budget,
investment, schedule and setting.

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

What's new: **People & loans** (§9a), **others' money in your accounts** (§9b), **ask-first
subscriptions and salary** with a *Mark* button (§9), and cycles that follow a **late** salary as
well as an early one (§1).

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
* Total balance, a coloured bar showing the fund split, and each fund's balance.
* **Tap a fund** to correct its balance (e.g. to match your bank app). The app records the
  difference as an *Adjustment*, so your history stays honest.
* **Add entry**: a new transaction, with this account already selected.
* **Move between funds**: e.g. Monthly → Savings inside the same account.
* **Edit account**: rename, change the icon or colour, **archive** (hide but keep history) or **delete**.
  An account that has loan or others'-money entries can't be deleted, because that would change what people
  owe you or what you hold for them. Archive it, or settle and delete those entries first.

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
* **Left** always equals the total of all Monthly funds right now.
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
* If you add an expense to a cycle that's already closed, the difference stays in Monthly and
  is swept at the next rollover.
* If salary hasn't been recorded yet, the rollover **waits up to 6 days** past the usual salary
  day, because a late salary would move the cycle's end.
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
| Current value | Optional. What it's worth today (from your MF app / passbook) |
| Interest rate, start and maturity dates | For RD / FD / PPF. Used to estimate the value and maturity amount (quarterly compounding; yearly for PPF) |

The **Invest tab** shows:
* the portfolio's current value, total invested, withdrawn, and gain/loss (₹ and %);
* **monthly SIP/RD commitments**, cash sitting in the Invest reserve, and how much you invested
  from salary this cycle;
* the allocation by type, and each holding with its gain.

**Investment page:** *Add money*, *Withdraw / redeem*, *Update current value*, *Set up SIP / RD
instalment*, *Edit details*, and the full history.

> **How value works:** if you've never set a current value, the holding is shown at the amount
> invested (or the interest estimate for RD/FD/PPF). Once you set a value, every new SIP
> instalment adds to it and every withdrawal subtracts from it, until you update it again.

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
  * **On** (default for SIP/RD and transfers): posted on its date with no action needed.
  * **Off** (default for subscriptions, bills and salary): the app **asks you** instead (below).

### Ask-first subscriptions and salary (v0.2)
Subscription charges and salary don't always land on the same day, or with the same amount. For
these schedules:

1. **On the due date**, when you open the app, it asks: *"Netflix (₹649) was due today. Have the
   charges been deducted?"* (for salary: *"Has it been credited?"*)
   * **Yes**: enter the real amount and date (defaults: the usual amount, today). It's recorded
     with the time you marked it, and the schedule moves to its next date.
   * **Not yet**: nothing is recorded and the app stops asking for that date.
   * **Cancelled** (subscriptions) / **Skip this one** (others).
2. **When it actually happens later**, open **Scheduled payments** (⋮ menu, or the Dashboard card).
   The **Waiting for confirmation** card at the top has buttons for each item:
   **Deducted / Credited** (records it with that day's date and time), **Skip**, and **Cancelled / Stop**.
3. **Tap any schedule** for every action: *Mark as deducted / credited* (also works **early**, if it's
   charged before the due date), *Skip*, ***Subscription cancelled: end it today***, *Edit*.

**Cancelling** a subscription sets its end date to today. Nothing more is recorded or asked, and
past entries stay in your history. It then appears under *Finished or paused* as "Ended <date>".

**Dates in the past:** if the first date you pick is already past, the app asks whether to
**Start from next** (usual when you're setting up: your balances already include those payments)
or **Record them** (only if they're missing from your balances).

Schedules are processed every time you unlock the app. Nothing runs in the background, and the
app never needs the internet.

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
* Filters: **All / Expenses / Income / Transfers / Investments / People**, an **account** picker, and
  **search** (notes, categories, accounts, investment names, people, amounts).
* Grouped by day, with an income/expense total for whatever is filtered. Up to 500 entries are
  shown; narrow the filters for more.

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

**Forgot PIN?** On the lock screen, tap *Forgot PIN?* → *Erase everything*. This wipes the app's
data. Then restore your latest encrypted backup.

---

## 15. Backup, restore and CSV export

All of these are in **Settings → Data**.

### Encrypted backup (do this regularly!)
Your data lives only on this phone. If the phone is lost or reset, the backup is your only copy.
1. **Create encrypted backup** → choose a password (8+ characters) → pick where to save the
   `.atbk` file (Downloads, Google Drive through the file picker, a pen drive…).
2. The file is encrypted with AES-256-GCM using a key derived from your password
   (PBKDF2, 210,000 iterations). Without the password it's unreadable, and any tampering is detected.

### Restore
**Restore from backup** → pick the `.atbk` file → enter its password. **Everything in the app is
replaced** by the backup's contents. Your PIN stays the same.

### CSV export
**Export transactions (CSV)** creates a spreadsheet of every entry (date, type, amount, account,
fund, category, subcategory, investment, person, note). ⚠️ The CSV is **not encrypted**, so delete it once
you're done. Notes starting with `= + - @` are escaped so spreadsheets don't run them as formulas.

### Erase all data
Type `ERASE` to confirm. Deletes all accounts, entries, budgets, investments and schedules and
restores the default categories. Your PIN and settings are kept.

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
* **No notifications or widgets.** Schedules are processed when you open the app.
* **One salary cycle for all accounts.**
* **Borrowing** (money *you* owe others) isn't a separate feature yet. Use *I received their money*
  for money you're holding, or an expense category such as EMI & Loans.
* **Loan interest is simple interest.** There's no compounding.
* **The RD/FD maturity is an estimate.** Banks round per quarter and deduct TDS.
* **Biometric unlock gates the app UI.** It doesn't separately encrypt the database key (planned hardening).
* **Not yet tested on a real device.** That's your round. See below. (The money logic and the
  v1→v2 database upgrade were checked automatically on the computer.)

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
- [ ] Archive and unarchive an account; delete an account with entries (warning shows the count)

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
- [ ] Update a current value → gain/loss shows; the next SIP raises the value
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
