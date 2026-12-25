package id.musenexus.domain

/**
 * Canonical product metadata shared across all MUSE NEXUS modules.
 * Contains zero Android dependencies so it remains portable to desktop/web clients.
 */
object AppIdentity {
    const val PRODUCT_NAME: String = "MUSE NEXUS"
    const val PACKAGE_NAMESPACE: String = "id.musenexus"
    const val STAGE_MARKER: String = "Batch 0 Scaffold"

    val ACTIVE_MODULES: List<String> = listOf(
        ":core-domain",
        ":core-security",
        ":core-data",
        ":provider-adapters",
        ":core-runtime",
        ":app-android"
    )
}
