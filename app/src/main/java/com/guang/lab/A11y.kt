package com.guang.lab

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.pm.ServiceInfo
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

/**
 * 应用预设 · 无障碍静默授权（上游 v1.13 功能，从 v1.60 release 反向重建）
 *
 * WATCHER 是本应用自己伪装成系统 SelectToSpeak 的无障碍监听服务：
 * 它只在「别的应用回前台」时被系统回调，然后经当前通道把映射的服务静默写进 secure settings。
 */
object A11yTools {

    /** 本应用的监听服务（伪装名，免得设置页里太显眼） */
    const val WATCHER = "com.google.android.accessibility.selecttospeak.SelectToSpeakService"

    @Volatile
    var lastFg: String = ""

    /** 某个包声明的全部无障碍服务（distinct 类名） */
    fun servicesOf(ctx: Context, pkg: String): List<String> = try {
        val svcs = ctx.packageManager.getPackageInfo(pkg, 4).services ?: emptyArray()
        svcs.filter { it.permission == "android.permission.BIND_ACCESSIBILITY_SERVICE" }
            .map { it.name }.distinct()
    } catch (t: Throwable) {
        emptyList()
    }

    /** 系统是否真的绑上了本应用的监听服务（enabled 列表说了算，settings 字符串不算） */
    fun boundBySystem(ctx: Context): Boolean {
        try {
            val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            val list = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            if (list != null && list.any { it.resolveInfo?.serviceInfo?.packageName == ctx.packageName }) return true
        } catch (t: Throwable) {
        }
        return try {
            val s = Settings.Secure.getString(ctx.contentResolver, "enabled_accessibility_services") ?: ""
            s.contains(ctx.packageName + "/")
        } catch (t: Throwable) {
            false
        }
    }

    /** 经当前通道把本应用的监听服务打开（后台线程跑 shell） */
    fun ensureWatcher(ctx: Context) {
        Thread {
            try {
                Ops.run(ctx, "acc_on", "com.guang.lab", WATCHER)
            } catch (t: Throwable) {
            }
        }.start()
    }

    fun selfName(ctx: Context): String = ctx.packageName + "/" + WATCHER

    fun isWatcherOn(ctx: Context): Boolean = try {
        val s = Settings.Secure.getString(ctx.contentResolver, "enabled_accessibility_services") ?: ""
        s.contains(selfName(ctx))
    } catch (t: Throwable) {
        false
    }
}

/**
 * 监听服务本体：只看 TYPE_WINDOW_STATE_CHANGED 的前台包名变化；
 * 命中映射（包名 → 无障碍服务类名）且该服务尚未启用时，经通道静默写开。
 * （open：伪装壳子类 SelectToSpeakService 要继承它）
 */
open class GuangA11yService : AccessibilityService() {

    private var busy = false
    private var lastPkg = ""

    override fun onInterrupt() {}

    override fun onServiceConnected() {
        super.onServiceConnected()
        android.util.Log.i("GuangLab", "a11y watcher connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (pkg == packageName || pkg == lastPkg) return
        lastPkg = pkg
        android.util.Log.i("GuangLab", "fg=$pkg")
        A11yTools.lastFg = pkg
        if (!Prefs.a11yWatch(this)) return
        val cls = Prefs.a11yMap(this)[pkg] ?: return
        val target = "$pkg/$cls"
        val cur = try {
            Settings.Secure.getString(contentResolver, "enabled_accessibility_services") ?: ""
        } catch (t: Throwable) {
            ""
        }
        if (cur.contains(target) || busy) return
        busy = true
        Thread {
            try {
                val r = Ops.run(this, "acc_on", pkg, cls)
                android.util.Log.i("GuangLab", "a11y auto-grant $target ok=${r.ok} " + r.out.trim().take(80))
            } finally {
                busy = false
            }
        }.start()
    }
}
