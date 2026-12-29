import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.timofiedler.sleepalarm.mobile"
    compileSdk = 36
    defaultConfig {
        // Gleiche ID wie auf der Uhr, Voraussetzung für den Datenabgleich.
        applicationId = "io.github.timofiedler.sleepalarm"
        minSdk = 29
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
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric lädt Android-Abbilder selbst nach, ebenfalls über den Spiegel
        unitTests.all { it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/") }
    }
    lint { abortOnError = true; checkDependencies = true }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.play.wearable)
    implementation(libs.health.connect)
    // Hebt die veraltete Version aus den Play-Diensten an; nötig für Berechtigungsabfragen.
    constraints { implementation(libs.androidx.fragment) }
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.test.manifest)
}
