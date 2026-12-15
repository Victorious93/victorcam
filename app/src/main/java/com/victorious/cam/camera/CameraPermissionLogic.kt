package com.victorious.cam.camera

/** What the camera screen should offer for the CAMERA runtime permission. */
enum class CameraPermissionState {
    /** Permission held; the camera can start. */
    GRANTED,
    /** Never asked: show the system dialog. */
    REQUEST,
    /** Denied once: explain why, then ask again. */
    EXPLAIN_THEN_REQUEST,
    /** Denied with "don't ask again" (or policy): only app settings can grant it. */
    OPEN_SETTINGS
}

/** Pure decision for the permission card. JVM-testable. */
object CameraPermissionLogic {
    fun resolve(granted: Boolean, shouldShowRationale: Boolean, askedBefore: Boolean): CameraPermissionState =
        when {
            granted -> CameraPermissionState.GRANTED
            shouldShowRationale -> CameraPermissionState.EXPLAIN_THEN_REQUEST
            askedBefore -> CameraPermissionState.OPEN_SETTINGS
            else -> CameraPermissionState.REQUEST
        }

    const val NEEDED_MESSAGE =
        "Camera permission needed. Open \"Phone camera + PiP\" to grant it."
}
