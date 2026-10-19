plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    // Needs app/google-services.json (gitignored; download from the Firebase console).
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

/** A Gradle property (-Pname=...) or environment variable, for values CI injects. */
fun setting(name: String): String? = providers.gradleProperty(name).orNull ?: System.getenv(name)

android {
    namespace = "com.waterbuddy"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.waterbuddy"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // CI sets a growing number for each Play upload; the admin panel's "minimum version" compares against it.
        versionCode = setting("WB_VERSION_CODE")?.toInt() ?: 1
        versionName = setting("WB_VERSION_NAME") ?: "0.1.0"
        // The AdMob app ID (AdMob → Apps → App settings). Without one, Google's sample ID: test ads only.
        manifestPlaceholders["admobAppId"] = setting("WB_ADMOB_APP_ID")?.takeIf { it.isNotBlank() } ?: "ca-app-pub-3940256099942544~3347511713"
    }
    signingConfigs {
        // The upload key, from CI secrets (see infra/README.md). Never committed.
        val keystore = setting("WB_KEYSTORE_FILE")
        if (keystore != null) {
            create("upload") {
                storeFile = file(keystore)
                storePassword = setting("WB_KEYSTORE_PASSWORD")
                keyAlias = setting("WB_KEY_ALIAS")
                keyPassword = setting("WB_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        debug {
            // 10.0.2.2 is the host machine as seen from the Android emulator (backend on port 8080).
            buildConfigField("String", "API_BASE_URL", "\"http://10.0.2.2:8080/\"")
        }
        release {
            // The deployed API (Cloud Run URL or custom domain), set in CI.
            buildConfigField("String", "API_BASE_URL", "\"${setting("WB_API_URL") ?: "https://api.waterbuddy.app/"}\"")
            // Without the upload key (local test builds) fall back to the debug key; Play rejects those.
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Crash reports need R8's mapping to be readable. Uploaded for Play builds (CI sets
            // WB_UPLOAD_MAPPING=true); other builds keep it in build/outputs/mapping, so a hiccup at
            // Firebase never fails a build.
            configure<com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension> {
                mappingFileUploadEnabled = setting("WB_UPLOAD_MAPPING") == "true"
            }
        }
        // The release build (shrunk by R8) talking to a local or test server over plain HTTP,
        // to catch shrinking problems before they reach Play. Debug-signed; never uploaded.
        create("qa") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "API_BASE_URL", "\"${setting("WB_QA_API_URL") ?: "http://10.0.2.2:8080/"}\"")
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

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:model"))
    implementation(project(":core:mood"))
    implementation(project(":core:data"))
    implementation(project(":core:network"))
    implementation(project(":feature:today"))
    implementation(project(":feature:pet"))
    implementation(project(":feature:remind"))
    implementation(project(":feature:overlay"))
    implementation(project(":feature:social"))
    implementation(project(":feature:billing"))
    implementation(project(":feature:ads"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    implementation(libs.work.runtime)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.config)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.analytics)
    // Sign in with Google (Credential Manager), then Firebase Auth with the Google ID token.
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.google.id)
    testImplementation(libs.junit)
}
