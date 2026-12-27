package io.github.midvella.vixarecord.ui

import android.app.NotificationManager
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.hardware.display.DisplayManager
import android.widget.TextView
import io.github.midvella.vixarecord.R
import io.github.midvella.vixarecord.capture.Picture
import io.github.midvella.vixarecord.capture.Shortcut
import io.github.midvella.vixarecord.capture.screen
import io.github.midvella.vixarecord.domain.*

fun Studio.showEstimate(): TextView {
    val p = preferences.profile
    val seconds = preferences.controls.replaySeconds
    val size = screen()
    val power = getSystemService(PowerManager::class.java)
    val limited = power.isPowerSaveMode || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
    val rate = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f
    val selection = Selection(p, rate, limited)
    fun estimate(plan: Encoding?): String {
        val mb = selection.estimatePerMinute(size, plan)
        val warning = if (mb * seconds * 1_000_000 / 60 > ReplayWindow.budget(Runtime.getRuntime().maxMemory()))
            "\n" + getString(R.string.ram_warning) else ""
        return getString(R.string.estimate, mb) + warning
    }
    val result = label(estimate(null), 14, colors.accent, 600).apply {
        setPadding(dp(12),dp(12),dp(12),dp(4))
    }
    // No live polling. Only probe codec limits on a worker when video settings change.
    if (p.mbps == 0) {
        val key = listOf(p.codec, p.shortEdge, p.fps, size, rate, limited)
        if (lastPlanKey == key) result.text = estimate(lastPlan)
        else io.execute {
            val plan = runCatching { Picture.plans(selection, size).firstOrNull() }.getOrNull()
            runOnUiThread {
                if (!isDestroyed && result.isAttachedToWindow) {
                    lastPlanKey = key
                    lastPlan = plan
                    result.text = estimate(plan)
                }
            }
        }
    }
    return result
}

fun Studio.toggleQuiet() {
    val current = preferences.controls
    if (current.quiet || getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) {
        preferences.controls = current.copy(quiet = !current.quiet)
    } else {
        sheet(getString(R.string.quiet), getString(R.string.quiet_hint)) { dialog ->
            add(button(getString(R.string.open_system)) {
                dialog.dismiss()
                open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            })
        }
    }
}

fun Studio.overlayPermission() {
    if (!Settings.canDrawOverlays(this)) {
        open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }
}

fun Studio.touchSettings() = sheet(getString(R.string.touches), getString(R.string.touches_hint)) { dialog ->
    add(button(getString(R.string.open_system)) {
        dialog.dismiss()
        open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    })
}

fun Studio.addTile() {
    if (Build.VERSION.SDK_INT >= 33) {
        runCatching {
            getSystemService(StatusBarManager::class.java).requestAddTileService(
                ComponentName(this, Shortcut::class.java), getString(R.string.app_name),
                Icon.createWithResource(this, R.drawable.symbol), mainExecutor
            ) { result ->
                if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                    message(R.string.tile_present)
                else if (result != StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) message(R.string.tile_hint)
            }
        }.onFailure { message(R.string.tile_hint) }
    } else message(R.string.tile_hint)
}
