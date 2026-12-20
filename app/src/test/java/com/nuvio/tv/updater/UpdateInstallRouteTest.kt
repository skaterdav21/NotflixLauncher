package com.nuvio.tv.updater

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateInstallRouteTest {
    @Test
    fun `Android 13 and newer never use the system installer`() {
        assertEquals(UpdateInstallRoute.SESSION, updateInstallRoute(sdkInt = 33, optimize = false))
        assertEquals(UpdateInstallRoute.SESSION, updateInstallRoute(sdkInt = 34, optimize = false))
        assertEquals(UpdateInstallRoute.SESSION_OPTIMIZED, updateInstallRoute(sdkInt = 34, optimize = true))
    }

    @Test
    fun `older Android keeps the system installer unless Optimize is on`() {
        assertEquals(UpdateInstallRoute.SYSTEM_INSTALLER, updateInstallRoute(sdkInt = 30, optimize = false))
        assertEquals(UpdateInstallRoute.SESSION_OPTIMIZED, updateInstallRoute(sdkInt = 30, optimize = true))
        assertEquals(UpdateInstallRoute.SYSTEM_INSTALLER, updateInstallRoute(sdkInt = 27, optimize = true))
    }
}
