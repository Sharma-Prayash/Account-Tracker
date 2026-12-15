# Account Tracker | Schema 3 code review

15 December 2026 · Review of the working tree, before the planned feature work. Paths below are relative to app/src/main/java/com/kshitij/accounttracker. Line numbers refer to this review. No production fixes applied.

## Decision

Resolve R1–R5 before entrusting this build with the only copy of financial records. R1 and R2 were reproduced against freshly compiled Java domain classes using temporary fixtures. The other findings follow from tracing the listed source paths. The examples are regression recipes, not results of Android UI tests.

### R1 · High · A future receipt can fund a payout today

**Evidence.** domain/TxnValidator.java 193–221 sums every date for each person and account. data/Repository.java 197–215 passes all rows for the people involved. data/Snapshot.java excludes future entries from the current ledger. The validation and the displayed balance therefore answer different questions.

**Reproduction.** On 15 December enter a ₹600 HOLD_IN for the 16th and a ₹400 HOLD_OUT for the 15th for the same person and account. checkHeld accepted the payout. Ledger through the 15th returned −40,000 paise. A positive final balance of ₹200 hides the deficit.

**Patch and test.** Simulate removal of the old entry and insertion of its replacement. For every affected person–account pair, group by business date and check chronological closing balances, including future dates. Define same-day ordering if intraday settlement matters. Use the same check on staged restores, flagging legacy exceptions for review. Test moving a receipt later, changing the person and deleting a receipt. The invalid write must leave the database unchanged.

### R2 · High · Rollover repair can change funds in a closed account

**Evidence.** data/Repository.java 232–276 includes all accounts in the planner and applies history changes without revisiting later closure transfers. domain/RolloverPlanner.java 119 distributes a global net amount by account. Direct edits to closed accounts are guarded, but an edit on another account reaches this path.

**Reproduction.** Give A ₹1,000 Monthly on 30 November and sweep it to Savings. Close A on 2 December by transferring ₹1,000 Savings to B. Add a ₹400 expense on B dated 30 November. The planner reduces A’s sweep to ₹600. Applying that change to the fixture left A at ₹400 Monthly and −₹400 Savings. Its total is still zero, so a total-only assertion misses the fault.

**Patch and test.** Simulate all changes before commit. Reject affected repairs with a reopen-and-resettle explanation until closure transfers have durable links and can be replayed safely. Require zero in every closed fund and every held-person balance. Never simply exclude closed accounts from historical calculations. Repeat the test with a delayed first sweep after closure and verify a second repair is a no-op.

### R3 · High · Verified backup can lose text

**Evidence.** ui/EditTransactionActivity.java 395 saves the note. data/BackupManager.java 673 and 793–801 silently truncate it to 1,000 characters during staging. Summary.equals at 56–67 and verifyRoundTrip at 778–788 compare counts and two monetary sums. The byte read-back in data/AutoBackup.java verifies storage, not the reconstructed records.

**Patch and test.** Save a note with 1,000 characters followed by a unique suffix, export, stage and restore into an empty database. Compare the entire note. Repeat for an 81-character account name. Preserve existing values without silent shortening, or reject before promotion with an actionable error. Compare normalized records including links, dates, text, flags and configuration. Validate new size limits at input and keep the last verified backup on failure.

### R4 · High · Erasing financial data leaves financial details in the log

**Evidence.** data/Repository.java 264–273 and 638–648 log amounts and account names. wipeAll at 976–992 leaves audit_event intact. ui/SecurityLogActivity.java 45 displays the detail. ui/SettingsActivity.java reports that all data was erased.

**Patch and test.** On a disposable database, trigger a rollover repair and close a distinctively named account. Erase and reopen the security log. Clear prior audit records inside the erase transaction and retain at most a disclosed, content-free reset marker. Check raw rows and the UI for former names and amounts. Explicitly tell users that independent external backups persist. Avoid recording raw exception text or financial details in future security events.

### R5 · High · Retention can delete another installation’s backups

