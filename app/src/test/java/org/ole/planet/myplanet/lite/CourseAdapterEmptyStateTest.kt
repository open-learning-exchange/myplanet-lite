package org.ole.planet.myplanet.lite

import android.content.Context
import android.os.Looper
import android.view.ContextThemeWrapper
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class CourseAdapterEmptyStateTest {
    private val adapter = CourseAdapter(
        showProgress = false,
        showDownloadButton = false,
        imageLoaderProvider = { null },
        ensureImageLoader = {},
        categoriesProvider = { emptyList() },
    )

    @Test
    fun `shows only the header while courses are loading`() {
        adapter.submitCourses(emptyList())
        settle()

        assertEquals(1, adapter.itemCount)
    }

    @Test
    fun `shows the empty message below the header`() {
        adapter.submitCourses(emptyList(), emptyMessageRes = R.string.dashboard_courses_empty)
        awaitItemCount(2)

        assertFalse(adapter.hasCourses())
        assertTrue(adapter.isFullWidth(1))
        assertEquals(R.string.dashboard_courses_empty, emptyMessage())
    }

    @Test
    fun `shows the search message when the filter hides every course`() {
        adapter.submitCourses(listOf(course()), emptyMessageRes = R.string.dashboard_courses_empty)
        adapter.updateTagFilter(setOf("other"))
        awaitEmptyMessage()

        assertTrue(adapter.hasCourses())
        assertEquals(R.string.dashboard_courses_search_empty, emptyMessage())
    }

    @Test
    fun `keeps the loaded courses when a later request fails`() {
        adapter.submitCourses(listOf(course()), emptyMessageRes = R.string.dashboard_courses_empty)
        adapter.showEmptyMessage(R.string.dashboard_courses_loading_error)
        awaitItemCount(2)

        assertTrue(adapter.currentList[1] is CourseAdapter.CourseListItem.CourseItemWrapper)
    }

    @Test
    fun `renders the empty message text`() {
        adapter.submitCourses(emptyList(), emptyMessageRes = R.string.dashboard_courses_empty)
        awaitItemCount(2)
        val context = ContextThemeWrapper(
            ApplicationProvider.getApplicationContext<Context>(),
            R.style.Theme_MyPlanetLite,
        )

        val holder = adapter.onCreateViewHolder(FrameLayout(context), adapter.getItemViewType(1))
        adapter.onBindViewHolder(holder, 1)

        assertEquals(
            context.getString(R.string.dashboard_courses_empty),
            holder.itemView.findViewById<TextView>(R.id.dashboardCourseEmptyMessage).text.toString(),
        )
    }

    private fun course() = CourseItem("c1", "Course", "", null, emptyList(), null, null, null)

    private fun emptyMessage() = (adapter.currentList[1] as CourseAdapter.CourseListItem.Empty).messageRes

    private fun awaitItemCount(count: Int) = await { adapter.itemCount == count }

    private fun awaitEmptyMessage() = await { adapter.currentList.any { it is CourseAdapter.CourseListItem.Empty } }

    private fun settle() = repeat(10) { idle() }

    private fun await(condition: () -> Boolean) {
        repeat(100) { if (!condition()) idle() }
        assertTrue(condition())
    }

    private fun idle() {
        Thread.sleep(20)
        shadowOf(Looper.getMainLooper()).idle()
    }
}
