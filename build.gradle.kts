import javax.inject.Inject

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.sentry.android.gradle) apply false
}

// SmartTube's YouTube engine is pinned unchanged in third_party/MediaServiceCore (docs/ONETUBE_ENGINE.md). This task
// gathers each engine module's sources into build/engine/<module>: the pinned ones, minus the files listed in
// mediaservicecore/engine-files.txt, plus our versions from mediaservicecore/<module>/ours. It first checks that every
// file we changed is still the SmartTube version ours was made from, so a pin bump can't silently lose either change.
abstract class PrepareEngineSources : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val upstream: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val fileList: RegularFileProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val ourFiles: ConfigurableFileCollection
    @get:Internal abstract val ourRoot: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty
    @get:Inject abstract val fs: FileSystemOperations

    private val modules = mapOf(
        "youtubeapi" to "youtubeapi",
        "mediaserviceinterfaces" to "mediaserviceinterfaces",
        "sharedutils" to "SharedModules/sharedutils",
        "j2v8" to "SharedModules/j2v8",
    )

    @TaskAction
    fun run() {
        val up = upstream.get().asFile
        val ours = ourRoot.get().asFile
        if (modules.values.any { !File(up, "$it/src/main/java").isDirectory }) {
            throw GradleException("SmartTube's engine is missing. Run: git submodule update --init --recursive")
        }
        val skip = modules.keys.associateWith { mutableListOf<String>() }
        val stale = mutableListOf<String>()
        fileList.get().asFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
            val parts = line.trim().split(" ")
            val module = parts[1]
            val path = parts[2]
            skip.getValue(module) += path
            if (parts[0] == "changed") {
                val theirs = File(up, "${modules.getValue(module)}/src/main/java/$path")
                val now = if (theirs.isFile) sha1(theirs) else "missing"
                if (now != parts[3]) stale += "  $module/$path (SmartTube's is now $now)"
            }
        }
        if (stale.isNotEmpty()) {
            throw GradleException(
                "SmartTube changed files we keep our own version of:\n${stale.joinToString("\n")}\n" +
                    "Merge each change into mediaservicecore/<module>/ours/<path>, then put the new sha1 on its line " +
                    "in mediaservicecore/engine-files.txt (\"missing\": SmartTube removed or moved it)."
            )
        }
        fs.sync {
            into(output)
            modules.forEach { (module, path) ->
                into(module) {
                    from(File(up, "$path/src/main/java")) { exclude(skip.getValue(module)) }
                    from(File(ours, "$module/ours"))
                }
            }
        }
    }

    /** sha1 of the file with Windows line endings and trailing blank lines ignored. */
    private fun sha1(file: File): String {
        var bytes = String(file.readBytes(), Charsets.ISO_8859_1).replace("\r\n", "\n")
        bytes = bytes.trimEnd { it == ' ' || it == '\t' || it == '\r' || it == '\n' || it == '\u000b' || it == '\u000c' }
        val digest = java.security.MessageDigest.getInstance("SHA-1").digest(bytes.toByteArray(Charsets.ISO_8859_1))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

tasks.register<PrepareEngineSources>("prepareEngineSources") {
    upstream.set(layout.projectDirectory.dir("third_party/MediaServiceCore"))
    fileList.set(layout.projectDirectory.file("mediaservicecore/engine-files.txt"))
    ourFiles.from(fileTree("mediaservicecore") { include("*/ours/**") })
    ourRoot.set(layout.projectDirectory.dir("mediaservicecore"))
    output.set(layout.buildDirectory.dir("engine"))
}
