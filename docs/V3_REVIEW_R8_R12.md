# Account Tracker | Follow-up review R8–R12

15 December 2026 · Schema 3 · Companion to [the first schema 3 review](V3_CODE_REVIEW.md)

**Release recommendation.** Address R8 and R11 before adding imports or expanding automation. Both can leave saved records inconsistent after an operation fails. Decide how salary dates and investment redemptions should work before relying on them for forecasts or portfolio reports.

| ID | What the user could experience | Priority | Evidence from the review |
|---|---|---|---|
| R8 | Reopening an account does not trigger a forgotten correction | P0 | Java planner test and source inspection |
| R9 | Entering an expected salary changes the current reporting period | P1 decision | Java cycle calculation |
| R10 | A profitable withdrawal leaves a negative investment estimate | P1 | Java valuation calculation |
| R11 | Creating a schedule fails but the schedule still exists | P0 | Source inspection |
| R12 | An old confirmation can use a newly edited account | P2 | Source inspection of a possible stale-screen sequence |

P0 means fix before extending financial automation. P1 means settle the behavior before building dependent features. P2 means harden the workflow before adding more ways to edit schedules.

## R8 — The app can forget a pending rollover correction

**Example.** Account A has ₹1,000 left in November. The app moves it from Monthly to Savings. You close A and move its money to B. Later, an automatic payment of ₹400 posts to B with a November date. Because the rollover uses the combined Monthly balance, the November transfer should now be ₹600. The app correctly protects closed account A, but reopening it may leave the original ₹1,000 transfer unchanged.

**Why it happens.** Maintenance posts the payment and advances its schedule. It remembers the earliest affected date only for that run. When the closed-account guard rejects the repair, maintenance catches the error and can commit the payment and schedule progress. On the next unlock there may be no new payment to identify November. Reopening A changes its status without restoring the missing repair date.

**Evidence.** An independent Java test found the ₹400 adjustment when reconciliation began in November. Starting again on 1 December missed it. The full unlock and reopen sequence was traced in source, not executed on Android.

**Proposed fix.** Store the earliest outstanding date as a nullable `pendingRepairFrom` in `FinanceConfig`. On a blocked repair, commit that date with the posted payment and schedule progress. On every maintenance run, use the earliest of the normal start, newly affected date and pending date. Clear the marker only when the affected range has been reconciled successfully in the same transaction. Preserve it through migration and backup restoration. Tell the user which account is blocking the correction in the authenticated UI.

**Regression checks**

- [ ] Reproduce the example, restart the app and reopen A. The November sweep becomes ₹600 and the ₹400 payment appears once.
- [ ] Block two corrections in different months. Retain the earlier date across restart and backup restoration.
- [ ] Interrupt the repair before commit. The marker remains. After a successful retry, another unlock changes nothing.
- [ ] Check individual fund balances before closing A again. A zero account total can conceal offsetting fund balances.

**Code to inspect** — `data/MaintenanceRunner.java` lines 56–57, 78–96 and 129–137. `data/Repository.java` lines 255, 293–300 and 712–719. `domain/RolloverPlanner.java` method `reconcile`.

## R9 — Expected salary can change the current cycle

**Example.** Today is 2 December. Your usual salary date is the 1st. You enter an expected salary for 4 December. The Java calculator returned the following start dates for the same reporting day.

| Salary records supplied | Cycle containing 2 December starts on |
|---|---|
| No December salary entry | 1 December |
| Expected salary dated 4 December | 1 November |

**Why it happens.** The current cash ledger filters out future entries. The salary calculator still receives future salary dates and treats dates inside the salary window as evidence of when a cycle starts. A planned receipt can therefore move expenses between reporting periods before the cash arrives.

**Decision required.** Should the current cycle follow the nominal payday until a receipt is confirmed, or continue the previous cycle while salary is late? Both can be valid. Under the second policy, waiting should depend on an explicit late-salary rule with a defined cutoff, even when the user has entered no forecast.

**Recommended default.** Use confirmed receipts effective through the reporting date for actual reports and rollover decisions. Keep expected dates for forecasts. Define whether unverified automatic salary entries qualify. Apply one policy to the full snapshot, paged history, rollover planner and historical repairs so screens agree.

**Regression checks**

- [ ] Under the recommended default, adding or cancelling a planned 4 December salary changes only the forecast on 2 December.
- [ ] Confirm the salary on 4 December. Check the prior cycle end, new cycle start and spending totals together. No date belongs to two cycles.
- [ ] Test a missing salary, an unverified posting and a salary arriving outside the configured window. Confirm that all views use the chosen policy.

**Code to inspect** — `data/Snapshot.java` lines 136 and 167, `data/Repository.java` line 229, `data/MaintenanceRunner.java` line 113 and `domain/CycleCalculator.java` methods `effectiveStart` and `startConfirmed`.

