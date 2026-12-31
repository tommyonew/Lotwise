package dev.lotwise.app

import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentDialog
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.test.waitUntilExactlyOneExists
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dagger.hilt.EntryPoints
import dev.lotwise.core.ui.LotwiseTheme
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

const val PHONE = "w360dp-h800dp"

/** The first width with the list and the stock side by side. */
const val SMALLEST_WIDE = "w840dp-h800dp-land"

/** In milliseconds. The first quote needs up to 5 seconds, and more when others build. */
const val LONG = 60_000L

val TABS = listOf("Market", "Orders", "Portfolio")

val IS_TAB = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

val IS_NOTICE = hasText("No connection. Prices are from ", substring = true)

@OptIn(ExperimentalTestApi::class)
typealias AppTest = AndroidComposeUiTest<MainActivity>

/** Starts the real activity in a window of the size [window]. */
@OptIn(ExperimentalTestApi::class)
fun appTest(window: String, fontScale: Float = 1f, block: suspend AppTest.() -> Unit) {
    RuntimeEnvironment.setQualifiers(window)
    RuntimeEnvironment.setFontScale(fontScale)
    // The first test of a process can take more than the usual minute while other builds run.
    val config = ComposeUiTestConfig(testTimeout = 5.minutes)
    runAndroidComposeUiTest(MainActivity::class.java, config, block)
}

/** Orders has tabs of its own, with other names. */
fun AppTest.tab(name: String) = onNode(hasText(name) and IS_TAB)

fun isRow(code: String) = hasContentDescription("$code, ", substring = true) and hasClickAction()

fun AppTest.row(code: String) = onNode(isRow(code))

fun AppTest.openStock(code: String) = row(code).performClick()

/** The name above an open stock. A row of the list is no heading, but a ticket has the same one. */
fun AppTest.stock(code: String) =
    onNode(hasText(code) and isHeading() and !hasAnyAncestor(isDialog()))

/** The text of the banner that says how old the prices are. It fails when there are two. */
fun AppTest.notice() = onNode(IS_NOTICE, useUnmergedTree = true)

/** What comes from the exchange or from the database takes a moment. */
fun AppTest.await(matcher: SemanticsMatcher): SemanticsNodeInteraction {
    waitUntilExactlyOneExists(matcher, LONG)
    return onNode(matcher)
}

/** In the list of the market, the rows of these stocks are selected, and no other one is. */
fun AppTest.assertMarked(vararg codes: String) {
    val rows = onAllNodes(isSelected() and hasContentDescription(" rupiah, ", substring = true))
        .fetchSemanticsNodes()
    assertEquals(
        codes.toList(),
        rows.map { it.config[SemanticsProperties.ContentDescription].first().substringBefore(",") },
    )
}

/** Goes to the window on top, as Android does it. */
fun AppTest.back() = runOnUiThread {
    val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing } as ComponentDialog?
    (dialog?.onBackPressedDispatcher ?: activity!!.onBackPressedDispatcher).onBackPressed()
}

/** Starts the app again after Android has ended its process, so only the saved state is left. */
fun AppTest.restart() = runOnUiThread {
    val old = activity!!
    old.lifecycle.addObserver(
        LifecycleEventObserver { _, event ->
            // Without this, the view models would go on, as they do when the window is turned.
            if (event == Lifecycle.Event.ON_DESTROY) old.viewModelStore.clear()
        },
    )
    old.recreate()
}

fun ticketTitled(title: String) = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

fun field(label: String) = hasSetTextAction() and hasText(label)

fun SemanticsNodeInteraction.assertInput(text: String) = assert(
    SemanticsMatcher("Has the input $text") {
        it.config[SemanticsProperties.EditableText].text == text
    },
)

/** Fills in the [lots] of the open ticket and taps its button. The [side] is "Buy" or "Sell". */
fun AppTest.placeOrder(side: String, lots: Int) {
    onNode(field("Lots")).performTextReplacement("$lots")
    await(hasText("$side $lots lots") and isEnabled()).performScrollTo().performClick()
}

/** Two taps that are so quick that nothing is drawn in between. */
fun SemanticsNodeInteraction.clickTwice() = performSemanticsAction(SemanticsActions.OnClick) {
    it()
    it()
}

fun SemanticsNodeInteraction.assertEndsAbove(line: Dp) {
    val bounds = getBoundsInRoot()
    assertTrue("$bounds is not above $line", bounds.bottom <= line && bounds.top >= 0.dp)
}

fun SemanticsNodeInteraction.assertBetween(left: Dp, right: Dp) {
    val bounds = getBoundsInRoot()
    val isBetween = bounds.left >= left && bounds.right <= right
    assertTrue("$bounds is not between $left and $right", isBetween)
}

