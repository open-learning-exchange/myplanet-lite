package org.ole.planet.myplanet.lite

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], instrumentedPackages = ["androidx.loader.content"])
class DashboardResourcesOnViewCreatedExtensionsTest {
    private lateinit var context: Context
    private lateinit var view: View
    private lateinit var sortOrderToggle: ImageButton

    @Before
    fun setup() {
        context =
            ContextThemeWrapper(
                ApplicationProvider.getApplicationContext(),
                R.style.Theme_MyPlanetLite,
            )
        view = LayoutInflater.from(context).inflate(R.layout.fragment_dashboard_resources_page, null)
        sortOrderToggle = view.findViewById(R.id.resourcesSortOrderToggle)
    }

    @Test
    fun testUpdateSortOrderIcon_MappedToRealImplementation() {
        val fragment = mock<DashboardResourcesPageFragment>()

        var isDescending = false
        var loadedMain = true
        var loadedTeam = true

        whenever(fragment.view).thenReturn(view)
        whenever(fragment.requireContext()).thenReturn(context)
        whenever(fragment.getString(org.mockito.kotlin.any())).thenReturn("string")

        whenever(fragment.isSortDescending).thenAnswer { isDescending }
        Mockito
            .doAnswer {
                isDescending = it.getArgument(0)
                null
            }.whenever(fragment)
            .isSortDescending = org.mockito.kotlin.any()

        whenever(fragment.hasLoadedMainResources).thenAnswer { loadedMain }
        Mockito
            .doAnswer {
                loadedMain = it.getArgument(0)
                null
            }.whenever(fragment)
            .hasLoadedMainResources = org.mockito.kotlin.any()

        whenever(fragment.hasLoadedTeamResources).thenAnswer { loadedTeam }
        Mockito
            .doAnswer {
                loadedTeam = it.getArgument(0)
                null
            }.whenever(fragment)
            .hasLoadedTeamResources = org.mockito.kotlin.any()

        fragment.setupResourcesView(view)

        assertFalse(isDescending)

        val shadowDrawableInitial = shadowOf(sortOrderToggle.drawable)
        assertEquals(R.drawable.ic_sort_ascending_24, shadowDrawableInitial.createdFromResId)

        sortOrderToggle.performClick()

        assertTrue(isDescending)
        assertFalse(loadedMain)
        assertFalse(loadedTeam)

        val shadowDrawableUpdated = shadowOf(sortOrderToggle.drawable)
        assertEquals(R.drawable.ic_sort_descending_24, shadowDrawableUpdated.createdFromResId)
    }
}
