# Lotwise: build plan

Each slice is one unit of work for one fresh subagent, in its own worktree, tests first. `CLAUDE.md` has the loop. `SPEC.md` has the rules; § and D-xx point there.

How to read a slice:

- **After**: the slices that must be merged first.
- **Owns**: the only folders the agent may edit. Two slices may run together only when these differ.
- **Test first**: what the failing tests of the red commit must demand.
- **Done when**: how the main session knows that the slice is finished.
- Tags: `[agent]` runs on the computer alone. `[device]` needs an emulator or phone. `[human]` is for you and never blocks an agent slice, except H1, and H2 before S34. `[money]` gets a second review.

## Before the first slice

- [x] **H1 [human] Prepare the computer.**

  ```bash
  brew install openjdk@21
  # Put these two lines in ~/.zshrc as well: every worktree needs them
  export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
  export ANDROID_HOME=~/Library/Android/sdk
  $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "platforms;android-37.1"

  mkdir -p ~/Projects/lotwise && cd ~/Projects/lotwise && git init -b main
  # Copy SPEC.md, CLAUDE.md and PLAN.md into this folder, then:
  printf '.gradle/\n.kotlin/\nbuild/\nlocal.properties\n*.keystore\n.idea/\n' > .gitignore
  git add -A && git commit -m "H1: spec, plan and way of working"
  ```

  - The name, the package `dev.lotwise` and the folder are easy to change now and hard to change after S01.
  - S01 needs the internet, because Gradle downloads the dependencies and Robolectric downloads its Android images.

## M0 Foundation

- [x] **S01 [agent] Project skeleton.** After: H1. Owns: everything. Spec: §3, §8, D-03.
  - Test first: a Compose test in `:app` on Robolectric that expects the text "Lotwise" on the first screen.
  - Done when: all modules of §8 except `:benchmark` exist, the version catalog holds every entry of §3, the three convention plugins apply them, `build-logic` is one included build without subprojects so that `:build-logic:test` exists, `gradle.properties` limits Gradle to a 2 GB heap and 4 workers, test JVMs run one at a time with at most 1 GB, `:feature:portfolio` turns on release unit tests (`beforeVariants { it.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.enable = true }` for `release`, because AGP 9 creates only debug ones), Hilt creates the first screen's ViewModel, and the gate passes.
- [x] **S02 [agent] Module rules and CI.** After: S01. Owns: `build-logic`, `.github`. Spec: §8, D-17.
  - Test first: a Gradle TestKit test where a sample feature that depends on another feature must fail the build with a message naming both modules.
  - Done when: that test passes, a feature that depends on `:core:exchange` fails too, and `.github/workflows/ci.yml` runs the gate on a macOS runner.

## M1 Trading rules

- [x] **S03 [agent] [money] Price steps.** After: S01. Owns: `:core:model`. Spec: §4.1, D-07.
  - Test first: the step table and the up/down table of §4.1. Property: for every valid price above 50, `stepUp(stepDown(p)) == p`.
  - Done when: both tables pass row by row and `Price` cannot be created from an invalid value without going through `floorToStep` or `ceilToStep`.
- [x] **S04 [agent] [money] Daily limits.** After: S03. Owns: `:core:model`. Spec: §4.2.
  - Test first: the five rows of the limits table, plus references 200, 202, 5,000 and 5,025 for the band edges.
  - Done when: all rows pass, and a property test shows that both limits are always valid prices with lower ≤ reference ≤ upper.
- [x] **S05 [agent] [money] Fees, held cash, maximum lots.** After: S03. Owns: `:core:model`. Spec: §4.3, §4.5.
  - Test first: the three worked examples of §4.3 and the 998-lot example of §4.5. Property: splitting an order into any number of fills gives the same total fee.
  - Done when: the examples and the property pass, and `maxLots + 1` never fits the cash.
