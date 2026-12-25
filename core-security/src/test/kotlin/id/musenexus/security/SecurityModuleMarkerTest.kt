package id.musenexus.security

import org.junit.Assert.assertEquals
import org.junit.Test

class SecurityModuleMarkerTest {

    @Test
    fun moduleIdFollowsProjectNamespace() {
        assertEquals("id.musenexus.security", SecurityModuleMarker.moduleId)
    }
}
