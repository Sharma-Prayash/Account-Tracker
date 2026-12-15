# Account Tracker — Design (v0.1 prototype)

Personal, offline, single-user Android money manager modelled on Trackwallet, extended so that
**one bank account can hold several kinds of money that are managed separately**.

---

## 0. Goal (restated)

Trackwallet treats an account as one number. If your salary, savings and investment money sit in
the same bank account, every expense is taken from that one pile, so you can't tell whether you're
living within your salary or eating into savings.

Account Tracker splits every account into **funds** and runs your spending in **salary cycles**:

* expenses come out of this cycle's salary (the *Monthly* fund), never silently from savings;
* each cycle starts on your salary day (e.g. the 5th) and shows how much of the salary was
  **spent, invested, saved, and is left**;
* investments (SIP, RD, FD, stocks…) are tracked as **holdings**, separate from cash;
* SIPs, RDs, subscriptions and bills are **scheduled** and posted automatically.

---

## 1. Roadmap

| # | Milestone | Deliverable | Status |
|---|-----------|-------------|--------|
| 1 | Prototype (this run) | Installable APK: accounts, funds, salary cycles, transactions, categories, budgets, scheduled payments, investments, analytics, app lock, encrypted DB, encrypted backup, CSV export, user manual | **this run** |
| 2 | Import + SMS | Import Trackwallet history (its export format), bank/UPI SMS parsing | next run |
| 3 | Polish | Widgets, quick-add templates, reminders/notifications, multi-currency conversion | later |
| 4 | Multi-device | End-to-end encrypted sync | later goal |

---

## 2. Requirements

### Functional (v0.1)
1. **Unlimited accounts** (bank, cash, card, wallet, other), each with an emoji icon and colour.
2. Every account is split into three **funds**:
   * **Monthly**: salary and other income for the current cycle; expenses are paid from here by default.
   * **Savings**: money you have kept aside, which expenses don't touch unless you choose it.
   * **Invest reserve**: money kept in the account but earmarked for investing.
3. **Opening balances** are entered per fund when an account is created, e.g. "₹2,00,000 already saved".
4. **Transaction types**: Expense, Income, Transfer (between accounts *or* between funds of the same
   account), Invest (cash → holding), Redeem (holding → cash), Adjustment (balance correction).
5. **Salary cycle**: a start day (1–28) is configurable. If salary arrives up to 6 days early (weekend or
   holiday), the cycle starts on the day it arrived. At the end of a cycle, unspent Monthly money is either **moved to Savings**
   (the default) or **carried forward**.
6. **Cycle statistics**: carried over + income = available. The split is Spent / Invested / Saved / Left, with "per day left" and expenses paid from savings shown separately.
7. **Categories with subcategories** (seeded with Indian defaults), plus custom emoji and colour; archive instead of delete.
8. **Budgets**: per salary cycle or for a custom date range, over one or more categories. Each shows spent, left, a daily allowance and a forecast.
9. **Scheduled payments**: subscriptions and bills (expense), SIP and RD (invest), salary (income), and
   transfers. These can repeat weekly, monthly, quarterly or yearly, and end on a date or after N instalments (RD tenure).
   Auto-post them, or mark them "confirm manually" and pay or skip each one from the dashboard.
10. **Investments**: holdings by type (MF/SIP, RD, FD, stocks, PPF, NPS, EPF, gold, other). Each tracks net invested,
    current value (updated by hand) and gain. RD/FD show an estimated maturity value (quarterly compounding).
11. **Analytics**: salary usage donut, category breakdown, last 6 cycles' income vs expense bars, and the
    balance trend.
12. **Transactions list** browsed cycle by cycle, with type/account filters and text search; tap an entry to edit or delete it.
13. **Data**: CSV export of transactions, and an **encrypted backup file** with restore. Also: reset all data.

### Non-functional
* **Security** (see §5): encrypted database, app lock, no network permission at all, no screenshots, no cloud backup leaks.
* **Correctness**: money is stored as `long` paise; no floating point anywhere in the ledger.
* **Offline-first**: works with zero connectivity; there's nothing to connect to.
* **Performance**: the ledger is computed in memory from all transactions. That's fine to ~50k rows (years of personal use).
* **Maintainability**: the money logic lives in pure Java (`domain/`) with JVM unit tests.

