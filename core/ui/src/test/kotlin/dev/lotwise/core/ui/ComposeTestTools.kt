package dev.lotwise.core.ui

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertFalse

/** TalkBack announces a change of the element, but does not interrupt what it is saying. */
val isAnnouncedPolitely =
    SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

/** How a text is laid out, with its lines and its colour. */
fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    return layouts.single()
}

fun SemanticsNodeInteraction.assertNothingIsCutOff() {
    val layout = textLayout()
    assertFalse("${layout.layoutInput.text} is cut off", layout.hasVisualOverflow)
}
