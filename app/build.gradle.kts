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
        versionCode = 224
        versionName = "1.43.0"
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
            signingConfig = signingConfigs.getByName("ciStable")
        }
        debug {
            signingConfig = signingConfigs.getByName("ciStable")
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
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
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.zxing:core:3.5.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
