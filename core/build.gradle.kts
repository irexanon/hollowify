plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = rootProject.ext["appNamespace"].toString() + ".core"
    compileSdk = 36

    defaultConfig {
        minSdk = 28
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(libs.yukihookapi.api)
    implementation(libs.kavaref.core)
    implementation(libs.kavaref.extension)
    compileOnly(files("libs/LSPosed-api-1.0-SNAPSHOT.jar"))
    implementation(libs.coroutines)
    implementation(libs.kotlin.reflect)
    implementation(libs.gson)
    implementation(libs.dexkit)
    implementation(libs.okhttp)
    implementation(libs.androidx.documentfile)
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation(libs.hiddenapibypass)

    implementation(project(":common"))
}
