import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "uk.co.gitwork.foundry"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "uk.co.gitwork.foundry"
        minSdk = 31
        targetSdk = 37
        versionCode = System.getenv("FOUNDRY_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The speech engine is native code, and every phone this runs on is 64-bit Arm.
        ndk { abiFilters += "arm64-v8a" }
    }

    // Release signing comes from the environment, never the repo. Without it, the release build is unsigned.
    val keystore = System.getenv("FOUNDRY_KEYSTORE")?.let(::file)?.takeIf { it.exists() }
    if (keystore != null) {
        signingConfigs.create("release") {
            storeFile = keystore
            storePassword = System.getenv("FOUNDRY_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("FOUNDRY_KEY_ALIAS") ?: "foundry"
            keyPassword = System.getenv("FOUNDRY_KEY_PASSWORD") ?: System.getenv("FOUNDRY_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            ndk { abiFilters += "x86_64" }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    // The engine's C and C++ doors, which only native apps use. Its Java one doesn't lean on them.
    packaging { jniLibs { excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so") } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            test.maxHeapSize = "2g"
            test.maxParallelForks = providers.gradleProperty("testForks").orNull?.toInt() ?: 2
        }
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi",
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "kotlinx.coroutines.ExperimentalCoroutinesApi",
        )
    }
}

// Speech to text on the phone. The project publishes its Android library on its own releases page and
// nowhere else, so it is fetched once and held to this hash.
val sherpaVersion = "2.0.2"
val sherpaSha256 = "6420cfb86c2ef8462dadd77b2202b7430487bdfb2bc715e9ce2864871209a80e"
val sherpaAar = rootProject.layout.projectDirectory.file("third_party/sherpa-onnx-$sherpaVersion.aar").asFile
val fetchSherpa = tasks.register("fetchSherpa") {
    val target = sherpaAar
    val wanted = sherpaSha256
    val from = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar"
    outputs.file(target)
    doLast {
        fun hash() = MessageDigest.getInstance("SHA-256").digest(target.readBytes()).joinToString("") { "%02x".format(it) }
        if (target.exists() && hash() == wanted) return@doLast
        target.parentFile.mkdirs()
        URI(from).toURL().openStream().use { input -> target.outputStream().use { input.copyTo(it) } }
        if (hash() != wanted) { target.delete(); throw GradleException("sherpa-onnx didn't match its hash, so it was thrown away.") }
    }
}
tasks.named("preBuild") { dependsOn(fetchSherpa) }

dependencies {
    implementation(files(sherpaAar))
    implementation(project(":core"))
    implementation(project(":mywork"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.navigation.suite)
    implementation(libs.compose.adaptive)
    implementation(libs.compose.adaptive.layout)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.adaptive.navigation3)
    implementation(libs.google.material)
    implementation(libs.google.zxing)
    // Receipts: Google's own scanner, and its text recognition, which runs on the phone.
    implementation(libs.google.document.scanner)
    implementation(libs.google.text.recognition)
    // Gemini Nano, on the phones that have it: Atlas's short answers.
    implementation(libs.google.genai.prompt)
    implementation(libs.kotlinx.coroutines.play.services)
    // Push, set up at run time from what Foundry sends (notifications/Push.kt): no Google plugin, no analytics.
    implementation(libs.google.firebase.messaging)
    // Widgets.
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    // What Gemini and other assistants may do here (functions/). KSP writes the service from its annotations.
    implementation(libs.androidx.appfunctions)
    ksp(libs.androidx.appfunctions.compiler)
    // Playing a recording back, from the phone's own files or from Foundry.
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.work.runtime)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
}
