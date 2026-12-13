package com.victorious.cam.security

import android.content.Context
import android.content.pm.PackageManager
import com.victorious.cam.xposed.KycSdkDetector

/**
 * Opt-in screen check: scans an installed app for embedded identity-verification SDKs
 * before it can be added to the LSPosed allow list. Returns null when the app is not
 * installed or not visible to VictorCam; the hook-time scan in the target process still
 * runs and refuses (fail-closed) in that case.
 */
object KycAppInspector {
    fun inspect(context: Context, packageName: String): KycSdkDetector.Result? {
        val info = try {
            context.packageManager.getApplicationInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val paths = listOfNotNull(info.sourceDir) + (info.splitSourceDirs?.toList() ?: emptyList())
        return KycSdkDetector.scanApks(paths)
    }
}