### Tech stack (and why)
| Choice | Why |
|---|---|
| Java 17, Android Views + Material 3 | You asked for Java. Views/XML are the most mature Java UI stack (Compose is Kotlin-only). |
| minSdk 26 (Android 8) | Native `java.time`. Covers ~97% of active devices. |
| Room 2.8 | Type-safe SQLite with compile-time-checked queries. Parameterised queries mean no SQL injection. |
| SQLCipher for Android | Transparent AES-256 encryption of the whole database file. |
| Android Keystore | Hardware-backed key that wraps the DB key and the settings key, so the keys never sit on disk in plaintext. |
| androidx.biometric | Fingerprint/face unlock through the system `BiometricPrompt`. |
| Custom chart views | No third-party chart lib: less attack surface and no JitPack dependency. |

### Out of scope (v0.1)
Import, SMS parsing, sync, web dashboard, multi-currency conversion (you can change the currency
symbol), widgets, notifications, receipts, PDF export.

---

## 3. Mental model

```
                    ┌──────────────── Account: "HDFC Salary" ────────────────┐
  Salary 5th ──►    │  Monthly fund     Savings fund      Invest reserve      │
                    │  ₹ 62,000         ₹ 2,00,000        ₹ 15,000            │
                    └────┬───────────────────▲───────────────────┬────────────┘
         Expense (default)│      Move to savings / cycle rollover │ Invest (SIP)
                          ▼                                       ▼
                    Categories/Budgets                     Holdings (MF, RD, FD…)
                                                           invested ₹ / value ₹
```

**Balance of (account, fund)** = Σ income + redeem + adjustments + transfers-in − expenses − invests − transfers-out.

**Cycle stats** look only at the *Monthly* fund inside the cycle's date range:
```
available  = carried over (Monthly balance at cycle start) + income into Monthly
spent      = expenses paid from Monthly
invested   = invest txns from Monthly + transfers Monthly → Invest reserve
saved      = transfers Monthly → Savings (incl. automatic rollover)
left       = available − spent − invested − saved (± other transfers)
```

### Architecture
```
ui/ (Activities, Fragments, custom chart views)
   │  load on resume via AppExecutors (background) → render on main thread
   ▼
data/Repository ── Room DAOs ── SQLCipher DB (key from Keystore)
   │
   ▼
domain/ (pure Java, unit-tested): Money, CycleCalculator, Ledger, CycleStats,
        BudgetMath, Recurrence, InterestCalculator
security/ KeystoreCipher, SecurePrefs, PinManager, BackupCrypto, AppLock
```

### Startup sequence
`App.onCreate` → load SQLCipher → `LockActivity` (first run: set the PIN and cycle day) → after unlock:
`MaintenanceRunner` posts due scheduled payments and closes finished cycles (rollover) → `MainActivity`.

---

## 4. Critical review

**Approach challenged: why funds, not separate virtual accounts?** Separate "virtual accounts"
(HDFC-Savings, HDFC-Salary) are what most apps make you do. They break the real-world rule that one
bank balance should match one number in the app. Funds keep the **account total equal to the bank
statement** while still separating the money. Cost: one extra field on every transaction plus a
"from fund" choice, which defaults sensibly so you rarely touch it.

**Alternative 1: envelope budgeting (YNAB-style)**, where every rupee is assigned to a category envelope.
It's more powerful but needs high-effort upkeep; it's overkill for "salary vs savings vs investments".

**Alternative 2: cycle = calendar month.** It's simpler, but it's wrong for a salary on the 5th: the 1st–4th
would be charged to the new month before the salary arrives.

**Weaknesses and risks**
* *Rollover with backdated entries:* if you add an expense to an already-closed cycle, the
  rollover that already happened isn't recomputed. The difference stays in Monthly and is swept at the next
  rollover. That's documented and acceptable for v0.1.
* *Investment value* is manual. There's no live NAV (that would need network access, which goes against the offline-only design).
* *In-memory ledger*: it scales to tens of thousands of rows, not millions. That's fine for a personal app.
* *PIN brute force*: a 6-digit PIN has only 10⁶ combinations. The lockout makes guessing slow inside the app, and the
  hash is encrypted with a Keystore key, so it can't be brute-forced offline from a copied file.
  On a **rooted, unlocked** phone, an attacker with code execution in the app process can hook the
  app. No app-level control fully defends against that. This is the stated limit of the threat model.
