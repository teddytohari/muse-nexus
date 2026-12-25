package id.musenexus.adapters

import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderAdaptersMarkerTest {

    @Test
    fun moduleIdFollowsProjectNamespace() {
        assertEquals("id.musenexus.adapters", ProviderAdaptersMarker.moduleId)
    }
}
