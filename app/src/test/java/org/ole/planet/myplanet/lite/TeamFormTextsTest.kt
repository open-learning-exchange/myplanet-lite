package org.ole.planet.myplanet.lite

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.testing.launchFragment
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TeamFormTextsTest {
    @Test
    fun `create enterprise form uses enterprise texts`() =
        assertTexts<CreateTeamDialogFragment>(true, enterpriseTexts)

    @Test
    fun `edit enterprise form uses enterprise texts`() =
        assertTexts<EditTeamDialogFragment>(true, enterpriseTexts)

    @Test
    fun `create team form keeps team texts`() =
        assertTexts<CreateTeamDialogFragment>(false, teamTexts)

    @Test
    fun `edit team form keeps team texts`() =
        assertTexts<EditTeamDialogFragment>(false, teamTexts)

    private inline fun <reified F : DialogFragment> assertTexts(enterprise: Boolean, expected: List<String>) {
        val arguments = Bundle().apply { putBoolean("enterprise_mode", enterprise) }
        launchFragment<F>(fragmentArgs = arguments, themeResId = R.style.Theme_MyPlanetLite).use { scenario ->
            scenario.onFragment { fragment ->
                val dialog = fragment.requireDialog() as AlertDialog
                val nameLayout = dialog.findViewById<TextInputLayout>(R.id.createTeamNameLayout)!!
                nameLayout.editText!!.setText("")
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                val actual = listOf(
                    nameLayout.hint.toString(),
                    dialog.findViewById<MaterialSwitch>(R.id.createTeamPublic)!!.text.toString(),
                    nameLayout.error.toString(),
                    dialog.findViewById<View>(R.id.createTeamCover)!!.contentDescription.toString(),
                )
                assertEquals(expected, actual)
            }
        }
    }

    private companion object {
        val enterpriseTexts = listOf(
            "Enterprise name",
            "Public enterprise",
            "Enter an enterprise name.",
            "Enterprise cover image",
        )
        val teamTexts = listOf("Team name", "Public team", "Enter a team name.", "Team cover image")
    }
}
