package id.musenexus.app

import android.app.Application
import android.content.ComponentCallbacks2
import id.musenexus.app.di.AppContainer
import id.musenexus.app.di.DefaultAppContainer
import id.musenexus.domain.resource.MemoryPressureLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application entry point for MUSE NEXUS.
 * - Lazy manual DI via [container] keeps startup lean for 6 GB RAM Android devices.
 * - Bridges Android memory trim callbacks directly into [id.musenexus.runtime.resource.ResourceBudgetManager].
 * - Zero permanent foreground services.
 */
class MuseNexusApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val container: AppContainer by lazy {
        DefaultAppContainer(this)
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            container.runStartupInitialization()
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val pressure = when {
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> MemoryPressureLevel.RUNNING_CRITICAL
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> MemoryPressureLevel.RUNNING_LOW
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> MemoryPressureLevel.RUNNING_MODERATE
            else -> MemoryPressureLevel.NORMAL
        }
        appScope.launch {
            container.resourceBudgetManager.updateMemoryPressure(pressure)
        }
    }
}
