package com.guang.lab

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.Toast

/**
 * 光实验室 1.60-m2 —— 模组层：
 *
 * ① 强制停止 · 新装应用自动化（单个/批次，m1）
 * ①b 一键授权 · 新装应用自动化（单个/批次，m2 用户需求）
 * ② 列表字母数字索引 / 搜索历史记忆 的共用工具（m2 修复「隔字母插 #」+放大）
 * ④ ROM 不接受 AppOp 写入时的中文提示
 * ⑤ 无障碍写不进去时引导「无障碍管理器」补足
 */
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
     * 每个新装应用只被“看见”一次，不会反复翻旧账。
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
     * 打开本体时（需求①：打开本体时自动获取最新安装的APP自动执行操作）。
     * 必须在 Repo 已装载完成的后台线程里调用。
     * m2：强停之后紧接着按「单个/批次」自动授权（一键直写）新装应用。
     */
    fun onBootCheck(act: MainActivity) {
        // —— ① 强停 ——
        val fs = freshApps(act, forAuth = false)
        if (fs.isNotEmpty()) {
            val doSingle = fs.size == 1 && Prefs.fsAutoSingle(act)
            val doBatch = fs.size > 1 && Prefs.fsAutoBatch(act)
            if (doSingle || doBatch) {
                val names = StringBuilder()
                var allOk = true
                for (e in fs) {
                    val r = Ops.run(act, "forcestop", e.pkg)
                    allOk = allOk && r.ok
                    if (names.isNotEmpty()) names.append("、")
                    names.append(e.label)
                    Log.add("自动强停(开机体) · " + e.label + " → " + (if (r.ok) "ok" else "fail") + "（" + r.chan.title + "）")
                }
                act.runOnUiThread {
                    Toast.makeText(
                        act,
                        (if (allOk) "已自动强停 " else "强停失败 ") + fs.size + " 个新装应用：" + names,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        // —— ①b 自动授权（m2）——
        autoGrant(act, freshApps(act, forAuth = true))
    }

    /**
     * m2①b：对新装应用执行「一键直写」授权（grant.sh 全量）。
     * 由「单个/批次」两个勾选决定动不动手；勾选不满足时只留在记录里不动作。
     * 返回是否动作了（调用方好决定要不要弹报告）。
     */
    fun autoGrant(act: MainActivity, fresh: List<AppEntry>): Boolean {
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
                Log.add("自动授权(新装) · " + e.label + " → " + (if (r.ok) "ok" else "fail") + "（" + r.chan.title + "）")
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append("R|sys|" + e.label + "|" + (if (r.ok) "ok" else "fail") + "|一键直写\n")
                if (r.ok) sb.append(r.out)
                else sb.append(r.out)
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
}

/** ④：把 shell 报错特征翻成人话（模式与 ShizukuRunner m1 CmdUtil.zhHint 一致） */
object ModHint {
    fun zh(out: String): String? {
        val s = out.lowercase()
        return when {
            s.contains("permission denial") || s.contains("securityexception") ->
                "权限被拒绝——该 ROM 可能不接受这个 AppOp / 设置写入（需求④），只能进系统设置页手动开"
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

// ---------- ② 字母数字索引（m3：拼音首字母归组，不再有 #；大小拨块可调） ----------

/**
 * 右侧字母索引条：只列当前数据里实际出现的首字母，点字母直达该字母段的第一条。
 * m3 对齐原版：
 *  · 彻底去掉「#」——汉字经 Py 查表取拼音首字母（「微」→W），取不到 A-Z 的（数字/符号开头）不进条；
 *  · 字号由 Prefs.idxSize 驱动（7..30f），设置页拨块或长按索引条可调，拖动即时生效。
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

    // m3：长按（条或任意字母）→ 大小拨块，拖动即时生效
    val longAdj = View.OnLongClickListener {
        val sb = SeekBar(this)
        sb.max = 23
        sb.progress = Prefs.idxSize(this) - 7
        sb.thumbTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        sb.progressTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        val cur = tv("当前 " + Prefs.idxSize(this) + "f", 12f, R.color.fg_1)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val v = (p + 7).coerceIn(7, 30)
                Prefs.setIdxSize(this@indexStrip, v)
                cur.text = "当前 " + v + "f"
                onAdjusted?.invoke()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val wrap = box(true)
        wrap.setPadding(px(18f), px(10f), px(18f), px(4f))
        wrap.addView(cur)
        wrap.addView(sb)
        AlertDialog.Builder(this, R.style.AppDialog)
            .setTitle("索引字母大小")
            .setView(wrap)
            .setPositiveButton("好", null)
            .show()
        true
    }

    for ((letter, pos) in sections) {
        val t = tv(letter, fs.toFloat(), R.color.accent_purple, bold = true)
        t.gravity = Gravity.CENTER
        t.minWidth = px(fs * 1.5f)
        t.setPadding(0, px(fs * 0.12f), 0, px(fs * 0.12f))
        t.isClickable = true
        t.isLongClickable = true
        t.setOnClickListener { list.setSelection(pos) }
        t.setOnLongClickListener(longAdj)
        col.addView(t)
    }
    col.isLongClickable = true
    col.setOnLongClickListener(longAdj)
    return col
}

/**
 * 由当前展示列表计算 (首字母 → 首个位置) 段表（m3：拼音首字母，A-Z 之外不进条）。
 * 汉字经 Py 取拼音首字母，英文取首字母；数字/符号开头不列。字母按 A-Z 排序展示。
 */
fun sectionsOf(list: List<AppEntry>): List<Pair<String, Int>> {
    val first = LinkedHashMap<Char, Int>()
    for ((i, e) in list.withIndex()) {
        val c = e.label.trim().firstOrNull { it.isLetterOrDigit() }?.let { Py.initial(it) } ?: continue
        if (c in 'A'..'Z' && c !in first) first[c] = i
    }
    return first.entries.sortedBy { it.key }.map { it.key.toString() to it.value }
}

/**
 * m3：拼音感知的排序键——先按索引字母（A-Z 在前，进不了索引条的垫底），再按名称。
 * 应用页 / 选应用弹窗共用，保证列表顺序与索引条切段一致。
 */
fun sortKeyOf(label: String): String {
    val c = label.trim().firstOrNull { it.isLetterOrDigit() }?.let { Py.initial(it) } ?: 0.toChar()
    val head = if (c in 'A'..'Z') c.lowercaseChar() else '~'
    return head.toString() + ' ' + label.lowercase()
}
