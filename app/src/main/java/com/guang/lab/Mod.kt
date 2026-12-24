package com.guang.lab

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Toast

/**
 * [m1 增强] 光实验室 1.60-m1 —— 对应 光实验室.md 需求 ①②④⑤
 *
 * ① 强制停止卡片 · 新装应用自动化（单个/批次两个勾选，打开本体与点击卡片时自动执行）
 * ② 列表字母数字索引 / 搜索历史记忆 的共用工具
 * ④ ROM 不接受 AppOp 写入时的中文提示（复用 ShizukuRunner m1 的 CmdUtil.zhHint 模式）
 * ⑤ 无障碍写不进去时引导「无障碍管理器」补足（com.accessibilitymanager.pro）
 */
object ModAuto {

    /** 不参与自动强停的包：自己 + 三个 Shizuku 类服务端（强停它们会把通道掐断） */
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
     */
    fun freshApps(ctx: Context): List<AppEntry> {
        val maxTs = Repo.apps.maxOfOrNull { it.firstInstallTime } ?: 0L
        val base = Prefs.fsBaseline(ctx)
        if (base <= 0L) {
            Prefs.setFsBaseline(ctx, maxTs)
            return emptyList()
        }
        if (maxTs > base) Prefs.setFsBaseline(ctx, maxTs)
        return Repo.apps.filter {
            it.firstInstallTime > base && !it.system && it.enabled && it.pkg !in EXCLUDE
        }.sortedByDescending { it.firstInstallTime }
    }

    /**
     * 打开本体时（需求①：打开本体时自动获取最新安装的APP自动执行操作）。
     * 必须在 Repo 已装载完成的后台线程里调用。
     */
    fun onBootCheck(act: MainActivity) {
        val fresh = freshApps(act)
        if (fresh.isEmpty()) return
        val doSingle = fresh.size == 1 && Prefs.fsAutoSingle(act)
        val doBatch = fresh.size > 1 && Prefs.fsAutoBatch(act)
        if (!doSingle && !doBatch) return
        val names = StringBuilder()
        var allOk = true
        for (e in fresh) {
            val r = Ops.run(act, "forcestop", e.pkg)
            allOk = allOk && r.ok
            if (names.isNotEmpty()) names.append("、")
            names.append(e.label)
            Log.add("自动强停(开机体) · " + e.label + " → " + (if (r.ok) "ok" else "fail") + "（" + r.chan.title + "）")
        }
        act.runOnUiThread {
            Toast.makeText(
                act,
                (if (allOk) "已自动强停 " else "强停失败 ") + fresh.size + " 个新装应用：" + names,
                Toast.LENGTH_LONG
            ).show()
        }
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

// ---------- ② 字母数字索引 ----------

/**
 * 右侧字母索引条：只列当前数据里实际出现的首字母，点字母直达该段第一条。
 */
fun Context.indexStrip(sections: List<Pair<String, Int>>, list: ListView): LinearLayout {
    val col = box(true)
    col.gravity = Gravity.CENTER_VERTICAL
    for ((letter, pos) in sections) {
        val t = tv(letter, 7.5f, R.color.accent_purple, bold = true)
        t.gravity = Gravity.CENTER
        t.setPadding(0, px(0.6f), 0, px(0.6f))
        t.isClickable = true
        t.setOnClickListener { list.setSelection(pos) }
        col.addView(t)
    }
    return col
}

/** 由当前展示列表计算 (首字母 → 首个位置) 段表；A-Z 之外的字符归 '#' */
fun sectionsOf(list: List<AppEntry>): List<Pair<String, Int>> {
    val res = ArrayList<Pair<String, Int>>()
    var last = ""
    for ((i, e) in list.withIndex()) {
        val c = e.label.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: '#'
        val key = if (c in 'A'..'Z') c.toString() else "#"
        if (key != last) {
            res.add(key to i)
            last = key
        }
    }
    return res
}
