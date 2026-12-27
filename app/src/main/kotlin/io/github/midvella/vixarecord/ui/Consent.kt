@file:Suppress("DEPRECATION")
package io.github.midvella.vixarecord.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import io.github.midvella.vixarecord.R
import io.github.midvella.vixarecord.capture.*
import io.github.midvella.vixarecord.domain.Sound
import io.github.midvella.vixarecord.storage.Preferences

/** Shared system consent flow for the activity and the quick settings tile. */
class Consent : Activity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Preferences.localized(base))
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Overlay.disarm()
        if (state != null) return
        if (Live.status.phase != Phase.READY) return finish()
        val permissions = buildList {
            if (Preferences(this@Consent).profile.sound != Sound.SILENT) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (permissions.isEmpty()) capture() else requestPermissions(permissions.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, names, results)
        if (Preferences(this).profile.sound != Sound.SILENT &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, R.string.missing_audio, Toast.LENGTH_LONG).show()
            finish()
        } else capture()
    }

    private fun capture() {
        try {
            startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 2)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.projection_error, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == 2 && result == RESULT_OK && data != null && Live.status.phase == Phase.READY) {
            runCatching { command(Command.START, data) }.onFailure {
                Toast.makeText(this, R.string.projection_error, Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}
