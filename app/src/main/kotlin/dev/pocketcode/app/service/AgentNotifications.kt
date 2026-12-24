package dev.pocketcode.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dev.pocketcode.app.MainActivity
import dev.pocketcode.app.R
import dev.pocketcode.core.model.ToolCall

class AgentNotifications(private val context: Context) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun ensureChannels() {
        val agentChannel = NotificationChannel(
            CHANNEL_AGENT,
            context.getString(R.string.notification_channel_agent),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notification_channel_agent_desc)
        }
        val approvalChannel = NotificationChannel(
            CHANNEL_APPROVAL,
            context.getString(R.string.notification_channel_approval),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notification_channel_approval_desc)
        }
        manager.createNotificationChannel(agentChannel)
        manager.createNotificationChannel(approvalChannel)
    }

    fun progressNotification(text: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_AGENT)
            .setSmallIcon(R.drawable.ic_agent)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, context.getString(R.string.stop), stopServiceIntent())
            .build()

    fun notifyProgress(notification: Notification) {
        ensureChannels()
        manager.notify(NOTIFICATION_PROGRESS_ID, notification)
    }

    fun notifyApproval(call: ToolCall) {
        ensureChannels()
        val notification = NotificationCompat.Builder(context, CHANNEL_APPROVAL)
            .setSmallIcon(R.drawable.ic_agent)
            .setContentTitle(context.getString(R.string.approval_notification_title))
            .setContentText(context.getString(R.string.notification_waiting_approval, call.name))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        manager.notify(NOTIFICATION_APPROVAL_ID, notification)
    }

    fun cancelApproval() {
        manager.cancel(NOTIFICATION_APPROVAL_ID)
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_OPEN_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun stopServiceIntent(): PendingIntent {
        val intent = Intent(context, AgentService::class.java).setAction(AgentService.ACTION_STOP)
        return PendingIntent.getService(
            context,
            REQUEST_STOP_SERVICE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_AGENT = "agent"
        const val CHANNEL_APPROVAL = "approval"
        const val NOTIFICATION_PROGRESS_ID = 1
        const val NOTIFICATION_APPROVAL_ID = 2
        private const val REQUEST_OPEN_APP = 1
        private const val REQUEST_STOP_SERVICE = 2
    }
}