- [x] **S06 [agent] Order states.** After: S03. Owns: `:core:model`. Spec: §4.6.
  - Test first: a table of every state with every event, saying the next state or "throws".
  - Done when: the whole table passes, and lots already filled survive a cancel and an expiry.
- [x] **S07 [agent] [money] Account.** After: S05, S06. Owns: `:core:model`. Spec: §4.4.
  - Test first: buy, buy at another price, sell half, sell all, with hand-computed numbers. Properties P1 and P2 over random valid histories.
  - Done when: P1 and P2 hold for 1,000 random histories and a fully sold position has a basis of exactly 0.
- [x] **S08 [agent] [money] Order checks and amend.** After: S04, S07. Owns: `:core:model`. Spec: §4.5.
  - Test first: one case per problem, one case with three problems at once, and an amend that raises an order which already holds all the cash.
  - Done when: every problem carries the values that §4.5 names, in the listed order, and the amend case is allowed.

## M2 Simulated exchange

- [x] **S09 [agent] Stocks and price movement.** After: S04. Owns: `:core:exchange`. Spec: §5.2.
  - Test first: properties over 10,000 steps: valid price, inside the limits, at most one price step per market step. The same seed gives the same prices, and adding a stock does not change the others.
  - Done when: they pass, and 30 stocks exist with at least 4 in every price band.
- [x] **S10 [agent] Order book and trades.** After: S09. Owns: `:core:exchange`. Spec: §5.2.
  - Test first: properties: 5 levels per side with no gaps, best bid below best offer, each trade at the best bid or best offer.
  - Done when: they pass for all 30 stocks over a full session, including stocks at a daily limit, where one side may have fewer levels.
- [x] **S11 [agent] Sessions and candles.** After: S10. Owns: `:core:exchange`. Spec: §5.4.
  - Test first: with virtual time, a session has 60 candles, each candle's high and low contain its open and close, and the last price becomes the next reference.
  - Done when: they pass, the start-up session for all stocks takes under 1 second on the computer, and the start prices and the first session id are constructor parameters.
- [x] **S12 [agent] [money] The user's orders.** After: S06, S11. Owns: `:core:exchange`. Spec: §5.3.
  - Test first: with a scripted order book: a full fill, a fill across two levels at two prices, a partial fill that stays open, a refused price, an amend, a cancel, an expiry at session end, and the same `ClientOrderId` sent twice.
  - Done when: all cases pass for buy and for sell, and an order never fills beyond its lots or at a price worse than its limit.
- [x] **S13 [agent] Connection and faults.** After: S12. Owns: `:core:exchange`. Spec: §5.1, §5.5.
  - Test first: events start with a snapshot, `seq` only goes up, a dropped link ends the flow with `LinkDown`, and a lost reply throws `LinkDown` although `orderState` then finds the order.
  - Done when: `SimExchangeClient` passes them, and the exchange keeps running while the link is down.

## M3 Data

- [x] **S14 [agent] Database.** After: S07. Owns: `:core:data`. Spec: §6 tables, D-08, D-12.
  - Test first: with in-memory Room: an order and its fills give the right `Account`, and inserting the same fill twice changes nothing.
  - Done when: the four tables exist, the schema file is committed, and no column holds a balance or a profit.
- [x] **S15 [agent] Exchange connection.** After: S13. Owns: `:core:data`. Spec: §6 `ExchangeConnection`.
  - Test first: with virtual time and a fixed random: the waits 1, 2, 4, 8, 16, 30, 30 seconds within ±20%, a reset after a good connection, one connection for two collectors, and a close after 5 seconds without collectors.
  - Done when: they pass, and an event with an old `seq` is ignored.
- [x] **S16 [agent] Market data.** After: S14, S15. Owns: `:core:data`. Spec: §6 `MarketRepository`.
  - Test first: 50 quote changes inside 100 ms arrive as one update with the newest values, and quotes turn stale with a time when the link drops.
  - Done when: they pass, the watchlist survives a restart, last prices are saved at session end and by a function that `:app` can call, and a new exchange starts from the saved prices with the next session id of §5.4.
