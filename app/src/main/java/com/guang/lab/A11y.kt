package com.guang.lab

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.pm.ServiceInfo
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 应用预设 · 无障碍静默授权（上游 v1.13 功能，从 v1.60 release 反向重建）
 *
 * WATCHER 是本应用自己伪装成系统 SelectToSpeak 的无障碍监听服务：
 * 它只在「别的应用回前台」时被系统回调，然后经当前通道把映射的服务静默写进 secure settings。
 *
 * m4：这个服务同时是「轮椅模式」的腿——
 * 无障碍读得到屏幕内容，所以系统「使用配对码配对设备」弹窗里的 6 位码
 * 由它来读，读完直接走 Adb.pair 自动配对（见 [Wheel]）。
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
 * m4 · 轮椅模式（配对辅助）：
 *
 * 之前的无线调试配对要「分屏」或「背下 6 位码再切回来填」；
 * 轮椅模式让本应用的无障碍监听服务替你干这两步：
 *   第一击：点「🦼 轮椅模式」——武装 120 秒，自动跳开发者选项；
 *   第二击：点系统里的「使用配对码配对设备」——弹窗一出现，
 *           配对码被无障碍读到，自动走 Adb.pair 完成配对。
 * （若监听服务够快，连第二击都能替你点。）
 *
 * 这也是「Shizuku ↔ 无障碍」回环的右半边：
 * 无障碍辅助拿到 ADB 通道 → 通道静默开无障碍（应用预设）→ 循环成立。
 */
object Wheel {

    private const val WINDOW_MS = 120_000L
    @Volatile private var busy = false
    /** m5：每个代点目标的上次点击时刻（毫秒）——事件流驱动 + 6 秒节流，防抖防连点 */
    private val lastClick = HashMap<String, Long>()
    /** m6：已滚动次数（屏外行不在节点树，得滚进视野；m7 过头回滚也计入，进详情页时重置） */
    private var scrolls = 0
    /** m7：上一个事件在不在无线调试详情页（换页时重置滚动预算） */
    private var wasDetail = false

    // m7：页面识别关键词——详情页三件套：配对码入口 / IP 地址 / 已配对设备
    private val PAIR_ENTRY_KEYS = listOf("使用配对码", "pairing code")
    private val DETAIL_KEYS = PAIR_ENTRY_KEYS + listOf("IP 地址", "IP address", "已配对设备", "Paired device")
    private val DEV_KEYS = listOf("开发者选项", "Developer options", "USB 调试", "USB debugging")

    fun arm(ctx: Context) {
        busy = false
        scrolls = 0
        wasDetail = false
        lastClick.clear()
        Prefs.setWheelUntil(ctx, System.currentTimeMillis() + WINDOW_MS)
    }

    fun armed(ctx: Context): Boolean = Prefs.wheelUntil(ctx) > System.currentTimeMillis()

    fun disarm(ctx: Context) = Prefs.setWheelUntil(ctx, 0L)

