package com.nuvio.app.features.downloads

import org.junit.Assume

/**
 * Download state is saved with android.util.AtomicFile, which replaces the record by renaming a new
 * file over it. Robolectric on a Windows JVM cannot rename over an existing file, so every save after
 * the first is lost there. Tests that reload that state run on Linux hosts and devices only.
 */
internal fun assumeHostCanReplaceFiles() = Assume.assumeFalse(
    "Robolectric's AtomicFile cannot replace an existing file on Windows hosts",
    System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true),
)
