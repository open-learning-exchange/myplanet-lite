package org.ole.planet.myplanet.lite

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore
import org.ole.planet.myplanet.lite.util.AppNavigator

abstract class BaseActivity : AppCompatActivity() {
    protected open val requiresSession: Boolean
        get() = true

    override fun onCreate(savedInstanceState: Bundle?) {
        LanguagePreferences.applySavedLocale(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null && requiresSession) {
            returnToSplashIfSessionEnded()
        }
    }

    private fun returnToSplashIfSessionEnded() {
        if (ProfileCredentialsStore.getStoredCredentials(applicationContext) != null) {
            return
        }
        AppNavigator.navigateToSplash(this)
        finish()
    }

    protected fun applyDeviceOrientationLock() {
        val isTablet = resources.configuration.smallestScreenWidthDp >= 600
        requestedOrientation = if (isTablet) {
            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }

    protected fun setupEdgeToEdgePadding(rootView: View) {
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
    }
}
