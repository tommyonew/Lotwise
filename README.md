# Lotwise

[![CI](https://github.com/tommyonew/Lotwise/actions/workflows/ci.yml/badge.svg)](https://github.com/tommyonew/Lotwise/actions/workflows/ci.yml)

A paper-trading app for Android. You trade 30 invented stocks with virtual money on a simulated exchange that runs inside the app. There is no account, no API key and no server, and the app does not ask for internet access.

It is written in Kotlin with Jetpack Compose. The interesting part is what a trading app has to get right: exact money, live prices, and orders whose result can be unknown.

**Status: in progress.** You can browse the market, open a stock, place, change and cancel orders, and see your portfolio. [What is not finished](#what-is-not-finished) lists the rest.

## Video

<a href="docs/video/lotwise-60s.mp4"><img src="docs/video/lotwise-60s.png" width="240" alt="Play the video. The stock page without a connection: a banner says from when the prices are"></a>

[One minute](docs/video/lotwise-60s.mp4), without sound: a buy and its fill, a lost connection and the recovery, and a sell order whose reply gets lost. It was recorded on an Android 16 emulator in one take.

## Screenshots

<table>
  <tr>
    <td><img src="app/src/test/screenshots/shell-phone-light.png" width="200" alt="Market list with stock codes, names, prices and daily changes"></td>
    <td><img src="app/src/test/screenshots/shell-stock-phone-dark.png" width="200" alt="Stock page in dark mode with the price, the daily limits and a candle chart"></td>
    <td><img src="feature/trade/src/test/screenshots/buy-phone-light.png" width="200" alt="Buy ticket with price, lots, fee and total cost"></td>
    <td><img src="feature/trade/src/test/screenshots/orders-open-phone-light.png" width="200" alt="Open orders, one of them with the text Checking with the exchange"></td>
  </tr>
  <tr>
    <td>Market</td>
    <td>Stock, dark mode</td>
    <td>Order ticket</td>
    <td>Open orders</td>
  </tr>
</table>

These pictures come from the screenshot tests. The tests draw each of these screens in light mode, in dark mode, on a tablet and with 200% text, and fail when a picture changes.

Other tests go through every screen and check that [everything you can tap](core/ui/src/testFixtures/kotlin/dev/lotwise/core/ui/Controls.kt) has a label for TalkBack, is at least 48 dp in size and does not overlap its neighbour, and that [no text is cut off](core/ui/src/testFixtures/kotlin/dev/lotwise/core/ui/WholeText.kt) at 200%.

## Run it

You need JDK 21, the Android SDK with platform 37.1, and a phone or an emulator with Android 9 or newer.

```bash
export ANDROID_HOME=~/Library/Android/sdk   # where your Android SDK is
git clone https://github.com/tommyonew/Lotwise.git
cd Lotwise
./gradlew installDebug
```

To see how the app handles a bad connection, open **Portfolio** and tap **Connection**. This menu can drop the link or lose the reply to your next order. Only debug builds have it.

All tests run on the computer, without an emulator. The screenshots were recorded on a Mac, and Linux draws text slightly differently, so run the full check on a Mac:

```bash
./gradlew spotlessCheck lintDebug :build-logic:test :core:model:test :core:exchange:test testDebugUnitTest :feature:portfolio:testReleaseUnitTest verifyRoborazziDebug
```

## Modules

```mermaid
graph TD
  app[":app<br/>navigation, Hilt, the one Activity"]
  features[":feature:market · :feature:stock<br/>:feature:trade · :feature:portfolio"]
  ui[":core:ui<br/>theme, number formats"]
  data[":core:data<br/>Room, repositories"]
  exchange[":core:exchange<br/>simulated exchange"]
  model[":core:model<br/>trading rules"]

  app --> features
  app --> exchange
  features --> ui
  features --> data
  data --> exchange
  data --> model
  ui --> model
  exchange --> model
```

`:app` also uses the other core modules directly, and the features use `:core:model`. `:core:model` and `:core:exchange` are plain Kotlin without Android.

A feature never depends on another feature or on the exchange. This is [checked by the build](build-logic/src/main/kotlin/dev/lotwise/buildlogic), which fails with a message that names both modules ([test](build-logic/src/test/kotlin/dev/lotwise/buildlogic/FeatureDependenciesTest.kt)).

## Three hard problems

### 1. Did the exchange get my order?

The app sends an order and the connection breaks before the reply. The order may have arrived or not. Sending it again could buy twice, and calling it failed could hide a real purchase.

- The order is stored before it is sent, and it carries an id that the app has made. The exchange accepts each id only once.
- Without a reply, the order stays open as "Checking with the exchange", and its cash stays reserved.
- After every reconnect, the app asks the exchange about each unfinished order and adds the fills that it missed, in the order in which they happened.

Code: [`DefaultOrderRepository`](core/data/src/main/kotlin/dev/lotwise/core/data/DefaultOrderRepository.kt). Tests:

- [`WholeJourneyTest`](app/src/test/kotlin/dev/lotwise/app/WholeJourneyTest.kt) buys 9 lots in the real app, sells 3 and loses the reply. At the end there is one sell, and 6 lots are left.
- [`OrderRecoveryTest`](core/data/src/test/kotlin/dev/lotwise/core/data/OrderRecoveryTest.kt) covers orders, replies and changes that get lost on the way.
- [`OrderRandomTest`](core/data/src/test/kotlin/dev/lotwise/core/data/OrderRandomTest.kt) trades at random on the real database while the link breaks and the app is closed.

### 2. Money that always adds up

An order can fill in several parts, at different prices. If each part paid its own rounded fee, the total would depend on how the order happened to be split.

- The fee is computed on the running total of the order, and each fill pays the difference. So any split costs the same.
- Amounts are whole rupiah in a type of their own. `Double` and `Float` are not allowed for money.
- Cash, positions and profit are never stored. They are always computed from the orders and their fills, so they cannot contradict each other.

Code: [`Fees`](core/model/src/main/kotlin/dev/lotwise/core/model/Fees.kt), [`Account`](core/model/src/main/kotlin/dev/lotwise/core/model/Account.kt). Tests: [`FeesTest`](core/model/src/test/kotlin/dev/lotwise/core/model/FeesTest.kt), and [`AccountPropertyTest`](core/model/src/test/kotlin/dev/lotwise/core/model/AccountPropertyTest.kt), which checks 1,000 random trading histories.

### 3. Live prices without redrawing everything

The exchange moves every 250 ms, and any of the 30 stocks can change in each step.

- All screens share one connection. After a drop it tries again with growing waits, from about 1 to about 30 seconds.
- Prices reach the screen at most once per 100 ms, as one update.
- When one price changes, only that row of the market list is recomposed.
- While the connection is down, a banner says from when the prices are, and old prices turn grey.

Code: [`ExchangeConnection`](core/data/src/main/kotlin/dev/lotwise/core/data/ExchangeConnection.kt), [`DefaultMarketRepository`](core/data/src/main/kotlin/dev/lotwise/core/data/DefaultMarketRepository.kt). Tests: [`ExchangeConnectionTest`](core/data/src/test/kotlin/dev/lotwise/core/data/ExchangeConnectionTest.kt), and [`MarketRecompositionTest`](feature/market/src/test/kotlin/dev/lotwise/feature/market/MarketRecompositionTest.kt), which counts the recompositions.

## How it is built

I build Lotwise with Claude Code, and the way of working is part of the repository:

- [`SPEC.md`](SPEC.md) has the rules and the decisions, [`PLAN.md`](PLAN.md) cuts the work into small slices, and [`CLAUDE.md`](CLAUDE.md) says how the agents work.
- One agent builds one slice, tests first. The git history shows a `red` commit with failing tests before the `green` commit with the code.
- The main session checks each slice before it merges it. Slices that handle money get a second review by a fresh agent.
- When the spec leaves something open, the work stops and I decide. [`NOTES.md`](NOTES.md) has those questions and the answers. One example is an order that fills while a change to it is on its way.

## What is not finished

- A try on a real phone, also with TalkBack. So far, only tests on the computer check the accessibility.
- Speed measurements on a real phone. There are no numbers here until they are measured.

## Left out on purpose

- Real prices, real companies and a real server
- Login, deposits, news and notifications
- Market and stop orders: there are only limit orders
- Settlement days, dividends and stock splits

The trading rules are a simplified form of the public rules of the Indonesia Stock Exchange. Everything is written from the spec and public documentation. No code, text or design comes from an employer's product.
