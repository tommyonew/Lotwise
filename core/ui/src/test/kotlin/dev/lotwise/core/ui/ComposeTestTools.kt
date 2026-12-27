package dev.lotwise.core.ui

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.roundToIntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** TalkBack announces a change of the element, but does not interrupt what it is saying. */
val isAnnouncedPolitely =
    SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

/** How a text is laid out, with its lines and its colour. */
fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    return layouts.single()
}

/** Every letter has a place inside the element, and every part of the element is on the screen. */
fun SemanticsNodeInteraction.assertNothingIsCutOff() {
    val layout = textLayout()
    val text = layout.layoutInput.text
    val lastLine = layout.lineCount - 1
    val width = (0..lastLine).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
    assertEquals("The end of \"$text\"", text.length, layout.getLineEnd(lastLine))
    // One pixel more, because the size of an element is rounded to whole pixels.
    assertTrue("\"$text\" is too wide", width <= layout.size.width + 1)
    assertTrue("\"$text\" is too high", layout.getLineBottom(lastLine) <= layout.size.height + 1)

    val node = fetchSemanticsNode()
    assertEquals(
        "The visible part of \"$text\"",
        node.size,
        node.boundsInRoot.roundToIntRect().size,
    )
}