- [x] **S17 [agent] [money] Placing orders.** After: S08, S16. Owns: `:core:data`. Spec: §6 `OrderRepository`.
  - Test first: two orders at the same moment that each need 60% of the cash: exactly one is accepted. The same `ClientOrderId` placed twice gives one order. Fill events update the account.
  - Done when: they pass on the real database and the real simulated exchange, for place, amend and cancel.
- [x] **S18 [agent] [money] Recovering unknown orders.** After: S17. Owns: `:core:data`. Spec: §6 `OrderRepository`.
  - Test first: a lost reply that the exchange did receive, a request that it never received, a fill that happened while the link was down, and a process restart with one order in each open state.
  - Done when: after each case no order stays `Sending`, no fill is missing or doubled, and P1 holds.
- [x] **S18a [agent] [money] Fill times that always grow.** After: S18. Owns: `:core:exchange`, and in `:core:data` only one test for the example and the comments that become wrong. Spec: §4.4, §5.3, §6. Added on 2026-12-27, see S18 in `NOTES.md`.
  - Test first: two fills in one market step, two at the same clock reading, and one after the clock was set back each get a later time than the fill before.
  - Done when: they pass, and the example in `NOTES.md` gives the right realised profit after a reconnect.

## M4 Screens

- [x] **S19a [agent] Repositories in the app.** After: S18. Owns: `:app`. Spec: D-09, §5.5. Added on 2026-12-27, see S20 in `NOTES.md`.
  - Test first: with the real Hilt wiring, both repositories can be created, there is one `Clock` and one `FaultControl` for the whole app, and a repository notices when that `FaultControl` drops the link.
  - Done when: they pass, and only one module of `:app` creates the real clock and picks the real seed.
- [x] **S19b [agent] Lint waits for generated code in every module.** After: S19a, S28. Owns: `build-logic`, and in `:app` only `build.gradle.kts`. Added on 2026-12-28, see S19a in `NOTES.md`.
  - Test first: in an Android library and in an app, lint of the unit tests must run after the KSP and Hilt tasks that generate code for them.
  - Done when: it passes, the block in `app/build.gradle.kts` is gone, and `:core:data` passes lint 10 times in a row with a delayed KSP.
- [x] **S19 [agent] Theme and shared components.** After: S05. Owns: `:core:ui`. Spec: D-13, D-15, §9 accessibility.
  - Test first: the formats `Rp1.001.500`, `+1,25%` and `−0,50%`. The change text says "up 1.25 percent" to TalkBack.
  - Done when: they pass, and screenshots of the shared components exist in light, dark and 200% text.
- [x] **S20 [agent] Market list.** After: S16, S19, S19a. Owns: `:feature:market`. Spec: §7 Market, §9 performance.
  - Test first: a row shows code, name, price and signed change. Changing one quote recomposes only that row.
  - Done when: they pass, loading, empty and error states exist, and phone and tablet screenshots are recorded.
- [x] **S21 [agent] Search, sort, watchlist.** After: S20. Owns: `:feature:market`. Spec: §7 Market.
  - Test first: search by code and by name, each sort in both directions, a star that adds and removes, and search text that survives a recreated screen.
  - Done when: they pass, and an empty watchlist explains how to add a stock.
- [x] **S22 [agent] Stock header and order book.** After: S16, S19, S19a. Owns: `:feature:stock`. Spec: §7 Stock.
  - Test first: the header shows both daily limits, the book shows 5 levels with bars sized against the largest level, and tapping a price calls back with that price.
  - Done when: they pass, and TalkBack reads one level as one sentence.
