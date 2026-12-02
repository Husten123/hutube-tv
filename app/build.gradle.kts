plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Versionsnummer: auf GitHub = Nummer des Build-Laufs, lokal = 1.
// Die App vergleicht sie mit dem neuesten GitHub-Release, um Updates zu erkennen.
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "de.hutube.tv"
    compileSdk = 37

    defaultConfig {
        applicationId = "de.hutube.tv"
        // Android 7.1 – damit laufen auch ältere Fire TV Sticks (Fire OS 6)
        minSdk = 25
        targetSdk = 36
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"

        // GitHub-Repo für Einstellungsdatei und Updates (Besitzer/Name)
        buildConfigField("String", "GITHUB_REPO", "\"Husten123/hutube-tv\"")
    }

    signingConfigs {
        // Fester Schlüssel, damit Updates sich über die alte Version installieren lassen.
        create("hutube") {
            storeFile = rootProject.file("keystore/hutube-tv.jks")
            storePassword = "hutubetv"
            keyAlias = "hutube-tv"
            keyPassword = "hutubetv"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("hutube")
        }
        debug {
            signingConfig = signingConfigs.getByName("hutube")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        disable += setOf("UnsafeOptInUsageError")
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/README.md",
                "META-INF/CHANGES",
                "META-INF/COPYRIGHT",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*"
            )
        }
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "androidx.compose.ui.ExperimentalComposeUiApi",
        )
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar)

    implementation(libs.newpipe.extractor)
    implementation(libs.newpipe.nanojson)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.compose.tooling.preview)
    debugImplementation(libs.compose.tooling)

    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.process)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)

    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.okhttp)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
}
