# Lotwise: specification

Lotwise is a working name. It is a paper-trading app for Android: the user trades 30 invented stocks with virtual money on a simulated exchange that runs inside the app. No account, no API key, no server. Anyone can clone the repo, run it and trade within a minute.

**This file is the source of truth for the build.** `PLAN.md` holds the build order. `CLAUDE.md` holds the way of working.

---

## 1. Purpose and scope

The project shows that its author can build a real trading client: exact money rules, live data that updates many times a second, orders whose result can be unknown, and a UI that stays smooth. It is small enough to read in one sitting.

**Goals**

- G1 Money is exact. Every rule in §4 is a pure function with tests, and no amount is ever a `Double`.
- G2 Live data stays correct through a dropped connection.
- G3 An order is never sent twice, and an order with an unknown result is always resolved.
- G4 The market list stays smooth while 30 stocks update.
- G5 The app works on phones, foldables and tablets, in light and dark, with large text and with TalkBack.
- G6 The git history shows test-driven development: each slice has a failing-test commit before its code.

**Non-goals**

- Login, identity checks, deposits, withdrawals, push notifications, news, chat, research, mutual funds, bonds, IPOs, warrants, stock screeners, broker data.
- Market orders, stop orders and any other automatic order. Only limit orders exist.
- Real prices, real companies, a real network server.
- Order queue priority, settlement days (T+2), dividends, stock splits.
- More than one language, home-screen widgets, Wear OS.

---

## 2. Decisions (settled: do not ask, apply these)

| ID | Decision |
|---|---|
| D-01 | **Clean room.** Everything is written from this spec and public documentation. No code, text, asset, screenshot, API contract, name or colour comes from any employer's or client's product. All companies in the app are invented, and their codes have five letters, because Indonesian stock codes have four. |
| D-02 | Kotlin only. Jetpack Compose only: no XML layouts, no Fragments. One Activity. |
| D-03 | Versions are pinned in `gradle/libs.versions.toml` exactly as in §3. A dependency that is not in §3 needs the human's OK. |
| D-04 | Architecture: screen → ViewModel → repository → exchange or database. State flows up as `StateFlow`, events go down as function calls. There is no use-case layer: rules live as pure functions in `:core:model`. |
| D-05 | A feature module never depends on another feature module. A feature exposes composables with callbacks. `:app` owns the back stack and connects them. There is no `api`/`impl` split. |
| D-06 | The exchange runs in the app's own process behind the `ExchangeClient` interface (§5). The interface behaves like a remote server: it is asynchronous, it can drop the connection, and it can lose a reply. |
| D-07 | Money is `Rupiah`, a value class over `Long`, in whole rupiah. Prices are `Price`, a value class over `Int`. Quantities are `Lots`, a value class over `Int`. Percentages are basis points in `Int` (1 basis point = 0.01%). `Double` and `Float` are allowed only for drawing. |
| D-08 | Cash, held cash, positions and profit are **never stored**. They are computed from the fills and the open orders (§4.4). So they cannot disagree with each other. |
| D-09 | Time and randomness are injected: `kotlin.time.Clock`, and one seed for the exchange. Only `:app`'s dependency-injection module creates the real clock and picks the real seed. |
| D-10 | Tests use hand-written fakes, never a mocking library. |
| D-11 | All tests except the benchmark run on the computer, with no emulator: plain JUnit for pure Kotlin, Robolectric (Android simulated on the JVM) for Compose, Room and screenshots. |
| D-12 | Room 3 uses `AndroidSQLiteDriver`, the phone's own SQLite. The bundled SQLite driver adds native libraries that the app does not need. |
| D-13 | The UI is Material 3 with its own colour scheme, not wallpaper-based dynamic colour, because green and red carry meaning. Up is green with ▲, down is red with ▼. Colour is never the only signal. |
| D-14 | Screens are edge to edge, and any orientation and window size works. Android 17 ignores orientation and resize locks on large screens for apps that target API level 37. |
| D-15 | UI text is English. Amounts use Indonesian grouping: `Rp1.001.500`. |
| D-16 | No analytics, no crash reporting, no internet permission in the manifest. |
| D-17 | Screenshots are recorded on a Mac, and CI runs on a macOS runner. Text is drawn slightly differently on Linux, and the comparison would fail. |

---

## 3. Tech stack

Each version is the newest stable release of 26 December 2026 that works with the others. The one exception to "newest" is Kotlin: 2.5.0 exists, but Hilt 2.61 cannot read it and stops with "maximum supported version is 2.4.0". Move to Kotlin 2.5 when a newer Hilt supports it.

