package id.musenexus.security

import id.musenexus.domain.AppIdentity

/**
 * Module marker for :core-security (Batch 0 scaffold).
 * Android Keystore vault and secret redaction implementations belong to Batch 2.
 */
object SecurityModuleMarker {
    val moduleId: String = "${AppIdentity.PACKAGE_NAMESPACE}.security"
}
