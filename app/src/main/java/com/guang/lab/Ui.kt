package com.guang.lab

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

fun Context.px(v: Float): Int = (v * resources.displayMetrics.density).toInt()
fun Context.col(id: Int): Int = getColor(id)

fun Context.tv(s: CharSequence, sp: Float = 14f, colorId: Int = R.color.fg_0, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = Lang.t(this@tv, s.toString())   // v1.23：三语运行时切换
        textSize = sp
        setTextColor(col(colorId))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        includeFontPadding = false
    }

fun Context.box(vertical: Boolean = true, padH: Float = 0f, padV: Float = 0f): LinearLayout =
    LinearLayout(this).apply {
        orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        setPadding(px(padH), px(padV), px(padH), px(padV))
    }

fun LinearLayout.add(v: View, top: Float = 0f): View {
    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    lp.topMargin = context.px(top)
    addView(v, lp)
    return v
}

/** 横向排布、等宽子项（网格用） */
fun LinearLayout.addCell(v: View, weight: Float = 1f, left: Float = 0f, top: Float = 0f): View {
    val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
    lp.leftMargin = context.px(left)
    lp.topMargin = context.px(top)
    addView(v, lp)
    return v
}

/** 竖向填满剩余空间（ListView 用） */
fun LinearLayout.addFill(v: View, top: Float = 0f): View {
    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    lp.topMargin = context.px(top)
    addView(v, lp)
    return v
}

fun Context.gap(h: Float): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(1, px(h))
}

fun Context.round(fillId: Int, strokeId: Int = 0, radius: Float = 18f, gradient: Boolean = false): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = px(radius).toFloat()
        if (gradient) {
            colors = intArrayOf(col(R.color.accent_purple), col(R.color.accent_gold))
            orientation = GradientDrawable.Orientation.TL_BR
        } else {
            setColor(col(fillId))
            if (strokeId != 0) setStroke(px(1f), col(strokeId))
        }
    }

fun Context.card(pad: Float = 15f, fill: Int = R.color.card, radius: Float = 18f, onClick: (() -> Unit)? = null): LinearLayout {
    val l = box(true)
    l.setPadding(px(pad), px(pad), px(pad), px(pad))
    val bg = round(fill, R.color.border, radius)
    l.background = if (onClick != null) RippleDrawable(ColorStateList.valueOf(0x33C8A2FF), bg, null) else bg
    if (onClick != null) {
        l.isClickable = true
        l.setOnClickListener { onClick() }
    }
    return l
}

fun Context.pill(s: CharSequence, colorId: Int = R.color.fg_1, bgId: Int = R.color.card_alt): TextView =
    tv(s, 10.5f, colorId).apply {
        setPadding(px(9f), px(4f), px(9f), px(4f))
        background = GradientDrawable().apply {
            cornerRadius = px(100f).toFloat()
            setColor(col(bgId))
        }
    }

fun Context.btn(label: String, primary: Boolean = false, onClick: () -> Unit): TextView {
    val t = tv(label, 13.5f, if (primary) R.color.bg_0 else R.color.fg_0, bold = primary)
    t.gravity = Gravity.CENTER
    t.setPadding(px(10f), px(11f), px(10f), px(11f))
    val bg = GradientDrawable().apply {
        cornerRadius = px(13f).toFloat()
        setColor(col(if (primary) R.color.accent_purple else R.color.card_alt))
        if (!primary) setStroke(px(1f), col(R.color.border))
    }
    t.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null)
    t.isClickable = true
    t.setOnClickListener { onClick() }
    return t
}

/**
 * m5：整行可点的开关行。
 * android.widget.Switch 只有右侧拨片响应点击，点文字标签没反应——
 * 真机上成了「自动授权开关无法关闭」的根因。这行把点击交给整行：
 * 行点击 = 切换开关；开关自身不再接点击（避免行+拨片双翻转抵消）。
 * 注意：调用方先把 isChecked 设好再进这里；状态写入走 onChange。
 */
