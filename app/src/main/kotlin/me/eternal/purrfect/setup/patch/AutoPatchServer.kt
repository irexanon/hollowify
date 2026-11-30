package me.eternal.purrfect.setup.patch

import me.eternal.purrfect.common.TargetApp

class AutoPatchServer {
    data class LatestApk(
        val tagName: String,
        val apkName: String,
        val downloadUrl: String,
    )

    fun fetchLatestSnapchatApk(): LatestApk? = null

    fun fetchLatestRedditApk(): LatestApk? = null

    fun fetchLatestInstagramApk(): LatestApk? = null

    fun fetchLatestApk(targetApp: TargetApp): LatestApk? = null
}
