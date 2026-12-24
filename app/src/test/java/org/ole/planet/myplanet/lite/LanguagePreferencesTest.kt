package org.ole.planet.myplanet.lite

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LanguagePreferencesTest {

    private lateinit var context: Context
    private val supportedLanguageTags = listOf("en", "es", "fr")
    private val PREFS_NAME = "server_preferences"
    private val KEY_SELECTED_LANGUAGE = "selected_language"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        org.ole.planet.myplanet.lite.util.SecurePreferencesProvider.injectedPreferences = prefs
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
    }

    @org.junit.After
    fun tearDown() {
        org.ole.planet.myplanet.lite.util.SecurePreferencesProvider.injectedPreferences = null
    }

    @Test
    fun testSetSelectedLanguage() {
        val isChanged = LanguagePreferences.setSelectedLanguage(context, "es")
        assertTrue(isChanged)

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedLang = prefs.getString(KEY_SELECTED_LANGUAGE, null)
        assertEquals("es", savedLang)

        val isChangedAgain = LanguagePreferences.setSelectedLanguage(context, "es")
        assertFalse(isChangedAgain)

        val isBlankChanged = LanguagePreferences.setSelectedLanguage(context, "  ")
        assertTrue(isBlankChanged)
        val defaultLang = prefs.getString(KEY_SELECTED_LANGUAGE, null)
        assertEquals("en", defaultLang)
    }

    @Test
    fun testGetSelectedLanguage() {
        var selectedLang = LanguagePreferences.getSelectedLanguage(context)
        assertEquals("en", selectedLang)

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SELECTED_LANGUAGE, "fr").apply()

        selectedLang = LanguagePreferences.getSelectedLanguage(context)
        assertEquals("fr", selectedLang)
    }

    @Test
    fun testApplySavedLocale() {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SELECTED_LANGUAGE, "es").apply()

        assertEquals("", AppCompatDelegate.getApplicationLocales().toLanguageTags())

        LanguagePreferences.applySavedLocale(context)

        val storedLang = prefs.getString(KEY_SELECTED_LANGUAGE, null)
        assertEquals("es", storedLang)
    }
}
