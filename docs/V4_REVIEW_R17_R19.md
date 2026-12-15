# Account Tracker | Investment corrections R17–R19

15 December 2026 · Schema 4 baseline · Follow-up to [R13–R16](V3_REVIEW_R13_R16.md)

## Scope and evidence

Close the investment defects without adding portfolio features. R17 and R18 share one cause. A transaction's position is stored relative to an unspecified withdrawal, so entering another withdrawal can change what an earlier answer means. R19 concerns whether a balance can be estimated at all.

The preceding review passed 62 JVM tests. Independent Java probes reproduced the calculations below. For R17 and R18 the probes simulated the flags written by the editor and repository. They did not exercise the Android UI or a live Room database. Amounts are in rupees for readability. Tests should assert integer paise.

## R17 · High · A withdrawal between two purchases

An investor starts with ₹8,000 invested, adds ₹1,000 at 10 AM, withdraws everything for ₹10,000 at noon and invests ₹3,000 at 3 PM. The user enters both purchases before entering the withdrawal.

| Order selected for the purchases | Calculated remaining value | Explanation |
|---|---:|---|
| Both before the withdrawal | ₹0 | The zero valuation absorbs the later purchase. |
| Both after the withdrawal | ₹4,000 | The earlier purchase is counted again. |
| ₹1,000 before and ₹3,000 after | ₹3,000 | Only the later purchase belongs to the reopened position. |

The third case is correct but the reviewed dialog offers only the first two choices. See `ui/EditTransactionActivity.java`, the same-day order dialog, and `data/Repository.java`, `syncValueAfterWithdrawal`.

**Required behavior.** Show the other transactions for that holding and business date in their effective order. Let the user place a withdrawal before, between or after them. Distinguish equal amounts with stable identifiers or descriptive labels. A withdrawal-linked valuation covers exactly the activity through that withdrawal. Keep explicit end-of-day valuations distinct.

## R18 · High · Undo changes the value of surviving transactions

Start with the correct R17 order. Withdraw another ₹500 and record ₹2,500 remaining. Deleting this second withdrawal should restore ₹3,000. The earlier probe returned ₹0 because saving the second withdrawal had marked every other transaction as occurring before it. Removing its valuation did not restore the earlier ordering.

See `data/Repository.java`, `deleteTxn` and `syncValueAfterWithdrawal`, and `domain/HoldingValue.java`, `coveredBy`. The remaining cash flows are unchanged, yet their interpretation changes.

**Required behavior.** Preserve a deterministic order per holding and date. Insert or move the selected transaction without reversing any surviving pair. Delete only its linked valuation and its own position. Commit order changes, the transaction and its valuation together. Reject stale ordering decisions if the underlying list has changed. Preserve the order across restart and backup restoration. Surface ambiguous legacy histories for review because overwritten answers cannot always be reconstructed.

## R19 · High · A deposit makes an unknown value appear known

| Event | What the tracker can establish |
|---|---|
| Previous market valuation of ₹8,000 | A known historical value |
| Partial withdrawal of ₹10,000 with no remaining valuation | The old estimate is exhausted. The remaining value is unknown. |
| Additional deposit of ₹3,000 the next day | The deposit is known. The remaining portfolio value is still unknown. |
| User supplies a fresh valuation of ₹8,000 | The position can be valued again from this point. |

The reviewed `domain/HoldingValue.java` method `compute` adds every subsequent flow to the earlier valuation. ₹8,000 − ₹10,000 + ₹3,000 gives ₹1,000. The positive final result hides the earlier point at which the estimate became unreliable. In the example, if the investment was actually worth ₹15,000 immediately before withdrawal and prices stayed flat, the real remaining value would be ₹8,000. The app cannot infer that figure.

**Required behavior.** Evaluate flows in effective order. Once a withdrawal invalidates the estimate, ordinary deposits cannot make it reliable again. Keep recording cash movements. Exclude the unresolved value from totals with a visible explanation and suppress unsupported gains. A reliable later valuation, confirmed full exit or correction of the original event may resolve the uncertainty. Preserve existing estimates when the original basis remains sound throughout.

## Closure checklist

- [ ] Enter the R17 sequence out of order. Expect ₹3,000 remaining and ₹1,000 total gain before fees. Repeat with equal purchase amounts and with the withdrawal first and last.
- [ ] Add and undo the second R18 withdrawal. Verify ₹3,000, the previous order, the original valuation and the corresponding bank balance. Repeat after reopening the app.
- [ ] Move the second withdrawal to another date or holding. Verify both histories. Cancel or interrupt an edit and verify no partial changes.
- [ ] Reproduce R19. Confirm later deposits cannot clear the unknown flag, then supply a fresh valuation and verify only subsequent flows change it.
- [ ] Restore a backup containing all three scenarios. Compare effective order, links, unknown markers, cash, investment totals and gains. Check legacy records separately.
- [ ] Run the JVM suite and the repository, migration and UI checks on an isolated Android test installation. Record any unexecuted checks before release.

Source paths are relative to `app/src/main/java/com/kshitij/accounttracker/`. These are acceptance criteria, not a release sign-off.
