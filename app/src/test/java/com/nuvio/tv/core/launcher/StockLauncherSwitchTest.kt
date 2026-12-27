package com.nuvio.tv.core.launcher

import com.nuvio.tv.core.launcher.StockLauncherSwitch.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Runs the switch against a TV that ranks Home apps as Android does: highest priority first, then the chosen one. */
class StockLauncherSwitchTest {
    private val me = "com.nuvio.tv.launcher"
    private val stock = DeviceCommands.GOOGLE_TV_LAUNCHER
    private val setup = DeviceCommands.GOOGLE_TV_SETUP_FALLBACK

    private inner class Tv(
        val homes: Map<String, Int> = mapOf(stock to 2, setup to 1, "other.launcher" to 0, me to 0),
        val wifi: String = "Configured networks Begin\ncname=android.uid.system:1000",
        val failOn: String? = null,
        val ignoresChoice: Boolean = false
    ) {
        val off = mutableSetOf<String>()
        val seenHome = mutableSetOf<String?>()
        var chosen = "other.launcher"

        fun home(): String? {
            val on = homes.filterKeys { it !in off }
            val top = on.filterValues { it == on.values.max() }.keys
            return if (chosen in top) chosen else top.firstOrNull()
        }

        fun shell(command: String): String {
            if (failOn != null && failOn in command) throw java.io.IOException("No answer")
            val app = command.substringAfterLast(' ')
            when {
                command == DeviceCommands.listHomes -> return (homes.keys - off).joinToString("\n") { "name=$it.Home\n  packageName=$it" }
                command == DeviceCommands.resolveHome -> return "packageName=${home()}"
                command == DeviceCommands.WIFI_OWNERS -> return wifi
                command.startsWith("pm list packages") -> return (homes.keys - removed).joinToString("\n") { "package:$it" }
                "disable-user" in command -> off += app
                "uninstall" in command -> { off += app; removed += app }
                "install-existing" in command || "pm enable" in command -> { off -= app; removed -= app }
                "set-home-activity" in command -> if (!ignoresChoice) chosen = app.substringBefore('/')
            }
            seenHome += home()
            return ""
        }
        val removed = mutableSetOf<String>()
        fun switch(onWifi: Boolean = true) = StockLauncherSwitch(me, "$me/.MainActivity", { onWifi }, {}, ::shell)
    }

    @Test fun `home ends up here without ever passing through the setup screen`() {
        val tv = Tv()
        assertEquals(Outcome.OFF, tv.switch().turnOff(remove = false))
        assertEquals(me, tv.home())
        assertEquals(false, setup in tv.seenHome)
    }

    @Test fun `nothing changes when the setup app owns the wifi`() {
        val tv = Tv(wifi = "Configured networks Begin\ncname=$setup")
        assertEquals(Outcome.WIFI_BELONGS_TO_SETUP, tv.switch().turnOff(remove = false))
        assertEquals(emptySet<String>(), tv.off)
    }

    @Test fun `an unreadable wifi list only stops a tv that is on wifi`() {
        assertEquals(Outcome.WIFI_UNKNOWN, Tv(wifi = "").switch(onWifi = true).turnOff(remove = false))
        assertEquals(Outcome.OFF, Tv(wifi = "").switch(onWifi = false).turnOff(remove = false))
    }

    @Test fun `a tv without the setup app needs no wifi check`() {
        val tv = Tv(homes = mapOf(DeviceCommands.STOCK_LAUNCHERS[1] to 2, me to 0), wifi = "")
        assertEquals(Outcome.OFF, tv.switch().turnOff(remove = false))
    }

    @Test fun `everything comes back when home isn't ours or the tv stops answering`() {
        val stubborn = Tv(ignoresChoice = true)
        assertEquals(Outcome.HOME_NOT_OURS, stubborn.switch().turnOff(remove = true))
        assertEquals(stock, stubborn.home())
        val silent = Tv(failOn = "set-home-activity")
        assertThrows(java.io.IOException::class.java) { silent.switch().turnOff(remove = false) }
        assertEquals(stock, silent.home())
    }

    @Test fun `a tv already stuck on the setup screen is finished the way it was started`() {
        val disabled = Tv().apply { off += stock }
        assertEquals(setup, disabled.home())
        assertEquals(Outcome.OFF, disabled.switch().finishTurningOff())
        assertEquals(me, disabled.home())
        assertEquals(emptySet<String>(), disabled.removed)

        val removed = Tv().apply { off += stock; removed += stock }
        assertEquals(Outcome.OFF, removed.switch().finishTurningOff())
        assertEquals(true, setup in removed.removed)
    }

    @Test fun `a stuck tv that can't lose the setup app gets its launcher back`() {
        val tv = Tv(wifi = "Configured networks Begin\ncname=$setup").apply { off += stock }
        assertEquals(Outcome.WIFI_BELONGS_TO_SETUP, tv.switch().finishTurningOff())
        assertEquals(stock, tv.home())
    }
}
