package org.ole.planet.myplanet.lite

import android.os.Looper
import android.widget.EditText
import android.widget.RatingBar
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.testing.launchFragmentInContainer
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.ole.planet.myplanet.lite.dashboard.ResourceRating
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class RatingDialogTest {
    class HostFragment : Fragment(R.layout.item_dashboard_course_empty)

    private val inputs = mutableListOf<RatingInput>()
    private var outcome = CompletableDeferred<Boolean>()

    @Test
    fun `requires at least one star`() {
        withDialog(null) { dialog ->
            assertFalse(dialog.submitButton().isEnabled)

            dialog.stars().rating = 3f

            assertTrue(dialog.submitButton().isEnabled)
        }
    }

    @Test
    fun `keeps what was typed after a failure and closes after saving`() {
        withDialog(ResourceRating(4.0, 2, 2, "Before")) { dialog ->
            assertEquals(2f, dialog.stars().rating)
            assertEquals("Before", dialog.comment().text.toString())
            dialog.stars().rating = 5f
            dialog.comment().setText(" After ")

            dialog.submitButton().performClick()
            idle()
            assertFalse(dialog.submitButton().isEnabled)
            dialog.submitButton().performClick()
            idle()
            assertEquals(listOf(RatingInput(5, "After")), inputs)

            outcome.complete(false)
            idle()
            assertTrue(dialog.isShowing)
            assertEquals(5f, dialog.stars().rating)
            assertEquals(" After ", dialog.comment().text.toString())
            assertTrue(dialog.submitButton().isEnabled)

            outcome = CompletableDeferred(true)
            dialog.submitButton().performClick()
            idle()
            assertFalse(dialog.isShowing)
            assertEquals(2, inputs.size)
        }
    }

    @Test
    fun `closes with the screen that opened it`() {
        lateinit var dialog: AlertDialog
        val scenario = launchHost()
        scenario.onFragment { dialog = it.open(null) }
        idle()
        assertTrue(dialog.isShowing)

        scenario.moveToState(Lifecycle.State.DESTROYED)

        assertFalse(dialog.isShowing)
    }

    private fun withDialog(current: ResourceRating?, block: (AlertDialog) -> Unit) {
        launchHost().onFragment { fragment ->
            val dialog = fragment.open(current)
            idle()
            block(dialog)
        }
    }

    private fun launchHost() =
        launchFragmentInContainer<HostFragment>(
            themeResId = com.google.android.material.R.style.Theme_Material3_Light_NoActionBar,
        )

    private fun Fragment.open(current: ResourceRating?) =
        showRatingDialog(R.string.dashboard_courses_rate_title, "Course", current) {
            inputs.add(it)
            outcome.await()
        }

    private fun AlertDialog.submitButton() = getButton(AlertDialog.BUTTON_POSITIVE)

    private fun AlertDialog.stars() = findViewById<RatingBar>(R.id.resourceRatingStars)!!

    private fun AlertDialog.comment() = findViewById<EditText>(R.id.resourceRatingComment)!!

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
