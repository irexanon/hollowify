import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.compose.compiler)
}

fun userHomeGradleProperty(name: String): String? {
    val homeDirs = listOfNotNull(
        System.getProperty("user.home"),
        System.getenv("USERPROFILE"),
        System.getenv("HOME")
    ).distinct()

    return homeDirs.firstNotNullOfOrNull { home ->
        val file = File(home, ".gradle/gradle.properties")
        if (!file.exists()) return@firstNotNullOfOrNull null
        runCatching {
            val props = Properties()
            file.inputStream().use(props::load)
            props.getProperty(name)?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}

fun gradleOrEnv(name: String, providers: org.gradle.api.provider.ProviderFactory): String? {
    return providers.gradleProperty(name).orNull ?: System.getenv(name) ?: userHomeGradleProperty(name)
}

android {
    namespace = rootProject.ext["appNamespace"].toString()
    compileSdk = 36

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            storeFile = File(System.getProperty("user.home"), ".android/purrfect-release.keystore")
            storePassword = gradleOrEnv("PS_RELEASE_STORE_PASSWORD", providers)
            keyAlias = gradleOrEnv("PS_RELEASE_KEY_ALIAS", providers)
            keyPassword = gradleOrEnv("PS_RELEASE_KEY_PASSWORD", providers)
        }
    }

    defaultConfig {
        applicationId = rootProject.ext["applicationId"].toString()
        versionCode = rootProject.ext["appVersionCode"].toString().toInt()
        versionName = rootProject.ext["appVersionName"].toString()
        minSdk = 28
        targetSdk = 36
        multiDexEnabled = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles += file("proguard-rules.pro")
            val releaseStore = File(System.getProperty("user.home"), ".android/purrfect-release.keystore")
            val releaseStorePass = gradleOrEnv("PS_RELEASE_STORE_PASSWORD", providers)
            val releaseKeyAlias = gradleOrEnv("PS_RELEASE_KEY_ALIAS", providers)
            if (releaseStore.exists() && !releaseStorePass.isNullOrBlank() && !releaseKeyAlias.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            } else {
                signingConfig = signingConfigs.getByName("debug")
            }
        }
        debug {
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    packaging {
        jniLibs {
            excludes += "**/*_neon.so"
        }
        resources {
            excludes += "DebugProbesKt.bin"
            excludes += "okhttp3/internal/publicsuffix/**"
            excludes += "META-INF/*.version"
            excludes += "META-INF/services/**"
            excludes += "META-INF/*.kotlin_builtins"
            excludes += "META-INF/*.kotlin_module"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":common"))
    compileOnly(files("../core/libs/LSPosed-api-1.0-SNAPSHOT.jar"))

    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.documentfile)
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.13.0")

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.foundation)
    implementation(libs.ui)
    implementation(libs.foundation.layout)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.material.ripple)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.ui.tooling.preview)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.coil.compose)
    implementation(libs.colorpicker.compose)
    implementation(libs.gson)
    implementation(libs.dexkit)
    implementation(libs.okhttp)
    implementation(libs.coroutines)
}
