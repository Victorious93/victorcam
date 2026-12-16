package com.victorious.cam.camera

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/** Android side of the CAMERA permission: checks, "asked before" memory, settings link. */
class CameraPermission(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isGranted(): Boolean = isGranted(appContext)

    fun markAsked() {
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
    }

    fun state(activityContext: Context): CameraPermissionState {
        val activity = activityContext.findActivity()
        val rationale = activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        return CameraPermissionLogic.resolve(
            granted = isGranted(),
            shouldShowRationale = rationale,
            askedBefore = prefs.getBoolean(KEY_ASKED, false)
        )
    }

    fun appSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", appContext.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        const val PERMISSION = Manifest.permission.CAMERA
        private const val PREFS = "victorcam_camera_permission"
        private const val KEY_ASKED = "asked"

        fun isGranted(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
