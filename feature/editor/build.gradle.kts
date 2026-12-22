plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.dungjax.roicpp.feature.editor"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:ui"))

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    api(platform(libs.sora.editor.bom))
    api(libs.sora.editor)
    api(libs.sora.editor.textmate)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
}
