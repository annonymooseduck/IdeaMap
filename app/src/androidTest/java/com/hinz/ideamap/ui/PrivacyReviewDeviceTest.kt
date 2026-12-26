package com.hinz.ideamap.ui

import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.redaction.PreviewApproval
import com.hinz.ideamap.redaction.RedactionDraft
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivacyReviewDeviceTest {
    private val automation get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    @Test
    fun approvalRequiresTheCurrentExactPreview() {
        val initial = RedactionDraft(
            sessionId = "fictional-privacy-review",
            revision = "fictional-first-revision",
            source = "Nora Bell brings chairs. Nora will visit the blue shed.",
            preview = "[PERSON_1] brings chairs. Nora will visit the blue shed.",
            mappingJson = """{"[PERSON_1]":"Nora Bell"}""",
            state = "PREVIEW",
        )
        val revised = initial.copy(
            revision = "fictional-second-revision",
            preview = "[PERSON_1] brings chairs. Nora will visit the green shed.",
        )
        val draft = mutableStateOf(initial)
        val model = mutableStateOf("gemini-2.5-flash")
        val approvals = CopyOnWriteArrayList<PreviewApproval>()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme(colorScheme = midnightAndIce) {
                        Surface {
                            Column(
                                Modifier.fillMaxSize()
                                    .systemBarsPadding()
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp),
                            ) {
                                PrivacyReview(
                                    draft = draft.value,
                                    model = model.value,
                                    enabled = true,
                                    onHide = {},
                                    onRemove = {},
                                    onConfirm = { approvals.add(it) },
                                )
                            }
                        }
                    }
                }
            }

            waitFor("Exact note text to send to Google")
            waitFor(initial.preview)
            assertFalse(canApprove())

            openConfirmation()
            click("Cancel")
            waitForDialogToClose()
            assertTrue("Cancelling never confirms the preview", approvals.isEmpty())

            openConfirmation()
            scenario.onActivity { draft.value = revised }
            waitForDialogToClose()
            assertFalse("A changed preview must be reviewed again", canApprove())
            assertTrue(approvals.isEmpty())

            openConfirmation()
            scenario.onActivity { model.value = "gemini-2.5-pro" }
            waitForDialogToClose()
            assertFalse("A changed destination model must be reviewed again", canApprove())
            assertTrue(approvals.isEmpty())

            openConfirmation()
            click("Queue approved note")
            waitForDialogToClose()
            assertEquals(
                listOf(PreviewApproval(revised.sessionId, revised.revision, revised.preview, "gemini-2.5-pro")),
                approvals.toList(),
            )
        }
    }

    private fun canApprove(): Boolean = scrollTo(APPROVE).ancestors().any { node ->
        node.isEnabled && node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
    }

    private fun openConfirmation() {
        val checkbox = scrollTo(REVIEW)
        if (!checkbox.ancestors().any { it.isCheckable && it.isChecked }) {
            click(REVIEW)
        }
        scrollTo(APPROVE)
        click(APPROVE)
        waitFor(CONFIRMATION)
    }

    private fun waitForDialogToClose() {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        do {
            if (findLabel(CONFIRMATION) == null && findLabel(APPROVE) != null) return
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("The fictional confirmation did not close")
    }

    private fun click(label: String) {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        do {
            val control = findLabel(label)?.ancestors()?.firstOrNull { it.isClickable && it.isEnabled }
            if (control != null) {
                assertTrue(control.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                return
            }
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("The fictional control is unavailable: $label")
    }

    private fun scrollTo(label: String): AccessibilityNodeInfo {
        for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            for (step in 1..8) {
                findLabel(label)?.let { return it }
                val scroller = nodes().firstOrNull { node ->
                    node.isVisibleToUser && node.isScrollable && node.actionList.any { it.id == action }
                } ?: break
                if (!scroller.performAction(action)) break
                SystemClock.sleep(300)
            }
        }
        return waitFor(label)
    }

    private fun waitFor(label: String): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        do {
            findLabel(label)?.let { return it }
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("Missing fictional privacy review control: $label")
    }

    private fun findLabel(label: String) = nodes().firstOrNull {
        it.isVisibleToUser && (it.text?.toString() == label || it.contentDescription?.toString() == label)
    }

    private fun nodes(): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 33) automation.clearCache()
        val root = automation.rootInActiveWindow ?: return emptyList()
        if (root.packageName != "com.hinz.ideamap") return emptyList()
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo) {
            nodes += node
            repeat(node.childCount) { node.getChild(it)?.let(::visit) }
        }
        visit(root)
        return nodes
    }

    private fun AccessibilityNodeInfo.ancestors() = generateSequence(this) { it.parent }

    private companion object {
        const val REVIEW = "I reviewed the entire preview, including names and indirect identifiers, and approve this text for Google."
        const val APPROVE = "Approve and queue"
        const val CONFIRMATION = "Queue this preview for Google?"
    }
}
