package com.amin.robloxbooster

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.amin.robloxbooster.data.Prefs
import com.amin.robloxbooster.ui.BoosterRoot
import com.amin.robloxbooster.ui.theme.BoosterTheme
import java.util.Locale

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        val code = Prefs.localeCode(newBase)
        super.attachBaseContext(if (code == "system") newBase else wrapLocale(newBase, code))
    }

    private fun wrapLocale(base: Context, code: String): Context {
        val locale = Locale(code)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Runtime permission for session milestone notifications (Android 13+).
        if (Build.VERSION.SDK_INT >= 33 && savedInstanceState == null) {
            val granted = checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        val prefs = Prefs.get(this)
        setContent {
            val locale by prefs.locale.collectAsState()
            val themeMode by prefs.themeMode.collectAsState()
            val accent by prefs.accent.collectAsState()

            val dark = when (themeMode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }

            // Language switch needs a full recreate (attachBaseContext re-reads locale).
            var appliedLocale by remember { mutableStateOf(locale) }
            LaunchedEffect(locale) {
                if (appliedLocale != locale) {
                    appliedLocale = locale
                    recreate()
                }
            }

            BoosterTheme(accentId = accent, darkTheme = dark, forceDark = dark) {
                BoosterRoot(
                    viewModel = androidx.lifecycle.viewmodel.compose.viewModel(
                        factory = MainViewModelFactory(application)
                    )
                )
            }
        }
    }
}
