package org.ole.planet.myplanet.lite.profile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProfileGenderPreservationTest {
    private fun values(gender: String?) = ProfileFormValues(
        firstName = null, middleName = null, lastName = null, email = null,
        phoneNumber = "123", birthDateIso = null, birthYear = null, age = null,
        gender = gender, language = null, level = null,
    )

    @Test
    fun unchangedGenderSurvivesAndChangedGenderIsSaved() {
        for (stored in listOf("other", "future-value")) {
            val document = JSONObject().put("gender", stored)
            applyFormValuesToDocument(document, values(null))
            assertEquals(stored, document.getString("gender"))
            applyFormValuesToDocument(document, values("female"))
            assertEquals("female", document.getString("gender"))
        }
    }
}
