plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.hurleywong.lizhi"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.hurleywong.lizhi"
        minSdk = 28
        targetSdk = 37
        versionCode = 100
        versionName = "0.1.0"
        buildConfigField("String", "REPO", "\"HurleyWong/lizhi-android\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    val signingFile = System.getenv("LIZHI_KEYSTORE")
    if (!signingFile.isNullOrBlank()) {
        signingConfigs.create("official") {
            storeFile = file(signingFile)
            storePassword = System.getenv("LIZHI_KEY_PASSWORD")
            keyAlias = "lizhi"
            keyPassword = storePassword
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            if (signingFile != null) signingConfig = signingConfigs.getByName("official")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.window:window:1.3.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
