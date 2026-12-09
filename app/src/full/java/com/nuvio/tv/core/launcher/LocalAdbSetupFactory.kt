package com.nuvio.tv.core.launcher

import android.content.Context

internal object LocalAdbSetupFactory {
    /** Every Android version: network debugging (port 5555) works before Android 11's Wireless debugging. */
    fun create(context: Context): LocalAdbSetup? = LoopbackAdbSetup(context.applicationContext)
}