## R10 — A profitable withdrawal can produce a negative estimate

**Example.** You invested ₹8,000. The latest saved valuation is also ₹8,000. The investment grows to ₹10,000 and you redeem it in full without refreshing the valuation. The Java calculation returned −₹2,000 for the remaining position. With no fees or other cash flows, the correct result is ₹0 remaining and ₹2,000 realised profit.

**Why it happens.** The estimator subtracts later redemptions from the last valuation. It cannot infer how many units remain or how much the market moved. The saved valuation remains intact, but the derived negative estimate can reduce displayed net worth. A last valuation alone does not establish acquisition cost or profit.

**Proposed fix.** Ask whether the redemption is full or partial. For a confirmed full redemption, record a dated closing value of zero, preserve the earlier mark and calculate gain from the redeemed cost basis and net proceeds. For a partial redemption that exceeds the old estimate, request a remaining valuation or mark it unknown and disclose the incomplete portfolio total. Do not silently replace every negative estimate with zero.

**Regression checks**

- [ ] With the example above, cash increases by ₹10,000 once, remaining value is ₹0 and realised profit is ₹2,000. The original valuation remains available in history.
- [ ] Repeat with an acquisition cost of ₹6,000 and the same ₹8,000 valuation. Profit is ₹4,000 before fees.
- [ ] For a partial withdrawal, preserve remaining units and require a reliable value or display an explicit unknown estimate. Test same-day activity and undo.

**Code to inspect** — `domain/HoldingValue.java` line 93, `data/Snapshot.java` line 388 and the redemption checks in `domain/TxnValidator.java`.

## R11 — A failed setup can leave a saved schedule

**Example.** You create a ₹2,000 monthly SIP and choose to record six past instalments. If posting the ₹12,000 history fails, the app can still retain the schedule. Retrying from a new form could create a second schedule. Later maintenance could process the first one unexpectedly.

**Why it happens.** The editor calls `saveRule` and then `recordDue`. Each repository operation commits separately. A failure in the second transaction cannot undo the first. This is a source-level finding. A device failure was not injected.

**Proposed fix.** Add one repository operation for creating a rule with historical payments. Validate the rule, insert it, post the approved occurrences, update the remaining count and next date, and reconcile affected periods inside one outer Room transaction. Propagate failures so the whole operation rolls back. Restore the in-memory rule ID and progress after rollback or work on a copy. Return success only after commit.

**Regression checks**

- [ ] Fail the fourth of six payments and separately fail rollover reconciliation. In both cases expect no new rule, no payments and no changed cycle progress.
- [ ] Retry after failure. Expect exactly one schedule, six entries totalling ₹12,000 and the correct next due date and remaining count.
- [ ] Confirm that choosing to skip past payments still creates only the intended future schedule.

**Code to inspect** — `ui/EditRecurringActivity.java` lines 335–343 and `data/Repository.java` methods `saveRule` and `recordDue`.

## R12 — An old confirmation can act on an edited schedule

**Example.** A confirmation screen shows ₹500 from SBI due 20 December. Before it is submitted, the schedule changes to ₹1,500 from HDFC with the same due date. The earlier screen can still pass the date check. Its ₹500 amount could then be posted against HDFC.

**Why it happens.** The existing expected-date check protects against a schedule that has advanced. A matching date does not prove that the account, amount or payment type still matches the version the user saw. This is a potential stale-screen sequence identified in source. Its frequency in normal use is unknown.

**Proposed fix.** Give each rule a revision number. Capture the revision and due date when displaying the action. Check both inside the write transaction before recording, skipping or deferring payment. Increment the revision on edits and progress changes. On mismatch, refresh the details and require a new decision. Keep occurrence uniqueness to prevent duplicate posting. Include the revision in schema migration and backup tests.

**Regression checks**

- [ ] Change the account or amount while preserving the date. The old confirmation must write nothing and display refreshed details.
- [ ] Confirm the refreshed schedule once. A repeated submission must not record the next instalment or decrement the remaining count twice.
- [ ] Repeat for skip, defer, pause and deletion. Reject stale actions without a success message.

**Code to inspect** — `data/Repository.java` lines 903–940, `ui/ScheduleActions.java` and `data/entity/RecurringRule.java`.

## Verification baseline

The preceding review compiled the debug APK and passed 41 JVM unit tests. Independent Java probes covered the R8 planner behavior, R9 cycle selection and R10 estimated value. Full Android lint was blocked by uncached AndroidX test dependencies. Device integration tests were not executed. The checkboxes above are proposed regression tests. They do not indicate completed fixes or passing tests.

Source references are relative to `app/src/main/java/com/kshitij/accounttracker/` and refer to the reviewed revision. Use method names if subsequent edits move the lines.
