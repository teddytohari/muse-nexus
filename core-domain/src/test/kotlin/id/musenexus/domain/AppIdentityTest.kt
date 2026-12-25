package id.musenexus.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppIdentityTest {

    @Test
    fun productIdentityMatchesSpecification() {
        assertEquals("MUSE NEXUS", AppIdentity.PRODUCT_NAME)
        assertEquals("id.musenexus", AppIdentity.PACKAGE_NAMESPACE)
        assertEquals("Batch 0 Scaffold", AppIdentity.STAGE_MARKER)
    }

    @Test
    fun activeModulesContainAllSixPlannedModules() {
        val expected = listOf(
            ":core-domain",
            ":core-security",
            ":core-data",
            ":provider-adapters",
            ":core-runtime",
            ":app-android"
        )
        assertEquals(expected, AppIdentity.ACTIVE_MODULES)
        assertTrue(AppIdentity.ACTIVE_MODULES.distinct().size == expected.size)
    }
}
