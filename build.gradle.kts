// Top-level build file for InstaEnhancer
plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.compose.compiler) apply false
}

import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

abstract class GetVersionTask : DefaultTask() {
    @get:Input
    abstract val versionName: Property<String>

    @TaskAction
    fun writeVersion() {
        val versionFile = project.layout.projectDirectory.file("app/build/version.txt").asFile
        versionFile.parentFile.mkdirs()
        versionFile.writeText(versionName.get())
    }
}

tasks.register<GetVersionTask>("getVersion") {
    versionName.set(providers.gradleProperty("APP_VERSION_NAME").orElse("1.0.0"))
}

rootProject.ext.set("appVersionName", providers.gradleProperty("APP_VERSION_NAME").orElse("1.0.0").get())
rootProject.ext.set("appVersionCode", providers.gradleProperty("APP_VERSION_CODE").orElse("100").get().toInt())
rootProject.ext.set("appNamespace", "rex.insta.enhancer")
rootProject.ext.set("applicationId", "rex.insta.enhancer")

val gitCommit = try {
    val proc = Runtime.getRuntime().exec(arrayOf("git", "rev-parse", "--short", "HEAD"))
    proc.waitFor()
    val text = proc.inputStream.bufferedReader().readText().trim()
    if (text.isEmpty()) "local" else text
} catch (_: Exception) {
    "local"
}

rootProject.ext.set(
    "buildHash",
    (properties["debug_build_hash"] as String?)
        ?: "${rootProject.ext["appVersionCode"]}_$gitCommit"
)
