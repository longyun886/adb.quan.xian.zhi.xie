package com.guang.lab

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/**
 * 光实验室 1.60-m2 —— 模组层：
 *
 * ① 强制停止 · 新装应用自动化（单个/批次，m1）
 * ①b 一键授权 · 新装应用自动化（单个/批次，m2 用户需求）
 * ② 列表字母数字索引 / 搜索历史记忆 的共用工具（m2 修复「隔字母插 #」+放大；m3 拼音归组；m4 末尾 # 段）
 * ④ ROM 不接受 AppOp 写入时的中文提示
 * ⑤ 无障碍写不进去时引导「无障碍管理器」补足
 *
 * m4：onBootCheck 拆成「无 UI 核心 coreSweep + UI 包装」——
 *     MainActivity 打开本体与 KeepReceiver 后台广播（PACKAGE_ADDED / BOOT）共用同一条水位线逻辑。
 */

/** 一轮水位扫描的产物（无 UI；fs=强停组，au=授权组） */
class SweepOut {
    val fs = ArrayList<AppEntry>()
    var fsOk = true
    val au = ArrayList<AppEntry>()
    var auReport = StringBuilder()
    var auAllOk = true
}

object ModAuto {

    /** 不参与自动强停/自动授权的包：自己 + 三个 Shizuku 类服务端（动它们会把通道掐断） */
    private val EXCLUDE = setOf(
        "com.guang.lab",
        "moe.shizuku.privileged.api",
        "moe.shizuku.privileged.api.stellar",
        "roro.stellar.manager"
    )

    /**
     * 找出「基线之后新装」的应用（非系统、启用中、不在排除表）。
     * 无论调用方是否动作，基线都会推进到当前最大 firstInstallTime——
     * 每个新装应用只被"看见"一次，不会反复翻旧账。
     * 首次调用（没有基线）只立基线、不动作。
     *
     * forAuth=false → 强停水位线；forAuth=true → 自动授权水位线（两条线各走各的，互不干扰）。
     */
    fun freshApps(ctx: Context, forAuth: Boolean = false): List<AppEntry> {
        val maxTs = Repo.apps.maxOfOrNull { it.firstInstallTime } ?: 0L
        val base = if (forAuth) Prefs.auBaseline(ctx) else Prefs.fsBaseline(ctx)
        if (base <= 0L) {
            if (forAuth) Prefs.setAuBaseline(ctx, maxTs) else Prefs.setFsBaseline(ctx, maxTs)
            return emptyList()
        }
        if (maxTs > base) {
            if (forAuth) Prefs.setAuBaseline(ctx, maxTs) else Prefs.setFsBaseline(ctx, maxTs)
        }
        return Repo.apps.filter {
            it.firstInstallTime > base && !it.system && it.enabled && it.pkg !in EXCLUDE
        }.sortedByDescending { it.firstInstallTime }
    }

    /**
     * 纯后台核心（m4）：按两条水位线扫描并执行「自动强停 + 自动授权」。
     * 没有任何 UI；勾选开关决定动不动手。MainActivity.onBootCheck 与
     * KeepReceiver（开机 / PACKAGE_ADDED 后台）都走这里，语义完全一致。
     * 必须在后台线程、且 Repo 已装载后调用。
     */
    fun coreSweep(ctx: Context, tag: String = "开机体"): SweepOut {
        val out = SweepOut()
        // —— ① 强停 ——
        val fs = freshApps(ctx, forAuth = false)
        if (fs.isNotEmpty()) {
            val doSingle = fs.size == 1 && Prefs.fsAutoSingle(ctx)
            val doBatch = fs.size > 1 && Prefs.fsAutoBatch(ctx)
            if (doSingle || doBatch) {
                for (e in fs) {
                    val r = Ops.run(ctx, "forcestop", e.pkg)
                    out.fsOk = out.fsOk && r.ok
                    out.fs.add(e)
                    Log.add("自动强停($tag) · " + e.label + " → " + (if (r.ok) "ok" else "fail") + "（" + r.chan.title + "）")
                }
            }
        }
        // —— ①b 自动授权（一键直写全量）——
        val au = freshApps(ctx, forAuth = true)
        if (au.isNotEmpty()) {
            val doSingle = au.size == 1 && Prefs.auAutoSingle(ctx)
            val doBatch = au.size > 1 && Prefs.auAutoBatch(ctx)
            if (doSingle || doBatch) {
                for (e in au) {
                    try {
                        val t = Repo.describe(ctx, e.pkg) ?: continue
                        val script = Ops.grantScript(ctx, t, false) ?: continue
                        val r = Priv.exec(ctx, script, 90_000)
                        out.au.add(e)
                        out.auAllOk = out.auAllOk && r.ok
                        Log.add("自动授权($tag) · " + e.label + " → " + (if (r.ok) "ok" else "fail") + "（" + r.chan.title + "）")
                        if (out.auReport.isNotEmpty()) out.auReport.append("\n")
                        out.auReport.append("R|sys|" + e.label + "|" + (if (r.ok) "ok" else "fail") + "|一键直写\n")
                        out.auReport.append(r.out)
                    } catch (t: Throwable) {
                    }
                }
            }
        }
        return out
    }