/** Nothing of the element is above the [top] or below the [bottom], where a bar can cover it. */
fun SemanticsNodeInteraction.assertIsBetween(top: Dp, bottom: Dp): SemanticsNodeInteraction {
    val bounds = getUnclippedBoundsInRoot()
    val isBetween = bounds.top >= top && bounds.bottom <= bottom
    assertTrue("$bounds is not between $top and $bottom", isBetween)
    return this
}

/** A finger goes [up] from the middle of the element, or down, and stops before it lets go. */
fun SemanticsNodeInteraction.drag(up: Dp) = performTouchInput {
    swipeWithVelocity(center, center - Offset(0f, up.toPx()), endVelocity = 0f)
}

/** TalkBack goes to these [texts] in this order, and perhaps to others in between. */
fun AppTest.assertTalkBackOrder(vararg texts: String) {
    val nodes = texts.map { onNodeWithText(it).fetchSemanticsNode() }
    val root = nodes.first().root as ViewRootForTest
    shadowOf(root.view.context.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
    root.forceAccessibilityForTesting(true)
    waitForIdle()
    val talkBack = root.view.accessibilityNodeProvider
    // Android keeps the order to itself. Compose tells it in this way, for tests alone.
    val key = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
    val order = generateSequence(nodes.first().id) { id ->
        val info = checkNotNull(talkBack.createAccessibilityNodeInfo(id))
        talkBack.addExtraDataToAccessibilityNodeInfo(id, info, key, null)
        info.extras.getInt(key, -1).takeIf { it != -1 }
    }
    val names = nodes.map { it.id }.zip(texts).toMap()
    assertEquals(texts.toList(), order.take(100).mapNotNull { names[it] }.toList())
}

/** captureScreen of :core:ui cannot do it, because the screens need an activity with Hilt. */
@OptIn(ExperimentalRoborazziApi::class)
fun AppTest.capture(name: String) {
    waitForIdle()
    // Android sometimes throws away what Compose has drawn, and then the window is empty.
    onAllNodes(isRoot()).fetchSemanticsNodes().forEach {
        (it.root as ViewRootForTest).view.invalidate()
    }
    captureScreenRoboImage("$name.png")
}

/** What the system covers of every window, in dp. The [cutout] is on the left. */
fun AppTest.setInsets(
    top: Int = 0,
    bottom: Int = 0,
    keyboard: Int = 0,
    cutout: Int = 0,
    right: Int = 0,
) {
    waitForIdle()
    val views = onAllNodes(isRoot()).fetchSemanticsNodes()
        .map { (it.root as ViewRootForTest).view.rootView }
    val density = views.first().resources.displayMetrics.density
    fun px(dp: Int) = (dp * density).toInt()
    val insets = WindowInsetsCompat.Builder()
        .setInsets(Type.statusBars(), Insets.of(0, px(top), 0, 0))
        .setInsets(Type.navigationBars(), Insets.of(0, 0, px(right), px(bottom)))
        .setInsets(Type.displayCutout(), Insets.of(px(cutout), 0, 0, 0))
        .setInsets(Type.ime(), Insets.of(0, 0, 0, px(keyboard)))
        .setVisible(Type.ime(), keyboard > 0)
        .build()
    runOnUiThread { views.forEach { ViewCompat.dispatchApplyWindowInsets(it, insets) } }
}

/** A window that gets another [width] while the activity goes on. */
class TestWindow(width: Dp) : WindowInfo {
    var width by mutableStateOf(width)
    override val isWindowFocused = true
    override val containerDpSize get() = DpSize(width, 800.dp)
}

fun MainActivity.showAppIn(window: WindowInfo) = setContent {
    CompositionLocalProvider(LocalWindowInfo provides window) {
        LotwiseTheme { LotwiseApp(onDropLink = {}, onLoseNextReply = {}) }
    }
}

/** Ends what the app only ends together with the process. It would run on in the next tests. */
fun endTheApp() = runTest {
    val app = EntryPoints.get(
        ApplicationProvider.getApplicationContext(),
        DataInternals::class.java,
    )
    // In this order, because the app may still be saving the last prices.
    app.appScope().coroutineContext.job.cancelAndJoin()
    app.dataScope().coroutineContext.job.cancelAndJoin()
    app.closeDatabase()
}

/**
 * The composable functions that run during the [block], and whose name with its package has this
 * [start]. The Compose compiler names them.
 */
@OptIn(InternalComposeTracingApi::class)
fun runsOf(start: String, block: () -> Unit): List<String> {
    val runs = mutableListOf<String>()
    Composer.setTracer(
        object : CompositionTracer {
            override fun isTraceInProgress() = true

            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if (info.startsWith(start)) runs += info
            }

            override fun traceEventEnd() = Unit
        },
    )
    try {
        block()
    } finally {
        Composer.setTracer(null)
    }
    return runs
}
