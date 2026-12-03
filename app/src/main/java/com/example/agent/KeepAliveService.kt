package com.example.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/** 작업 중 앱이 종료되지 않도록 유지하는 포그라운드 서비스 (알림에 중지 버튼) */
class KeepAliveService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == "STOP") { Run.cancelled = true; return START_NOT_STICKY }
        startForeground(7, build(this))
        return START_NOT_STICKY
    }

    companion object {
        fun build(ctx: Context): Notification {
            ctx.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("run", "에이전트 작업", NotificationManager.IMPORTANCE_LOW))
            val stop = PendingIntent.getService(ctx, 1, Intent(ctx, KeepAliveService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
            val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            return Notification.Builder(ctx, "run").setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle("Phone Agent 작업 중").setContentText(Run.status.ifBlank { "실행 중…" })
                .setContentIntent(open).setOngoing(true)
                .addAction(Notification.Action.Builder(android.R.drawable.ic_media_pause, "중지", stop).build())
                .build()
        }

        fun refresh(ctx: Context) {
            try { ctx.getSystemService(NotificationManager::class.java).notify(7, build(ctx)) } catch (e: Exception) {}
        }
    }
}
