package com.victorious.cam.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.victorious.cam.data.DisclosurePrefs
import com.victorious.cam.ui.screens.AdvancedHookOptInScreen
import com.victorious.cam.ui.screens.AudioMixerScreen
import com.victorious.cam.ui.screens.DevicePassScreen
import com.victorious.cam.ui.screens.DisclosureScreen
import com.victorious.cam.ui.screens.MainScreen
import com.victorious.cam.ui.screens.PhoneCameraScreen
import com.victorious.cam.ui.screens.RemoteCameraScreen
import com.victorious.cam.ui.screens.SceneComposerScreen
import com.victorious.cam.ui.screens.ScrcpySetupScreen
import com.victorious.cam.ui.screens.TestPatternScreen

object Routes {
    const val DISCLOSURE = "disclosure"
    const val MAIN = "main"
    const val ADVANCED_HOOK = "advanced_hook"
    const val SCRCPY_SETUP = "scrcpy_setup"
    const val PHONE_CAMERA = "phone_camera"
    const val AUDIO_MIXER = "audio_mixer"
    const val REMOTE_CAMERA = "remote_camera"
    const val DEVICE_PASS = "device_pass"
    const val SCENE_COMPOSER = "scene_composer"
    const val TEST_PATTERN = "test_pattern"
}

@Composable
fun VictorCamNav() {
    val context = LocalContext.current
    val prefs = remember { DisclosurePrefs(context) }
    val start = if (prefs.hasAccepted()) Routes.MAIN else Routes.DISCLOSURE
    val nav = rememberNavController()

    NavHost(navController = nav, startDestination = start) {
        composable(Routes.DISCLOSURE) {
            DisclosureScreen(
                onAccept = {
                    prefs.accept()
                    nav.navigate(Routes.MAIN) {
                        popUpTo(Routes.DISCLOSURE) { inclusive = true }
                    }
                }
            )
        }
        composable(Routes.MAIN) {
            MainScreen(
                onOpenAdvancedHook = { nav.navigate(Routes.ADVANCED_HOOK) },
                onOpenScrcpySetup = { nav.navigate(Routes.SCRCPY_SETUP) },
                onOpenPhoneCamera = { nav.navigate(Routes.PHONE_CAMERA) },
                onOpenAudioMixer = { nav.navigate(Routes.AUDIO_MIXER) },
                onOpenRemoteCamera = { nav.navigate(Routes.REMOTE_CAMERA) },
                onOpenDevicePass = { nav.navigate(Routes.DEVICE_PASS) },
                onOpenSceneComposer = { nav.navigate(Routes.SCENE_COMPOSER) },
                onOpenTestPattern = { nav.navigate(Routes.TEST_PATTERN) }
            )
        }
        composable(Routes.ADVANCED_HOOK) {
            AdvancedHookOptInScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.PHONE_CAMERA) {
            PhoneCameraScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.AUDIO_MIXER) {
            AudioMixerScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.REMOTE_CAMERA) {
            RemoteCameraScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.SCRCPY_SETUP) {
            ScrcpySetupScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.DEVICE_PASS) {
            DevicePassScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.SCENE_COMPOSER) {
            SceneComposerScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.TEST_PATTERN) {
            TestPatternScreen(onBack = { nav.popBackStack() })
        }
    }
}
