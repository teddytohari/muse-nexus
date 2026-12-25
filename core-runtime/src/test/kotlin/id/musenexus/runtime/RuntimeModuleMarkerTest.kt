package id.musenexus.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class RuntimeModuleMarkerTest {

    @Test
    fun moduleIdAndAdaptersDependencyAreWired() {
        assertEquals("id.musenexus.runtime", RuntimeModuleMarker.moduleId)
        assertEquals("id.musenexus.adapters", RuntimeModuleMarker.adaptersModuleId)
    }
}
