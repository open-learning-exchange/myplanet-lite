package org.ole.planet.myplanet.lite

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.ole.planet.myplanet.lite.util.AppSectionLink
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], instrumentedPackages = ["androidx.loader.content"])
class DeepLinkResolverActivityTest {

    @Test
    fun `test valid post deep link starts SplashScreen`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("myplanetlite://post/123"))

        val controller = Robolectric.buildActivity(DeepLinkResolverActivity::class.java, intent)
        controller.create()

        val shadowActivity = shadowOf(controller.get())
        val nextIntent = shadowActivity.nextStartedActivity

        assertEquals(SplashScreen::class.java.name, nextIntent?.component?.className)
        assertEquals("123", nextIntent?.getStringExtra(DashboardActivity.EXTRA_DEEP_LINK_POST_ID))
    }

    @Test
    fun `test invalid deep link scheme finishes activity without starting next`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com/post/123"))

        val controller = Robolectric.buildActivity(DeepLinkResolverActivity::class.java, intent)
        controller.create()

        val shadowActivity = shadowOf(controller.get())
        assertNull(shadowActivity.nextStartedActivity)
    }

    @Test
    fun `test valid app section deep link starts SplashScreen`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://planet.gt/app/dashboard"))

        val controller = Robolectric.buildActivity(DeepLinkResolverActivity::class.java, intent)
        controller.create()

        val shadowActivity = shadowOf(controller.get())
        val nextIntent = shadowActivity.nextStartedActivity

        assertEquals(SplashScreen::class.java.name, nextIntent?.component?.className)
    }

    @Test
    fun `test course deep link keeps its target for the splash screen`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://planet.gt/app/courses/view/course-1"))

        val controller = Robolectric.buildActivity(DeepLinkResolverActivity::class.java, intent)
        controller.create()

        val nextIntent = shadowOf(controller.get()).nextStartedActivity

        assertEquals(SplashScreen::class.java.name, nextIntent?.component?.className)
        assertEquals(
            AppSectionLink(AppSectionLink.Section.COURSES, "course-1"),
            AppSectionLink.fromExtras(nextIntent),
        )
    }

    private fun isHandledByLite(url: String): Boolean {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(context.packageName)
        return context.packageManager.queryIntentActivities(intent, 0)
            .any { it.activityInfo.name == DeepLinkResolverActivity::class.java.name }
    }

    @Test
    fun `only course resource and team links with a language open the app`() {
        listOf(
            "https://planet.gt/spa/courses/view/abc",
            "https://planet.learning.ole.org/eng/resources/view/abc",
            "https://planet.gt/spa/teams/view/abc;voice=1",
            "http://192.168.1.73/eng/courses/view/abc",
            "https://planet.gt/app/courses/abc",
        ).forEach { url -> assertEquals(url, true, isHandledByLite(url)) }
        listOf(
            "https://planet.gt/spa/courses",
            "https://planet.gt/spa/voices/abc",
            "https://planet.gt/spa/",
            "https://example.com/spa/courses/view/abc",
        ).forEach { url -> assertEquals(url, false, isHandledByLite(url)) }
    }

    @Test
    fun `test unknown app section deep link finishes without starting next`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/app/dashboard"))

        val controller = Robolectric.buildActivity(DeepLinkResolverActivity::class.java, intent)
        controller.create()

        val shadowActivity = shadowOf(controller.get())
        assertNull(shadowActivity.nextStartedActivity)
    }

    @Test
    fun `test local http app section deep link starts SplashScreen`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("http://10.0.2.2/app/dashboard"))

        val controller = Robolectric.buildActivity(DeepLinkResolverActivity::class.java, intent)
        controller.create()

        val shadowActivity = shadowOf(controller.get())
        val nextIntent = shadowActivity.nextStartedActivity

        assertEquals(SplashScreen::class.java.name, nextIntent?.component?.className)
    }
}
