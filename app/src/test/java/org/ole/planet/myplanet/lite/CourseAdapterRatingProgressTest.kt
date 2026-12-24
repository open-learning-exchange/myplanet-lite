package org.ole.planet.myplanet.lite

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class CourseAdapterRatingProgressTest {
    @Test
    fun `hides the rating and progress that are unknown`() {
        val card = bindCard(rating = null, progressPercent = null)

        assertEquals(View.GONE, card.findViewById<View>(R.id.dashboardCourseRating).visibility)
        assertEquals(View.GONE, card.findViewById<View>(R.id.dashboardCourseProgressContainer).visibility)
    }

    @Test
    fun `shows the known rating and zero progress`() {
        val card = bindCard(rating = 4.09, progressPercent = 0)

        val rating = card.findViewById<TextView>(R.id.dashboardCourseRating)
        assertEquals(View.VISIBLE, rating.visibility)
        assertEquals(card.context.getString(R.string.dashboard_courses_rating_format, 4.09), rating.text.toString())
        assertEquals(View.VISIBLE, card.findViewById<View>(R.id.dashboardCourseProgressContainer).visibility)
        assertEquals(
            card.context.getString(R.string.dashboard_course_progress_value, 0),
            card.findViewById<TextView>(R.id.dashboardCourseProgress).text.toString(),
        )
    }

    private fun bindCard(rating: Double?, progressPercent: Int?): View {
        val context = ContextThemeWrapper(
            ApplicationProvider.getApplicationContext<Context>(),
            com.google.android.material.R.style.Theme_Material3_DayNight,
        )
        val adapter = CourseAdapter(
            showProgress = true,
            showDownloadButton = true,
            imageLoaderProvider = { null },
            ensureImageLoader = {},
            categoriesProvider = { emptyList() },
        )
        adapter.submitCourses(
            listOf(CourseItem("c1", "Course", "", null, emptyList(), rating, progressPercent, null)),
        )
        repeat(50) {
            if (adapter.itemCount < 2) {
                Thread.sleep(20)
                shadowOf(android.os.Looper.getMainLooper()).idle()
            }
        }
        val holder = adapter.onCreateViewHolder(FrameLayout(context), adapter.getItemViewType(1))
        adapter.onBindViewHolder(holder, 1)
        return holder.itemView
    }
}
