package dev.lotwise.core.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** The smallest area that every finger hits (SPEC.md §9). */
private val MinTouchSize = 48.dp

/** What two neighbours may share: the line between the two halves of a switch. */
private val SharedLine = 1.dp

/**
 * Everything that reacts to a tap has one of these [labels] for TalkBack, in any order, and at least
 * 48 x 48 dp for a finger. Two of them do not share a part of that, unless one lies on the other and
 * leaves it enough beside itself, as the button in a text field does.
 *
 * What the edge of a list or of the window cuts off does not count, so the window has to be large
 * enough for the whole content. The screen below a dialog is checked too, but only the texts and the
 * semantics tell what there is: an area that takes touches without them is not found.
 */
fun SemanticsNodeInteractionsProvider.assertControls(vararg labels: String) {
    // From what is drawn first to what is drawn last. The merged tree would also have the texts
    // that TalkBack skips.
    val controls = onAllNodes(hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes()
    controls.forEach { control ->
        val area = control.touchArea()
        assertTrue("No label: $control at $area", control.label().isNotEmpty())
        val min = control.px(MinTouchSize)
        val isLargeEnough = area.width >= min && area.height >= min
        assertTrue("\"${control.label()}\" has only ${control.inDp(area)}", isLargeEnough)
    }
    controls.forEachIndexed { index, lower ->
        controls.drop(index + 1).filter { it.root == lower.root }.forEach { upper ->
            val names = "\"${upper.label()}\" is on \"${lower.label()}\""
            assertTrue(names, lower.isFreeOf(upper))
        }
    }
    assertEquals(labels.sorted(), controls.map { it.label() }.sorted())
}

/**
 * What TalkBack says for this element: what it has to say itself, or else what the texts and icons in
 * it say. Another element that can be tapped speaks for itself.
 */
private fun SemanticsNode.label(): String {
    if (SemanticsProperties.HideFromAccessibility in config) return ""
    val own = config.getOrNull(SemanticsProperties.ContentDescription)
        ?: config.getOrNull(SemanticsProperties.Text)?.map { it.text }
        ?: children.filter { !it.config.isMergingSemanticsOfDescendants }.map { it.label() }
    return own.filter { it.isNotBlank() }.joinToString()
}

/** What Compose gives to it. That can be more than its size, but a finger only hits the window. */
private fun SemanticsNode.touchArea(): Rect = touchBoundsInRoot.intersect(window())

/** Whether a finger still hits this one with [upper] beside it or on it. */
private fun SemanticsNode.isFreeOf(upper: SemanticsNode): Boolean {
    val area = touchArea()
    val taken = upper.touchArea()
    val shared = area.intersect(taken)
    if (minOf(shared.width, shared.height) <= px(SharedLine)) return true
    val besideIt = listOf(
        taken.left - area.left,
        taken.top - area.top,
        area.right - taken.right,
        area.bottom - taken.bottom,
    )
    return shared == taken && besideIt.max() >= px(MinTouchSize)
}

private fun SemanticsNode.px(length: Dp): Float = with(layoutInfo.density) { length.toPx() }

private fun SemanticsNode.inDp(area: Rect): DpSize =
    with(layoutInfo.density) { area.size.toDpSize() }
