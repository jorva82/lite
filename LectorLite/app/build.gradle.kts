plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.lectorlite"
    compileSdk = 34
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    defaultConfig {
        applicationId = "com.lectorlite"
        minSdk = 21
        targetSdk = 28
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        // Llave personal fija (solo para instalar en tu tablet): así cada APK nuevo
        // se instala encima del anterior sin perder tu progreso de lectura.
        create("lector") {
            storeFile = file("lector.jks")
            storePassword = "lectorlite"
            keyAlias = "lector"
            keyPassword = "lectorlite"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("lector")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("com.github.junrar:junrar:7.5.5")
    implementation("org.slf4j:slf4j-nop:1.7.36")
}
