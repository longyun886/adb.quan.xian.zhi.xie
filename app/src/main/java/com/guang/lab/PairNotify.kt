package com.guang.lab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.app.RemoteInput

/**
 * 无线调试配对 · 常驻通知（上游 v1.23 引导的下半段）：
 * 系统设置里的 6 位码一切走就看不见了——把输入框挂到通知栏里，
 * 下拉填码即配对，不用切走（配合「分屏配对」食用更佳）。
 */
object PairNotify {
    const val CH = "pair"
    const val ID = 39441
    const val KEY = "paircode"

    private fun nm(ctx: Context): NotificationManager =
        ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun ensureChannel(ctx: Context) {
        val ch = NotificationChannel(CH, Lang.t(ctx, "无线调试配对"), NotificationManager.IMPORTANCE_LOW)
        ch.setShowBadge(false)
        nm(ctx).createNotificationChannel(ch)
    }

    fun show(ctx: Context, title: String, text: String) {
        try {
            ensureChannel(ctx)
            val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val b = Notification.Builder(ctx, CH)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle(Lang.t(ctx, title))
                .setContentText(Lang.t(ctx, text))
                .setStyle(Notification.BigTextStyle().bigText(Lang.t(ctx, text)))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
            val ri = RemoteInput.Builder(KEY).setLabel(Lang.t(ctx, "输入 6 位配对码")).build()
            val action = Notification.Action.Builder(
                Icon.createWithResource(ctx, android.R.drawable.ic_menu_edit),
                Lang.t(ctx, "填配对码并立即配对"),
                PendingIntent.getBroadcast(
                    ctx, 1,
                    Intent(ctx, PairReceiver::class.java).setAction("com.guang.lab.PAIR_CODE"),
                    PendingIntent.FLAG_MUTABLE
                )
            ).addRemoteInput(ri).build()
            b.addAction(action)
            nm(ctx).notify(ID, b.build())
        } catch (t: Throwable) {
        }
    }

    fun ready(ctx: Context) {
        show(ctx, "无线调试配对 · 在这里填码", "点下面的输入框填 6 位配对码，填完自动配对（系统设置里的码切走就看不见了）")
    }

    fun cancel(ctx: Context) {
        try {
            nm(ctx).cancel(ID)
        } catch (t: Throwable) {
        }
    }
}

/** 通知栏 RemoteInput 的回填接收器：拿到 6 位码直接进配对流程 */
class PairReceiver : android.content.BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        var code: String? = null
        try {
            code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(PairNotify.KEY)?.toString()?.trim()
        } catch (t: Throwable) {
        }
        if (code.isNullOrEmpty()) {
            PairNotify.show(ctx, "配对码为空", "点抽屉里的输入框再填一次")
            return
        }
        PairNotify.show(ctx, "正在配对…", "配对码 $code")
        Log.add("通知栏配对：$code")
        val app = ctx.applicationContext
        Thread {
            val msg = try {
                Adb.pair(app, code)
            } catch (t: Throwable) {
                "配对异常：" + (t.message ?: t.javaClass.simpleName)
            }
            Log.add("ADB 配对结果：$msg")
            if (Adb.connected) {
                PairNotify.show(app, "配对成功", "已连接 adbd，通道可用（通知将自动消失）")
                SelfPreset.run(app)   // m9：配对成功 → 本体自预设
                Thread.sleep(1200)
                PairNotify.cancel(app)
            } else {
                PairNotify.show(app, "配对失败", msg)
            }
        }.start()
    }
}
