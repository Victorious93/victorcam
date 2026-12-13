package com.victorious.cam.xposed

/**
 * Master gate for Camera2 substitution. Default OFF.
 * Requires explicit opt-in flag (persisted by the host app) AND per-app allow list,
 * AND must pass [HookDenylist] (package name) AND [KycSdkDetector] (embedded SDKs).
 */
object HookGate {
    @Volatile
    var masterEnabled: Boolean = false

    /** Packages the user explicitly opted into (never includes denylisted ones). */
    @Volatile
    var optedInPackages: Set<String> = emptySet()

    /** Packages refused at hook time because they embed an identity-verification SDK. */
    @Volatile
    var sdkRefused: Map<String, String> = emptyMap()
        private set

    data class Decision(val allowed: Boolean, val reason: String)

    fun canHook(packageName: String): Boolean {
        if (!masterEnabled) return false
        if (HookDenylist.isDenied(packageName)) return false
        if (packageName in sdkRefused) return false
        return packageName in optedInPackages
    }

    /**
     * Full hook-time check: the cheap gate first, then a dex scan of the app's APKs.
     * A refusal is remembered so [canHook] stays false for that package in this process.
     */
    fun evaluate(
        packageName: String,
        apkPaths: List<String>,
        scan: (List<String>) -> KycSdkDetector.Result = KycSdkDetector::scanApks
    ): Decision {
        if (!masterEnabled) return Decision(false, "master switch off")
        if (HookDenylist.isDenied(packageName)) {
            return Decision(false, "denylist: " + (HookDenylist.denyReason(packageName) ?: "empty package"))
        }
        sdkRefused[packageName]?.let { return Decision(false, it) }
        if (packageName !in optedInPackages) return Decision(false, "not opted in")
        val result = scan(apkPaths)
        if (result.refused) {
            val why = result.describe()
            sdkRefused = sdkRefused + (packageName to why)
            return Decision(false, why)
        }
        return Decision(true, "allowed")
    }

    fun resetToSafeDefaults() {
        masterEnabled = false
        optedInPackages = emptySet()
        sdkRefused = emptyMap()
    }
}