    /**
     * com.android.settings 的窗口事件到了。五步自动化链，能走几步走几步：
     *   1) 配对码弹窗：读到 6 位码 → 直接配对（终极目标）；
     *   2) 「使用配对码配对设备」按钮：代点（无线调试详情页上）；
     *   3) 「无线调试」总开关：没开就代开（开发者选项页 / 详情页都适用）；
     *   4) 开发者选项页的「无线调试」行：代点进入详情页；
     *   5) 目标都不在屏上：滚动找（m6——行在屏外时不在节点树里，
     *      必须先滚进视野 4 才能命中；ShizukuX 同款路线）。
     * m7（真机反馈：不黑屏了但「找不到无线调试」「进详情页却滑到已配对列表」）：
     *   · 行识别重写——设置页文字在子 TextView、点击容器在父行、开关是行的兄弟，
     *     m6 的 findClickable/findSwitch 要求「文字+可点击/可勾选同节点」真机永远匹配不上；
     *   · 页识别——只有开发者选项页才点「无线调试」行（详情页点同名标题会把总开关点灭）；
     *   · 过头回滚——整页 SCROLL_FORWARD 会把「使用配对码」跳到屏外落进「已配对设备」段，
     *     见到已配对列表而见不到配对码入口时改滚 BACKWARD，一进一退必收敛。
     * 必须在 armed 状态才会动手；代点 6 秒/滚动 2.5 秒节流，事件到了重试，120 秒内收敛。
     */
    fun onSettings(svc: AccessibilityService, event: AccessibilityEvent) {
        if (busy) return
        val root = try {
            svc.rootInActiveWindow
        } catch (t: Throwable) {
            null
        } ?: return

        // 1) 配对码弹窗：全树收文本，找「去掉空格后恰好 6 位数字」的那个节点
        val texts = ArrayList<CharSequence>()
        walk(root, texts, 0)
        for (t in texts) {
            val code = codeOf(t) ?: continue
            busy = true
            disarm(svc)
            Log.add("轮椅模式：读到配对码，自动配对中…")
            val ctx = svc.applicationContext
            Thread {
                val msg = Adb.pair(ctx, code)
                Log.add("轮椅配对：$msg")
                if (Adb.connected) {
                    PairNotify.show(ctx, "配对成功", "两击完成 · 已连接 adbd（无线 ADB 通道可用）")
                } else {
                    PairNotify.show(ctx, "配对失败", msg)
                }
                busy = false
            }.start()
            return
        }

        // 页识别（m7）：详情页认 IP 地址/配对码入口/已配对设备；开发者选项页认标题与「USB 调试」
        val isDetail = hasText(root, DETAIL_KEYS)
        val isDev = !isDetail && hasText(root, DEV_KEYS)
        if (isDetail && !wasDetail) scrolls = 0   // 刚进详情页：滚动预算重开
        wasDetail = isDetail

        // 2) 无线调试详情页上的「使用配对码配对设备」：代点（原 m4 逻辑，改为节流重试）
        if (throttle("pairbtn")) {
            val node = findRow(root, listOf("使用配对码", "配对码配对", "Pair device with pairing code", "pairing code"))
            if (node != null) {
                mark("pairbtn")
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.add("轮椅模式：已代点「使用配对码配对设备」")
                return
            }
        }

        // 3) 「无线调试」总开关：在详情页/开发者选项页上，没开就替用户打开
        if (throttle("wdswitch")) {
            val sw = findSwitch(root, listOf("无线调试", "Wireless debugging"))
            if (sw != null && !sw.isChecked) {
                mark("wdswitch")
                sw.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.add("轮椅模式：已代开「无线调试」开关")
                return
            }
        }

        // 4) 还在开发者选项页：代点「无线调试」行进详情页
        //    m7 加页识别：详情页的同名标题/总开关行绝不能点（会把开关点灭）
        if (throttle("wdrow") && isDev) {
            val node = findRow(root, listOf("无线调试", "Wireless debugging"))
            if (node != null) {
                mark("wdrow")
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.add("轮椅模式：已代点「无线调试」进入开关页")
                return
            }
        }

        // 5) 目标都还不在屏上（屏外的行不在节点树里）→ 滚动寻找
        //    m7：整页一跳会跳过头——详情页落到「已配对设备」段还不见配对码入口时回滚；
        //    滚太深连页都认不出时每 4 屏回摇 1 屏，避免在列表底部空转
        if (throttle("scroll", 2_500) && scrolls < 24) {
            val sc = findScrollable(root)
            if (sc != null) {
                mark("scroll")
                scrolls++
                val overshot = isDetail && !hasText(root, PAIR_ENTRY_KEYS) &&
                        hasText(root, listOf("已配对设备", "Paired device"))
                val back = overshot || (!isDetail && !isDev && scrolls % 4 == 0)
                sc.performAction(
                    if (back) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                )
                Log.add(if (back) "轮椅模式：滚过了，回滚找目标…" else "轮椅模式：滚动寻找「无线调试」…")
            }
        }
    }

    /** 节流窗口内未点过才允许尝试（点击成功才 mark） */
    private fun throttle(tag: String, ms: Long = 6_000): Boolean =
        System.currentTimeMillis() - (lastClick[tag] ?: 0L) >= ms

    private fun mark(tag: String) {
        lastClick[tag] = System.currentTimeMillis()
    }

    /** "123 456"/"123456" 都认；端口（5 位）、IP、含汉字/字母的一律不算 */
    private fun codeOf(cs: CharSequence?): String? {
        if (cs.isNullOrEmpty()) return null
        val t = cs.toString().replace(" ", "").replace("\u00A0", "").replace("-", "")
        if (t.length == 6 && t.all { it in '0'..'9' }) return t
        return null
    }

    private fun walk(n: AccessibilityNodeInfo?, out: ArrayList<CharSequence>, depth: Int) {
        if (n == null || depth > 22 || out.size > 240) return
        try {
            n.text?.let { out.add(it) }
            n.contentDescription?.let { out.add(it) }
        } catch (t: Throwable) {
            return
        }
        for (i in 0 until n.childCount) {
            try {
                walk(n.getChild(i), out, depth + 1)
            } catch (t: Throwable) {
            }
        }
    }

    // ---------- m7：节点匹配重写（设置页的行 = 文字子节点 + 可点击容器父行 + 兄弟开关） ----------

