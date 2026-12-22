plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// A stable signing key can be supplied by local builds and GitHub Actions.
// When these variables are absent, local debug builds use Android's default debug key.
val signingStoreFilePath = System.getenv("ANDROID_SIGNING_STORE_FILE")
val signingStorePassword = System.getenv("ANDROID_SIGNING_STORE_PASSWORD")
val signingKeyAlias = System.getenv("ANDROID_SIGNING_KEY_ALIAS")
val signingKeyPassword = System.getenv("ANDROID_SIGNING_KEY_PASSWORD")
val hasStableSigningConfig = listOf(
    signingStoreFilePath,
    signingStorePassword,
    signingKeyAlias,
    signingKeyPassword
).all { !it.isNullOrBlank() }

android {
    namespace = "com.dungjax.roicpp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dungjax.roicpp"
        minSdk = 26
        versionCode = 1
        versionName = "0.1.0-alpha"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasStableSigningConfig) {
            create("stable") {
                storeFile = file(requireNotNull(signingStoreFilePath))
                storePassword = requireNotNull(signingStorePassword)
                keyAlias = requireNotNull(signingKeyAlias)
                keyPassword = requireNotNull(signingKeyPassword)
            }
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("sideload") {
            dimension = "distribution"
            // Android 9 (API 28) targetSdk allows POSIX execve() on writable app_data_file
            // for user-compiled C++ ELF binaries, Clang, CMake, Git, clangd, and lldb-dap.
            @Suppress("ExpiredTargetSdkVersion")
            targetSdk = 28
            buildConfigField("Boolean", "USE_NATIVE_LIB_TRAMPOLINE", "false")
        }
        create("playstore") {
            dimension = "distribution"
            targetSdk = 35
            buildConfigField("Boolean", "USE_NATIVE_LIB_TRAMPOLINE", "true")
        }
    }

    buildTypes {
        debug {
            // CI and local builds use the same signature whenever the stable key is supplied.
            if (hasStableSigningConfig) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        disable += setOf("ExpiredTargetSdkVersion", "GradleDependency")
        abortOnError = false
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    implementation(project(":core:native-pty"))
    implementation(project(":feature:toolchain"))
    implementation(project(":feature:workspace"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:build"))
    implementation(project(":feature:terminal"))
    implementation(project(":feature:lsp"))
    implementation(project(":feature:testrunner"))
    implementation(project(":feature:debugger"))

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.google.material)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.truth)
}
