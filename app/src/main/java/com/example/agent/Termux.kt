package com.example.agent

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object Termux {
    private const val ACTION = "com.example.agent.TERMUX_RESULT"
    private val seq = AtomicInteger(100)

    fun run(ctx: Context, cmd: String): String {
        val latch = CountDownLatch(1)
        var out = "(결과 없음)"
        val rcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val b = i.getBundleExtra("result")
                if (b != null) {
                    out = "exit=${b.getInt("exitCode", -1)}\n${b.getString("stdout", "")}" +
                        (b.getString("stderr", "")?.takeIf { it.isNotBlank() }?.let { "\n[stderr]\n$it" } ?: "") +
                        (b.getString("errmsg", "")?.takeIf { it.isNotBlank() }?.let { "\n[err] $it" } ?: "")
                }
                latch.countDown()
            }
        }
        val filter = IntentFilter(ACTION)
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(rcv, filter, Context.RECEIVER_NOT_EXPORTED)
        else ctx.registerReceiver(rcv, filter)
        try {
            val pi = PendingIntent.getBroadcast(
                ctx, seq.incrementAndGet(), Intent(ACTION).setPackage(ctx.packageName),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val i = Intent().setClassName("com.termux", "com.termux.app.RunCommandService")
                .setAction("com.termux.RUN_COMMAND")
                .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", cmd))
                .putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
                .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pi)
            if (ctx.startForegroundService(i) == null) return "Termux가 설치되어 있지 않습니다."
            if (!latch.await(180, TimeUnit.SECONDS)) return "시간 초과(180초). 오래 걸리는 작업은 백그라운드(nohup ... &)로 실행하세요."
            return out.take(6000)
        } catch (e: SecurityException) {
            return "Termux 권한 없음. 설정(⚙) → 'Termux 연동 도움말'에서 권한 허용과 allow-external-apps 설정을 하세요."
        } catch (e: Exception) {
            return "Termux 실행 실패: ${e.message}"
        } finally {
            try { ctx.unregisterReceiver(rcv) } catch (e: Exception) {}
        }
    }
}