| Part | Choice | Version |
|---|---|---|
| Language | Kotlin | 2.4.21 |
| Build | Gradle / Android Gradle Plugin with built-in Kotlin | 9.9.4 / 9.5.3 |
| Java | JDK 21. Robolectric cannot simulate Android 16 or newer on an older one | 21 |
| Android | `compileSdk` 37.1, because Compose needs at least that. `targetSdk` 37 (Android 17), `minSdk` 28 | 37.1 |
| Code generation | KSP | 2.3.16 |
| UI | Compose BOM (sets all Compose versions) with Material 3 | 2026.12.00 |
| Navigation | Navigation 3 | 1.2.2 |
| Two-pane layout | Material 3 adaptive for Navigation 3 | 1.3.0 |
| Lifecycle, ViewModel | AndroidX Lifecycle, with its Navigation 3 add-on | 2.11.1 |
| Activity / AndroidX core | `activity-compose` / `core-ktx` | 1.13.1 / 1.20.0 |
| Dependency injection | Hilt / AndroidX Hilt for Compose | 2.61 / 1.4.0 |
| Database | Room 3 (`androidx.room3`) / `androidx.sqlite:sqlite-framework` | 3.0.3 / 2.7.1 |
| Async | Coroutines and Flow | 1.11.0 |
| Serialization (navigation keys) | kotlinx.serialization | 1.13.0 |
| Stable lists in UI state | kotlinx.collections.immutable | 0.5.2 |
| Tests | JUnit 4 / Turbine / Kotest property testing | 4.13.2 / 1.2.1 / 6.3.0 |
| Android on the JVM | Robolectric / AndroidX Test JUnit | 4.18.1 / 1.3.0 |
| Screenshot tests | Roborazzi | 1.84.0 |
| Format and lint | Spotless with ktlint, Android Lint | 8.12.0, 1.8.0 |
| Performance | Macrobenchmark and Baseline Profile plugin | 1.5.0 |

This set was tried on the same day in two small throw-away builds. An app with Hilt, Room 3, Navigation 3 and test fixtures compiles, and so does a benchmark module with the baseline profile plugin. Spotless with ktlint runs. On JDK 21, tests for Room, Compose and Kotest properties pass on simulated Android 16 and 17, and Roborazzi records and compares a screenshot. Not tried yet: the benchmark on a device, and drawing the two-pane layout.

---

## 4. Trading rules (`:core:model`, pure Kotlin)

The rules follow the public rules of the Indonesia Stock Exchange in a simplified form. The numbers below define the simulated exchange. Do not "correct" them from outside sources.

### 4.1 Price steps

A price is valid when it is at least 50 and sits on the step of its band.

| Price band | Step |
|---|---|
| below 200 | 1 |
| 200 to below 500 | 2 |
| 500 to below 2,000 | 5 |
| 2,000 to below 5,000 | 10 |
| 5,000 and above | 25 |

- `stepUp(p) = p + step(p)`.
- `stepDown(p) = p − step(p − 1)`, and never below 50. The step comes from the band *below* the price.
- `floorToStep(x)` is the highest valid price ≤ x. `ceilToStep(x)` is the lowest valid price ≥ x.

| Price | Up | Down |
|---|---|---|
| 199 | 200 | 198 |
| 200 | 202 | 199 |
| 500 | 505 | 498 |
| 2,000 | 2,010 | 1,995 |
| 5,000 | 5,025 | 4,990 |

### 4.2 Daily limits

The limits come from the previous close, called the reference.

- Upper limit = `floorToStep(reference × (100 + up) / 100)`. `up` is 35 for a reference up to 200, 25 up to 5,000, and 20 above that.
- Lower limit = `ceilToStep(reference × 85 / 100)`, and never below 50.

| Reference | Lower | Upper |
|---|---|---|
| 60 | 51 | 81 |
| 198 | 169 | 266 |
| 1,000 | 850 | 1,250 |
| 4,980 | 4,240 | 6,225 |
| 5,025 | 4,280 | 6,025 |

### 4.3 Value, fees and held cash

