package com.notflix.mobile.shell

import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication

// Not compiled or run yet (no Mac available).
actual fun notflixShareText(text: String) {
    val root = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return
    val sheet = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
    root.presentViewController(sheet, animated = true, completion = null)
}
