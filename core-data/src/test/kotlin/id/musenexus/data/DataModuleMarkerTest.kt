package id.musenexus.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DataModuleMarkerTest {

    @Test
    fun moduleIdAndSecurityDependencyAreWired() {
        assertEquals("id.musenexus.data", DataModuleMarker.moduleId)
        assertEquals("id.musenexus.security", DataModuleMarker.securityModuleId)
    }
}
