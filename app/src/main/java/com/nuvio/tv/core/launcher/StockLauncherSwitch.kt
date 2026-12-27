package com.nuvio.tv.core.launcher

/**
 * Turns the TV's own launcher off and on again without leaving the TV on a black screen: Google's setup app goes off
 * with it, only when that doesn't cost the TV its Wi-Fi, and all of it is undone when Home doesn't end up on this app.
 * [shell] runs a command on this TV.
 */
internal class StockLauncherSwitch(
    private val ownPackage: String,
    private val ownHome: String,
    private val onWifi: () -> Boolean,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val shell: (String) -> String
) {
    enum class Outcome { OFF, WIFI_BELONGS_TO_SETUP, WIFI_UNKNOWN, HOME_NOT_OURS }

    fun turnOff(remove: Boolean): Outcome {
        val setupApps = DeviceCommands.setupHomes(shell(DeviceCommands.listHomes))
        val blocked = if (setupApps.isEmpty()) null else wifiProblem()
        if (blocked != null) {
            // The launcher is off already and setup's screen has Home: the safe way out is turning it back on.
            if (homePackage() in DeviceCommands.SETUP_FALLBACKS) turnOn()
            return blocked
        }
        val ours = try {
            DeviceCommands.stockOff(remove, setupApps).forEach { shell(it) }
            shell(DeviceCommands.setHome(ownHome))
            // The choice can take a moment to show up.
            (0 until 8).any { attempt ->
                if (attempt > 0) pause(500)
                homePackage() == ownPackage
            }
        } catch (e: Exception) {
            turnOn()
            throw e
        }
        if (ours) return Outcome.OFF
        turnOn()
        return Outcome.HOME_NOT_OURS
    }

    /** [turnOff] for a TV whose launcher is off already, the way it was turned off (disabled or removed). */
    fun finishTurningOff(): Outcome {
        val installed = shell("pm list packages --user 0").lineSequence().map { it.trim() }.toSet()
        return turnOff(remove = DeviceCommands.STOCK_LAUNCHERS.none { "package:$it" in installed })
    }

    /** Every command gets its try: one the TV doesn't answer mustn't keep the launcher off. */
    fun turnOn() = DeviceCommands.enableStock.forEach { runCatching { shell(it) } }

    private fun homePackage(): String? = DeviceCommands.resolvedHomePackage(shell(DeviceCommands.resolveHome))

    private fun wifiProblem(): Outcome? = when (DeviceCommands.setupOwnsWifi(shell(DeviceCommands.WIFI_OWNERS))) {
        true -> Outcome.WIFI_BELONGS_TO_SETUP
        false -> null
        null -> if (onWifi()) Outcome.WIFI_UNKNOWN else null
    }
}
