package com.rohit.share_scan

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.IdRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.navigationrail.NavigationRailView

/**
 * Horizon's bar on home, बाज़ार and Order Block (menu/nav_horizon.xml): स्कैन, बाज़ार, Order Block, संभावना and Menu,
 * with labels always shown. Upright it is a bottom bar; on a phone on its side it is a rail at the start, because बाज़ार
 * is always on its side and has no list to scroll, so a bar that slid away would cover its lines.
 */
object HorizonNav {
    /** Home opens its Menu when it is brought back with this (the bar's Menu on बाज़ार or Order Block). */
    const val EXTRA_MENU = "com.rohit.share_scan.MENU"

    /**
     * Shows the bar in [host] (a hidden, full-screen layer that takes no touches) with [current] lit, and hands every
     * other item to [onPick]. The lit item never moves: संभावना and Menu are sheets, and a screen the bar opens lights
     * its own item. The bar keeps clear of the system bars and the camera cut-out itself.
     */
    fun attach(activity: AppCompatActivity, host: ViewGroup, @IdRes current: Int, onPick: (Int) -> Unit): NavigationBarView {
        val side = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val bar: NavigationBarView = if (side) {
            NavigationRailView(activity).apply { menuGravity = Gravity.CENTER }
        } else {
            BottomNavigationView(activity)
        }
        bar.inflateMenu(R.menu.nav_horizon)
        bar.labelVisibilityMode = NavigationBarView.LABEL_VISIBILITY_LABELED
        bar.selectedItemId = current
        bar.setOnItemSelectedListener { item ->
            onPick(item.itemId)
            false
        }
        bar.setOnItemReselectedListener { }
        val start = bar.paddingStart
        val top = bar.paddingTop
        val end = bar.paddingEnd
        val bottom = bar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(bar) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
            if (side) {
                view.updatePadding(
                    left = if (rtl) 0 else start + bars.left,
                    right = if (rtl) start + bars.right else 0,
                    top = top + bars.top,
                    bottom = bottom + bars.bottom,
                )
            } else {
                view.updatePadding(left = start + bars.left, right = end + bars.right, bottom = bottom + bars.bottom)
            }
            insets
        }
        host.addView(
            bar,
            if (side) {
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START)
            } else {
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            },
        )
        host.isVisible = true
        return bar
    }

    /**
     * Calls [room] with the room the bar takes, each time it is laid out with a new size: from the bottom of the screen
     * (the bottom bar, its system-bar padding included) or from the start (the rail). The screen pads its content by it.
     */
    fun NavigationBarView.onRoom(room: (bottom: Int, start: Int) -> Unit) {
        var last = -1 to -1
        addOnLayoutChangeListener { view, left, top, right, _, _, _, _, _ ->
            val parent = view.parent as View
            val now = if (view is NavigationRailView) {
                0 to if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) parent.width - left else right
            } else {
                parent.height - top to 0
            }
            if (now != last) {
                last = now
                // After this layout pass: the screen re-pads and re-lays out its content.
                view.post { room(now.first, now.second) }
            }
        }
    }

    /**
     * Back to home from बाज़ार or Order Block, closing whatever is above it; with [extra] it then opens that sheet
     * ([Notifier.EXTRA_SAMBHAVNA] or [EXTRA_MENU]).
     */
    fun home(activity: Activity, extra: String? = null) {
        val intent = Intent(activity, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        extra?.let { intent.putExtra(it, true) }
        activity.startActivity(intent)
        activity.finish()
    }
}
