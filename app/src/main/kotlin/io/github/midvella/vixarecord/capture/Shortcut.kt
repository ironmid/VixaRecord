package io.github.midvella.vixarecord.capture

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.midvella.vixarecord.R
import io.github.midvella.vixarecord.storage.Preferences
import io.github.midvella.vixarecord.ui.Consent

class Shortcut : TileService() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Preferences.localized(base))
    override fun onStartListening() {
        super.onStartListening()
        val phase = Live.status.phase
        qsTile?.apply {
            label = getString(R.string.app_name)
            subtitle = getString(phase.label)
            state = when (phase) {
                Phase.READY -> Tile.STATE_INACTIVE
                Phase.SAVING -> Tile.STATE_UNAVAILABLE
                else -> Tile.STATE_ACTIVE
            }
            updateTile()
        }
    }

    // PendingIntent overload was added in API 34.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        if (Live.status.phase != Phase.READY) {
            command(Command.STOP)
            return
        }
        val launch = Intent(this, Consent::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE))
        else startActivityAndCollapse(launch)
    }
}

val Phase.label get() = when (this) {
    Phase.READY -> R.string.ready
    Phase.PREPARING -> R.string.preparing
    Phase.COUNTDOWN -> R.string.counting
    Phase.LIVE -> R.string.live
    Phase.PAUSED -> R.string.paused
    Phase.SAVING -> R.string.saving
}
