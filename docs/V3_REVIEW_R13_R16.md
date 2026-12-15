# Account Tracker | Follow-up review R13–R16

15 December 2026 · Android, Room schema 3 · Follow-up to [R8–R12](V3_REVIEW_R8_R12.md)

## Release decisions

First establish whether anyone used the earlier schema 3 build with persistent data. If so, test the upgrade before distributing an update. Protect pending corrections before enabling more automated writes. Resolve both valuation cases before using portfolio totals for financial reports.

| ID | Priority | User impact | Evidence |
|---|---|---|---|
| R13 | P0 if the earlier v3 database exists | An update may fail to open existing data | Schema comparison and source review. No upgrade reproduced. |
| R14 | P0 | A settings change can discard an outstanding correction | Source trace. No device reproduction. |
| R15 | P1 | An unknown remaining investment appears as ₹0 | Reproduced in the Java valuation calculation |
| R16 | P1 | A later purchase on the same day can disappear from the estimated portfolio | Java result reproduced. Expected result depends on valuation timing. |

P0 means resolve before the affected release or workflow proceeds. P1 means resolve before relying on the affected calculations. The checks below are proposed acceptance tests. The review did not implement any fixes.

## R13 — An earlier v3 database may fail to open after an update

**What can happen.** Someone installs an earlier v3 APK, records financial data and installs the revised APK over it. The new app expects additional columns, but the stored database and the new code both declare version 3. Room may reject the database during verification. This would block access to the records. It does not establish that the records were erased.

**Source evidence.** `data/AppDatabase.java` declares version 3 and migrations from 1 to 2 and 2 to 3. The current model adds the following persisted fields relative to the earlier v3 implementation.

| Entity in data/entity | New field | Purpose |
|---|---|---|
| FinanceConfig | pendingRepairFrom | Earliest unresolved rollover correction |
| RecurringRule | revision | Detect confirmations from outdated screens |
| Valuation | txnId | Link a valuation to the withdrawal that produced it |

The reviewed project contained schema snapshots 1 and 2. The clean build generated the current 3.json in the temporary copy. That file describes the revised model and cannot establish the previous v3 layout. A fresh install also bypasses the upgrade path in question.

**Developer action**

1. Identify which v3 builds actually created databases. Recover the original exported schema or reproduce it from the exact earlier source revision. Preserve the original separately from the revised schema.
2. If the earlier layout was used, increment the database version to 4 and provide a tested migration. Add nullable dates and links without fabricating history. Initialize existing schedule revisions consistently with the entity default.
3. If both layouts have already been used under version 3, handle both starting layouts. Inspect the existing columns before adding them and preserve values already present. Validate the final schema against the exported v4 model.
4. If no earlier v3 database needs support, freeze and retain the final v3 snapshot before further schema changes. Never use destructive fallback to resolve a mismatch.

**Acceptance checks**

- [ ] Use synthetic populated fixtures for every deployed layout. Upgrade in place, reopen twice and verify account balances, row IDs, loan links, schedules and valuations.
- [ ] Preserve existing pending dates, revisions and withdrawal links where already populated. Confirm safe defaults on older layouts.
- [ ] Verify the complete v2 upgrade path and a clean installation. Retain the generated schema and migration test evidence.

## R14 — Changing cycle settings can discard a pending correction

**Example.** November originally moved ₹1,000 to Savings. A late ₹400 expense means the correct amount is ₹600. A closed account blocks the repair, so maintenance records the earliest affected date. Before reopening the account, the user changes payday from the 1st to the 5th. The saved date disappears and the original ₹1,000 move can remain in history.

**Cause.** `data/Repository.java` lines 92–104 reset `lastClosedEnd`, `rolloverFrom` and `pendingRepairFrom` together when the cycle configuration changes. The settings screen explains that earlier cycles will be frozen. It does not distinguish a completed cycle from one awaiting correction. The reopen path at lines 895–902 relies on the saved marker.

**Recommended fix.** Check for a pending correction inside the same Room transaction that writes the settings. Resolve it under the old policy first. If a closed account still blocks the repair, leave all settings and progress unchanged. Show the affected date and account names to the authenticated user, with a route to reopen those accounts. Replaying the old correction under a new payday could assign entries to different periods.

**Acceptance checks**

- [ ] Repeat the example for payday, salary-driven mode and rollover mode changes. A blocked change preserves the previous configuration, marker and transfer.
- [ ] Restart while blocked. Reopen the account and confirm one net ₹600 rollover. Retry the settings change and verify it now succeeds.
- [ ] Simulate interruption before commit. The database must retain either the intact old state or the completed correction and new configuration.

## R15 — A partial withdrawal can look like a complete exit

**Example.** The original investment costs ₹8,000. Its actual value grows to ₹15,000, but no valuation is entered. The user withdraws ₹10,000 and chooses “Only part” followed by “I don't know.” The actual remaining position is worth ₹5,000. The app has insufficient information to calculate that amount.

