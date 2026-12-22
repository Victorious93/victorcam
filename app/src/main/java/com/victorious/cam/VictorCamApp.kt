package com.victorious.cam

import android.app.Application
import com.victorious.cam.audio.mixer.AudioMixerController
import com.victorious.cam.fleettheme.FleetThemeClient
import com.victorious.cam.scene.SceneComposerController

class VictorCamApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try { FleetThemeClient.get(this).start() } catch (_: Exception) { /* defaults */ }
        try { AudioMixerController.get(this).registerPresetProvider() } catch (_: Exception) { /* defaults */ }
        try { SceneComposerController.get(this).registerPresetProvider() } catch (_: Exception) { /* defaults */ }
    }
}
