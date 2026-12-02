package com.nuvio.app.features.updater

import com.nuvio.app.isIos
import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.updates_github_api_error
import org.jetbrains.compose.resources.getString

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String? = null,
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String? = null,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
internal data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long? = null,
    @SerialName("content_type") val contentType: String? = null,
)

internal class NoChannelReleaseException : IllegalStateException()

internal object AppUpdaterRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun getLatestChannelUpdate(channel: UpdateChannel): Result<AppUpdate> = runCatching {
        // Notflix: the TV's rule (M54): Notflix's repository; with the Notflix look and none, nothing to check.
        val repository = com.notflix.mobile.updater.NotflixUpdateSource.resolveForCurrentLook()
            ?: throw NoChannelReleaseException()
        val response = httpRequestRaw(
            method = "GET",
            url = repository.apiUrl(releasePath(channel, repository.sharedNotflixReleaseFeed)),
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "NuvioMobile",
            ),
            body = "",
        )
        currentCoroutineContext().ensureActive()
        if (response.status == 404) throw NoChannelReleaseException()
        if (response.status !in 200..299) {
            error(getString(Res.string.updates_github_api_error, response.status))
        }
        selectUpdate(
            response.body, channel, AppUpdaterPlatform.getSupportedAbis(),
            sharedNotflixFeed = repository.sharedNotflixReleaseFeed,
            forIos = isIos,
        )
            ?: throw NoChannelReleaseException()
    }

    internal fun releasePath(channel: UpdateChannel, sharedNotflixFeed: Boolean = false): String =
        if (sharedNotflixFeed || channel == UpdateChannel.BETA) "releases?per_page=100" else "releases/latest"

    internal fun selectUpdate(
        responseBody: String,
        channel: UpdateChannel,
        supportedAbis: List<String>,
        sharedNotflixFeed: Boolean = false,
        forIos: Boolean = false,
    ): AppUpdate? {
        if (forIos && !sharedNotflixFeed) return null
        val releases = if (sharedNotflixFeed || channel == UpdateChannel.BETA) {
            json.decodeFromString<List<GitHubReleaseDto>>(responseBody)
        } else {
            listOf(json.decodeFromString<GitHubReleaseDto>(responseBody))
        }
        val candidates = if (sharedNotflixFeed) {
            releases.map { release ->
                val tag = release.tagName?.removePrefix("mobile-")
                release.copy(tagName = if (forIos) tag?.removePrefix("ios-") else tag)
            }
        } else {
            releases
        }
        return ReleaseSelector.eligibleReleases(candidates, channel).firstNotNullOfOrNull { release ->
            val asset = when {
                forIos -> release.assets.firstOrNull {
                    it.name.equals("Notflix.ipa", ignoreCase = true) &&
                        it.browserDownloadUrl.startsWith("https://")
                }
                sharedNotflixFeed -> chooseNotflixMobileApk(release.assets, supportedAbis)
                else -> chooseBestApkAsset(release.assets, supportedAbis)
            } ?: return@firstNotNullOfOrNull null
            val tag = release.tagName?.takeIf { VersionUtils.parse(it) != null }
                ?: release.name.orEmpty()
            AppUpdate(
                tag = tag,
                title = release.name?.takeIf { it.isNotBlank() } ?: tag,
                notes = release.body.orEmpty(),
                releaseUrl = release.htmlUrl,
                assetName = asset.name,
                assetUrl = asset.browserDownloadUrl,
                assetSizeBytes = asset.size,
            )
        }
    }

    // The aliases avoid collisions with the ABI substrings used by older Notflix TV APKs.
    private fun chooseNotflixMobileApk(assets: List<GitHubAssetDto>, supportedAbis: List<String>): GitHubAssetDto? {
        val aliases = mapOf("arm64-v8a" to "arm64", "armeabi-v7a" to "arm32", "x86_64" to "amd64", "x86" to "i686")
        return supportedAbis.firstNotNullOfOrNull { abi ->
            val alias = aliases[abi] ?: return@firstNotNullOfOrNull null
            assets.firstOrNull { it.name.equals("Notflix-Mobile-$alias.apk", ignoreCase = true) }
        } ?: assets.firstOrNull { it.name.equals("Notflix-Mobile.apk", ignoreCase = true) }
    }

    private fun chooseBestApkAsset(
        assets: List<GitHubAssetDto>,
        supportedAbis: List<String>,
    ): GitHubAssetDto? {
        val apkAssets = assets.filter { asset ->
            asset.name.endsWith(".apk", ignoreCase = true) ||
                asset.contentType == "application/vnd.android.package-archive"
        }
        for (abi in supportedAbis) {
            apkAssets.firstOrNull { it.name.contains(abi, ignoreCase = true) }?.let { return it }
        }
        return apkAssets.firstOrNull { asset ->
            val name = asset.name.lowercase()
            name.contains("universal") || name.contains("all")
        } ?: apkAssets.firstOrNull()
    }
}
