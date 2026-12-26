package com.guang.lab

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * m4 · 保活（用户需求：双前台服务互拉 + 开机/心跳/静态广播兜底保活，通知渠道可静默）
 *
 *  · KeepServiceA / KeepServiceB 两条前台服务互相拉起：活着的一个随时补位死掉的另一个；
 *  · 开机（BOOT_COMPLETED）/ 自身升级（MY_PACKAGE_REPLACED）→ 两条服务 + 心跳闹钟重启；
 *  · 心跳闹钟（setAndAllowWhileIdle，默认 15 分钟一跳）→ 兜底确认两条服务都在；
 *  · PACKAGE_ADDED 静态广播 → 新装应用的「自动强停 / 自动授权」在后台照常执行
 *    （与打开本体同一条水位线逻辑，见 [ModAuto.coreSweep]）——这就是「给授权和停止用」；
 *  · 心跳里顺手确认本应用的无障碍监听服务还开着（a11yWatch 开着时，通道可用就静默补开）。
 *
 * 通知全部走 IMPORTANCE_MIN 静默渠道：不响、不弹、不亮屏，只躺在通知栏里。
 * 说实话：MIUI/HyperOS 的省电策略仍是最终裁判，开机自启与后台存活建议在
 * 安全中心给本应用放行（卡片文案里已写明）。
 */
object Keep {
    const val CH = "keep"
    const val NID_A = 39501
    const val NID_B = 39502
    const val NID_WORK = 39509
    const val ACT_HEART = "com.guang.lab.KEEP_HEART"

    @Volatile var aliveA = false
    @Volatile var aliveB = false
    @Volatile var stopping = false

    fun channel(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CH, Lang.t(ctx, "后台保活（静默）"), NotificationManager.IMPORTANCE_MIN)
        ch.setShowBadge(false)
        ch.setSound(null, null)
        nm.createNotificationChannel(ch)
    }

    fun notif(ctx: Context, text: String): Notification {
        val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(ctx, CH)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(Lang.t(ctx, "光 · 实验室"))
            .setContentText(Lang.t(ctx, text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSound(null)
            .setContentIntent(pi)
            .build()
    }

    fun up(ctx: Context, id: Int, tag: String) {
        channel(ctx)
        try {
            (ctx as? Service)?.startForeground(id, notif(ctx, tag))
        } catch (t: Throwable) {
        }
    }

    fun startA(ctx: Context) {
        try {
            ctx.startForegroundService(Intent(ctx, KeepServiceA::class.java))
        } catch (t: Throwable) {
        }
    }

    fun startB(ctx: Context) {
        try {
            ctx.startForegroundService(Intent(ctx, KeepServiceB::class.java))
        } catch (t: Throwable) {
        }
    }

    fun start(ctx: Context) {
        stopping = false
        startA(ctx)
        startB(ctx)
        schedule(ctx)
    }

    fun stop(ctx: Context) {
        stopping = true
        cancel(ctx)
        try {
            ctx.stopService(Intent(ctx, KeepServiceA::class.java))
        } catch (t: Throwable) {
        }
        try {
            ctx.stopService(Intent(ctx, KeepServiceB::class.java))
        } catch (t: Throwable) {
        }
        stopping = false
    }

    private fun pi(ctx: Context, act: String): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 51,
            Intent(ctx, KeepReceiver::class.java).setAction(act),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val ms = Prefs.keepMin(ctx) * 60_000L
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + ms, pi(ctx, ACT_HEART))
        } catch (t: Throwable) {
        }
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            am.cancel(pi(ctx, ACT_HEART))
        } catch (t: Throwable) {
        }
    }

    /** 静默通知：后台自动处理了新装应用后汇报一句（强停 N · 授权 M） */
    fun workNote(ctx: Context, fs: Int, au: Int) {
        try {
            channel(ctx)
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val n = Notification.Builder(ctx, CH)
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setContentTitle(Lang.t(ctx, "新装应用已自动处理"))
                .setContentText(Lang.t(ctx, "强停 $fs 个 · 授权 $au 个（详情见记录页）"))
                .setAutoCancel(true)
                .setSound(null)
                .setContentIntent(
                    PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                )
                .build()
            nm.notify(NID_WORK, n)
        } catch (t: Throwable) {
        }
    }
}