| Result | Expected | Independent Java result |
|---|---|---|
| Remaining value | Unknown | ₹0 |
| Unknown flag | True | False |

**Cause.** `ui/EditTransactionActivity.java` line 529 passes `AfterWithdrawal.partial(null)`. In `data/Repository.java`, `syncValueAfterWithdrawal` writes no linked valuation for that choice. With no previous mark or interest estimate, `domain/HoldingValue.java` line 120 uses the greater of zero and invested money minus withdrawals. The calculation cannot distinguish an unresolved partial withdrawal from a closed position.

**Recommended fix.** Preserve the user's explicit partial-with-unknown-value choice in durable transaction data. Keep it distinct from a confirmed exit, a known remaining value and legacy records with no recorded choice. When no defensible estimate exists, show “Value unknown,” identify incomplete portfolio totals and suppress unsupported gains. Clear the uncertainty when a reliable later valuation becomes available. Include the new state in migration, backup, edit and undo behavior.

**Acceptance checks**

- [ ] The example credits cash by ₹10,000 exactly once, leaves the holding open and marks its value unknown. The UI must not claim that ₹5,000 is known.
- [ ] Enter ₹5,000 as the remaining value and verify that the holding reappears in totals. Restore a backup taken before and after that update.
- [ ] Repeat with “Everything.” Expect a confirmed ₹0 position and ₹2,000 gain on ₹8,000 cost, assuming no fees or other flows.

## R16 — A same-day reinvestment can be omitted

**Example.** A position originally cost ₹8,000. At 11 AM the user redeems the entire position for ₹10,000 and records a linked zero valuation. At 3 PM the user reinvests ₹3,000 in the same holding.

| Measure | If the zero mark describes the 11 AM exit | Independent Java result |
|---|---:|---:|
| Remaining estimated position | ₹3,000 | ₹0 |
| Overall gain before fees | ₹2,000 | −₹1,000 |

**Cause.** `domain/HoldingValue.java` lines 83 and 99 select the latest dated mark, then include only flows on strictly later dates. The linked zero mark therefore covers the afternoon purchase. The gain calculation includes the purchase in cumulative cost but omits its value. The Java fixture supplied both events on the same date. The times illustrate the intended sequence. The current calculator cannot distinguish those times.

**Decision and proposed fix.** The existing calculation follows its documented end-of-day convention. Keep that convention for explicit end-of-day valuations. Treat a withdrawal-linked valuation as a snapshot immediately after its own transaction. Use a stable effective sequence within each holding and business date. Preserve it through import, edits and restore. A database ID by itself may reflect entry order instead of the actual order of backdated events.

**Acceptance checks**

- [ ] Sell the entire position, then reinvest ₹3,000 on the same date. Expect ₹3,000 remaining and ₹2,000 overall gain. Reverse the order and verify that a subsequent full exit leaves zero.
- [ ] Add an explicit end-of-day mark. It must supersede earlier activity without counting the purchase twice.
- [ ] Repeat after restore, undo and a backdated edit. Preserve the same effective order and check both position value and gain.

## Verification record

The figures below come from the preceding review. No additional tests were run to prepare this document.

| Check | Result |
|---|---|
| Debug APK | Compiled successfully |
| JVM tests | 51 passed, zero failed. DomainTest 13, V3RulesTest 21, DataUpgradeTest 3, ReminderDaysTest 4, ReviewR8R12Test 10. |
| Independent Java checks | Six passed. R15 and R16 produced the two discrepancies described above. |
| Application-only lint | Zero errors and 60 warnings in a temporary copy excluding instrumentation sources and dependencies |
| Full lint | Incomplete. The report step failed with an internal invalid-arguments error. |
| Android instrumentation | 17 tests not executed. No device-level migration or full UI result is claimed. |

The six passing independent checks covered a pending correction from ₹1,000 to ₹600, replay without duplicate changes, schedule revision copying, an unknown value after exceeding a prior mark, profit on a full exit and selection of the latest explicit mark.

### Lint follow-up

| Warning | Count | Review focus |
|---|---:|---|
| SetTextI18n | 26 | Format dynamic text with localized resources |
| ApplySharedPref | 8 | Check for blocking writes and retain required durability guarantees |
| UnusedResources | 7 | Verify references before removing resources |
| DrawAllocation | 5 | Avoid repeated allocation during chart drawing |
| HardcodedText | 5 | Move visible strings to resources |
| InflateParams | 3 | Verify parent layout parameters |
| Overdraw | 3 | Check redundant rendering |
| AlwaysShowAction | 1 | Verify toolbar behavior on narrow screens |
| DefaultLocale | 1 | Choose the intended locale explicitly |
| ObsoleteSdkInt | 1 | Check whether the compatibility branch remains necessary |

Source paths are relative to `app/src/main/java/com/kshitij/accounttracker/`. Line numbers refer to the reviewed revision.
