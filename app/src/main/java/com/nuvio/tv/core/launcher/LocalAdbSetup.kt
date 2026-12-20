package com.nuvio.tv.core.launcher

/** The steps of the automatic setup, in order, as the phone page ticks them off. */
internal enum class SetupStep(val id: String) {
    /** Connecting to the TV's own debugging service. */
    CONNECT("connect"),
    /** Fire TV: Android's "Connection request" for the setup tunnel waits for Down, then OK on the remote. */
    TUNNEL("tunnel"),
    /** Network debugging: the TV is showing "Allow debugging?" and waits for the remote. */
    ALLOW_ON_TV("allow"),
    HOME("home"),
    NOTIFICATIONS("notifications"),
    /** What the TV can play and the internet speed (PhoneSetupChecks), about 10 seconds. */
    CHECKS("checks")
}

/** The TV uses Wireless debugging and hasn't been paired with this app yet: the phone asks for the code. */
internal class PairingCodeNeededException : IllegalStateException("Pairing code needed")

/**
 * One-time, on-device setup that replaces the manual computer-side ADB steps. The implementation
 * connects to the TV's own debugging service over loopback and runs the grants itself: Wireless
 * debugging (paired with a code) or network debugging (port 5555, the TV asks "Allow?").
 * Only the `full` flavor ships an implementation; other flavors get `null` from the factory.
 */
internal interface LocalAdbSetup {
    /**
     * @param pairingPort port of "Pair device with pairing code", or null to find it on the network
     * @param pairingCode 6-digit code from the same popup, or null to connect with an earlier pairing (or
     * network debugging); fails with [PairingCodeNeededException] when a code is needed after all
     * @param connectPort optional connection port; when null the connection is found automatically
     * @param onStep called as each [SetupStep] starts
     */
    suspend fun setUp(
        pairingPort: Int?,
        pairingCode: String?,
        connectPort: Int?,
        onStep: (SetupStep) -> Unit = {}
    ): Result<Unit>

    /**
     * Runs one button of the phone setup page on this TV. Needs the TV to be paired already (by
     * [setUp]); returns a short message for the page.
     */
    suspend fun run(action: DeviceAction, connectPort: Int?): Result<String>
}
