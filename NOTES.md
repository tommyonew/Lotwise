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

## S18 2026-12-27

Not blocked. One rare wrong profit is left, because its fix is in `:core:exchange`, which S18 does not own.

**Decided** on 2026-12-27 by the human: A. It is slice S18a in `PLAN.md`.

**Tried**

S18 stores the fills that the app missed in the order of their time, because the profit of a sell
depends on the fills before it. `RemoteFill` has nothing else that puts the fills of two orders in order.

**Failure**

Two missed fills of the same stock are stored in the wrong order when their times are equal, or when the
phone's clock was set back between them. Example: 10 lots with a basis of Rp1.001.500, a buy and a sell
of 10 lots at 1,100. The realised profit is then Rp95.750 instead of Rp45.675, and the basis is too high
by the same amount. Cash and lots stay right.

It takes two fills while the link is down or the app is not visible, a buy and a sell of the same stock,
and two equal clock readings (or a clock that is set back) in between.

**Needs**

A decision whether to fix it, in a small slice that owns `:core:exchange`:

- **A (recommended).** The exchange uses a time for its fills that always grows, at least 1 millisecond
  after the last one, also when the clock is set back. It is a few lines in `SimExchange`, and nothing
  changes in `:core:data`.
- **B.** Leave it and accept the rare wrong profit.

No other slice depends on this.

## S20 2026-12-27

**Decided** on 2026-12-27 by the human: A. It is slice S19a in `PLAN.md`, and it is merged before S20.

Was blocked before the merge. The market list itself is finished and reviewed, on branch `s20` in
`../lotwise-wt/S20`. The gate fails in `:app`, which S20 does not own.

**Tried**

The full gate on `s20`. `MarketViewModel` is the first `@HiltViewModel` that gets a repository. From
then on, Hilt checks everything that the repositories need, and `:app` does not provide it yet.

**Failure**

`:app:hiltJavaCompileDebug` reports `[Dagger/MissingBinding]` three times:

- `@ExchangeSeed java.lang.Long`
- `kotlin.time.Clock`
- `dev.lotwise.core.exchange.FaultControl`

The plan leaves this to S28. But S28 comes after S21, S24, S26 and S27, and each of them, like S20, has
a view model with a repository. None of them can pass the gate before `:app` provides the three, so the
order in the plan cannot work.

**Needs**

A decision who may make this change in `:app`:

- **A (recommended).** A small extra slice that owns `:app` and is merged before S20. It adds one Hilt
  module with the real clock, a random seed and one `FaultControl`, as D-09 says, and a test that Hilt
  can build both repositories. S28 keeps everything else. In a throwaway copy of `s20` with such a module,
  the full gate passed.
- **B.** S20 makes the same change itself, as an exception to its folder.

S21 waits for S20. S22 to S27 can be built and reviewed meanwhile, but not merged.

**Waiting for the same change**

- S22 (stock header and order book) is finished and reviewed, on branch `s22` in `../lotwise-wt/S22`. In a
  throwaway copy with S20, S22 and such a module together, the full gate passed.

## S19a 2026-12-27

**Decided** on 2026-12-28 by the human: A. It is slice S19b in `PLAN.md`.

Not blocked, and no slice waits for this. The gate can still fail by chance in `:core:data`, and the fix
is in `build-logic`, which no open slice owns.

**Tried**

The first merge of S20 failed the gate on `main` and was undone. S20 was not the cause. Lint of the unit
tests also reads the Java code that KSP and Hilt generate for them, but the Android plugin does not tell
Gradle about it. So KSP can rewrite that code while lint reads it. S19a now sets the order in
`app/build.gradle.kts`. Before that, 2 of 18 runs with a delayed KSP failed in `:app`. After it, 10 of 10
passed.

**Failure**

`:core:data` has the same race. 2 of 8 runs with a delayed KSP failed there:

```
Unexpected failure during lint analysis of DataModuleTest.kt
```

It needs a build in which both tasks really run. In most builds they come from the cache.

**Needs**

A decision who may change `build-logic`:

- **A (recommended).** A small slice moves the block from `app/build.gradle.kts` into `configureAndroid`
  in `SharedConfiguration.kt`. Then the order holds in every Android module, also in GitHub CI.
- **B.** Leave it. If `lintAnalyzeDebugUnitTest` fails with a missing generated file, run the gate again.

Until then, the lead runs `kspDebugUnitTestKotlin hiltJavaCompileDebugUnitTest` as its own build before
each gate on `main`. The gate then finds that code finished, and every check still runs.

## S26 2026-12-27

**Decided** on 2026-12-28 by the human: A. It is slice S26a in `PLAN.md`, and the rule is in SPEC.md §4.5.

S26 is merged. This question is from its review and blocks nothing.

**Tried**

A second agent has followed every order of events between the ticket, the repository and the exchange.
It found no wrong amount. One case cannot be solved in `:feature:trade`.

**Failure**

Read in the code, not seen in a run:

1. An order is 10 lots at 1.000. A first ticket lowers it to 5 lots. The exchange has the change, but
   the answer gets lost, and the user closes the ticket.
2. A second ticket still shows 10 lots. The user only changes the price to 1.010.
3. The user taps right after the reconnect, before the 5 lots reach the ticket. The repository finds the
   5 lots first, and then sends the 10 from the ticket.

The order then holds Rp1.011.515 instead of Rp505.758. The ticket has shown 10 lots and that total, so
it sends what the user has seen, but not what the user wanted. The time for this is very short.
`amend(id, price, lots)` does not know which order the ticket has shown.

**Needs**

A decision about `OrderRepository.amend` in `:core:data`:

- **A (recommended).** A small slice tells `amend` which price and lots the ticket has shown. If the order
  is another one by then, nothing is sent, and the ticket shows the new numbers. This is the same idea as
  the filled lots in SPEC §4.5.
- **B.** Leave it, because it is rare and the ticket shows what it sends.