- [x] **S23 [agent] Latest trades.** After: S22. Owns: `:feature:stock`. Spec: §7 Stock.
  - Test first: newest first, at most 100, no doubled trade after a reconnect, and the list does not jump while the user has scrolled down.
  - Done when: they pass.
- [x] **S24 [agent] Candle chart.** After: S23. Owns: `:feature:stock`. Spec: §7 Stock, §5.4.
  - Test first: the pure function that turns candles and a size into shapes: highest price at the top, lowest at the bottom, a flat session drawn as a centred line, and a touch position mapped to the right candle.
  - Done when: they pass, the chart is drawn on a Compose `Canvas` without a chart library, and dragging shows one candle's values.
- [x] **S25 [agent] [money] Order ticket.** After: S17, S19, S19a. Owns: `:feature:trade`. Spec: §7 Ticket, §4.5.
  - Test first: value, fee and total of the §4.3 example, the 25 / 50 / 75 / 100% buttons, step buttons that cross a band edge, a problem shown under its field, and two quick taps that place one order.
  - Done when: they pass for buy and sell, and a half-filled ticket survives a recreated screen.
- [x] **S26 [agent] Orders.** After: S18, S25. Owns: `:feature:trade`. Spec: §7 Orders.
  - Test first: Open and History tabs, cancel with a confirmation, amend that opens the ticket filled in, and the text "Checking with the exchange" for an unknown result.
  - Done when: they pass, and a partly filled order shows filled and total lots.
- [x] **S26a [agent] [money] An amend knows the order that the ticket has shown.** After: S26, S28. Owns: `:core:data`, `:feature:trade`. Spec: §4.5, §6 `OrderRepository`, §7 Orders. Added on 2026-12-28, see S26 in `NOTES.md`.
  - Test first: the example in `NOTES.md`. The second ticket has shown 10 lots, the order has 5 by then, so nothing is sent. The same for a price that has changed.
  - Done when: they pass, the ticket then shows the new numbers and says why, and a second try with them is sent.
- [x] **S27 [agent] Portfolio.** After: S18, S19, S19a. Owns: `:feature:portfolio`. Spec: §7 Portfolio, §5.5.
  - Test first: total value, both cash figures and both profits for a hand-computed account, updating when a price changes.
  - Done when: they pass, the debug build has the "Connection" menu, and a test in `testReleaseUnitTest` shows that the release variant does not contain it. The menu only takes callbacks, because a feature may not depend on `:core:exchange`. S28 connects them to `FaultControl`.
- [x] **S28 [agent] App shell.** After: S21, S24, S26, S27. Owns: `:app`. Spec: §7, §8, D-05.
  - Test first: from the market list to a stock, to the ticket with a tapped price, to the new order in Orders, and back. A second tap on a tab returns to its first screen.
  - Done when: they pass with the real Hilt wiring, with a bottom bar on a phone and a rail from 600 dp. `:app` also collects order updates while it is visible, saves the last prices when it goes to the background, and connects the debug "Connection" menu to `FaultControl`.
- [x] **S29 [agent] Two panes and restore.** After: S28. Owns: `:app`. Spec: §7, D-14.
  - Test first: at 840 dp the list and the stock are both visible, shrinking to a phone keeps the stock open, and a recreated activity restores the back stack.
  - Done when: they pass, and tablet screenshots are recorded in light and dark.
- [x] **S29a [agent] The open stock in the list.** After: S29. Owns: `:feature:market`, `:app`. Spec: §7, D-13, §9 accessibility. Added on 2026-12-31, after a look at the pictures of S29.
  - Test first: side by side, only the row of the open stock is selected, also after another stock, after back and after a change of the tab. Another stock recomposes only the two rows. A tap on a stock takes the focus from the search and hides the keyboard.
  - Done when: they pass, no row is selected on a phone, and the texts on the marked row reach 4.5 : 1 in light and dark.
