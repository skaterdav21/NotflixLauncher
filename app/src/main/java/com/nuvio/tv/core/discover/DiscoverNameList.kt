package com.nuvio.tv.core.discover

/** "A, B and C" in the app's language; [join] is the plain fallback for boxes without ICU list patterns. */
internal fun discoverNameList(names: List<String>, locale: java.util.Locale, join: (List<String>) -> String): String {
    if (names.size <= 1) return names.firstOrNull().orEmpty()
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        runCatching { android.icu.text.ListFormatter.getInstance(locale).format(names) }.getOrNull()
            ?.takeIf { it.isNotBlank() }?.let { return it }
    }
    return join(names)
}
