package io.github.midvella.vixarecord.capture

import android.app.NotificationManager
import android.content.Context
import android.os.Build

/** API 35+ maps setInterruptionFilter to this app's own automatic Zen rule. */
class QuietMode(context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val state = context.getSharedPreferences("quiet_session", Context.MODE_PRIVATE)

    fun enable(): Boolean = runCatching {
        if (!manager.isNotificationPolicyAccessGranted) return false
        val previous = manager.currentInterruptionFilter
        if (previous == NotificationManager.INTERRUPTION_FILTER_ALARMS || previous == NotificationManager.INTERRUPTION_FILTER_NONE) return true
        if (previous == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return false
        state.edit().putInt("previous", previous).apply()
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        true
    }.getOrDefault(false)

    fun restore() {
        if (!state.contains("previous") || !manager.isNotificationPolicyAccessGranted) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 35) {
                manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            } else if (manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS) {
                manager.setInterruptionFilter(state.getInt("previous", NotificationManager.INTERRUPTION_FILTER_ALL))
            }
            state.edit().remove("previous").apply()
        }
    }
}
