package com.korvato.medchat

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class MedChatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 o"
    val gb = bytes / 1_000_000_000.0
    if (gb >= 1) return "%.2f Go".format(gb)
    val mb = bytes / 1_000_000.0
    if (mb >= 1) return "%.0f Mo".format(mb)
    return "%.0f Ko".format(bytes / 1_000.0)
}
