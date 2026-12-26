package id.musenexus.app

import id.musenexus.adapters.ProviderAdaptersMarker
import id.musenexus.data.DataModuleMarker
import id.musenexus.domain.AppIdentity
import id.musenexus.runtime.RuntimeModuleMarker
import id.musenexus.security.SecurityModuleMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigSmokeTest {

    @Test
    fun debugBuildConfigUsesExpectedApplicationIdAndVersion() {
        assertTrue(BuildConfig.APPLICATION_ID.startsWith(AppIdentity.PACKAGE_NAMESPACE))
        assertEquals("0.5.0-batch5", BuildConfig.VERSION_NAME)
    }

    @Test
    fun allModuleMarkersAreReachableFromAppAndroid() {
        assertEquals("id.musenexus.security", SecurityModuleMarker.moduleId)
        assertEquals("id.musenexus.data", DataModuleMarker.moduleId)
        assertEquals("id.musenexus.security", DataModuleMarker.securityModuleId)
        assertEquals("id.musenexus.adapters", ProviderAdaptersMarker.moduleId)
        assertEquals("id.musenexus.runtime", RuntimeModuleMarker.moduleId)
        assertEquals("id.musenexus.adapters", RuntimeModuleMarker.adaptersModuleId)
    }
}
