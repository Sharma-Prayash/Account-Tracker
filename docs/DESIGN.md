# Account Tracker — Design (v0.1 prototype; v0.2 and v0.3 changes in §6–§7; current state in §8)

> **Reading order.** §7 records the v0.3 changes and each review round in the order they were
> made. Later rounds sometimes replaced earlier rules; those passages are marked *Superseded*.
> **§8 is the authoritative summary of how the app works now** (after R20).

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
| Other apps calling into ours | Only the launcher activity and the boot receiver (BOOT_COMPLETED only, re-arms a reminder) are exported; no providers or services |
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

---

## 7. v0.3 changes (Dec 2026): review findings F01–F08 and improvements I01–I08

Source: `docs/01_Critical_flaws.docx` and `docs/02_System_improvements.docx`, then the review
rounds R1–R20. Every item below was written and checked statically (read-only). Nothing has been
compiled or run yet; the first build in Android Studio is the first compile. For the current rules,
see §8.

### Balance definitions (F01, I02)
* One clock: `domain/AppClock` (freezable in tests). No code calls `LocalDate.now()` directly.
* *Completed* = dated today or earlier; *planned* = later. `Snapshot.ledger`, the cycle card
  (`CycleStats.compute(…, asOf)`), budgets, loans, investments and `Repository.setFundBalance`
  count completed entries only. `Snapshot.projected` is the forecast; `Snapshot.planned` lists them.
* Own cash = total − HELD. Transfers net to zero. Amounts stay `long` paise.
* On upgrade, entries dated after the upgrade day get `FLAG_REVIEW_FUTURE` and are listed on the
  Dashboard row by row. That explains every difference between the old unrestricted totals and the
  new as-of-today totals.

### One validator for every write (I01)
* `domain/TxnValidator`: the shape rules (amount, date, account open, fund, transfer target,
  investment, loan ↔ person) and the held-money rule (per person and account, old effect removed
  before the new one is applied, both pairs checked, order-independent totals).
* `Repository` runs it **inside the same transaction** as the write, for every path: editor, scheduled
  posting, recording missed instalments, loans, account closure, rollover rows. `BackupManager.stage`
  runs it over the whole staged history (history mode: closed accounts are allowed).
* It throws `TxnValidator.Problem(field, message)`. The editor puts the message on that field.
  Nothing is partially written.

### Account deletion and closure (F02)
* `Repository.deleteAccount` deletes only when no entry or schedule refers to the account; the check
  and the delete run in one transaction. The bulk "delete its entries" path was removed.
* `closeAccount(id, dest)`, all in one transaction:
  * moves today's balance as ordinary transfers, fund by fund; a debt is paid from the destination;
  * moves each person's money with paired `HOLD_OUT` / `HOLD_IN` entries;
  * verifies the account ends at zero and ends the schedules that use it;
  * sets the new `Account.closedOn`.
