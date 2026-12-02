package com.notflix.mobile.shell

import android.content.Context
import android.content.Intent

internal object NotflixShareContext {
    var context: Context? = null
}

actual fun notflixShareText(text: String) {
    val context = NotflixShareContext.context ?: return
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching {
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