- 1 lot = 100 shares. One order is 1 to 50,000 lots.
- Buy fee is 15 basis points. Sell fee is 25 basis points (it includes tax). `fee(v, bp) = (v × bp + 5,000) / 10,000` in integer division, which rounds half up.
- `buyCost(v) = v + fee(v, 15)`. `sellNet(v) = v − fee(v, 25)`.
- Fees are computed on the **running total of the order**, not on each fill. A fill is charged the difference between the new total and the old total. So the number of partial fills never changes the fee.
- An open buy holds cash: `held = buyCost(filledValue + limit × remainingShares) − buyCost(filledValue)`.
- An open sell holds its remaining lots.

Worked examples:

- Buy 10 lots at 1,000: value Rp1.000.000, fee Rp1.500, cost Rp1.001.500.
- The same order after 4 lots fill at 995: charged Rp398.597, still held Rp600.900.
- Sell those 10 lots (cost Rp1.001.500) at 1,100: net Rp1.097.250, realised profit Rp95.750.

### 4.4 Account

The account starts with Rp100.000.000. It is a fold (one pass that builds a result) over all fills, plus the open orders:

- `cash` = start − charges of buy fills + net of sell fills.
- `availableCash` = `cash` − cash held by open buys.
- `position(code)` = lots and cost basis. A buy adds its charge to the basis. A sell removes `basis × soldLots / heldLots`, rounded half up. Selling everything leaves a basis of exactly 0.
- `availableLots(code)` = lots − lots held by open sells of that code.
- `realisedProfit` = the sum over sells of net − basis removed.
- `unrealisedProfit(code)` = lots × 100 × last price − basis. Fees of a future sale are not included.

Two properties always hold, and property tests check them:

- P1 `cash + sum of all bases = start + realisedProfit`.
- P2 A fill never lowers `availableCash`.

### 4.5 Order checks

`checkOrder(draft, account, market)` returns **every** problem, in this order. An empty list means the order may be sent. The ticket and the repository both call this one function.

1. `LotsOutOfRange`: not 1 to 50,000.
2. `OffStep`: the price is not on its step. It carries the nearest valid price below and above.
3. `OutsideLimits`: the price is above the upper or below the lower limit. It carries both limits.
4. `NotEnoughCash` (buy): the cost is above `availableCash`. It carries the missing amount and the cash held by open orders.
5. `NotEnoughLots` (sell): the lots are above `availableLots`. It carries the missing lots and the lots held by open orders.

`maxLots(price, availableCash)` is the largest number of lots whose cost fits. With Rp100.000.000 at 1,000 it is 998 lots, which cost Rp99.949.700.

**Amend** changes the price or the lots of an open order.

- The new total lots must be more than the lots already filled.
- For checks 4 and 5, the order's own hold counts as available, because the amend replaces it. Without this rule the user cannot raise an order that uses all their cash.
- The amend is sent with the filled lots that the check used. If the order has filled further in the meantime, the exchange refuses the amend (§5.3). The app then shows the new fill, and the user can try again.
- The amend also carries the price and the lots of the order that the ticket has shown. If the order has others by then, the app sends nothing, and the ticket shows the new numbers.

### 4.6 Order states

```
Sending ──accepted──▶ Open ──fill──▶ Partial ──fill──▶ Filled
   │                   │  └──────────────fill─────────────▲
   │ refused           │ cancel / session end
   ▼                   ▼
Rejected       Cancelled / Expired   (also from Partial; filled lots stay filled)
```

`Filled`, `Cancelled`, `Expired` and `Rejected` are final. An illegal change of state throws. `Sending`, `Open` and `Partial` orders hold cash or lots.

---

## 5. Simulated exchange (`:core:exchange`, pure Kotlin)

### 5.1 Interface

```kotlin
interface ExchangeClient {
    val link: StateFlow<LinkState>                      // Connected | Down
    suspend fun connect()                               // throws LinkDown
    fun events(codes: Set<StockCode>): Flow<MarketEvent>// snapshot first, then live; ends with LinkDown
    suspend fun candles(code: StockCode): List<Candle>
    suspend fun submit(order: OrderRequest): SubmitResult   // Accepted | Refused(reason); throws LinkDown
    suspend fun amend(id: ClientOrderId, knownFilledLots: Lots, price: Price, lots: Lots): SubmitResult
    suspend fun cancel(id: ClientOrderId): SubmitResult
    suspend fun orderState(id: ClientOrderId): RemoteOrder? // null = the exchange never received it
}
```

`MarketEvent` is `Snapshot`, `QuoteChanged`, `BookChanged`, `Traded`, `OrderChanged` or `SessionStarted`. Every event has a `seq` number that only goes up.

### 5.2 Market

