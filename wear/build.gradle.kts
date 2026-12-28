import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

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
    // Schrift, Symbole und Formen teilen sich beide Apps
    sourceSets.getByName("main") {
        res.srcDir("../shared/res")
        kotlin.srcDir("../shared/kotlin")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Bleibt unsigniert; scripts/sign.sh signiert mit dem Schlüssel außerhalb des Repos.
        }
        // Release-Code (inkl. R8) plus Fernsteuerung für die Emulator-Tests. Wird nie veröffentlicht.
        create("e2e") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric lädt Android-Abbilder selbst nach, ebenfalls über den Spiegel
        unitTests.all { it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/") }
    }
    lint { warningsAsErrors = false; abortOnError = true; checkDependencies = true }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.navigation)
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.wear.complications)
    implementation(libs.concurrent.futures)
    implementation(libs.wear.compose.foundation)
    implementation(libs.play.wearable)
    // Hebt die veraltete Version aus den Play-Diensten an; nötig für Berechtigungsabfragen.
    constraints { implementation(libs.androidx.fragment) }
    testImplementation(libs.junit)
    debugImplementation(libs.wear.tiles.renderer) // nur zum Zeichnen der Kachel im Test
    debugImplementation(libs.guava) // vom Renderer verlangt
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.test.manifest)
}
