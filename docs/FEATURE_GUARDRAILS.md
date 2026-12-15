# Account Tracker | Implementation checks for new features

15 December 2026 · Schema 3 baseline (current code: schema 5, backup format 4, after R20) · Companion to 03_New_features.docx

> **Status note (added after R20).** Several checks below are already met by the current code. See
> `DESIGN.md` §8.
> * Stale actions carry a due date and revision (schedules).
> * Same-day investment order is explicit (`txn.daySeq`).
> * Dated valuations stay independent of flows, and an estimate becomes "unknown" when it can't be
>   supported.
> * Restores are compared field by field.
>
> New features must still follow every row.

Use the applicable rows as acceptance tests in each feature PR. The items below are proposed engineering requirements. They do not imply that these features are implemented.

## Before writing a new transaction type

1. **Define the accounting effect.** Specify signed paise changes for both accounts, funds, ownership, receivables, liabilities, income, spending and investment basis. For example, a card payment decreases cash and debt equally. Counting that payment as an expense charges the user twice. Use checked integer arithmetic and explicit rounding. Reject overflow before writing.
2. **Define the date and status.** Keep due date, actual posting date, creation time and verification distinct. Use AppClock and a single as-of date throughout the calculation. Currently unverified auto-posts affect balances. Show provisional totals explicitly and decide which statuses each new metric includes. Never count both an expectation and its matching payment.
3. **Validate the resulting history.** Apply the old and new effects together, including transfers, deletions and changes of person. Check balances at each affected date, then simulate dependent rollovers and account closures. A final total alone can hide a negative earlier balance or a closed account with offsetting funds.
4. **Make retries safe.** Give a user action a stable ID and expected record revision or due date. Within one Room transaction check those preconditions, validate, write all legs, update progress and record the outcome. Return the original result on retry or report stale state. Never advance a schedule or display success for a rejected write.
5. **Specify correction behavior.** Preview dependent changes and recheck the same revision at commit. Keep linked reversals for settled items, reopen affected reconciliations, invalidate derived reports and preserve independent marks. This prevents a history edit from silently changing an unrelated period.
6. **Design recovery with the schema.** Export the Room schema, write migrations, version the backup and preserve existing IDs. Compare normalized field values, links, ordering where meaningful, flags, dates and settings after a restore into a clean database. Row counts and amount sums cannot detect swapped references or shortened notes. Keep the previous verified copy until read-back passes.

## Feature acceptance matrix

| Feature | Constraint and reason | Minimum regression case |
|---|---|---|
| N01 Safe to spend | Deduct each outstanding Monthly commitment once. Exclude held money and amounts already funded elsewhere. | ₹15,000 less ₹9,000 commitments and buffer over 12 days gives ₹500/day. Paying the included ₹5,000 rent leaves the allowance unchanged. Handle zero days. |
| N02 Reconciliation | Match by account, cutoff and stable statement identity. A balance adjustment can hide a missing debit. | Reconcile ₹14,500 to ₹13,800 with one ₹700 debit. Import again, then edit that debit. Expect no duplicate and a reopened checkpoint. |
| N03 Borrowing | Split principal from interest and distinguish custody from debt. Otherwise proceeds inflate income. | Borrow ₹5,000 and pay ₹1,100 including ₹100 interest. Expect ₹4,000 debt and ₹100 expense. |
| N04 Splits | Write one bank payment and linked personal and receivable shares. Allocate residual paise deterministically. | Split ₹100 three ways into 3,334, 3,333 and 3,333 paise. A reimbursement reduces the relevant receivable only. Reject an unlinked reversal after settlement. |
| N05 Goals | Treat earmarks as allocations within Savings. Adding them to assets would inflate wealth. | Allocate ₹74,000 of ₹80,000. Show ₹6,000 free. A ₹7,000 withdrawal requires explicit shortfall handling. |
| N06 Forecasting | Run read-only scenarios from a dated snapshot. Match posted occurrences before projecting. | ₹30,000 less a hypothetical ₹25,000 purchase and ₹8,000 rent gives a ₹3,000 shortfall. Closing the scenario leaves all records unchanged. |
| N07 Import | Stage and preview before committing. Prefer stable external references, review ambiguous matches and retain batch provenance. Keep message access optional and parsing local. | A CSV and notification for one debit produce one entry. Two equal purchases with distinct references survive. Retry after interruption and reverse only unchanged batch rows. |
| N08 Investments | Keep dated marks independent of flows. Define whether a same-day quote includes later trades. Suppress misleading returns when cash flows lack a meaningful solution. | Buy 100 units at ₹10, sell 40 at ₹12, mark 60 at ₹13. With no fees expect ₹80 realised, ₹180 unrealised and ₹780 value. Editing acquisition cost preserves the mark. |
| N09 Cards | Track billed and unbilled purchases separately. Link payments and EMI principal to prior debt to prevent double spending. | Bill ₹3,000, spend another ₹1,000 and pay ₹3,000. Expect ₹1,000 debt and ₹4,000 purchase expense. Test a later refund. |
| N10 Undo | Persist revisions and inverse changes atomically. Guard against stale edits so undo cannot overwrite a later settlement. | Change ₹500 to ₹750, undo twice using the same request ID. Expect ₹500 and one reversal. Inject a failure before commit. |
| N11 Analytics | Use shared balance definitions, explicit denominators and matched comparison windows. Exclude transfers from income and expense. | ₹20,000 earned and ₹12,000 spent gives 40% savings. Zero earnings produces an unavailable ratio. Drill-down totals must match. |
| N12 Cycle reports | Generate from final boundaries and track revisions. A late salary or correction can move expenses between periods. | Add a ₹500 historical expense. Rebuild affected periods once and reconcile merchant, category and daily totals to the revised ledger. |

## Before merging

- [ ] Add a failing test for the feature's main accounting risk, then run the same fixture through UI, repository, import and restore where applicable. Include future dates, month-end, leap day, repeated taps, process restart and a stale confirmation.
- [ ] Run testDebugUnitTest, lintDebug, assembleDebug and assembleRelease. Run connectedDebugAndroidTest on an isolated device or emulator with synthetic data. Check populated v1 and v2 upgrades, the current schema and an encrypted backup restored into a fresh installation.
- [ ] Test interrupted writes, revoked backup access and wrong passwords. Verify retention cannot remove another installation's files. Keep financial data out of notifications and logs. Recheck authentication after backgrounding sensitive flows.
- [ ] Test 501 same-date entries and 36,500 mixed entries. Compare paged IDs and aggregate totals with the reference ledger. Record device, peak heap and p95 load time against the previous build.
- [ ] Attach test evidence, schema and backup changes, limitations and rollback steps. Rollback must preserve newer records. Block release on unexplained differences, lost data or duplicate postings.