fun Context.switchRow(sw: Switch, onChange: (Boolean) -> Unit): View {
    sw.isClickable = false
    sw.setOnCheckedChangeListener { _, b -> onChange(b) }
    val row = box(false)
    row.gravity = Gravity.CENTER_VERTICAL
    row.minimumHeight = px(46f)
    row.setPadding(px(2f), px(5f), px(2f), px(5f))
    row.isClickable = true
    row.background = RippleDrawable(ColorStateList.valueOf(0x22C8A2FF), null, null)
    row.setOnClickListener { sw.isChecked = !sw.isChecked }
    row.addView(sw, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return row
}

fun Context.icon(id: Int, size: Float = 20f, tint: Int = R.color.accent_purple): ImageView =
    ImageView(this).apply {
        setImageResource(id)
        setColorFilter(col(tint))
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

fun Context.section(t: String): TextView = tv(t, 12f, R.color.fg_1, bold = true).apply {
    setPadding(px(4f), px(6f), 0, px(6f))
}

fun Context.toast(s: CharSequence) {
    Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}

fun Context.copyText(s: String, tip: String = "已复制") {
    try {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("guang-lab", s))
        toast(tip)
    } catch (t: Throwable) {
    }
}

fun Context.hideKeyboard(v: View) {
    try {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    } catch (t: Throwable) {
    }
}

fun Activity.confirm(title: String, msg: String, danger: Boolean = false, onOk: () -> Unit) {
    AlertDialog.Builder(this)
        .setTitle(Lang.t(this, title))
        .setMessage(Lang.t(this, msg))
        .setPositiveButton(Lang.t(this, if (danger) "确认执行" else "确定")) { _, _ -> onOk() }
        .setNegativeButton(Lang.t(this, "取消"), null)
        .show()
}

fun Activity.ask(title: String, hint: String, onOk: (String) -> Unit) {
    val e = EditText(this).apply {
        this.hint = Lang.t(this@ask, hint)
        textSize = 14f
        setTextColor(col(R.color.fg_0))
        setHintTextColor(col(R.color.fg_2))
        setSingleLine()
        setPadding(px(24f), px(12f), px(24f), px(12f))
    }
    AlertDialog.Builder(this)
        .setTitle(Lang.t(this, title))
        .setView(e)
        .setPositiveButton(Lang.t(this, "确定")) { _, _ -> onOk(e.text.toString().trim()) }
        .setNegativeButton(Lang.t(this, "取消"), null)
        .show()
}

/** 结果对话框：分组打勾/打叉，附「复制脚本」；m4：被拒 AppOp 附「去系统设置」直达对应开关页 */
fun Activity.report(title: String, r: Priv.R, script: String? = null, targetPkg: String? = null) {
    val titleT = Lang.t(this, title)
    val items = Ops.parse(r.out)
    if (items.isEmpty()) {
        var msg = if (r.out.isBlank()) "没有输出（通道：${r.chan.title}）" else r.out.trim().takeLast(1600)
        // m1④：失败时给一句人话提示
        if (!r.ok) ModHint.zh(r.out)?.let { msg += "\n\n【提示】" + it }
        AlertDialog.Builder(this)
            .setTitle(titleT)
            .setMessage(msg)
            .setPositiveButton("知道了", null)
            .show()
        return
    }
    val okCount = items.count { it.state == St.OK }
    val skipCount = items.count { it.state == St.SKIP }
    val failCount = items.count { it.state == St.FAIL }
    val sb = SpannableStringBuilder()
    sb.append("通道 ").append(r.chan.title).append("    完成 ")
        .append((items.size - skipCount - failCount).toString()).append(" / ").append(items.size.toString())
    if (skipCount > 0) sb.append("   · 受限 ").append(skipCount.toString())
    if (failCount > 0) sb.append("   · 失败 ").append(failCount.toString())
    var last = ""
    for (item in items) {
        if (item.group != last) {
            last = item.group
            sb.append("\n\n【").append(Ops.groupName(item.group)).append("】")
        }
        sb.append("\n")
        val at = sb.length
        val mark = when (item.state) {
            St.OK -> "✓ "
            St.SKIP -> "⚠ "
            else -> "✗ "
        }
        sb.append(mark)
        val mc = when (item.state) {
            St.OK -> R.color.ok_green
            St.SKIP -> R.color.warn_amber
            else -> R.color.err_red
        }
        sb.setSpan(ForegroundColorSpan(col(mc)), at, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append(item.key)
        if (item.state != St.OK && item.detail.isNotEmpty()) {
            val d = sb.length
            sb.append("  ").append(item.detail)
            sb.setSpan(ForegroundColorSpan(col(R.color.fg_2)), d, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    // m1④：有失败项时附一句人话提示（ROM 拒写 / 权限拒绝 / 只读…）
    if (failCount > 0) {
        ModHint.zh(r.out)?.let {
            val d = sb.length
            sb.append("\n\n【提示】").append(it)
            sb.setSpan(ForegroundColorSpan(col(R.color.warn_amber)), d, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    val b = AlertDialog.Builder(this)
        .setTitle(titleT)
        .setMessage(sb)
        .setPositiveButton("知道了", null)
    if (script != null) b.setNeutralButton("复制脚本") { _, _ -> copyText(script) }
    // m4④：AppOp 被 ROM 拒 → 一键跳系统设置对应的开关页（不认 shell 的 ROM 就把路铺到门口）
    val tp = targetPkg
    val badOps = if (tp != null) items.filter { it.group == "op" && it.state != St.OK }.map { it.key }.distinct() else emptyList()
    if (tp != null && badOps.isNotEmpty()) {
        b.setNegativeButton("去系统设置") { _, _ ->
            android.app.AlertDialog.Builder(this)
                .setTitle("被拒的 AppOp · 去系统设置开")
                .setItems(badOps.toTypedArray()) { _, i ->
                    try {
                        startActivity(opSettingsIntent(badOps[i], tp))
                    } catch (t: Throwable) {
                        toast("打不开对应设置页，去应用详情看看")
                        try {
                            startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:" + tp)
                                )
                            )
                        } catch (t2: Throwable) {
                        }
                    }
                }
                .setPositiveButton("关闭", null)
                .show()
        }
    }
    b.show()
}

/** m4④：把被拒的 AppOp 映射到系统设置里对应的开关页（直达目标应用） */
fun opSettingsIntent(op: String, pkg: String): android.content.Intent {
        val pkgUri = android.net.Uri.parse("package:" + pkg)
    return when (op) {
        "SYSTEM_ALERT_WINDOW" -> android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)
        "WRITE_SETTINGS" -> android.content.Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri)
        "GET_USAGE_STATS" -> android.content.Intent("android.settings.USAGE_ACCESS_SETTINGS")
        "MANAGE_EXTERNAL_STORAGE" -> android.content.Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION", pkgUri)
        "REQUEST_INSTALL_PACKAGES" -> android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri)
        "POST_NOTIFICATION" -> android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, pkg)
        "ACCESS_NOTIFICATIONS" -> android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        else -> android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
    }
}

// ---------- 选应用 ----------

class PickAdapter(private val ctx: Context, private var all: List<AppEntry>) : BaseAdapter() {
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val shown = ArrayList<AppEntry>(all)

    /** m1②：最近安装优先（默认开，最新装的应用置顶显示） */
    private var recentFirst = false
    private var lastQuery = ""

    /** m1②：🔄 刷新后换新数据源（保持当前排序与查询） */
    fun resubmit(list: List<AppEntry>) {
        all = list
        setQuery(lastQuery)
    }

    fun setSort(recent: Boolean) {
        recentFirst = recent
        setQuery(lastQuery)
    }

    fun setQuery(q: String) {
        lastQuery = q
        val s = q.trim().lowercase()
        val base = if (s.isEmpty()) all else all.filter { it.label.lowercase().contains(s) || it.pkg.lowercase().contains(s) }
        shown.clear()
        shown.addAll(
            if (recentFirst) base.sortedByDescending { it.firstInstallTime }
            else base.sortedBy { sortKeyOf(it.label) }   // m3：拼音感知排序
        )
        notifyDataSetChanged()
    }

    /** m1②：当前展示列表的 (首字母 → 首个位置) 段表，供右侧索引条用 */
    fun sections(): List<Pair<String, Int>> = sectionsOf(shown)

    override fun getCount(): Int = shown.size
    override fun getItem(position: Int): AppEntry = shown[position]
    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val v = convertView ?: LayoutInflater.from(ctx).inflate(R.layout.item_pick, parent, false)
        val e = shown[position]
        (v.findViewById<View>(R.id.name) as TextView).text = e.label
        (v.findViewById<View>(R.id.pkg) as TextView).text = e.pkg
        val tag = v.findViewById<View>(R.id.tag) as TextView
        if (e.system) {
            tag.text = "系统"
            tag.visibility = View.VISIBLE
        } else {
            tag.visibility = View.GONE
        }
        val iv = v.findViewById<View>(R.id.icon) as ImageView
        val cached = Repo.icon(ctx, e.pkg)
        if (cached != null) {
            iv.setImageDrawable(cached)
        } else {
            iv.setImageDrawable(null)
            iv.tag = e.pkg
            pool.execute {
                val d = Repo.icon(ctx, e.pkg)
                main.post { if (iv.tag == e.pkg) iv.setImageDrawable(d) }
            }
        }
        return v
    }
}

/**
 * 选应用弹窗（首页 7 卡片共用入口）。
 * m1②：打开卡片即自动刷新——快照超过 1 秒就先在后台重载 Repo，装载完（或 1.5s 兜底）再弹出；
 * 弹窗内另有 🔄 手动刷新兜底按钮、排序切换（默认「最近安装优先」）、搜索历史记忆、右侧字母索引。
 */
fun Activity.pickApp(title: String, filter: (AppEntry) -> Boolean = { true }, onPick: (AppEntry) -> Unit) {
    if (!Repo.loaded) Repo.load(this)
    val done = java.util.concurrent.atomic.AtomicBoolean(false)
    val show = {
        if (done.compareAndSet(false, true)) doPickApp(title, filter, onPick)
    }
    // m1②：快照陈旧 → 后台重载后再弹（后台失败也有旧快照可用）
    if (Repo.loadedAt > 0 && System.currentTimeMillis() - Repo.loadedAt > 1000) {
        val t = Thread {
            try {
                Repo.load(this)
            } catch (t: Throwable) {
            }
            runOnUiThread { show() }
        }
        t.isDaemon = true
        t.start()
        Handler(Looper.getMainLooper()).postDelayed(show, 1500)
    } else {
        show()
    }
}

private fun Activity.doPickApp(title: String, filter: (AppEntry) -> Boolean, onPick: (AppEntry) -> Unit) {
    var all = Repo.apps.filter(filter)
    if (all.isEmpty()) {
        toast("没有可选应用")
        return
    }
    var recentFirst = Prefs.pickRecentFirst(this)

    val root = box(true, 14f, 10f)

    // 搜索框 + 🔄 手动刷新（m1②：自动刷新的兜底按钮）
    val topRow = box(false)
    topRow.gravity = Gravity.CENTER_VERTICAL
    val search = EditText(this).apply {
        hint = Lang.t(this@doPickApp, "搜索应用 / 包名")
        textSize = 14f
        setSingleLine()
        setTextColor(col(R.color.fg_0))
        setHintTextColor(col(R.color.fg_2))
        background = GradientDrawable().apply {
            cornerRadius = px(12f).toFloat()
            setColor(col(R.color.card_alt))
            setStroke(px(1f), col(R.color.border))
        }
        setPadding(px(12f), px(9f), px(12f), px(9f))
    }
    topRow.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val refresh = tv("🔄", 15f, R.color.accent_purple).apply {
        gravity = Gravity.CENTER
        setPadding(px(10f), 0, px(10f), 0)
        isClickable = true
    }
    topRow.addView(refresh, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    root.add(topRow)

    // 排序切换 + 搜索历史 chips（m1②）
    val toolScroll = HorizontalScrollView(this)
    toolScroll.isHorizontalScrollBarEnabled = false
    val tools = box(false)
    val sortChip = pill(
        if (recentFirst) "排序 · 最近安装" else "排序 · 名称",
        if (recentFirst) R.color.bg_0 else R.color.fg_1,
        if (recentFirst) R.color.accent_purple else R.color.card_alt
    )
    sortChip.isClickable = true
    tools.addView(sortChip)
    val histHolder = box(false)
    tools.addView(histHolder)
    toolScroll.addView(tools)
    root.add(toolScroll, 6f)

    // 列表 + 右侧字母索引条（m1②）
    val adapter = PickAdapter(this, all)
    val frame = FrameLayout(this)
    val list = ListView(this).apply {
        divider = null
        dividerHeight = 0
        setBackgroundColor(Color.TRANSPARENT)
        setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        setPadding(0, px(4f), px(16f), px(4f))
        clipToPadding = false
        this.adapter = adapter
    }
    frame.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    val stripHolder = FrameLayout(this)
    frame.addView(
        stripHolder,
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL)
    )
    root.addFill(frame, 8f)

    fun rebuildHist() {
        histHolder.removeAllViews()
        if (search.text.isBlank()) {
            for (h in Prefs.searchHistory(this).take(6)) {
                val p = pill(h, R.color.fg_1, R.color.card_alt)
                p.isClickable = true
                p.setOnClickListener {
                    search.setText(h)
                    search.setSelection(h.length)
                }
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.leftMargin = px(6f)
                histHolder.addView(p, lp)
            }
        }
    }

    fun rebuildStrip() {
        stripHolder.removeAllViews()
        // m4：「最近安装优先」不是字母序，索引条位置是错的——隐藏，切回名称排序才显示
        if (recentFirst) return
        val secs = adapter.sections()
        // m6：长按缩放提示发到弹窗搜索框（不弹气泡，避免不同页面遮挡各异）
        // m7：缩放期间金色高亮（accent_gold），松手还原灰色 hint
        val defaultHint = Lang.t(this@doPickApp, "搜索应用 / 包名")
        if (secs.size >= 4) stripHolder.addView(
            indexStrip(secs, list, onHint = { h, on ->
                search.hint = if (on) (h ?: defaultHint) else defaultHint
                search.setHintTextColor(col(if (on) R.color.accent_gold else R.color.fg_2))
            })
        )
    }

    val dlg = AlertDialog.Builder(this).setTitle(Lang.t(this, title)).setView(root).setNegativeButton("取消", null).create()
    list.setOnItemClickListener { _, _, pos, _ ->
        val e = adapter.getItem(pos)
        val q = search.text.toString().trim()
        if (q.isNotEmpty()) Prefs.addSearch(this, q)   // m1②：搜索历史记忆
        dlg.dismiss()
        onPick(e)
    }
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
            adapter.setQuery(s?.toString().orEmpty())
            rebuildHist()
            rebuildStrip()
        }

        override fun afterTextChanged(s: Editable?) {}
    })
    refresh.setOnClickListener {
        toast("刷新中…")
        val t = Thread {
            try {
                Repo.load(this)
            } catch (t: Throwable) {
            }
            runOnUiThread {
                all = Repo.apps.filter(filter)
                if (all.isEmpty()) {
                    toast("没有可选应用")
                    dlg.dismiss()
                } else {
                    adapter.resubmit(all)
                    rebuildStrip()
                    toast("列表已刷新")
                }
            }
        }
        t.isDaemon = true
        t.start()
    }
    sortChip.setOnClickListener {
        recentFirst = !recentFirst
        Prefs.setPickRecentFirst(this, recentFirst)
        sortChip.text = if (recentFirst) "排序 · 最近安装" else "排序 · 名称"
        sortChip.setTextColor(col(if (recentFirst) R.color.bg_0 else R.color.fg_1))
        (sortChip.background as? GradientDrawable)?.setColor(col(if (recentFirst) R.color.accent_purple else R.color.card_alt))
        adapter.setSort(recentFirst)
        rebuildStrip()
    }

    adapter.setSort(recentFirst)   // 应用默认排序（卡片：最新安装置顶显示）
    rebuildHist()
    rebuildStrip()
    dlg.show()
    try {
        val dm = resources.displayMetrics
        dlg.window?.setLayout((dm.widthPixels * 0.94f).toInt(), (dm.heightPixels * 0.72f).toInt())
    } catch (t: Throwable) {
    }
}
