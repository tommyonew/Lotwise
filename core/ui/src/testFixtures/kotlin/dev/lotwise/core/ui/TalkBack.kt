package dev.lotwise.core.ui

import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsNodeInteraction

/**
 * The states that TalkBack gets from Android for this element and for everything in it, such as
 * "Selected". Find the element in the unmerged tree, because the merged one hides what is in it.
 *
 * The semantics of Compose are not enough for this: Compose turns them into one text for Android, and
 * leaves out "Selected" when the element also has a state description of its own.
 */
fun SemanticsNodeInteraction.statesForTalkBack(): List<String> =
    fetchSemanticsNode().statesForTalkBack()

private fun SemanticsNode.statesForTalkBack(): List<String> {
    val view = (root as ViewRootForTest).view
    val info = checkNotNull(view.accessibilityNodeProvider.createAccessibilityNodeInfo(id)) {
        "TalkBack does not get the element $id, for example because it is not on the screen"
    }
    // Newer than the oldest Android of the app. Robolectric simulates one that has it.
    val state = if (SDK_INT >= VERSION_CODES.R) info.stateDescription else error("Needs Android 11")
    return listOfNotNull(state?.toString()) +
        children.flatMap { it.statesForTalkBack() }
}
