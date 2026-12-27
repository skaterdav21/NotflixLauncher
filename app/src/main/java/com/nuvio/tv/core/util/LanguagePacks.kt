package com.nuvio.tv.core.util

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.Build
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.util.Collections
import java.util.WeakHashMap

/**
 * The app's translations. Android needs resources.arsc stored uncompressed, so release builds move every language but
 * English out of it into compressed files in assets/lang (app/language-packs.gradle). A pack is a normal resource
 * table with the same ids: once added to a Resources, every lookup works as if it had been in the APK all along.
 * Builds without packs (debug, app bundle) have all languages in the APK, and nothing here does anything.
 */
object LanguagePacks {
    private const val TAG = "LanguagePacks"
    private const val FOLDER = "lang"

    private var packs: Set<String>? = null
    private val loaders = HashMap<String, ResourcesLoader?>()
    private val attached = WeakHashMap<AssetManager, MutableSet<String>>()

    // The languages each one was last checked for: getResources() is called many times per frame.
    private val checked = Collections.synchronizedMap(WeakHashMap<AssetManager, LocaleList>())

    /** Adds the packs for the languages [resources] is set to, unless they are there already; returns [resources]. */
    fun attach(context: Context, resources: Resources): Resources {
        val locales = resources.configuration.locales
        if (checked[resources.assets] == locales) return resources
        synchronized(this) {
            val available = packs ?: resources.assets.list(FOLDER).orEmpty().toSet().also { packs = it }
            if (available.isNotEmpty()) {
                for (i in 0 until locales.size()) {
                    val pack = packNames(locales[i].language).firstOrNull { it in available } ?: continue
                    if (!attached.getOrPut(resources.assets) { HashSet() }.add(pack)) continue
                    runCatching { add(context, resources, pack) }.onFailure { Log.w(TAG, "can't add $pack", it) }
                    // Adding a loader can give the Resources a new AssetManager.
                    attached.getOrPut(resources.assets) { HashSet() }.add(pack)
                }
            }
            checked[resources.assets] = locales
        }
        return resources
    }

    /** The pack file for a language code; Java and Android each use both the old and new codes for some languages. */
    internal fun packNames(language: String): List<String> = when (language) {
        "id", "in" -> listOf("in", "id")
        "he", "iw" -> listOf("iw", "he")
        "nb", "nn", "no" -> listOf(language, "no", "nb")
        else -> listOf(language)
    }

    private fun add(context: Context, resources: Resources, pack: String) {
        val file = unpacked(context, resources, pack)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            loaders.getOrPut(pack) { loader(file) }?.let { resources.addLoaders(it) }
        } else {
            // What Android itself calls for split APKs before it had ResourcesLoader; open to apps on these versions.
            val cookie = AssetManager::class.java.getMethod("addAssetPath", String::class.java)
                .invoke(resources.assets, file.path) as Int
            check(cookie != 0) { "addAssetPath refused ${file.name}" }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun loader(file: File) = ResourcesLoader().apply {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use {
            addProvider(ResourcesProvider.loadFromApk(it))
        }
    }

    /** The pack as a plain file. Android empties this folder on an app update; the APK's time covers a reinstall. */
    private fun unpacked(context: Context, resources: Resources, pack: String): File {
        val folder = File(context.codeCacheDir, FOLDER).apply { mkdirs() }
        val file = File(folder, "$pack-${File(context.applicationInfo.sourceDir).lastModified()}.apk")
        if (!file.exists()) {
            val partial = File.createTempFile("pack", null, folder)
            resources.assets.open("$FOLDER/$pack").use { from -> partial.outputStream().use { from.copyTo(it) } }
            check(partial.renameTo(file)) { "can't rename ${partial.name}" }
        }
        return file
    }
}

/** A context set to [configuration], with its language's translations. Use instead of createConfigurationContext. */
fun Context.localizedContext(configuration: Configuration): Context =
    createConfigurationContext(configuration).also { LanguagePacks.attach(this, it.resources) }
