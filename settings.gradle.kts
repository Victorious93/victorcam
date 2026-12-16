pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // RootEncoder (stream-out: RTMP / SRT / RTSP) is published on JitPack only; limit JitPack to that group.
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.pedroSG94.RootEncoder") }
        }
    }
}

rootProject.name = "VictorCam"
include(":app")
include(":xposed")
