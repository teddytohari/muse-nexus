package id.musenexus.adapters

import id.musenexus.domain.AppIdentity

/**
 * Module marker for :provider-adapters (Batch 0 scaffold).
 * Provider adapters (MVP: OpenAI GPT, Google Gemini) belong to Batch 3.
 */
object ProviderAdaptersMarker {
    val moduleId: String = "${AppIdentity.PACKAGE_NAMESPACE}.adapters"
}
