package id.musenexus.data

import id.musenexus.domain.AppIdentity
import id.musenexus.security.SecurityModuleMarker

/**
 * Module marker for :core-data (Batch 0 scaffold).
 * Room database, repositories, and non-secret export/import belong to Batch 2.
 */
object DataModuleMarker {
    val moduleId: String = "${AppIdentity.PACKAGE_NAMESPACE}.data"
    val securityModuleId: String = SecurityModuleMarker.moduleId
}
