package com.rohit.share_scan

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

/*
 * Horizon's Android side (HorizonLook.kt has what is tested on the JVM): which theme each screen starts on.
 */

/** The home screen's theme: Horizon's own on Horizon, the picked colour theme otherwise. */
fun AppSettings.themeStyle(): Int = if (background.plain) R.style.Theme_ShareScan_Horizon else theme.style

/** बाज़ार's and Order Block's theme on Horizon; null keeps the manifest's dark terminal. */
fun AppSettings.terminalStyle(): Int? = if (background.plain) R.style.Theme_ShareScan_Horizon_Terminal else null

/**
 * After a background or a दिन या रात pick: sets the night mode that goes with it and re-creates the screen in the new
 * look. AppCompat re-creates the screen itself when the night changes (Galaxy to Horizon by day, say); the posted
 * re-create then finds this screen already gone, so it runs only when the night stays (Galaxy to Space Glass).
 */
fun AppCompatActivity.applyLook(settings: AppSettings) {
    AppCompatDelegate.setDefaultNightMode(nightMode(settings.background, settings.dayNight).appCompat())
    Handler(Looper.getMainLooper()).post { if (!isDestroyed && !isFinishing && !isChangingConfigurations) recreate() }
}

/** The दिन या रात choice's name, in [DayNightSheet] and on its card in रूप-रंग. */
@get:StringRes
val DayNight.label: Int
    get() = when (this) {
        DayNight.PHONE -> R.string.daynight_phone
        DayNight.DAY -> R.string.daynight_day
        DayNight.NIGHT -> R.string.daynight_night
    }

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
