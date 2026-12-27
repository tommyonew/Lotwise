# Notes

## S17 2026-12-27

Was blocked before it started: SPEC.md had no rule for a buy that fills while its amend is on the way.

**Decided** on 2026-12-27 by the human: rule A. It is in SPEC.md §4.5, §5.1 and §5.3 now. S17 also makes
the change to `amend` in `:core:exchange`.

**Tried**

The case, with the merged code of S08 and S12:

1. The account has Rp100.000.000. A buy of 900 lots at 1,000 is open and has no fill.
2. The user amends it to 1,174 lots at 850. That costs Rp99.939.685, so `checkOrder` finds no problem.
3. Before the amend arrives, 500 lots fill at 1,000. The app does not know this yet.
4. The exchange accepts the amend, because 1,174 is more than 500 and it does not know the user's cash.
5. The order now costs up to 500 lots at 1,000 plus 674 lots at 850: Rp107.290.000 and Rp160.935 in fees.

It takes a buy whose amend lowers the price and raises the lots, and a fill in the moment between the
check and the exchange. A sell, a buy with a higher price and a buy without more lots are safe.

**Failure**

`Account.of` throws, and from then on every screen that needs the account fails:

```
java.lang.IllegalArgumentException: Open buys hold Rupiah(value=57375935), but there is Rupiah(value=49925000)
```

When all lots fill, the user has spent more cash than there is.

**Needs**

One of these rules in SPEC.md:

- **A (recommended). The exchange refuses an amend that is based on old fills.** `amend` in §5.1 also
  carries the filled lots that the app knows. If more are filled, the exchange refuses, the app shows
  the new fill, and the user can try again. No correct amend is ever refused for good. It changes
  §5.1, §5.3 and a few lines in `:core:exchange`.
- **B. The check assumes the worst.** `checkOrder` in §4.5 counts all open lots as filled at the old
  price first. The exchange stays as it is, but the example above is always refused, even when nothing
  fills. It changes §4.5 and `:core:model`.
- **C. An amend is a cancel and a new order.** The new order is sent when the final fills of the old
  one are known. It is always safe, but the order gets a new id, loses its place and appears twice in
  the history. It changes §4.5, §5.1 and §7.