* It refuses an account with planned entries. Entries already on a closed account are frozen (can't be
  edited or deleted until it's reopened), so its balance stays at zero. Closed accounts are hidden from pickers and rejected by
  the validator; `reopenAccount` undoes the closure.

### Investment valuations (F04)
* New table `valuation` (holdingId, date, value, unknownDate, flags). `domain/HoldingValue`:
  * **cost** comes from flows;
  * **value** is the latest valuation on or before the day; a valuation covers flows dated on or
    before its date;
  * flows dated later are added on top and labelled as an estimate;
  * on the same date, the valuation entered last wins.

  *Superseded* in part: withdrawal-linked values, unknown values, same-day positions and the
  ordered timeline walk (R10, R15–R20). See §8.
* `Repository` no longer touches values when flows change (`applyHoldingValue` is gone).
* Upgrade (`DataUpgrade.legacyValuation`) turns each v0.2 `currentValue` into a valuation:
  * dated `valueUpdated` when no flow came after it;
  * otherwise dated the upgrade day with `unknownDate` (it was a running value);
  * a negative value is kept and flagged `NEEDS_REVIEW`.
  The old column is left untouched for audit.

### Backups (F03, I04)
* Format 3 adds valuations, `rolloverFrom`, `closedOn`, and the txn occurrence/cycle/flags fields.
  Formats 1 and 2 still restore through the same one-time upgrade as the database.
  *Superseded:* the format is now 4, and verification compares every field, not only the summary
  (R3, R17). See §8.
* Export reads in one transaction and returns a `Summary` (counts plus amount checksums).
  `AutoBackup.buildVerified` then:
  1. encrypts;
  2. decrypts and runs `BackupManager.stage` (the restore parser and validator);
  3. compares the summaries.
  The file is written only if all three pass. `writeAndCheck` then reads it back byte for byte.
  On failure the new document is deleted; earlier files are never opened.
* Restore has two stages:
  1. `stage` parses and validates everything in memory. Fatal problems get a specific message;
     fixable legacy issues (negative valuations, negative held totals, duplicate occurrence links)
     become review items.
  2. `apply` replaces all tables **and** the config row in one transaction.
  A wrong password fails before anything is touched.
* Automatic backups (opt-in):
  * written to a user-picked SAF folder with a persisted permission, after unlock when due;
  * each is a new dated file; copies beyond N are pruned only after a verified write;
  * last-verified time and the last failure reason are shown in Settings and on the Dashboard.
* The password is never stored. `BackupKeyStore` keeps the PBKDF2-derived key and its salt,
  Keystore-encrypted, so the files still decrypt with the password.

### Settings and progress in the database (F05, I03)
* New single-row table `finance_config` holds:
  * cycle day, salary-driven, rollover mode, currency;
  * `lastClosedEnd` and `rolloverFrom`;
  * `dataVersion` (the one-time-upgrade marker) and `revision`.
* `DataUpgrade.ensure` imports the old preferences once, in the same transaction as the data upgrade.
* Rollover moves and `lastClosedEnd` are written in the same transaction, so the old
  "progress saved after commit" window is gone.
* A restore writes the config row together with the rows it governs. Later config changes are
  mirrored to preferences only as a convenience.
* Display, lock, reminder and backup-destination preferences stay in `Settings`.

### Closed-cycle repair (F06)
* `Txn.cycleEnd` links each automatic move to its cycle. The upgrade links legacy moves only when
  unambiguous (exact pattern, one per cycle and account); other automatic transfers get
  `FLAG_REVIEW_LEGACY` and stay ordinary transfers.
* `domain/RolloverPlanner.reconcile` is one routine for both closing and repairing:
  * it recomputes the desired moves from the earliest affected cycle, using both the old and the
    new date of an edit, and covering salary-boundary shifts;
  * it diffs against the stored moves: add, update in place, or remove;
  * it returns the new closed-through date;
  * cycles ending on or before `rolloverFrom` are never touched; a repair also recomputes the cycle
    before the changed day (a moved salary date can shift its end), and a restart after a settings
    change never begins before an already-stored move;
* The editor shows `previewSave` / `previewDelete` first. Cancel leaves everything as it was.
  Confirm writes the edit and the repair in one transaction, and each changed move is written to the
  audit log.
* Repeating the repair changes nothing. Manual transfers are never touched. Rollover rows are
  read-only in the editor.

### Scheduling (F07, I03)
* `Txn.occurrenceDate` plus a unique index `(recurringId, occurrenceDate)`: a schedule occurrence is
  recorded once at most. `insertIgnore` makes posting idempotent. A late mark settles the current
  occurrence (`date` = when it happened, `occurrenceDate` = what it settles).
* Auto-posted entries carry `FLAG_UNVERIFIED` until confirmed. *It didn't happen* deletes the entry
  through the validator, so it changes no balance.
* Unlock prompts reload after every answer and ask about every missed occurrence once, oldest first.
* A backlog is posted in batches of 400, up to 5,000 per rule per unlock; the rest continues next
  time. A rule that fails validation is logged and skipped; the others proceed.
* Optional generic reminders (`reminder/*`):
  * an inexact AlarmManager alarm; it needs no exact-alarm permission;
  * only epoch days are stored, outside the database; the text has no names or amounts;
  * re-armed on boot by `BootReceiver`; denied notifications are handled.

### Privacy and sensitive actions (I05)
* `SensitiveAuth` asks for the PIN or strong biometrics before backup, restore, CSV export, erase
  and saving the backup password:
  * the approval is one-shot and bound to that action;
  * moving to the background (`onStop`) expires a pending approval;
  * wrong PINs count toward the normal lockout.
* Every sensitive action and its outcome is written to the `audit_event` table, which lives inside
  the encrypted database. It never records secrets or content. The log is viewable in Settings.
* Privacy mode: `Money.format/signed/compact` mask amounts, and the charts and fund bar draw nothing.
  Exports use the raw formatters. The app has no copy actions, so clipboard clearing doesn't apply.

### Scale (F08, I06)
* The Transactions tab now queries the database (`TxnQuery`):
  * pages of 200 with a `(date, id)` keyset, so equal dates are never skipped or repeated;
  * filters and totals run in SQL; the search is debounced, and results of an obsolete
    search are dropped by a generation counter;
  * no index was added: `index_txn_date` already ends in the rowid.
* Dashboard and Analytics still use the full in-memory ledger. As the review asks, no SQL
  aggregates or caches were added before profiling. `data/Perf` logs unlock, snapshot and page
  timings in debug builds (`adb logcat -s AT-Perf`) so they can be measured at 3,650–36,500 entries.

### Schema v3 (additive only)
*Superseded:* 2 → 3 is now hand-written, and the database is at schema 5 (R13, R17). See §8.

The original plan: `@AutoMigration(2 → 3)` adds:
* tables `valuation`, `finance_config`, `audit_event`;
* columns `account.closedOn`, `txn.occurrenceDate`, `txn.cycleEnd`, `txn.flags` (NOT NULL DEFAULT 0);
* indices `txn(recurringId, occurrenceDate)` UNIQUE and `txn(cycleEnd)`.

No column or table is removed or renamed. Data changes happen afterwards, once, in Java
(`DataUpgrade`), in one transaction, and never change an amount. The build generates `3.json`;
commit it next to `1.json` and `2.json`.

### Tests (I07)
These are written but haven't run. The full current list is in §8.
* `src/test/.../domain/V3RulesTest`:
  * as-of balances (₹20,000 / ₹15,000 / ₹45,000) and a correction of zero;
  * cycle stats exclude planned entries;
  * held money and transfer conservation;
  * the held rule through every path;
  * shape rules;
  * rollover repair (₹5,000 → ₹3,000, repeat = no change; carry mode; card debt; two cycles;
    pre-tracking cycles untouched);
  * valuations (quote stays ₹14,000, cost ₹9,000, gain ₹5,000; deletion; SIP after the quote;
    same-day ordering).
* `src/test/.../data/DataUpgradeTest`: legacy rollover linking, flags, occurrence links only when
  certain, valuations, and a negative value kept.
* `src/androidTest/...`, run on an **emulator** with `connectedDebugAndroidTest`:
  * `RepositoryIntegrationTest` (in-memory Room): deletion guard; closure keeps HDFC at ₹10,000;
    held rejection with nothing written; once-only occurrences; DB-level repair (in-place, same id);
    backup round trip; a legacy negative value restored for review; a specific restore error.
  * `MigrationV2toV3Test`: a real v2 file built from `2.json` is opened by v3; rows, ids and amounts
    survive; the upgrade runs once.

### Release sequencing (I08)
| Version | Scope | Gate before the next |
|---|---|---|
| **v0.3** (this) | Dates/as-of, account closure, dated valuations, verified recovery, closed-cycle repair, central validation, verified backups, privacy controls, paging | Clean build; unit and device tests pass; install over v0.2 on a backed-up phone; restore a v0.2 backup on an emulator |
| v0.4 | Reconciliation against bank statements, undo, more integration tests, profiling numbers | Measured p50/p95 and heap at 3,650–36,500 entries |
| v0.5 | Borrowing (money you owe), splits, goals, card statements | Validator extended first |
| v0.6 | Trackwallet import, SMS detection, richer reminders | Duplicate handling proven on fixtures |
| v0.7 | Spending guidance, forecasts, reports from reliable commitments | |
| v0.8 | Portfolio returns (XIRR) on top of dated valuations | |
| v1.0 | Migration, performance, accessibility and security review | |

Deferred until there's a specific need: AI advice, crypto feeds, live database sync. Rules:
* each phase is tested on a restored copy before rollout;
* a defect disables the new entry point and keeps the data;
* no schema downgrade.


### Second review (V3_CODE_REVIEW.md, R1–R7), fixed statically
* **R1 – held money by date.** `TxnValidator.checkHeld` now checks each affected (person, account)
  pair chronologically: entries are grouped by date and every closing balance, future days included,
  must be ≥ 0. Same day: everything dated that day counts together (entries have no time).
  `negativeHeld` (restore review) uses the same rule, independent of list order.
* **R2 – closed accounts stay settled.**
  * `Repository.reconcileAndApply` and `simulate` refuse, before writing, any recalculated move on
    a closed account. The editor shows the reason (reopen, change, close again), and maintenance
    logs "blocked" instead of writing.
  * `closeAccount` first closes every finished cycle in the same transaction, and refuses while one
    is still waiting for a late salary. A move dated before the closure can therefore never be added
    after it.
  * Closing also verifies every fund **and** every person's held balance is zero.
* **R3 – backups never lose text.**
  * Parsing never truncates: an over-limit value is refused with a reason.
  * The same limits (`MAX_NOTE` 2,000, `MAX_NAME` 200, `MAX_EMOJI` 32) are enforced on input in
    `TxnValidator` and every `Repository` save.
  * `verifyRoundTrip` re-serialises the staged records with the same writer (`toJson`) and requires
    the text to equal the export character for character, besides the summary.
* **R4 – the log holds no financial content.**
  * Every audit detail is content-free: no names, amounts, dates of entries or exception text.
  * `wipeAll` clears `audit_event` in the erase transaction and leaves one content-free marker.
  * The erase dialog and the manual say that external backups and CSVs remain.
* **R5 – pruning only touches owned copies.** Each verified automatic backup's document id is
  recorded in an ownership manifest (`Settings.backupOwned`), scoped to the folder and this
  installation and ordered by a sequence number, not the clock. Pruning deletes only manifest
  entries beyond the limit, oldest first. Unknown files are never touched, and changing folders
  resets the manifest.
* **R6 – stale confirmations.** `markRule`, `skipDue` and `answerNotYet` take the due date the screen
  showed and check it inside the transaction. They return `MarkResult` (RECORDED / ALREADY_RECORDED
  / STALE / MISSING), and the UI reports success only for RECORDED. `removeUnverified` refuses an
  entry confirmed since the screen loaded.
* **R7 – reminders.** `upcomingDays` consumes overdue occurrences and respects `remaining` and
  `endDate`, like posting. Maintenance counts only newly inserted entries as posted.
* **Rechecks:**
  * F01: planned salary entries did shape cycle boundaries, including the current one when the
    expected date was inside the salary window. Superseded by R9 below: only received salary counts.
  * F04: end-of-day semantics. Every flow dated the quote's day is inside the quote (test added).
* **Tests:**
  * `V3RulesTest`: future receipt vs payout today, receipt moved after its payout, date-ordered
    restore check, note limit, all same-day trades, and the planner reporting a closed account's change.
  * `ReminderDaysTest` (R7).
  * Device tests: closed-account repair refused with nothing written, 2,000-character note and
    81-character name round-trip exactly, double confirmation recorded once, erase clears the log.
* **Schema:** commit the build-generated `app/schemas/.../3.json` with this source.

### Follow-up review (V3_REVIEW_R8_R12.md, R8–R12), fixed statically

* **R8 – a blocked correction is never forgotten.**
  * `FinanceConfig.pendingRepairFrom` (nullable) holds the earliest day whose moves still need
    recalculating. When maintenance's repair is refused because it would change a closed account,
    it is saved (earliest wins) in the same transaction as the posted instalments and schedule
    progress.
  * Every run starts from the earliest of the normal start, newly posted dates and the stored day.
    `reconcileAndApply` clears the marker only when its recalculation started on or before it,
    and it always runs inside one transaction with the writes.
  * New moves are now validated before the first write, so a caught refusal can't leave half of
    them written.
  * `reopenAccount` applies the pending correction in the same transaction and returns the changes.
    `closeAccount` includes it before settling, so the balances it settles are final.
  * The Dashboard names the blocking account(s) via `pendingRepair()`, which writes nothing; the
    Dashboard is behind the lock.
  * Restarting cycle tracking (settings change, first run, erase) clears the marker. Backups carry
    it as `settings.pendingRepairFrom`.
* **R9 – cycle policy: received salary only.**
  * `Snapshot.salaryDates(rows, cats, asOf)` and `AppDao.incomeDatesIn(cats, asOf)` keep salary
    dated on or before `asOf` and not `FLAG_UNVERIFIED`.
  * Every calculator uses them: the full snapshot, the lite snapshot used by paged history, the
    repository's planner and repairs, maintenance's first run, and `DataUpgrade`.
  * Planned salary stays in the projected ledger (forecasts) only.
  * Until salary arrives the cycle follows the nominal payday. A salary received within
    `WINDOW_DAYS` moves the boundary retroactively, and the rollover waits at most that long.
  * `confirmTxn` and `confirmAllUnverified` repair from a newly confirmed salary's date, because a
    confirmation can move a boundary.
* **R10 – withdrawals and value.**
  * `Valuation.txnId` links a value entered with a withdrawal ("what's left"; 0 = everything).
    `saveTxn(t, AfterWithdrawal)` replaces it, `saveTxn(t)` keeps it in step with the entry's date
    and holding, and `deleteTxn` removes it (undo). Backups carry the link; dangling links are
    dropped for review.
  * `HoldingValue` reports `unknown` when the last value plus later net flows is negative (a gain
    the app can't infer). The value is then 0 but flagged: the Invest tab and net worth leave it
    out and say they're incomplete, and the Dashboard asks for a value. No negative estimate is
    silently clamped.
  * Realised gain = value + withdrawn − invested, so a full withdrawal gives proceeds − cost.
* **R11 – atomic schedule creation.** `createRuleWithPast(r, pastCount, today)` validates, inserts,
  posts each past occurrence, updates progress and repairs closed cycles in ONE transaction.
  Failures propagate, and nothing is kept. It works on a copy and writes back to the caller's
  object only after the commit, so a retry can't duplicate the schedule or add the past count
  twice. `saveRule` likewise works on a copy.
* **R12 – schedule revisions.**
  * `RecurringRule.revision` (`defaultValue 0`) increments on every edit, on progress (`advance`),
    on deactivation (end, cancel, account closure, exhaustion), but not on "not yet".
  * `markRule`, `skipDue` and `answerNotYet` take the due date AND revision the screen showed.
    A changed revision on the same date returns `MarkResult.CHANGED`; the UI reports it and the
    unlock prompt asks again with fresh details (its key includes the revision).
  * `saveRule` refuses a stale edit (stored revision ≠ the one loaded). Occurrence uniqueness
    still prevents double posting. Backups carry the revision.
* **After the independent static review of this patch:**
  * A blocked correction no longer stops later rollovers. Maintenance and `closeAccount` then
    close finished cycles from the normal start; the marker stays, and the later recalculation
    from it redoes those cycles.
  * `repair` and `simulate` start `WINDOW_DAYS` before the change, so a salary received, confirmed
    or removed just after the last closed cycle also corrects that cycle's end.
  * "Record them" posts exactly the number of past instalments the question listed: "payments left"
    no longer limits the probe, and posting is capped at that count.
  * `cancelRule` and `deleteRule` check the revision too (`CHANGED` / refused).
* **Schema:** at first folded into schema 3; superseded by R13 below (schema 4).
* **Tests:**
  * `ReviewR8R12Test` (JVM): pending-day vs normal start, planned / unconfirmed / outside-window
    salary, no overlapping cycles, full / partial / unknown withdrawals, same-day value and undo.
  * Device tests: blocked correction kept across restart and restore then applied on reopen,
    all-or-nothing schedule creation and retry, edited-schedule confirmation refused, and a full
    withdrawal sets a zero value that deleting the withdrawal undoes.

### Third review (V3_REVIEW_R13_R16.md, R13–R16), fixed statically

* **R13 – two schema-3 layouts, so the database moves to schema 4.**
  * Schema 3 shipped in two layouts: the first v0.3 build's, and the same plus
    `finance_config.pendingRepairFrom`, `recurring.revision` and `valuation.txnId`. The version
    number stayed 3, and neither layout's `3.json` was kept.
  * Database version 4. `@AutoMigration(1→2)` stays. 2→3 is now hand-written
    (`Migrations.V3_BASE`): it rebuilds exactly the first layout the old auto-migration created,
    so no `3.json` is needed.
  * `MIGRATION_3_4` adds each of the three columns only if `PRAGMA table_info` shows it missing.
    Both layouts reach the same schema 4, and values already present are kept.
  * The new columns get no invented history: the dates and the link are nullable, and the revision
    defaults to 0 like the entity. No destructive fallback.
  * The builder uses `.addMigrations(Migrations.ALL)`. Keep the build-generated `4.json`; there is
    no `3.json`.
* **R14 – settings changes don't discard a waiting correction.** Inside the settings transaction,
  `setCycleSettings` first applies `pendingRepairFrom` under the OLD settings. If a closed account
  still blocks it, it throws a `Problem` naming the accounts, and nothing is written. The Settings
  screen shows the message with *Open accounts*.
* **R15 – "value unknown" is stored, not inferred.**
  * "Only part / I don't know" stores a withdrawal-linked `Valuation` flagged `FLAG_VALUE_UNKNOWN`
    (value 0, never displayed as a value). It's distinct from "Everything" (a linked value of 0),
    a known remainder, and legacy rows with no answer.
  * `HoldingValue`: when that marker is the latest valuation, it uses an earlier known value plus
    later flows if that isn't negative, or else the interest estimate. Failing both, the result is
    `unknown` with `unknownSince`: left out of totals, with no gain.
  * Any later valuation clears it, and so does an explicit one on the same day. Backup, edit and
    undo work like any linked value.
* **R16 – same-day order.** *Superseded by R17/R18:* the before/after flags below were replaced by
  explicit positions (`txn.daySeq`).
  * Explicit valuations keep end-of-day meaning and rank last on their day.
  * A withdrawal-linked valuation is a snapshot right after its own withdrawal. On its day it
    covers its withdrawal plus flows flagged `Txn.FLAG_BEFORE_SAME_DAY_VALUE`. Flows flagged
    `FLAG_AFTER_SAME_DAY_VALUE` are not covered. Unflagged flows count as covered if they were
    entered earlier (lower id).
  * The editor asks "Before or after the withdrawal?" when a flow lands on such a day. A new
    withdrawal with other same-day flows sets their order via `AfterWithdrawal.othersBefore`.
  * The flags live in `txn.flags`, so restore and edits keep them. The editor clears them when an
    entry moves to another day, investment or kind.
* **After the independent static review of this patch:**
  * Same-day ranking now uses entry time (`Valuation.createdAt`) between an explicit value and a
    withdrawal's value. A value typed in before a same-day exit no longer outlives it; one added
    afterwards still supersedes it (ties: explicit last).
  * Two withdrawal-linked values on one day follow the stored before/after answer, and each such
    withdrawal is covered by whichever of the two values comes later. (Now by position; see R17.)
* **Tests:**
  * `ReviewR13R16Test` (JVM): unknown remainder vs legacy, clearing it, an earlier sound basis,
    a full exit, reinvesting after an exit, an exit after reinvesting, explicit order beating entry
    order, an end-of-day value superseding without double counting.
  * Device tests: settings refused for each kind of change while blocked, then allowed after reopen.
    Unknown remainder kept through restore and cleared by a value. Same-day order stored by the
    withdrawal and kept through restore.
  * `MigrationV2toV3Test`: v2 → 4, both schema-3 layouts → 4 with values kept (each opened twice),
    and a clean install at schema 4.

### Fourth review (V4_REVIEW_R17_R19.md, R17–R19), fixed statically

* **One cause for R17 and R18:** the R16 flags stored "before / after *a* withdrawal with a value"
  on each entry. A third entry, or deleting one, changed what those answers meant.
* **The replacement is an explicit per-day order.**
  * `txn.daySeq` (schema 5, `DEFAULT 0`, added only if missing by `MIGRATION_4_5`) is an
    investment entry's position among the same investment's entries that day. The order is
    `Txn.DAY_ORDER` = (daySeq, id), so older rows keep the order they were entered in.
  * `Repository.placeInDay` runs inside the save transaction. It inserts or moves only the saved
    entry, at the chosen `Placement` position, and renumbers that day 1…n. Surviving pairs never
    swap. It refuses a `Placement` whose list of other ids no longer matches (stale).
  * Without a placement, an unchanged day keeps its place, and a new or moved entry goes last.
    Scheduled investment postings go last too.
  * Delete removes only the entry and its linked value: nothing else is renumbered or rewritten.
  * `syncValueAfterWithdrawal` no longer writes to other entries. `AfterWithdrawal.othersBefore`
    is gone.
  * The editor lists the day's other entries (#n, kind, amount, note or account) and offers
    first / between / last. It asks for new or moved entries, a withdrawal's new value, and
    entries under legacy review.
  * Legacy: `DataUpgrade.convertLegacyOrder` (data version 4, also run on restore) turns old flags
    into positions using the reading those builds used, clears the flags and marks the day's
    entries `FLAG_REVIEW_LEGACY` for review. The flags are never written again.
* **R19 – `HoldingValue` is now a walk through the timeline in effective order.**
  * Events are ordered by date, then within a day: flows by `DAY_ORDER`, and a withdrawal's value
    right after its withdrawal. An explicit value goes at end of day, or just before a same-day
    withdrawal whose value was entered after it.
  * A withdrawal that takes the running estimate below zero makes it unknown. Deposits after that
    are recorded as cash and cost but can't clear it. Only a later value can: explicit, a known
    remainder, or a full exit at 0.
  * "I don't know what's left" keeps a running estimate only if one is sound at that point.
  * Estimates whose basis stays sound throughout are unchanged.
* **Tests:**
  * `ReviewR17R19Test` (JVM): a withdrawal between purchases, equal amounts, withdrawal first or
    last, undo of a second withdrawal, a deposit after an exhausted estimate, a fresh value then
    later flows, a sound basis kept, a full exit resolving it.
  * `LegacyOrderTest`: flag conversion, run once and idempotent.
  * Updated tests: `ReviewR13R16Test` uses positions instead of flags.
  * Device tests: placement between purchases, stale placement refused with nothing written,
    second withdrawal undone (order, value, cash and valuations restored), moving to another day,
    order kept through restore, R19 through the repository.
  * `MigrationV2toV3Test`: schema 4 → 5 and a clean install at 5.
* **After the independent static review of this patch:**
  * A stale order (`Problem.ORDER`) makes the editor reload the day's entries and ask again,
    instead of refusing every retry.
  * A new or moved investment entry on a day the screen saw as empty is still checked (an empty
    `Placement`).
  * The order picker appears whenever the day has other entries for that investment, including
    plain edits, so an existing order can always be corrected.
  * Backup `FORMAT` is now 4 (it carries `daySeq`), so older builds refuse it rather than drop the
    order.
  * A device test covers a database at data version 3: only the newer data step runs, and nothing
    is flagged twice.
* **Schema:** keep the build-generated `5.json`; there is no `3.json` or `4.json`.

### R20 (boundary), fixed statically

* **Cause.** "Only part withdrawn, I don't know what's left" kept a running estimate whenever one
  was "known". A withdrawal equal to the last value left that estimate at exactly ₹0, so the
  marker didn't trigger, and the holding showed as a known ₹0 (as if fully sold).
* **Fix,** local to `HoldingValue.compute`: the marker now turns the value unknown unless the
  running estimate is **above** zero. A partial withdrawal means something is left, so zero or
  less isn't a sound estimate.
  * The flow rule is unchanged: a withdrawal with no answer becomes unknown only below zero.
  * A confirmed full exit is a linked value of 0, not the marker, so it stays a known ₹0.
  * R19 propagation is untouched: deposits after it can't resolve it.
  * No schema change.
* **Tests:**
  * `ReviewR20Test`: T01–T08 from the report.
  * Device test `partialUnknownEqualToTheLastValueStaysUnknown`: the marker survives restore, and
    undo restores ₹8,000.

---

## 8. Current design (authoritative, after R20)

Everything here was written and checked by reading only. Nothing has been compiled or run.

### Database and upgrades
* **Room schema 5**, SQLCipher-encrypted. Every step only adds; there's never a destructive fallback.

  | From → to | How | Adds |
  |---|---|---|
  | 1 → 2 | `@AutoMigration` (from `1.json`, `2.json`) | person, loan; txn.personId / loanId; recurring.promptedFor |
  | 2 → 3 | `Migrations.MIGRATION_2_3` (hand-written: no `3.json` was kept) | valuation, finance_config, audit_event; account.closedOn; txn.occurrenceDate / cycleEnd / flags; their indices |
  | 3 → 4 | `MIGRATION_3_4`, each column only if missing (two schema-3 layouts exist) | finance_config.pendingRepairFrom, recurring.revision, valuation.txnId |
  | 4 → 5 | `MIGRATION_4_5`, only if missing | txn.daySeq |

* **Data versions** (`DataUpgrade.ensure`, one transaction each, no amount ever changed):
  * 3 = the v0.3 row upgrade: settings into the database, legacy rollovers linked, future rows
    flagged, values carried over.
  * 4 = legacy before/after flags turned into `daySeq`, with the entries marked for review.
  * A database at 3 runs only the step to 4.
* **Schema files:** keep `app/schemas/.../5.json` from the first build. There is no `3.json` or `4.json`.

### Balances, cycles and rollover
* **As-of balances.** Entries dated today or earlier count; later ones are *planned* (forecast
  only). One clock: `AppClock`.
* **Cycles** follow received salary only: dated on or before today, and not an unconfirmed
  automatic posting. A salary within 6 days of the nominal day moves the boundary. The rollover
  waits at most that long.
* **Rollover moves** (`RolloverPlanner`) are recalculated in the same transaction as any write that
  affects a closed cycle. Recalculation starts 6 days before the change, because a salary can move
  a boundary. All new moves are validated before the first write.
* **Closed accounts are never changed silently.**
  * If a correction would change one, user writes are refused.
  * In maintenance, the day the correction must start from is stored (`pendingRepairFrom`) with
    the payments that caused it. Later cycles still close.
  * The correction is applied on reopen and included before closing another account. Changing
    the cycle settings is refused while it's blocked (R14).

### Investments (`domain/HoldingValue`)
* **Cost** comes from flows and **value** from valuations. Gain = value + withdrawn − invested.
* **Effective order:** a timeline sorted by date. Within a day:
  * flows by `Txn.DAY_ORDER` (daySeq, then id);
  * a withdrawal-linked value comes right after its withdrawal;
  * an explicit value comes at end of day, unless it was entered before a same-day withdrawal's
    value, in which case it comes just before that withdrawal.
* **Same-day positions** (`Txn.daySeq`) are set only by `Repository.placeInDay`, inside the save
  transaction:
  * only the saved entry is inserted or moved, and the day is renumbered 1…n;
  * a stale `Placement` is refused with `Problem.ORDER`, and the editor reloads the day and asks again;
  * delete never renumbers.
* **Withdrawal answers** are stored as a valuation linked by `txnId`:
  * **Everything** = 0;
  * **part, known** = the amount;
  * **part, "I don't know"** = a `FLAG_VALUE_UNKNOWN` marker.
* **The walk:** a valuation sets the running value. Flows add to or subtract from it, and the result is an estimate.
  * A withdrawal that takes it **below 0** makes it unknown (R10, R19).
  * A "don't know" marker keeps the estimate only while it's **above 0** (R15, R20).
  * Once unknown, flows can't clear it; only a later valuation can.
  * Unknown is never shown as a number. It's left out of totals, which say they're incomplete, with no gain.

### Schedules
* One entry per occurrence, enforced by a unique index (recurringId, occurrenceDate).
* Automatic postings are `FLAG_UNVERIFIED` until confirmed. Confirming a salary repairs from its
  date.
* `RecurringRule.revision` goes up on every edit, every progress step and every end.
* Mark, skip, not yet and end check the due date **and** the revision the screen showed.
  * They return `MarkResult` (RECORDED / ALREADY_RECORDED / STALE / CHANGED / MISSING).
  * Stale edits and deletes are refused.
* Creating a schedule with past payments (`createRuleWithPast`) is one transaction. It records
  exactly the count the user saw.

### Backups
* **Format 4.** It carries every table and the config row (including `pendingRepairFrom`,
  `revision`, `txnId`, `flags` and `daySeq`).
* **Restore** happens in two stages: `stage` validates (and converts legacy order flags), then
  `apply` writes everything in one transaction.
* **Verification:** every export is checked by decrypting it, staging it and re-serialising it,
  which must match character for character. The file is then read back byte for byte.
* **Pruning** of automatic backups deletes only files in this install's ownership manifest.

### Tests (written, not yet run)
* **JVM:**
  * `DomainTest`, `V3RulesTest`, `DataUpgradeTest`, `ReminderDaysTest`;
  * `ReviewR8R12Test`, `ReviewR13R16Test`, `ReviewR17R19Test`, `ReviewR20Test`;
  * `LegacyOrderTest`.
* **Device, emulator only:**
  * `RepositoryIntegrationTest`: repository rules, schedules, rollover, closure, backups,
    R8–R20 scenarios;
  * `MigrationV2toV3Test`: v2, both schema-3 layouts and schema 4 upgrading to 5; data version
    3 → 4; a clean install.

### Before the first release
1. Build. Commit `5.json`.
2. Run `testDebugUnitTest`.
3. Run `connectedDebugAndroidTest` on an emulator.
4. Take an encrypted backup on the phone, then install over v0.2 with the same signing key.
5. Restore that backup on an emulator and compare.
6. Write down any check that wasn't run.