class KeepServiceA : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        Keep.aliveA = true
        Keep.up(this, Keep.NID_A, "值守 A · 新装自动强停/授权在后台可用")
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Keep.aliveA = true
        Keep.up(this, Keep.NID_A, "值守 A · 新装自动强停/授权在后台可用")
        if (!Keep.aliveB) Keep.startB(this)          // 互拉：B 不在就补位
        Keep.schedule(this)                          // 心跳兜底
        return START_STICKY
    }
    override fun onTaskRemoved(root: Intent?) {
        Keep.schedule(this)
    }
    override fun onDestroy() {
        Keep.aliveA = false
        if (Prefs.keepOn(this) && !Keep.stopping) Keep.startB(this)
    }
}

class KeepServiceB : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        Keep.aliveB = true
        Keep.up(this, Keep.NID_B, "值守 B · 通道与无障碍监听保活")
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Keep.aliveB = true
        Keep.up(this, Keep.NID_B, "值守 B · 通道与无障碍监听保活")
        if (!Keep.aliveA) Keep.startA(this)          // 互拉：A 不在就补位
        Keep.schedule(this)
        // B 顺带做点有用的事：m10 起无障碍监听掉了不再静默写系统表——
        // 给自己 settings put 会触发 HyperOS「应用擅自启用自身无障碍」拦杀（整应用退回桌面）。
        // 改为引导通知（24 小时限频），手动开一次终身有效，之后由系统记住、无需保活干预。
        if (Prefs.a11yWatch(this)) {
            Thread {
                try {
                    if (!A11yTools.boundBySystem(this)) {
                        android.util.Log.i("GuangLab", "a11y watcher not bound (m10: no silent write, guide only)")
                        PairNotify.nudgeA11y(this)
                    }
                } catch (t: Throwable) {
                }
            }.start()
        }
        return START_STICKY
    }
    override fun onTaskRemoved(root: Intent?) {
        Keep.schedule(this)
    }
    override fun onDestroy() {
        Keep.aliveB = false
        if (Prefs.keepOn(this) && !Keep.stopping) Keep.startA(this)
    }
}

/**
 * 静态兜底接收器：开机 / 自身升级 / 新装应用（PACKAGE_ADDED）/ 心跳闹钟。
 * PACKAGE_* 是定向广播，静态注册不受隐式广播禁令影响。
 */
class KeepReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val act = intent.action ?: return
        val c = ctx.applicationContext
        when {
            act == Keep.ACT_HEART -> {
                if (Prefs.keepOn(c)) {
                    if (!Keep.aliveA) Keep.startA(c)
                    if (!Keep.aliveB) Keep.startB(c)
                    Keep.schedule(c)
                }
            }
            act == Intent.ACTION_BOOT_COMPLETED -> {
                if (Prefs.keepOn(c)) Keep.start(c)
                KeepWorker.sweepNewInstalls(c, boot = true)
            }
            act == Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (Prefs.keepOn(c)) Keep.start(c)
            }
            act == Intent.ACTION_PACKAGE_ADDED || act == Intent.ACTION_PACKAGE_REPLACED -> {
                if (act == Intent.ACTION_PACKAGE_ADDED && intent.data?.scheme != "package") return
                KeepWorker.sweepNewInstalls(c)
            }
        }
    }
}

/** 后台工作机：新装应用扫描 + 自动强停/授权（与打开本体同一条水位线逻辑） */
object KeepWorker {
    @Volatile private var last = 0L

    fun sweepNewInstalls(ctx: Context, boot: Boolean = false) {
        val now = System.currentTimeMillis()
        if (now - last < 15_000) return          // 连装多个时防抖：15 秒内只扫一次
        last = now
        Thread {
            try {
                Thread.sleep(if (boot) 8_000 else 5_000)   // 等包管理器把新包落库（开机更慢）
                if (!Prefs.fsAutoSingle(ctx) && !Prefs.fsAutoBatch(ctx) &&
                    !Prefs.auAutoSingle(ctx) && !Prefs.auAutoBatch(ctx)
                ) return@Thread                  // 四个开关全关：一个可能都没有，别空转
                try {
                    Repo.load(ctx)                // firstInstallTime 要重载才进列表
                } catch (t: Throwable) {
                }
                val out = ModAuto.coreSweep(ctx, if (boot) "开机" else "后台")
                if (out.fs.isNotEmpty() || out.au.isNotEmpty()) {
                    Keep.workNote(ctx, out.fs.size, out.au.size)
                }
            } catch (t: Throwable) {
            }
        }.start()
    }
}