    /**
     * 卡片版（m2语义保留）：对给定的「新装清单」执行一键直写授权。
     * 开关不满足/清单为空 → false，由调用方落回选应用弹窗。
     * 必须在后台线程调用。
     */
    fun grantList(act: MainActivity, fresh: List<AppEntry>): Boolean {
        if (fresh.isEmpty()) return false
        val doSingle = fresh.size == 1 && Prefs.auAutoSingle(act)
        val doBatch = fresh.size > 1 && Prefs.auAutoBatch(act)
        if (!doSingle && !doBatch) return false
        val sb = StringBuilder()
        for (e in fresh) {
            try {
                val t = Repo.describe(act, e.pkg) ?: continue
                val script = Ops.grantScript(act, t, false) ?: continue
                val r = Priv.exec(act, script, 90_000)
                Log.add("自动授权(卡片) · " + e.label + " → " + (if (r.ok) "ok" else "fail") + "（" + r.chan.title + "）")
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append("R|sys|" + e.label + "|" + (if (r.ok) "ok" else "fail") + "|一键直写\n")
                sb.append(r.out)
            } catch (t: Throwable) {
            }
        }
        if (sb.isEmpty()) return false
        act.runOnUiThread {
            act.report(
                "自动授权新装 · " + fresh.size + " 个（" + fresh.joinToString("、") { it.label } + "）",
                Priv.R(true, sb.toString(), Priv.lastChan)
            )
        }
        return true
    }

