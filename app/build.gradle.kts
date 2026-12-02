import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val recordOperatorSnapshots = providers.gradleProperty("recordOperatorSnapshots").isPresent
val operatorSnapshotDir = layout.buildDirectory.dir("outputs/roborazzi")

android {
    namespace = "io.github.yamichi77.auraviewshare"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.yamichi77.auraviewshare"
        minSdk = 34
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions.unitTests.isIncludeAndroidResources = true

    packaging {
        resources.excludes += "/META-INF/INDEX.LIST"
    }
}

tasks.withType<Test>().configureEach {
    if (recordOperatorSnapshots) {
        filter.includeTestsMatching("*.OperatorScreenSnapshotsTest")
        outputs.dir(operatorSnapshotDir)
        systemProperty("operatorSnapshotDir", operatorSnapshotDir.get().asFile.absolutePath)
    } else {
        filter.excludeTestsMatching("*.OperatorScreenSnapshotsTest")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    runtimeOnly(libs.slf4j.nop)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.robolectric)
}