- 30 invented stocks with a code, a name, a sector and a start price. Every price band of §4.1 has at least 4 stocks.
- One step every 250 ms. In each step each stock may trade, more often for busy stocks. Each stock has its own random generator, made from the seed and the stock code. So adding a stock does not change the others.
- The price moves by at most one price step per market step, stays inside the daily limits, and leans back towards the reference.
- The order book has 5 levels per side with no gaps between levels. No level lies outside the daily limits, so at a limit one side has fewer levels or none. The best bid is always below the best offer. A trade prints at the best bid or the best offer.
- The same seed always gives the same events.

### 5.3 The user's orders

- The exchange checks step and limits again and refuses a bad order. It does not know the user's cash: the app checks that (§4.5).
- An open buy fills when the best offer is at or below its limit. It takes the offered lots level by level at the offered prices. A sell mirrors this on the bids. What does not fill stays open.
- `submit` with a `ClientOrderId` that the exchange already knows returns the first result and changes nothing.
- `amend` carries the filled lots that the app knows. If they are not those at the exchange, it refuses and changes nothing. Without this rule, a fill at the old price just before the amend could spend more cash than there is.

### 5.4 Sessions

- A session lasts 10 minutes. When it ends, open orders become `Expired`, the last price becomes the new reference, and the next session starts at once.
- When the app process starts, the exchange first runs one whole session at full speed from the last saved prices. This gives the chart its history and the day its reference. Without saved prices it uses the start prices of the stocks.
- Session ids only go up, also across restarts. The first session of a new process gets the highest `sessionId` in `orders` and `last_prices` plus 1.
- A candle covers 10 seconds, so one session has 60 candles.

### 5.5 Faults

`FaultControl` can drop the link for a given time, and can lose the reply to the next `submit` after the exchange has accepted it. Tests use it. Debug builds show it as a "Connection" menu on the Portfolio screen. Release builds do not contain it. The menu calls back to `:app`, which owns `FaultControl`, so the feature does not depend on `:core:exchange`.

---

## 6. Data (`:core:data`)

**Tables (Room 3)**

| Table | Columns | Notes |
|---|---|---|
| `orders` | `clientOrderId` (key), `code`, `side`, `limitPrice`, `lots`, `state`, `reason`, `createdAt`, `sessionId` | `reason` only for `Rejected` |
| `fills` | `clientOrderId` + `fillNo` (key), `price`, `lots`, `at` | insert only, never changed |
| `watchlist` | `code` (key), `addedAt` | |
| `last_prices` | `code` (key), `price`, `sessionId` | written at session end and when the app goes to the background |

**`ExchangeConnection`** (shared by both repositories)

- There is one connection. It is open while something collects from it, and closes 5 seconds after the last collector stops. `:app` collects order updates while the app is visible.
- After a drop it reconnects after 1, 2, 4, 8 and 16 seconds, then every 30 seconds. Each wait is changed by a random −20% to +20%. The count returns to zero after a good connection.
- Every connection starts with a snapshot that replaces the old state. An event with a `seq` at or below the last one is ignored.

**`MarketRepository`**

- Quotes reach the UI at most once per 100 ms, as one update that holds all changes.
- While the link is down, the last prices stay visible and are marked stale with their time.

**`OrderRepository`**

- `place` runs in one write transaction: read the account, run `checkOrder`, insert the order as `Sending`. Only then does it call `submit`. Two orders placed at the same moment can therefore never spend the same cash.
- The ticket creates the `ClientOrderId` when it opens. Pressing the button twice sends one order.
- If `submit` throws `LinkDown`, the order **stays** `Sending`. The result is unknown, and the app says so. After the next connection the app asks `orderState`. If the exchange knows the order, its state is copied. If not, the order becomes `Rejected` with the reason "never received".
- Fills can happen while the link is down. So after **every** connection the app asks `orderState` for each order that is not final and inserts the missing fills. The key `clientOrderId` + `fillNo` makes a repeated fill harmless.
- When the process starts, orders of an older session follow the same path: `Open` and `Partial` become `Expired`, `Sending` becomes `Rejected`.

---

## 7. Screens

On a phone, a bottom bar holds Market, Orders and Portfolio. From 600 dp width it becomes a side rail. From 840 dp width, Market shows the list and the stock side by side. There:

- A tap on another stock replaces the open one. Back closes it, however many the user has looked at.
- Without an open stock, its side says to choose one.
- The list marks the row of the open stock, not by a colour alone, and TalkBack says that it is selected.
- The stock has no back button of its own, because the list is still there.
- A ticket lies over both sides.
- A stock that was opened from Portfolio still fills the space beside the rail.