    /**
     * 打开本体时（需求①：打开本体时自动获取最新安装的APP自动执行操作）。
     * 必须在 Repo 已装载完成的后台线程里调用。
     * m2：强停之后紧接着按「单个/批次」自动授权（一键直写）新装应用。
     * m4：实现在 coreSweep，这里只做 UI 呈现。
     */
    fun onBootCheck(act: MainActivity) {
        val out = coreSweep(act, "开机体")
        if (out.fs.isNotEmpty()) {
            val names = out.fs.joinToString("、") { it.label }
            val allOk = out.fsOk
            act.runOnUiThread {
                Toast.makeText(
                    act,
                    (if (allOk) "已自动强停 " else "强停失败 ") + out.fs.size + " 个新装应用：" + names,
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        if (out.au.isNotEmpty()) {
            val report = out.auReport.toString()
            val labels = out.au
            act.runOnUiThread {
                act.report(
                    "自动授权新装 · " + labels.size + " 个（" + labels.joinToString("、") { it.label } + "）",
                    Priv.R(true, report, Priv.lastChan)
                )
            }
        }
    }
}

/**
 * m9 · 本体自预设：无论哪条通道活了，把自己的权限一次配齐。
 *
 * 用户裁定：无论哪条方案，光实验室自身本体也要拿到全部相应权限。
 * 实现 = 把「一键授权」脚本跑给自己（Ops.grantScript 对任意包都成立，自己也不例外）：
 * 运行时权限（含 WRITE_SECURE_SETTINGS / READ_LOGS / DUMP 等 shell 可授的高价值权限，
 * m9 起已进 manifest，Repo.describe(self) 才会带出来）+ AppOps 全量 + 电池白名单。
 *
 * m10 关键修正——不再给「自己」静默写无障碍：
 * 给自己 settings put enabled_accessibility_services 会触发 HyperOS 对
 * 「应用擅自启用自身无障碍」的拦杀——Shizuku 授权成功后 3-4 秒整应用退回桌面
 * 的主因（对别的应用写不受影响，那条链保留）。自家无障碍改为引导手动开一次。
 *
 * 幂等（pm grant/appops 全是覆盖写），成功一次后本进程不再跑；
 * 触发点：配对成功（轮椅/手动/通知栏）、Shizuku 授权成功、首页探活发现通道可用。
 */
object SelfPreset {
    private val done = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var running = false

    /** 通道活了就调；失败留待下次触发重试（不设失败次数上限，反正幂等） */
    fun run(ctx: Context) {
        if (done.get() || running) return
        val app = ctx.applicationContext
        running = true
        Thread {
            try {
                if (done.get()) return@Thread
                Log.add("本体自预设：开始（通道优先 " + Prefs.chan(app) + "）")
                val t0 = Repo.describe(app, app.packageName) ?: run {
                    Log.add("本体自预设：读不到自身清单（异常），跳过")
                    return@Thread
                }
                // m10：剥掉无障碍/通知监听段——见对象注释
                val t = t0.copy(accessibility = emptyList(), listeners = emptyList())
                val script = Ops.grantScript(app, t, false, includeA11y = false) ?: run {
                    Log.add("本体自预设：脚本没生成（异常），跳过")
                    return@Thread
                }
                val r = Priv.exec(app, script, 90_000)
                if (r.ok) {
                    done.set(true)
                    Log.add("本体自预设：权限/AppOps/电池白名单已配齐（" + r.chan.title + " 通道）")
                    if (!A11yTools.boundBySystem(app)) {
                        Log.add("本体自预设：无障碍监听未开——手动开一次（通知已发，点开直达设置页）；开好之后保活自动维持，不再需要")
                        PairNotify.nudgeA11y(app)
                    } else {
                        Log.add("本体自预设：无障碍监听已在运行，无需处理")
                    }
                } else {
                    Log.add("本体自预设：本次未成（" + (Priv.lastError ?: "通道不可用") + "），下次通道可用时自动重试")
                }
            } catch (t: Throwable) {
                Log.add("本体自预设：异常 " + (t.message ?: t.javaClass.simpleName) + "，下次通道可用时自动重试")
            } finally {
                running = false
            }
        }.apply { isDaemon = true }.start()
    }
}

/** ④：把 shell 报错特征翻成人话（模式与 ShizukuRunner m1 CmdUtil.zhHint 一致） */
object ModHint {
    fun zh(out: String): String? {
        val s = out.lowercase()
        return when {
            s.contains("permission denial") || s.contains("securityexception") ->
                "权限被拒绝——该 ROM 可能不接受这个 AppOp / 设置写入（需求④），报告里的「去系统设置」按钮可直达对应开关页"
            s.contains("operation not allowed") || s.contains("operation not permitted") || s.contains("not allowed") ->
                "系统拒绝此操作：部分厂商 ROM 禁止 shell 改这一项"
            s.contains("read-only file system") || s.contains("read only file system") ->
                "目标在只读文件系统上"
            s.contains("unknown package") || s.contains("package unknown") || s.contains("doesn't exist") || s.contains("not installed") ->
                "应用未安装或包名有误"
            s.contains("has not requested") ->
                "目标应用没在清单里申请这个权限，Android 不允许授予"
            s.contains("delete_failed") || s.contains("delete failed") ->
                "卸载被系统拒绝（受保护的系统组件或设备管理员）"
            s.contains("syntax error") -> "命令语法错误"
            s.contains("not found") || s.contains("no such file") -> "找不到命令或文件"
            s.contains("invalid") || s.contains("illegal") -> "参数非法"
            else -> null
        }
    }
}

// ---------- ② 字母数字索引（m3 拼音归组；m4 数字/符号开头归末尾「#」段；m6 自适应+提示进搜索框） ----------

/**
 * 右侧字母索引条：只列当前数据里实际出现的首字母，点字母直达该字母段的第一条。
 * m3 对齐原版：汉字经 Py 查表取拼音首字母（「微」→W）。
 * m4：取不到 A-Z 的（数字 / 符号 / 其他文字开头）统一落到末尾「#」段——
 *     这一段只在列表里真有这类应用时才出现，不丢下任何应用。
 * m6（真机三连反馈重做）：
 *   · 自适应：字母按父容器可用高度等分行高，字号自动缩到「全部字母可见」——
 *     修复「索引到 T 就看不见后面的」；放大永远不会超出屏幕（拨动平移随之删除）；
 *   · 手势：长按索引条上下滑=缩放（7–30f 实时）。m5 的长按后 MOVE 根本不会派发
 *     （onTouch 在 DOWN 未消费，事件流已断），缩放/平移全部失灵——现由手势处理器全接管触摸流；
 *   · 提示：缩放状态不再弹气泡（悬浮窗一挡就看不见、不同页面遮挡各异），
 *     直接显示在当前页的搜索框里（[onHint] 回调）；m7 起缩放期间搜索框 hint
 *     金色高亮（accent_gold）——回调第二参 active=true 表示缩放进行中，false=还原灰色 hint。
 * 字号也可在设置页滑块调（7..30f），两处同步；渲染时以「放得下」为上限。
 */
fun Context.indexStrip(
    sections: List<Pair<String, Int>>,
    list: ListView,
    onHint: ((String?, Boolean) -> Unit)? = null
): LinearLayout {
    val col = box(true)
    col.gravity = Gravity.CENTER_VERTICAL
    col.background = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = px(10f).toFloat()
        setColor(0x331A1A2E)
    }
    col.setPadding(px(2f), px(4f), px(2f), px(4f))
    val fs = Prefs.idxSize(this)
    val adj = IdxAdjust(this, col, onHint)

    for ((letter, pos) in sections) {
        val t = tv(letter, fs.toFloat(), R.color.accent_purple, bold = true)
        t.gravity = Gravity.CENTER
        t.minWidth = px(fs * 1.5f)
        t.setOnTouchListener { _, ev -> adj.onTouch(ev) { list.setSelection(pos) }; true }
        col.addView(t)
    }
    col.setOnTouchListener { _, ev -> adj.onTouch(ev, null); true }
    // m6：布局完成后按父容器高度把全部字母压到可见（弹窗矮、页面高，各自收敛）
    col.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
        override fun onGlobalLayout() {
            val p = col.parent as? View ?: return
            if (p.height <= 0 || col.childCount == 0) return
            try {
                col.viewTreeObserver.removeOnGlobalLayoutListener(this)
            } catch (t: Throwable) {
            }
            fitStrip(this@indexStrip, col)
        }
    })
    return col
}

