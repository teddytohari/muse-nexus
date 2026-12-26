package id.musenexus.app

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musenexus.app.ui.navigation.MuseNexusApp
import id.musenexus.app.ui.theme.MuseNexusTheme
import id.musenexus.domain.model.LocalePreference
import id.musenexus.domain.model.ThemePreference
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val appContainer by lazy { (application as MuseNexusApplication).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val preferences by appContainer.appPreferencesRepository.preferences
                .collectAsStateWithLifecycle(initialValue = null)

            val darkTheme = when (preferences?.preferredTheme) {
                ThemePreference.DARK -> true
                ThemePreference.LIGHT -> false
                ThemePreference.SYSTEM, null -> isSystemInDarkTheme()
            }

            val baseContext = LocalContext.current
            val baseConfig = LocalConfiguration.current
            val preferredLocale = preferences?.preferredLocale ?: LocalePreference.INDONESIAN
            val (localizedContext, localizedConfig) = remember(baseContext, baseConfig, preferredLocale) {
                createLocalizedResourcesWrapper(baseContext, baseConfig, preferredLocale)
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig
            ) {
                MuseNexusTheme(darkTheme = darkTheme) {
                    MuseNexusApp(
                        container = appContainer,
                        preferences = preferences
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        appContainer.connectivityMonitor.start()
        (application as? MuseNexusApplication)?.resetMemoryPressureOnForeground()
    }

    override fun onStop() {
        appContainer.connectivityMonitor.stop()
        super.onStop()
    }

    private fun createLocalizedResourcesWrapper(
        base: Context,
        baseConfig: Configuration,
        pref: LocalePreference
    ): Pair<Context, Configuration> {
        val targetLocale = when (pref) {
            LocalePreference.INDONESIAN -> Locale("id", "ID")
            LocalePreference.ENGLISH -> Locale.ENGLISH
            LocalePreference.SYSTEM -> return base to baseConfig
        }
        val config = Configuration(baseConfig).apply { setLocale(targetLocale) }
        val localizedResources: Resources = base.createConfigurationContext(config).resources
        val wrapper = object : ContextWrapper(base) {
            override fun getResources(): Resources = localizedResources
        }
        return wrapper to config
    }
}