* *Lockout* is enforced on both the wall clock and the monotonic clock (same boot), so moving the
  phone's time forward doesn't end it. After a reboot it falls back to the wall clock only.
* *Fail closed*: if the stored PIN can't be decrypted (a Keystore hiccup), unlock reports an error.
  It never treats that as "no PIN set", which would let a finder create a new PIN.
* *Biometric unlock is not crypto-bound* in v0.1. It gates the UI; the DB key is unwrapped by Keystore
  without user authentication, so the app can run scheduled maintenance. Binding the key to biometric
  authentication is a v0.2 hardening option.
* *Untested on hardware* in this run: unit tests plus a full build/lint, and an emulator run if one is available.

**Assumptions (to verify with you)**
1. One salary cycle for all accounts (not per account). ✔ simpler, matches "my salary on the 5th".
2. The currency is INR, shown with Indian digit grouping (₹1,23,456.00).
3. Credit-card spending counts as cycle spending on the day it happens (not when the bill is paid).
   Paying the card bill is a *Transfer* bank → card, so it isn't counted twice.

**Bias check:** Room + Views were chosen because they're the most robust Java path, not because they
look modern. SQLCipher adds about 3 MB to the APK, which is worth it for a finance app.

**Verdict:** proceed.

---

## 5. Security design (threat model in short)

| Threat | Control |
|---|---|
| Phone lost / someone picks it up | PIN (PBKDF2-SHA256, 120k iterations, per-install salt) + optional biometric; auto-lock when backgrounded; escalating lockout after 5 wrong PINs |
| DB file copied (adb backup, rooted copy, forensic image) | SQLCipher AES-256. The 256-bit random key is wrapped by a **non-exportable Android Keystore** AES-GCM key |
| Cloud/device-transfer backup leaking data | `allowBackup=false` + `dataExtractionRules` exclude everything |
| Shoulder-surfing via recents/screenshots/screen recorders | `FLAG_SECURE` on every activity **and every dialog** window (dialogs don't inherit it) |
| Tapjacking overlays | `filterTouchesWhenObscured` on all windows |
| Network exfiltration / MITM | The app has **no INTERNET permission**. There's no network stack to attack |
| Other apps calling into ours | Only the launcher activity is exported; no providers, receivers or services |
| Backup file stolen | AES-256-GCM, key from your backup password via PBKDF2 (210k iterations); GCM detects tampering |
| Malformed backup/restore input | Strict JSON parsing, the whole restore runs in one DB transaction (all or nothing) |
| Reverse engineering | R8 shrink + obfuscation in release builds |

---

## 6. v0.2 changes (Dec 2026)

**Data model**
* `Fund.HELD` holds others' money: it's part of the account total but excluded from your own
  money, net worth, cycle stats and the rollover. Attribution is per person, through `Txn.personId`.
* New entry types: `LEND`, `LEND_RETURN` (loans), and `HOLD_IN`, `HOLD_OUT`, `HOLD_MARK`,
  `HOLD_RELEASE` (others' money). The semantics are in `TxType`'s javadoc.
* New tables `person` and `loan`. A loan's balance is derived by `LoanCalculator`: simple daily
  interest with repayments paying interest first, or a fixed extra. `Loan.openingPrincipal`
  covers money lent before the app existed.
* `RecurringRule.promptedFor` remembers a "not yet" answer, so ask-first schedules wait without nagging.

**Cycles**: the salary window is now ±6 days (it used to be early only). The rollover waits until a
cycle's end is final (`CycleCalculator.endIsFinal`), so a late salary can't be swept into Savings.

**Upgrade safety (no data loss)**
* DB v1→v2 is a Room `@AutoMigration` generated from the committed schema snapshots
  (`app/schemas/…/1.json`, `2.json`). `txn` is rebuilt by copying every row and keeping its id,
  in one transaction. There's no destructive fallback: a failed migration crashes rather than wiping data.
* Rehearsed offline: a v1 SQLite database with sample rows was migrated with the generated SQL.
  All rows were intact, and the schema matched v2 (columns, nullability, indices, autoincrement).
* Backup format 2 still restores format 1 files.
* Rules for future versions are in the comment on `AppDatabase`.

**Tests**: `app/src/test/.../DomainTest.java` covers cycles (early, late, contiguity, rollover
finality), Left = Monthly balance with all the new entry types, loans (none / simple / per-month /
fixed / opening principal), Indian number grouping, and month-end anchors.
