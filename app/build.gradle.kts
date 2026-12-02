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
        versionCode = 10
        versionName = "2.1"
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
}

dependencies {
    // Никаких сторонних зависимостей: ввод идёт через Termux RUN_COMMAND,
    // оверлей и уведомления — стандартный Android SDK.
}
