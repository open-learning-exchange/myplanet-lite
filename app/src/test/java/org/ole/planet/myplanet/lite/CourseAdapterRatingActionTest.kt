package org.ole.planet.myplanet.lite

import android.content.Context
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class CourseAdapterRatingActionTest {
    private val context =
        ContextThemeWrapper(
            ApplicationProvider.getApplicationContext<Context>(),
            com.google.android.material.R.style.Theme_Material3_DayNight,
        )
    private val adapter =
        CourseAdapter(
            showProgress = true,
            showDownloadButton = true,
            imageLoaderProvider = { null },
            ensureImageLoader = {},
            categoriesProvider = { emptyList() },
        )
    private val rated = mutableListOf<String>()
    private val opened = mutableListOf<String>()

    @Test
    fun `shows an empty star that rates without opening the course`() {
        enableRating()
        submit(course("c1", null))

        val star = ratingView(bind(1))

        assertEquals(View.VISIBLE, star.visibility)
        assertEquals("\u2606", star.text.toString())
        assertEquals(context.getString(R.string.dashboard_courses_rate_action), star.contentDescription)
        assertTrue(star.minHeight >= 48 * context.resources.displayMetrics.density)
        assertTrue(star.minWidth >= 48 * context.resources.displayMetrics.density)
        star.performClick()
        assertEquals(listOf("c1"), rated)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `keeps the average and announces it with the action`() {
        enableRating()
        submit(course("c1", 4.5))

        val star = ratingView(bind(1))

        val average = context.getString(R.string.dashboard_courses_rating_format, 4.5)
        assertEquals(average, star.text.toString())
        assertTrue(star.contentDescription.contains(average))
    }

    @Test
    fun `a recycled card cannot rate once the action is not available`() {
        enableRating()
        submit(course("c1", 4.5))
        val holder = bind(1)
        adapter.onCourseRatingClick = null

        adapter.onBindViewHolder(holder, 1)

        val star = ratingView(holder)
        assertFalse(star.isClickable)
        assertFalse(star.isFocusable)
        assertFalse(star.hasOnClickListeners())
        assertNull(star.background)
        assertNull(star.contentDescription)
        assertEquals(View.VISIBLE, star.visibility)
    }

    @Test
    fun `updates only the rated course and keeps the active filter`() {
        submit(course("c1", 2.0), course("c2", 3.0), course("c3", null))
        adapter.updateTagFilter(setOf("c1", "c2"))
        waitForItems(3)

        adapter.updateCourseRating("c2", 5.0)
        waitUntil { ratings() == mapOf("c1" to 2.0, "c2" to 5.0) }

        assertEquals(mapOf("c1" to 2.0, "c2" to 5.0), ratings())
    }

    private fun enableRating() {
        adapter.onCourseRatingClick = { rated.add(it.id) }
        adapter.onCourseClick = { opened.add(it.id) }
    }

    private fun course(id: String, rating: Double?) = CourseItem(id, id, "", null, emptyList(), rating, null, null)

    private fun submit(vararg courses: CourseItem) {
        adapter.submitCourses(courses.toList())
        waitForItems(courses.size + 1)
    }

    private fun ratings(): Map<String, Double?> =
        adapter.currentList
            .filterIsInstance<CourseAdapter.CourseListItem.CourseItemWrapper>()
            .associate { it.course.id to it.course.rating }

    private fun waitForItems(count: Int) = waitUntil { adapter.itemCount == count }

    private fun waitUntil(condition: () -> Boolean) {
        repeat(100) {
            if (condition()) return
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun bind(position: Int): RecyclerView.ViewHolder {
        val holder = adapter.onCreateViewHolder(FrameLayout(context), adapter.getItemViewType(position))
        adapter.onBindViewHolder(holder, position)
        return holder
    }

    private fun ratingView(holder: RecyclerView.ViewHolder): TextView =
        holder.itemView.findViewById(R.id.dashboardCourseRating)
}
