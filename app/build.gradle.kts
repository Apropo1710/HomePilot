plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "de.homepilot.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.homepilot.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 271
        versionName = "1.67.2"
    }

    signingConfigs {
        create("ciStable") {
            storeFile = file("../.github/debug-keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            buildConfigField("String", "UPDATE_RELEASE_TAG", "\"latest\"")
            buildConfigField("String", "UPDATE_ASSET", "\"HomePilot.apk\"")
            signingConfig = signingConfigs.getByName("ciStable")
        }
        debug {
            signingConfig = signingConfigs.getByName("ciStable")
            applicationIdSuffix = ".test"
            // Testversion „HomePilot Test“ mit eigenem Update-Kanal (Vorab-Release test-updater, nur bei Bedarf).
            // Laufende Nummer aus einem Test-Workflow, damit jede Testversion als neuer erkannt wird.
            versionNameSuffix = "." + (project.findProperty("testBuild") ?: "0")
            buildConfigField("String", "UPDATE_RELEASE_TAG", "\"test-updater\"")
            buildConfigField("String", "UPDATE_ASSET", "\"HomePilot-Test.apk\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Testversion: versionCode aus der laufenden Testnummer, damit der Updater der Testversion installieren darf.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val testBuild = (project.findProperty("testBuild") as String?)?.toIntOrNull() ?: 0
        variant.outputs.forEach { it.versionCode.set(100000 + testBuild) }
    }
}

// Jede Version braucht einen verständlichen Eintrag in assets/changelog.md (wird in den Einstellungen angezeigt).
val changelogFile = file("src/main/assets/changelog.md")
val changelogVersion = android.defaultConfig.versionName ?: error("versionName fehlt")
val checkChangelog by tasks.registering {
    inputs.file(changelogFile)
    inputs.property("version", changelogVersion)
    doLast {
        val heading = Regex("^## " + Regex.escape(changelogVersion) + "( |$)", RegexOption.MULTILINE)
        if (!heading.containsMatchIn(changelogFile.readText())) {
            throw GradleException("Kein Changelog-Eintrag für Version " + changelogVersion + " in app/src/main/assets/changelog.md")
        }
    }
}
tasks.named("preBuild") { dependsOn(checkChangelog) }

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.zxing:core:3.5.4")
    // Live-Kamera der X1/H2-Drucker (RTSP über TLS), seit 1.64.0
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