**Market**: tabs All and Watchlist, search by code or name, sort by code, change or traded value. A row shows code, name, last price, change with ▲ or ▼, and a star. A price that changes gets a short background flash. With "remove animations" on, it does not flash. A tap on a row ends the typing in the search, so the keyboard closes. The tabs, the search and the sort stay above the list. Only where less than two rows would fit below them, as in a low window with large text, they scroll away with it.

**Stock**: price header with open, high, low, previous close and both daily limits. A candle chart where dragging shows one candle's values. The order book with a bar for the size of each level. The last 100 trades, newest first. Buy and Sell buttons. Tapping a price in the book opens the ticket with that price.

**Ticket** (bottom sheet on a phone, dialog on a wide screen): Buy or Sell, price with step buttons, lots with step buttons and 25 / 50 / 75 / 100% of the maximum. It shows value, fee, total, available, and held by open orders. Problems from `checkOrder` appear under their field. The button is disabled while there is a problem or the link is down.

**Orders**: tabs Open and History. An open order can be amended or cancelled. A `Sending` order whose result is unknown says "Checking with the exchange".

**Portfolio**: total value, available cash, held cash, realised and unrealised profit, and one row per position. Tapping a row opens the stock.

**Lost connection**, while the last prices are known:

- One banner for the whole app says that there is no connection and from when the prices are. It lies above the content of every tab, beside the rail, and does not scroll away. With two sides, it is there once, above both.
- Every price that would change now is grey instead of green, red or black, and TalkBack says that it is not live: the rows of Market, the prices of the day and the order book of Stock, and in Portfolio everything that comes from a last price. The arrows stay. The chart and the latest trades stay as they are, because they show their own times.
- The ticket says why its button is disabled.
- All of it goes away with the first prices after the reconnect.

Before the first price, there is no banner, and each screen shows its own error state.

**Every screen** has a designed loading, empty and error state. After the system kills the process, the back stack, the search text, the chosen tab and sort, and a half-filled ticket come back.

---

## 8. Architecture

```
:app                 navigation, Hilt wiring, the one Activity
:feature:market      market list
:feature:stock       stock detail
:feature:trade       ticket, orders
:feature:portfolio   portfolio
:core:ui             theme, number formats, shared composables
:core:data           Room, MarketRepository, OrderRepository
:core:exchange       simulated exchange (pure Kotlin)
:core:model          types and trading rules (pure Kotlin, depends on nothing)
:benchmark           macrobenchmark, baseline profile generator
build-logic          three convention plugins: kotlin library, android library, android feature
```

Allowed dependencies: `:app` → everything except `:benchmark`. `:feature:*` → `:core:ui`, `:core:data`, `:core:model`. `:core:data` → `:core:exchange`, `:core:model`. `:core:ui` → `:core:model`. `:core:exchange` → `:core:model`. The feature plugin fails the build when a feature depends on another feature or on `:core:exchange`.

Base package: `dev.lotwise`. Application id: `dev.lotwise.app`.

---

## 9. Quality bar

**Tests by layer**

| Layer | How it is tested |
|---|---|
| Rules (§4) | Table tests with the numbers in this file, plus property tests for P1, P2, `stepUp`/`stepDown` and `maxLots` |
| Exchange (§5) | Fixed seed and virtual time. Property tests: every price is valid and inside the limits, the book is ordered, the same seed gives the same events |
| Repositories (§6) | Real in-memory Room, the real simulated exchange, `FaultControl`, virtual time |
| ViewModels | Fakes and Turbine |
| Screens | Compose tests on Robolectric that find elements by text or role. Roborazzi screenshots: phone light, phone dark, tablet, 200% text |
| Whole app | One journey on Robolectric: buy, fill, see the position, lose the link during a sell, recover |

**Performance** (measured on a real phone with a release build, `:benchmark`)

- Market list, scrolling while prices update: 95% of frames finish on time (`frameOverrunMs` P95 below 0).
- Changing one quote recomposes only that quote's row. A Compose test checks this on the computer.
- Cold start is recorded with and without the baseline profile. The README prints the measured numbers and the phone's name. It never prints a target as a result.

**Accessibility**: every control has a label and is at least 48 dp. One market row and one book level are each read as one sentence. Text contrast is at least 4.5 : 1 in both themes. Nothing is cut off at 200% text.
