package id.musenexus.runtime

import id.musenexus.adapters.ProviderAdaptersMarker
import id.musenexus.domain.AppIdentity

/**
 * Module marker for :core-runtime (Batch 0 scaffold).
 * ResourceBudgetScheduler and durable orchestration belong to Batch 4.
 */
object RuntimeModuleMarker {
    val moduleId: String = "${AppIdentity.PACKAGE_NAMESPACE}.runtime"
    val adaptersModuleId: String = ProviderAdaptersMarker.moduleId
}
