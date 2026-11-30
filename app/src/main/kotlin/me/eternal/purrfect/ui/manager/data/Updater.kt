package me.eternal.purrfect.ui.manager.data

import com.google.gson.JsonParser
import me.eternal.purrfect.common.BuildConfig
import me.eternal.purrfect.common.logger.AbstractLogger
import okhttp3.OkHttpClient
import okhttp3.Request


object Updater {
    const val REDDIT_INSTALLED_RELEASE_TAG_PREF = "reddit_installed_release_tag"

    enum class Channel { STABLE, PRERELEASE }
    enum class UpdateTarget { PURRFECT, REDDIT }

    data class LatestRelease(
        val versionName: String,
        val releaseUrl: String,
        val workflowId: Long?,
        val assetDownloads: Map<String, String> = emptyMap(),
        val repositoryFullName: String = DEFAULT_REPOSITORY,
        val target: UpdateTarget = UpdateTarget.PURRFECT,
    )

    private data class GitHubRepository(
        val owner: String,
        val name: String,
    ) {
        val fullName: String = "$owner/$name"
        val releasesApiUrl: String = "https://api.github.com/repos/$owner/$name/releases"
    }

    private const val DEFAULT_REPOSITORY = "irexanon/hollowify"
    private val releaseRepositories = listOf(
        GitHubRepository("irexanon", "hollowify"),
    )
    private val okHttpClient by lazy { OkHttpClient() }

    private fun normalizeVersionTag(version: String): String {
        return version.trim().removePrefix("v").removePrefix("V")
    }

    internal fun isVersionGreater(version: String, current: String): Boolean {
        fun segments(raw: String) = raw
            .split(Regex("[^0-9]+"))
            .filter { it.isNotBlank() }
            .map { it.toIntOrNull() ?: 0 }

        val v = segments(version)
        val c = segments(current)
        val size = maxOf(v.size, c.size)
        for (i in 0 until size) {
            val vi = v.getOrElse(i) { 0 }
            val ci = c.getOrElse(i) { 0 }
            if (vi > ci) return true
            if (vi < ci) return false
        }
        return false
    }

    private fun fetchLatestRelease(channel: Channel): LatestRelease? {
        releaseRepositories.forEach { repository ->
            fetchLatestReleaseFromRepository(channel, repository)?.let { return it }
        }
        return null
    }

    private fun fetchLatestReleaseFromRepository(channel: Channel, repository: GitHubRepository) = runCatching {
        val request = Request.Builder()
            .url(repository.releasesApiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Hollowify")
            .build()

        val releasesJson = okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Throwable("Failed to fetch releases from ${repository.fullName}: ${response.code}")
            response.body?.string() ?: throw Throwable("Empty releases response")
        }

        val releases = JsonParser.parseString(releasesJson).asJsonArray
        val currentVersion = BuildConfig.VERSION_NAME

        for (element in releases) {
            val releaseObj = element.asJsonObject
            if (releaseObj.get("draft")?.asBoolean == true) continue
            val isPrerelease = releaseObj.get("prerelease")?.asBoolean == true
            val matchesChannel = when (channel) {
                Channel.STABLE -> !isPrerelease
                Channel.PRERELEASE -> isPrerelease
            }
            if (!matchesChannel) continue

            val tagName = releaseObj.get("tag_name")?.asString?.takeIf { it.isNotBlank() } ?: continue
            val normalizedTag = normalizeVersionTag(tagName)
            if (normalizedTag == normalizeVersionTag(currentVersion)) continue
            if (!isVersionGreater(normalizedTag, currentVersion)) continue

            val releaseUrl = releaseObj.get("html_url")?.asString?.takeIf { it.isNotBlank() }
                ?: "https://github.com/${repository.fullName}/releases/tag/$tagName"

            val assets = releaseObj.getAsJsonArray("assets")
            val apkAssets = mutableListOf<Pair<String, String>>()
            assets?.forEach { assetEl ->
                val assetObj = assetEl.asJsonObject
                val name = assetObj.get("name")?.asString?.lowercase() ?: return@forEach
                val downloadUrl = assetObj.get("browser_download_url")?.asString ?: return@forEach
                if (name.endsWith(".apk")) {
                    apkAssets.add(name to downloadUrl)
                }
            }

            val assetDownloads = buildMap<String, String> {
                apkAssets.forEach { (name, url) ->
                    when {
                        name.contains("arm64") || name.contains("armv8") -> put("arm64", url)
                        name.contains("armeabi") || name.contains("armv7") || name.contains("arm32") -> put("armv7", url)
                    }
                }
                if (isEmpty() && apkAssets.size == 1) {
                    put("arm64", apkAssets.first().second)
                }
            }

            return@runCatching LatestRelease(
                versionName = normalizedTag,
                releaseUrl = releaseUrl,
                workflowId = null,
                assetDownloads = assetDownloads,
                repositoryFullName = repository.fullName,
            )
        }
        null
    }.onFailure {
        AbstractLogger.directError("Failed to fetch latest release ($channel) from ${repository.fullName}", it)
    }.getOrNull()

    private val cache = mutableMapOf<Channel, LatestRelease?>()
    private val redditUpdateCache = mutableMapOf<String, LatestRelease?>()

    fun getLatestRelease(channel: Channel): LatestRelease? {
        return cache.getOrPut(channel) {
            fetchLatestRelease(channel)
        }
    }

    fun clearRedditUpdateCache() {
        redditUpdateCache.clear()
    }
}
