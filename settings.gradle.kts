pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        // libadb-android (ADB-режим) публикуется только на JitPack
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "mc-key-clicker"
include(":app")
