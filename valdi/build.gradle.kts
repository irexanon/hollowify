import org.apache.tools.ant.taskdefs.condition.Os

plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = rootProject.ext["appNamespace"].toString() + ".valdi"
    compileSdk = 36

    sourceSets {
        getByName("main") {
            assets.srcDirs("build/assets")
        }
    }
}

val valdiToolsDir = layout.buildDirectory.dir("valdi-tools")

tasks.register("installTypeScript", org.gradle.api.tasks.Exec::class) {
    val toolsDir = valdiToolsDir.get().asFile
    doFirst { toolsDir.mkdirs() }
    val npmCmd = if (Os.isFamily(Os.FAMILY_WINDOWS)) "npm.cmd" else "npm"
    commandLine(npmCmd, "install", "--prefix", toolsDir.absolutePath, "typescript@5.9.3", "rollup@4")
}

tasks.register("compileTsc", org.gradle.api.tasks.Exec::class) {
    dependsOn("installTypeScript")
    environment("NODE_OPTIONS", "--max-old-space-size=4096")
    val toolsDir = valdiToolsDir.get().asFile
    val tscBin = if (Os.isFamily(Os.FAMILY_WINDOWS)) {
        toolsDir.resolve("node_modules/.bin/tsc.cmd")
    } else {
        toolsDir.resolve("node_modules/.bin/tsc")
    }
    commandLine(tscBin.absolutePath, "--project", "tsconfig.json")
}

tasks.register("compileRollup", org.gradle.api.tasks.Exec::class) {
    dependsOn("compileTsc")
    environment("NODE_OPTIONS", "--max-old-space-size=4096")
    val toolsDir = valdiToolsDir.get().asFile
    val rollupBin = if (Os.isFamily(Os.FAMILY_WINDOWS)) {
        toolsDir.resolve("node_modules/.bin/rollup.cmd")
    } else {
        toolsDir.resolve("node_modules/.bin/rollup")
    }
    commandLine(rollupBin.absolutePath, "--config", "rollup.config.js", "--bundleConfigAsCjs")
}

tasks.register<org.gradle.api.tasks.Sync>("syncComposerAssets") {
    dependsOn("compileRollup")
    from(layout.projectDirectory.file("build/loader.js"))
    into(layout.projectDirectory.dir("build/assets/valdi"))
}

tasks.named("preBuild").configure {
    dependsOn("syncComposerAssets")
}
