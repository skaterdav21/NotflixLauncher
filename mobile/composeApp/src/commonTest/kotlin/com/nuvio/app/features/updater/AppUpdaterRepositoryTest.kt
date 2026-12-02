package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppUpdaterRepositoryTest {
    @Test
    fun channelsUseTheSameReleaseEndpointsAsTv() {
        assertEquals("releases/latest", AppUpdaterRepository.releasePath(UpdateChannel.STABLE))
        assertEquals("releases?per_page=100", AppUpdaterRepository.releasePath(UpdateChannel.BETA))
    }

    @Test
    fun stableAcceptsReleasesFromAnyBranch() {
        listOf("main", "master", "cmp-rewrite", "1234567").forEach { branch ->
            val response = """{
                "tag_name": "v1.1.0", "target_commitish": "$branch",
                "assets": [{"name": "app.apk", "browser_download_url": "https://example.com/app.apk"}]
            }"""
            assertEquals("v1.1.0", select(response, UpdateChannel.STABLE)?.tag)
        }
    }

    @Test
    fun stableRejectsLegacyBetaNamesEvenIfGithubMarksThemStable() {
        val response = """{
            "tag_name": "1.1.0", "name": "Beta 1.1.0 Hotfix",
            "assets": [{"name": "app.apk", "browser_download_url": "https://example.com/app.apk"}]
        }"""
        assertNull(select(response, UpdateChannel.STABLE))
    }

    @Test
    fun betaSkipsReleasesWithoutAnApkAndSortsByVersion() {
        val response = """[
            {"tag_name": "1.1.0-beta.9", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta9.apk"}]},
            {"tag_name": "1.2.0", "assets": [
                {"name": "app.ipa", "browser_download_url": "https://example.com/app.ipa"}]},
            {"tag_name": "1.1.0-beta.10", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta10.apk"}]}
        ]"""
        assertEquals("1.1.0-beta.10", select(response, UpdateChannel.BETA)?.tag)
    }

    @Test
    fun betaReceivesFinalPromotion() {
        val response = """[
            {"tag_name": "1.1.0-beta.10", "prerelease": true, "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta.apk"}]},
            {"tag_name": "1.1.0", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/stable.apk"}]}
        ]"""
        assertEquals("1.1.0", select(response, UpdateChannel.BETA)?.tag)
    }

    @Test
    fun apkSelectionPreservesDeviceAbiPreference() {
        val response = """{
            "tag_name": "1.1.0", "assets": [
                {"name": "app-universal.apk", "browser_download_url": "https://example.com/universal.apk"},
                {"name": "app-arm64-v8a.apk", "browser_download_url": "https://example.com/arm64.apk"},
                {"name": "app-x86_64.apk", "browser_download_url": "https://example.com/x86.apk"}
            ]
        }"""
        assertEquals("app-arm64-v8a.apk", select(response, UpdateChannel.STABLE)?.assetName)
        assertEquals(
            "app-universal.apk",
            AppUpdaterRepository.selectUpdate(response, UpdateChannel.STABLE, listOf("armeabi-v7a"))?.assetName,
        )
    }

    @Test
    fun notflixMobileUsesOwnReleasesAndSkipsTvAndIncompatibleAbis() {
        val response = """[
            {"tag_name": "v2.0.0", "assets": [
                {"name": "Notflix-arm64-v8a.apk", "browser_download_url": "https://example.com/tv-arm64.apk"},
                {"name": "Notflix-universal.apk", "browser_download_url": "https://example.com/tv.apk"}]},
            {"tag_name": "mobile-v1.2.0", "assets": [
                {"name": "Notflix-Mobile-arm32.apk", "browser_download_url": "https://example.com/arm32.apk"}]},
            {"tag_name": "mobile-v1.1.0-beta.1", "prerelease": true, "assets": [
                {"name": "Notflix-Mobile-arm64.apk", "browser_download_url": "https://example.com/beta.apk"}]},
            {"tag_name": "v1.0.1", "assets": [
                {"name": "Notflix-arm64-v8a.apk", "browser_download_url": "https://example.com/tv-arm64.apk"},
                {"name": "Notflix-Mobile.apk", "browser_download_url": "https://example.com/phone.apk"},
                {"name": "Notflix-Mobile-arm64.apk", "browser_download_url": "https://example.com/phone-arm64.apk"}]}
        ]"""
        assertEquals("releases?per_page=100", AppUpdaterRepository.releasePath(UpdateChannel.STABLE, sharedNotflixFeed = true))
        val stable = AppUpdaterRepository.selectUpdate(response, UpdateChannel.STABLE, listOf("arm64-v8a"), sharedNotflixFeed = true)
        assertEquals("v1.0.1", stable?.tag)
        assertEquals("Notflix-Mobile-arm64.apk", stable?.assetName)
        val beta = AppUpdaterRepository.selectUpdate(response, UpdateChannel.BETA, listOf("arm64-v8a"), sharedNotflixFeed = true)
        assertEquals("v1.1.0-beta.1", beta?.tag)
        val universal = AppUpdaterRepository.selectUpdate(response, UpdateChannel.STABLE, listOf("x86_64"), sharedNotflixFeed = true)
        assertEquals("Notflix-Mobile.apk", universal?.assetName)
    }

    @Test
    fun notflixMobileDoesNotOfferAnythingWhenOnlyTvAndIosWerePublished() {
        val response = """[{"tag_name":"v1.0.0", "assets":[
            {"name":"Notflix-universal.apk","browser_download_url":"https://example.com/tv.apk"},
            {"name":"Notflix.ipa","browser_download_url":"https://example.com/ios.ipa"}
        ]}]"""
        assertNull(AppUpdaterRepository.selectUpdate(response, UpdateChannel.STABLE, listOf("arm64-v8a"), sharedNotflixFeed = true))
    }

    @Test
    fun iosSelectsItsOwnIpaAndIgnoresNewerAndroidAndTvReleases() {
        val response = """[
            {"tag_name":"mobile-v2.1.0","assets":[
                {"name":"Notflix-Mobile.apk","browser_download_url":"https://example.com/android.apk"}]},
            {"tag_name":"v2.0.0","assets":[
                {"name":"Notflix-universal.apk","browser_download_url":"https://example.com/tv.apk"}]},
            {"tag_name":"ios-v1.2.0-beta.1","prerelease":true,"assets":[
                {"name":"Notflix.ipa","browser_download_url":"https://example.com/beta.ipa"}]},
            {"tag_name":"ios-v1.1.0","assets":[
                {"name":"Notflix.ipa","browser_download_url":"https://example.com/stable.ipa"}]}
        ]"""
        fun iosUpdate(channel: UpdateChannel, feed: String = response) =
            AppUpdaterRepository.selectUpdate(feed, channel, emptyList(), sharedNotflixFeed = true, forIos = true)

        assertEquals("v1.1.0", iosUpdate(UpdateChannel.STABLE)?.tag)
        assertEquals("https://example.com/stable.ipa", iosUpdate(UpdateChannel.STABLE)?.assetUrl)
        assertEquals("v1.2.0-beta.1", iosUpdate(UpdateChannel.BETA)?.tag)
        assertNull(iosUpdate(UpdateChannel.STABLE, response.replace("Notflix.ipa", "Other.ipa")))
    }

    private fun select(response: String, channel: UpdateChannel): AppUpdate? =
        AppUpdaterRepository.selectUpdate(response, channel, listOf("arm64-v8a"))
}
