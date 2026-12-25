package com.guang.lab

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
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

// ---------- ② 字母数字索引（m3 拼音归组；m4 数字/符号开头归末尾「#」段；m5 自适应手势） ----------

/**
 * 右侧字母索引条：只列当前数据里实际出现的首字母，点字母直达该字母段的第一条。
 * m3 对齐原版：汉字经 Py 查表取拼音首字母（「微」→W）。
 * m4：取不到 A-Z 的（数字 / 符号 / 其他文字开头）统一落到末尾「#」段——
 *     这一段只在列表里真有这类应用时才出现，不丢下任何应用。
 * m5 自适应手势（替代 m4 的弹窗横条）：长按索引条直接进入调整态，
 *   · 上下滑 = 缩放（7–30f），拖动实时生效；
 *   · 缩放顶格后继续同向滑 = 整条上下平移——放大到超出屏幕的部分也能拨回来点到；
 *   · 松手持久化（字号 + 位置），下次进列表原样还原。
 * 字号也可在设置页滑块调（7..30f），两处同步。
 */
fun Context.indexStrip(
    sections: List<Pair<String, Int>>,
    list: ListView,
    onAdjusted: (() -> Unit)? = null
): LinearLayout {
    val col = box(true)
    col.gravity = Gravity.CENTER_VERTICAL
    col.background = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = px(10f).toFloat()
        setColor(0x331A1A2E)
    }
    col.setPadding(px(2f), px(4f), px(2f), px(4f))
    val fs = Prefs.idxSize(this)
    val adj = IdxAdjust(this, col, onAdjusted)

    for ((letter, pos) in sections) {
        val t = tv(letter, fs.toFloat(), R.color.accent_purple, bold = true)
        t.gravity = Gravity.CENTER
        t.minWidth = px(fs * 1.5f)
        t.minHeight = px(fs * 1.15f)
        t.setPadding(0, px(fs * 0.12f), 0, px(fs * 0.12f))
        t.isClickable = true
        t.setOnClickListener { list.setSelection(pos) }
        t.isLongClickable = true
        t.setOnLongClickListener(adj)
        t.setOnTouchListener(adj)
        col.addView(t)
    }
    col.isLongClickable = true
    col.setOnLongClickListener(adj)
    col.setOnTouchListener(adj)
    // m5：还原上次拨到的位置（0.1dp 单位）
    col.translationY = px(Prefs.idxOff(this) / 10f).toFloat()
    return col
}

/**
 * m5：索引条自适应手势处理器（长按进入调整态：上下滑=缩放，顶格后=拨动平移）。
 * 同时挂 OnLongClickListener 与 OnTouchListener：长按 armed 之后由 onTouch 接管 MOVE；
 * 未 armed 的一切事件原样放行（点字母跳转照旧）。缩放实时改条上字母，平移超出部分松手持久化。
 */
class IdxAdjust(
    private val ctx: Context,
    private val col: LinearLayout,
    private val onAdjusted: (() -> Unit)?
) : View.OnLongClickListener, View.OnTouchListener {

    private var armed = false
    private var downY = 0f
    private var startSize = 11
    private var startOff = 0f
    private var moved = false
    private var hint: PopupWindow? = null
    private var hintText: TextView? = null

    override fun onLongClick(v: View?): Boolean {
        armed = true
        moved = false
        downY = 0f
        startSize = Prefs.idxSize(ctx)
        startOff = ctx.px(Prefs.idxOff(ctx) / 10f).toFloat()
        showHint("上下滑缩放 " + startSize + "f（7–30）· 顶格后继续滑=挪位置")
        try {
            v?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        } catch (t: Throwable) {
        }
        return true
    }

    override fun onTouch(v: View?, ev: MotionEvent): Boolean {
        if (!armed) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (downY == 0f) downY = ev.rawY
                val dy = ev.rawY - downY
                if (Math.abs(dy) > ctx.px(4f)) moved = true
                apply(dy)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasMoved = moved
                armed = false
                dismissHint()
                if (wasMoved) onAdjusted?.invoke()
                return wasMoved
            }
        }
        return false
    }

    /** 一段位移 = 先吃字号；字号顶格后的剩余全部进平移量 */
    private fun apply(totalDy: Float) {
        var rest = totalDy
        val want = (startSize + (rest / ctx.px(6f)).toInt()).coerceIn(7, 30)
        rest -= (want - startSize) * ctx.px(6f)
        if (want != Prefs.idxSize(ctx)) {
            Prefs.setIdxSize(ctx, want)
            resize(want)
            updateHint(
                if (want == 7 || want == 30) "字号 " + want + "f 已顶格 · 继续滑=上下挪位置"
                else "缩放 " + want + "f（7–30）"
            )
        }
        val maxPan = panLimit()
        if (maxPan <= 0f) return
        val off = (startOff + rest).coerceIn(-maxPan, maxPan)
        if (off != col.translationY) {
            col.translationY = off
            Prefs.setIdxOff(ctx, (off / ctx.resources.displayMetrics.density * 10).toInt())
            moved = true
            updateHint("已挪位置（字号 " + Prefs.idxSize(ctx) + "f）· 松手生效")
        }
    }

    /** 条子高出父容器多少就能往两边拨多少（条子垂直居中，溢出上下对称） */
    private fun panLimit(): Float {
        val ph = (col.parent as? View)?.height ?: 0
        val ch = col.height
        return if (ph > 0 && ch > ph) (ch - ph) / 2f else 0f
    }

    private fun resize(fs: Int) {
        for (i in 0 until col.childCount) {
            val c = col.getChildAt(i) as? TextView ?: continue
            c.textSize = fs.toFloat()
            c.minWidth = ctx.px(fs * 1.5f)
            c.minHeight = ctx.px(fs * 1.15f)
            c.setPadding(0, ctx.px(fs * 0.12f), 0, ctx.px(fs * 0.12f))
        }
        col.requestLayout()
    }

    private fun showHint(s: String) {
        if (hint == null) {
            val t = TextView(ctx).apply {
                textSize = 11f
                setTextColor(ctx.col(R.color.bg_0))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = ctx.px(10f).toFloat()
                    setColor(ctx.col(R.color.accent_purple))
                }
                setPadding(ctx.px(12f), ctx.px(7f), ctx.px(12f), ctx.px(7f))
            }
            hintText = t
            hint = PopupWindow(t, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false)
        }
        hintText?.text = s
        try {
            hint?.showAtLocation(col, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, ctx.px(28f))
        } catch (t: Throwable) {
        }
    }

    private fun updateHint(s: String) {
        try {
            hintText?.text = s
        } catch (t: Throwable) {
        }
    }

    private fun dismissHint() {
        try {
            hint?.dismiss()
        } catch (t: Throwable) {
        }
        hint = null
    }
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
