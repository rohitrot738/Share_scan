package com.rohit.share_scan

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.graphics.Color

/*
 * Horizon's Android side (HorizonLook.kt has what is tested on the JVM): which theme each screen starts on.
 */

/** The home screen's theme: Horizon's own on Horizon, the picked colour theme otherwise. */
fun AppSettings.themeStyle(): Int = if (background.plain) R.style.Theme_ShareScan_Horizon else theme.style

/** बाज़ार's and Order Block's theme on Horizon; null keeps the manifest's dark terminal. */
fun AppSettings.terminalStyle(): Int? = if (background.plain) R.style.Theme_ShareScan_Horizon_Terminal else null

/**
 * The terminal screens' system bars: light icons over the dark terminal, or on Horizon whatever suits its day or night
 * (dark icons by day).
 */
fun ComponentActivity.terminalEdgeToEdge(settings: AppSettings) {
    if (settings.background.plain) {
        enableEdgeToEdge()
    } else {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
    }
}
