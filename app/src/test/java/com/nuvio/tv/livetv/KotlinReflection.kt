package com.nuvio.tv.livetv

import java.lang.reflect.Method

/**
 * getDeclaredMethod for a Kotlin method whatever its visibility: an internal method's JVM name carries a
 * `$<module>` suffix, so an exact-name lookup stops finding it once a member goes from private to internal.
 */
fun Class<*>.declaredKotlinMethod(name: String, vararg parameterTypes: Class<*>?): Method =
    declaredMethods.single { it.name.substringBefore('$') == name && it.parameterTypes.contentEquals(parameterTypes) }