    /** m7：树上有没有这些字（页识别 / 过头判断用） */
    private fun hasText(n: AccessibilityNodeInfo?, keys: List<String>, depth: Int = 0): Boolean {
        if (n == null || depth > 22) return false
        val txt = ((n.text?.toString()) ?: "") + " " + ((n.contentDescription?.toString()) ?: "")
        if (keys.any { txt.contains(it, true) }) return true
        for (i in 0 until n.childCount) {
            try {
                if (hasText(n.getChild(i), keys, depth + 1)) return true
            } catch (t: Throwable) {
            }
        }
        return false
    }

    /**
     * m7：代点目标的行——先命中文字，再向上爬最近的可点击祖先（≤6 层）。
     * m6 老 findClickable 要求「文字+可点击」同一节点：设置页文字在子 TextView、
     * 点击容器在父行，真机上永远匹配不上（「找不到无线调试」根因）。
     * 爬不到可点击的返回文字节点本身（performAction 不成也无妨，节流后事件会再来）。
     */
    private fun findRow(n: AccessibilityNodeInfo?, keys: List<String>, depth: Int = 0): AccessibilityNodeInfo? {
        if (n == null || depth > 22) return null
        val txt = ((n.text?.toString()) ?: "") + " " + ((n.contentDescription?.toString()) ?: "")
        if (keys.any { txt.contains(it, true) }) {
            var cur: AccessibilityNodeInfo? = n
            var up = 0
            while (cur != null && up < 6) {
                if (cur.isClickable) return cur
                val p = try {
                    cur.parent
                } catch (t: Throwable) {
                    null
                }
                if (p == null) break
                cur = p
                up++
            }
            return n
        }
        for (i in 0 until n.childCount) {
            try {
                findRow(n.getChild(i), keys, depth + 1)?.let { return it }
            } catch (t: Throwable) {
            }
        }
        return null
    }

    /**
     * m7：总开关——开关是行的「兄弟」不是「儿子」，m6 老实现只查自身/父级文字，
     * HyperOS/原版设置页都匹配不上（真机「找不到无线调试」根因之二）。
     * 现在：全树收集命中文字 → 3 层内爬出所在行（爬不到=标题命中，跳过）→
     * 行子树浅搜（≤4 层）可勾选节点。浅搜防爬到大容器摸到别行的开关（误开 USB 调试之类）。
     */
    private fun findSwitch(root: AccessibilityNodeInfo, keys: List<String>): AccessibilityNodeInfo? {
        val hits = ArrayList<AccessibilityNodeInfo>()
        collectText(root, keys, hits, 0)
        for (h in hits) {
            var row: AccessibilityNodeInfo? = h
            var up = 0
            while (row != null && up < 3 && !row.isClickable) {
                row = try {
                    row.parent
                } catch (t: Throwable) {
                    null
                }
                up++
            }
            if (row != null && row.isClickable) {
                findCheckable(row, 0)?.let { return it }
            }
        }
        return null
    }

    /** 收集文字/contentDescription 命中的节点（findSwitch 用） */
    private fun collectText(n: AccessibilityNodeInfo?, keys: List<String>, out: ArrayList<AccessibilityNodeInfo>, depth: Int) {
        if (n == null || depth > 22 || out.size > 16) return
        val txt = ((n.text?.toString()) ?: "") + " " + ((n.contentDescription?.toString()) ?: "")
        if (keys.any { txt.contains(it, true) }) out.add(n)
        for (i in 0 until n.childCount) {
            try {
                collectText(n.getChild(i), keys, out, depth + 1)
            } catch (t: Throwable) {
            }
        }
    }

    /** 行子树里浅搜可勾选节点（≤4 层） */
    private fun findCheckable(n: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (n == null || depth > 4) return null
        if (n.isCheckable) return n
        for (i in 0 until n.childCount) {
            try {
                findCheckable(n.getChild(i), depth + 1)?.let { return it }
            } catch (t: Throwable) {
            }
        }
        return null
    }

    /** m6：找可滚动容器（开发者选项页 RecyclerView），供第 5 步滚动寻找 */
    private fun findScrollable(n: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (n == null || depth > 25) return null
        if (n.isScrollable) return n
        for (i in 0 until n.childCount) {
            try {
                findScrollable(n.getChild(i), depth + 1)?.let { return it }
            } catch (t: Throwable) {
            }
        }
        return null
    }
}

/**
 * 监听服务本体：
 *  · m4 轮椅模式：armed 时截获 com.android.settings 的窗口事件，读配对码 / 代点配对按钮；
 *  · 其余时间只看 TYPE_WINDOW_STATE_CHANGED 的前台包名变化；
 *    命中映射（包名 → 无障碍服务类名）且该服务尚未启用时，经通道静默写开。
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
        val type = event.eventType
        // m4 轮椅模式：配对辅助（窗口状态 + 窗口内容两种事件都吃，免得弹窗内容迟到）
        if (Wheel.armed(this) && pkg == "com.android.settings") {
            try {
                Wheel.onSettings(this, event)
            } catch (t: Throwable) {
            }
            if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        }
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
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
