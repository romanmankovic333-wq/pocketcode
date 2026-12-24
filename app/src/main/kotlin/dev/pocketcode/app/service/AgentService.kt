package dev.pocketcode.app.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import dev.pocketcode.app.PocketCodeApp
import dev.pocketcode.app.R
import dev.pocketcode.core.agent.RunState
import kotlinx.coroutines.launch

class AgentService : LifecycleService() {
    private lateinit var notifications: AgentNotifications
    private lateinit var wakeLock: PowerManager.WakeLock

    private var lastStatus: String? = null
    private var lastUpdateAt = 0L
    private var approvalCallId: String? = null

    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        notifications = AgentNotifications(this)
        notifications.ensureChannels()

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            acquire()
        }

        val runner = (application as PocketCodeApp).container.agentRunner
        lifecycleScope.launch {
            runner.state.collect { state -> onStateChanged(state) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val runner = (application as PocketCodeApp).container.agentRunner
        val current = runner.state.value
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            AgentNotifications.NOTIFICATION_PROGRESS_ID,
            notifications.progressNotification(statusText(current)),
            foregroundType,
        )
        if (intent?.action == ACTION_STOP) {
            runner.cancel()
        }
        if (!current.running) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun onStateChanged(state: RunState) {
        if (!state.running) {
            approvalCallId = null
            notifications.cancelApproval()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val status = statusText(state)
        val now = SystemClock.elapsedRealtime()
        val canUpdate = lastStatus == null || now - lastUpdateAt >= STATUS_INTERVAL_MS
        if (status != lastStatus && canUpdate) {
            lastStatus = status
            lastUpdateAt = now
            notifications.notifyProgress(notifications.progressNotification(status))
        }

        val pending = state.pendingApproval
        if (pending != null) {
            if (approvalCallId != pending.id) {
                approvalCallId = pending.id
                notifications.notifyApproval(pending)
            }
        } else if (approvalCallId != null) {
            approvalCallId = null
            notifications.cancelApproval()
        }
    }

    private fun statusText(state: RunState): String {
        state.pendingApproval?.let { call ->
            return getString(R.string.notification_waiting_approval, call.name)
        }
        val active = state.activeTools.lastOrNull()
        if (active != null) {
            return getString(R.string.notification_running_tool, active.name)
        }
        return getString(R.string.notification_thinking)
    }

    override fun onDestroy() {
        if (::wakeLock.isInitialized && wakeLock.isHeld) {
            wakeLock.release()
        }
        if (::notifications.isInitialized) notifications.cancelApproval()
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    companion object {
        const val ACTION_STOP = "dev.pocketcode.app.action.STOP_AGENT"
        private const val WAKE_LOCK_TAG = "PocketCode:agent"
        private const val STATUS_INTERVAL_MS = 1000L
    }
}
