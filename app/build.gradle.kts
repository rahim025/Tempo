plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.rahim.tempo"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.rahim.tempo"
        minSdk = 29
        targetSdk = 34
        versionCode = (project.findProperty("vc") as String?)?.toInt() ?: 3
        versionName = "0.2.1"
        buildConfigField("String", "REPO", "\"${project.findProperty("repo") ?: ""}\"")
    }

    buildFeatures { buildConfig = true }

    signingConfigs {
        create("tempo") {
            storeFile = file("tempo.jks")
            storePassword = "tempo2026"
            keyAlias = "tempo"
            keyPassword = "tempo2026"
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("tempo") }
        release {
            isMinifyEnabled = false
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.gms:play-services-nearby:19.3.0")
}