/**
 * m6：索引条手势处理器（全接管触摸流）。
 * DOWN 消费 + 450ms 自判长按；未长按抬手=点字母跳转；长按后上下滑=缩放（7–30f 实时生效），
 * 状态提示经 [onHint] 发到搜索框（null=还原；m7 第二参 active=true 时搜索框金色高亮），
 * 全程不弹任何窗、不遮挡列表。
 */
class IdxAdjust(
    private val ctx: Context,
    private val col: LinearLayout,
    private val onHint: ((String?, Boolean) -> Unit)?
) {

    private var armed = false
    private var downY = 0f
    private var startSize = 11
    private var target: (() -> Unit)? = null

    private val press = Runnable {
        armed = true
        startSize = Prefs.idxSize(ctx)
        try {
            col.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        } catch (t: Throwable) {
        }
        showHint()
    }

    /** ev=原始事件；click=未长按抬手要执行的动作（跳转到该字母段），col 空白区传 null */
    fun onTouch(ev: MotionEvent, click: (() -> Unit)?) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                target = click
                downY = ev.rawY
                armed = false
                col.removeCallbacks(press)
                col.postDelayed(press, 450)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!armed) return
                val want = (startSize + (ev.rawY - downY) / ctx.px(6f)).toInt().coerceIn(7, 30)
                if (want != Prefs.idxSize(ctx)) {
                    Prefs.setIdxSize(ctx, want)
                    fitStrip(ctx, col)
                    showHint()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                col.removeCallbacks(press)
                val wasArmed = armed
                armed = false
                if (wasArmed) {
                    onHint?.invoke(null, false)   // 松手/取消都还原搜索框（m7：连同高亮一起还原）
                } else if (ev.actionMasked == MotionEvent.ACTION_UP) {
                    try {
                        target?.invoke()
                    } catch (t: Throwable) {
                    }
                }
                target = null
            }
        }
    }

    private fun showHint() {
        val v = Prefs.idxSize(ctx)
        val eff = renderFs(ctx, col)
        val txt = when {
            v == 7 || v == 30 -> "字号 $v f 已顶格（7–30）· 松手生效"
            eff < v -> "字号 $v f · 此页装不下，已按 $eff f 显示（字母全部可见）"
            else -> "缩放 $v f（7–30）· 上下滑继续调，松手生效"
        }
        onHint?.invoke(txt, true)
    }
}

