import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Signierung nur über Umgebungsvariablen (GitHub-Secrets oder lokal), nie über Dateien im Repo.
val keystorePath: String? = System.getenv("SLEEPALARM_KEYSTORE")

android {
    namespace = "io.github.timofiedler.sleepalarm"
    compileSdk = 36
    defaultConfig {
        // Uhr und Handy müssen dieselbe ID und Signatur haben, sonst funktioniert die Kopplung nicht.
        applicationId = "io.github.timofiedler.sleepalarm"
        minSdk = 30
        targetSdk = 35
        versionCode = providers.gradleProperty("app.versionCode").get().toInt()
        versionName = providers.gradleProperty("app.versionName").get()
    }
    signingConfigs {
        if (keystorePath != null) create("release") {
            storeFile = file(keystorePath)
            storeType = "PKCS12"
            storePassword = System.getenv("SLEEPALARM_KEYSTORE_PASSWORD")
            keyAlias = "sleepalarm"
            keyPassword = System.getenv("SLEEPALARM_KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
        // Release-Code (inkl. R8) plus Fernsteuerung für die Emulator-Tests. Wird nie veröffentlicht.
        create("e2e") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    lint { warningsAsErrors = false; abortOnError = true; checkDependencies = true }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.wear.compose.material)
    implementation(libs.wear.compose.foundation)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.test.manifest)
}