- [x] **S30 [agent] The banner of a lost connection.** After: S29a. Owns: `:app`. Spec: §6, §7 Lost connection. Split from S30a on 2026-12-31, because both together are too large for one slice.
  - Test first: when the link drops, a banner shows the time of the last prices, on every tab, once when two sides are open, and it goes away after the reconnect. Without any price yet there is no banner. The ticket button is disabled with a reason, and enabled after the reconnect.
  - Done when: they pass with the real Hilt wiring and `FaultControl`, a new price does not compose the shell again, nothing lies behind the system bars, and pictures with the banner exist for a phone and a tablet in light and dark, and with large text.
- [x] **S30a [agent] Old prices look old.** After: S30. Owns: `:feature:market`, `:feature:stock`, `:feature:portfolio`, and `:core:ui` for the colour and the words that all three share. Spec: §7 Lost connection, D-13, §9.
  - Test first: while the link is down, every price on Market, Stock and Portfolio is grey and TalkBack says that it is not live. All of it clears after the reconnect.
  - Done when: they pass, the grey texts reach 4.5 : 1 in light and dark, also on the marked row and on the bars of the order book, and a drop recomposes each row once.

## M5 Proof

- [x] **S31 [agent] The whole journey.** After: S30a. Owns: `:app`. Spec: §9.
  - Test first: one test on the real app: buy, fill, see the position, lose the reply of a sell, see "Checking with the exchange", reconnect, see the sell once.
  - Done when: it passes 20 times in a row with the fixed seed. If it finds a bug in another module, the main session opens a fix slice with its own red commit.
- [x] **S32 [agent] Accessibility pass.** After: S31. Owns: `:core:ui`, `:feature`, `:app`. Spec: §9 accessibility.
  - Test first: every clickable element on every screen has a label and is at least 48 dp, and the theme's text colours reach 4.5 : 1 in light and dark. "Every screen" includes the bar, the rail, the banner, the sheet and the dialog of `:app`. The areas for a touch do not overlap.
  - Done when: they pass, and 200% text screenshots of all four screens show nothing cut off, also on a phone of 320 dp.
- [x] **S32a [agent] Market in a low window.** After: S32. Owns: `:feature:market`, `:app`. Spec: §7 Market, §9 accessibility. Split from S32 on 2027-01-01. At 200% text in a window of 592 x 360 dp, the tabs, the search and the sort leave 71 dp to the list, and 18 dp with the banner.
  - Test first: there, the user can scroll the list over the whole space between the banner and the bar, and reaches the last row. Where two rows fit below them, the tabs, the search and the sort stay. A keyboard that opens or closes does not end the typing.
  - Done when: they pass with the real shell, a new price still composes only its own row, and a picture shows the low window with the banner.
- [ ] **S33 [device] Speed measurements.** After: S31. Owns: `:benchmark`, `:app`, `settings.gradle.kts`, `build.gradle.kts`. Spec: §9 performance.
  - Test first: benchmarks for cold start with and without the baseline profile, and for scrolling the market list while prices update.
  - Done when: they run on an emulator or a connected phone, and the baseline profile is generated and committed. Real numbers come from H2.
- [ ] **S34 [agent] README.** After: S32a, S33, H2. Owns: `README.md`, `docs`. Spec: §1, §8, §9.
  - Test first: none, because it is a document.
  - Done when: a reader finds, in this order, what the app is, screenshots from the tests, how to run it, the module diagram, three hard problems with links to their code and tests, the measured numbers, and what was left out on purpose. Every link works.

## For you

- [ ] **H2 [human] Measure on a real phone.** After: S33. Run the benchmark on a release build and give the numbers and the phone's name to S34.
- [x] **H3 [human] Record a 60-second video.** After: S32. Show a buy, a fill, a lost connection and the recovery.
- [ ] **H4 [human] Publish.** After: S34. Read the whole repo once for anything that belongs to an employer (D-01), choose a licence, then push it to GitHub. CI from S02 runs for the first time then, so check that it passes.
