package com.qtools.originos

/** Read-only compatibility discovery. A candidate is NOT an authorized client. */
internal object AppBridgePolicy {
    const val MANAGER = "moe.shizuku.privileged.api"
    const val CLIENT_PERMISSION = "moe.shizuku.manager.permission.API_V23"
    const val PROVIDER_PERMISSION = "android.permission.INTERACT_ACROSS_USERS_FULL"
    const val MAX_ROWS = 200

    fun classify(declaresApi: Boolean, hasProvider: Boolean, providerUsable: Boolean,
                 appEnabled: Boolean, ownerProfile: Boolean, uniqueUid: Boolean): String = when {
        !declaresApi && !hasProvider -> "not_candidate"
        !ownerProfile -> "unsupported_profile"
        !appEnabled -> "disabled_app"
        !uniqueUid -> "ambiguous_uid"
        !declaresApi -> "missing_api_permission"
        !hasProvider -> "missing_provider"
        !providerUsable -> "invalid_provider"
        else -> "candidate"
    }

    fun matchesAuthority(authorities: String?, packageName: String): Boolean =
        authorities.orEmpty().split(';').any { it == packageName + ".shizuku" }
}