/** m6：渲染字号——用户偏好与「放得下」取小（字母全部可见优先） */
private fun renderFs(ctx: Context, col: LinearLayout): Int {
    val fs = Prefs.idxSize(ctx)
    val p = col.parent as? View ?: return fs
    val ph = p.height
    if (ph <= 0 || col.childCount == 0) return fs
    val avail = (ph - col.paddingTop - col.paddingBottom).coerceAtLeast(0)
    val rowH = avail / col.childCount
    if (rowH <= 0) return 5
    val fitFs = (rowH / ctx.resources.displayMetrics.density / 1.18f).toInt().coerceIn(5, 30)
    return minOf(fs, fitFs)
}

/** m6：等分行高 + 字号取小——索引条永远全部字母可见，不再超出屏幕 */
private fun fitStrip(ctx: Context, col: LinearLayout) {
    val p = col.parent as? View ?: return
    if (p.height <= 0 || col.childCount == 0) return
    val fs = renderFs(ctx, col)
    val avail = (p.height - col.paddingTop - col.paddingBottom).coerceAtLeast(0)
    if (avail <= 0) return
    val h = minOf(avail / col.childCount, ctx.px(fs * 1.6f).toInt())
    for (i in 0 until col.childCount) {
        val t = col.getChildAt(i) as? TextView ?: continue
        t.textSize = fs.toFloat()
        t.minWidth = ctx.px(fs * 1.5f)
        t.minHeight = 0
        t.setPadding(0, 0, 0, 0)
        t.gravity = Gravity.CENTER
        t.layoutParams = t.layoutParams.apply { height = h }
    }
    col.requestLayout()
}

/**
 * 由当前展示列表计算 (首字母 → 首个位置) 段表。
 * 汉字经 Py 取拼音首字母，英文取首字母；数字/符号/取不到的开头不丢下——
 * 统一进末尾「#」段（只有列表里真有这类应用才会出现）。
 * 字母按 A-Z 排序展示，# 恒在最后。
 */
fun sectionsOf(list: List<AppEntry>): List<Pair<String, Int>> {
    val first = LinkedHashMap<Char, Int>()
    var hashAt = -1
    for ((i, e) in list.withIndex()) {
        val c = e.label.trim().firstOrNull { it.isLetterOrDigit() }?.let { Py.initial(it) }
        when {
            c == null -> if (hashAt < 0) hashAt = i          // 纯符号/表情名：也归 #
            c in 'A'..'Z' -> if (c !in first) first[c] = i
            hashAt < 0 -> hashAt = i                           // 数字等非 A-Z 开头：#
        }
    }
    val out = first.entries.sortedBy { it.key }.map { it.key.toString() to it.value }.toMutableList()
    if (hashAt >= 0) out.add("#" to hashAt)
    return out
}

/**
 * m3：拼音感知的排序键——先按索引字母（A-Z 在前，进不了索引条的垫底），再按名称。
 * 应用页 / 选应用弹窗共用，保证列表顺序与索引条切段一致。
 * （A-Z 之后是数字等非字母开头（'~' 垫底），与索引条末尾「#」段位置一致。）
 */
fun sortKeyOf(label: String): String {
    val c = label.trim().firstOrNull { it.isLetterOrDigit() }?.let { Py.initial(it) } ?: 0.toChar()
    val head = if (c in 'A'..'Z') c.lowercaseChar() else '~'
    return head.toString() + ' ' + label.lowercase()
}