**Evidence.** data/AutoBackup.java 44, 139 and 163–178 use a timestamp filename pattern to identify deletion candidates. Every matching file in a selected folder participates, regardless of which installation created it. A shared folder or reinstall can mix unrelated histories.

**Patch and test.** Keep an ownership manifest of successful document IDs scoped to the folder and installation. Only prune known, verified, owned copies. Leave unrecognized older files untouched. With retention set to two, prepare two owned files and one older foreign file matching the pattern. Create a third owned copy. Only the oldest owned copy may be deleted. Test clock rollback and failed read-back as well.

### R6 · Medium · A stale confirmation can settle the next instalment

**Evidence.** ui/ScheduleActions.java 133–157 shows a particular due date but sends only rule ID, amount and actual date. data/Repository.java 821–858 rereads the current nextDue. Two submissions for the same screen can target different occurrences. The unique occurrence index cannot detect this. A missing or inactive rule can also return without writing while the UI reports success.

**Patch and test.** Pass expected due date and revision to mark, pay and skip. Check inside the transaction. Return an explicit recorded, duplicate, stale or missing result. Only show success for a committed write. Send the same January confirmation twice. Expect one January entry, February still due and remaining reduced once. Also guard removeUnverified at 405–411 against a row already confirmed since the screen loaded.

### R7 · Medium · Reminder dates exceed the remaining payments

**Evidence.** data/MaintenanceRunner.java 129–148 advances dates until the horizon or end date without using remaining. domain/Recurrence.dueUpTo already respects the count. In maintenance lines 78–89 a duplicate ignored by Repository.post is also counted as a new post.

**Patch and test.** Generate reminder dates through the same recurrence function as posting, consuming overdue occurrences before filtering for future dates. Count only newly inserted entries. For a weekly rule starting tomorrow with one payment left, expect exactly one candidate. Test zero remaining, an end date, an overdue occurrence and a duplicate retry.

## Recheck of the original eight findings

| Earlier finding | Current assessment |
|---|---|
| F01 Future entries | Current ledger now filters future rows. R1 remains. Salary-driven calculations still use all salary dates, so explicitly test whether planned salary should shift the current cycle. |
| F02 Account deletion | Repository now refuses deletion with entries or rules. Separate closure exists. Test R2 before relying on the per-fund zero invariant. |
| F03 Backup rejection | Negative legacy marks have a review path. R3 and R5 concern separate recovery risks. |
| F04 Valuation coupling | Dated valuations separate marks from flows. HoldingValue.compute counts only flows strictly after a mark date. Document end-of-day semantics and test a second trade on that date. |
| F05 Atomic restore | Financial configuration and records now commit together. Test process death and preference mirroring on device. |
| F06 Historical repair | Planner and repair paths exist. Add cross-account closure regression R2. |
| F07 Unlock dependency | Generic reminders were added. Posting still runs during maintenance. R6 and R7 affect confirmation and scheduling. |
| F08 Scale | Transaction list uses lookup-only loading and paging. Full snapshots still read all entries. No device performance measurements were made. |

## Build and migration evidence

assembleDebug succeeded in the isolated copy using a temporary Android user directory for debug signing. No production signing configuration was changed.

Fresh offline Gradle testDebugUnitTest passed 32 tests in a temporary project copy, including 13 DomainTest, 16 V3RulesTest and 3 DataUpgradeTest cases. The two additional domain probes above are separate from that count. Android instrumentation could not be assembled because the offline cache lacks AndroidX test dependencies including runner 1.6.2 and ext:junit 1.2.1. No device migration, UI or encrypted-storage run is claimed.

The working tree has Room schema snapshots 1 and 2 only, while AppDatabase declares version 3. Generate and retain the compiler-produced 3.json from the exact release source before the next schema change. Compare it to the expected tables, defaults and unique occurrence index. Verify a populated v2 upgrade on device. Missing 3.json is a future migration and reproducibility gap, not evidence that the current v2-to-v3 upgrade failed.
