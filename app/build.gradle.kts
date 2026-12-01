plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.mcclicker"
    compileSdk = 34

    defaultConfig {
        applicationId = "ru.mcclicker"
        minSdk = 26
        targetSdk = 34
        versionCode = 7
        versionName = "1.6"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        aidl = true
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // Нужен для @Keep на конструкторе UserService (требование официального demo).
    implementation("androidx.annotation:annotation:1.7.1")

    // ADB-режим: подключение к adbd по «Беспроводной отладке» без Shizuku.
    implementation("com.github.MuntashirAkon:libadb-android:3.0.0")
    // Нужен для генерации самоподписанного сертификата ADB-ключа.
    implementation("org.bouncycastle:bcprov-jdk15to18:1.78")
}
