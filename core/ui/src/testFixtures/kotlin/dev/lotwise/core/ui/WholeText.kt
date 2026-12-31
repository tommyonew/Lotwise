package dev.lotwise.core.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.roundToIntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** How a text is laid out, with its lines and its colour. */
fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    return layouts.single()
}

/**
 * The text is complete, it fits into its element, and all of that is on the screen. No word is broken
 * into two lines, unless it [canBreakWords].
 */
fun SemanticsNodeInteraction.assertIsWhole(
    canBreakWords: Boolean = false,
): SemanticsNodeInteraction {
    val layout = textLayout()
    val text = layout.layoutInput.text
    val lastLine = layout.lineCount - 1
    assertEquals("End of \"$text\"", text.length, layout.getLineEnd(lastLine, visibleEnd = true))
    if (!canBreakWords) {
        repeat(lastLine) {
            assertEquals("Line $it of \"$text\" ends", ' ', text[layout.getLineEnd(it) - 1])
        }
    }
    // Not hasVisualOverflow: for a short text with free space beside it, that is true as well.
    val width = (0..lastLine).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
    val height = layout.getLineBottom(lastLine)
    // One pixel more, because the size of an element is rounded to whole pixels.
    assertTrue("\"$text\" is too wide", width <= layout.size.width + 1)
    assertTrue("\"$text\" is too high", height <= layout.size.height + 1)
    val node = fetchSemanticsNode()
    // Compose cuts off what is outside of a list or a surface, but not what is outside of the window.
    val visible = node.boundsInRoot.intersect(node.window())
    assertEquals("On screen: \"$text\"", node.size, visible.roundToIntRect().size)
    return this
}

/**
 * All texts, also those that TalkBack skips because their row says them, are whole and apart from each
 * other. The [expected] ones are among them.
 */
fun SemanticsNodeInteractionsProvider.assertAllIsWhole(vararg expected: String) {
    // An empty one only keeps the space of a line.
    val isText = SemanticsMatcher("Has a text") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.isNotEmpty() }
    }
    val texts = onAllNodes(isText, useUnmergedTree = true)
    val nodes = texts.fetchSemanticsNodes()
    val shown = nodes.indices.map { texts[it].assertIsWhole().textLayout().layoutInput.text.text }
    assertEquals(emptySet<String>(), expected.toSet() - shown.toSet())
    nodes.forEachIndexed { index, node ->
        nodes.drop(index + 1).filter { it.root == node.root }.forEach {
            assertFalse("$node is on $it", node.boundsInRoot.overlaps(it.boundsInRoot))
        }
    }
}

/** The area of the window that the element is in. */
internal fun SemanticsNode.window(): Rect = with((root as ViewRootForTest).view) {
    Rect(0f, 0f, width.toFloat(), height.toFloat())
}
