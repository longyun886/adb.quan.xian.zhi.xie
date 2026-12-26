package com.guang.lab

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.ProgressBar
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var content: FrameLayout
    private lateinit var chip: TextView

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val navViews = ArrayList<LinearLayout>()
    private var tab = 0

    private var search = ""
    private var searchBox: EditText? = null   // m6：索引条缩放提示直接写进搜索框 hint
    private var filter = 0
    private var appsAdapter: AppAdapter? = null
    private var uninstalled: List<String> = emptyList()
    private var uninstalledLoaded = false
    private var adbState: TextView? = null
    // m1②：应用页右侧字母索引条 + 搜索历史行
    private var stripHolder: FrameLayout? = null
    private var listRef: ListView? = null
    private var histHolder: LinearLayout? = null

    private val permListener = Shizuku.OnRequestPermissionResultListener { code, res ->
        if (code == REQ_SHIZUKU) {
            Log.add("Shizuku 授权回调：res=$res（0=允许）")
            refreshChip()
            toast(if (res == 0) "Shizuku 已授权" else "Shizuku 拒绝授权")
            if (res == 0) SelfPreset.run(this)   // m9：通道活了 → 本体自预设（把权限配给自己）
        }
    }
    private val liveListener = Shizuku.OnBinderReceivedListener { main.post { refreshChip() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.init(this)   // m1③：记录持久化——拉后台/重启不丢（需求③）
        CrashGuard.install(this)   // m10：崩溃/异常退出自证——上次死因回收进记录页 + 本进程未捕获异常落盘
        Lang.init(this)   // v1.23：语言（简/繁/英/跟随系统）
        HiddenApi.unseal()   // m5：隐藏 API 解封——无线调试配对要反射 Conscrypt 黑名单接口，进程早期一次到位

        // m4：通知权限（Android 13+，保活/配对进度通知用）；通道可用时也会静默自授
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            try {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 5002)
            } catch (t: Throwable) {
            }
        }

        val root = box(true)
        root.setBackgroundColor(Color.TRANSPARENT)   // 用主题的 bg_app 渐变

        val head = box(false, 16f, 12f)
        head.gravity = Gravity.CENTER_VERTICAL
        val titles = box(true)
        titles.addView(tv(getString(R.string.app_name), 21f, R.color.fg_0, true))
        titles.addView(tv("Shizuku / 无线 ADB / Root · 三通道直写", 11f, R.color.fg_2))
        head.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // v1.39：首页刷新按钮（右上角 ⟳）：重探通道 + 重读应用列表
        val refreshP = pill("⟳", R.color.fg_1)
        refreshP.textSize = 15f
        refreshP.setPadding(px(11f), px(3f), px(11f), px(3f))
        refreshP.isClickable = true
        refreshP.setOnClickListener {
            Anim.run(420, 0, Ease::outCubic) { p -> refreshP.rotation = p * 360f }
            runBg {
                try {
                    Repo.load(this)
                } catch (t: Throwable) {
                }
                uninstalledLoaded = false
                main.post {
                    refreshChip()
                    if (tab == 0 || tab == 1) select(tab)
                    toast("已刷新")
                }
            }
        }
        head.addView(refreshP)

        // m7：❓ 操作说明按钮（用户需求：刷新按钮旁加提示按钮说明操作方式）
        val helpP = pill("❓", R.color.fg_1)
        helpP.textSize = 15f
        helpP.setPadding(px(11f), px(3f), px(11f), px(3f))
        helpP.isClickable = true
        helpP.setOnClickListener { showHelp() }
        head.addView(helpP)

        chip = pill("检测中…", R.color.fg_1)
        chip.isClickable = true
        chip.setOnClickListener { select(2) }
        head.addView(chip)
        root.addView(head)

        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val navBar = box(false)
        navBar.setPadding(px(4f), px(6f), px(4f), px(10f))
        // m10：底部导航玻璃化（用户需求：采用 ShizukuX 的玻璃化）——
        // 半透渐变（顶透→底微实）透出主题背景，代替原来的实底色；
        // 上加一道 1px 高光分隔线，与选中玻璃胶囊同一套白色描边语言。
        navBar.background = GradientDrawable().apply {
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            colors = intArrayOf(0x521A1D2A, 0xD91A1D2A.toInt())
        }
        val gloss = View(this)
        gloss.setBackgroundColor(0x1AFFFFFF)
        root.addView(gloss, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1f)))
        buildNav(navBar)
        root.addView(navBar)

        setContentView(root)

        try {
            Shizuku.addRequestPermissionResultListener(permListener)
            Shizuku.addBinderReceivedListenerSticky(liveListener)
        } catch (t: Throwable) {
        }

        select(0)
        runBg {
            val st0 = Priv.status(this)
            android.util.Log.i("GuangLab", "boot ch=" + st0.shizukuAlive + "/" + st0.shizukuPerm + " ver=" + st0.shizukuVer + " adb=" + st0.adbConnected + " root=" + st0.root + " privapp=" + Priv.privappReady(this))
            val ping = Priv.exec(this, "id; echo MARK_$?", 15_000)
            android.util.Log.i("GuangLab", "probe ok=" + ping.ok + " chan=" + ping.chan.title + " out=" + ping.out.trim().take(160))
            if (ping.ok) SelfPreset.run(this)   // m9：探到通道 → 本体自预设（幂等，每进程一次）
            Repo.load(this)
            // m1①：打开本体时自动获取最新安装的APP自动执行（按「单个/批次」两个勾选，需求①）
            try {
                ModAuto.onBootCheck(this)
            } catch (t: Throwable) {
            }
            // m4：保活开着就把双前台服务拉起来（装好/升级后无需手动开关一次）
            try {
                if (Prefs.keepOn(this) && !Keep.aliveA && !Keep.aliveB) Keep.start(this)
            } catch (t: Throwable) {
            }
            main.post {
                if (tab == 0 || tab == 1) select(tab)
                // 重装/换签名后 Shizuku 那边没有本应用的授权记录（binder 层判 false，
                // 即使 runtime 权限是 granted）—— 主动请求一次，用户点「允许」即可恢复
                if (st0.shizukuAlive && !st0.shizukuPerm) {
                    Priv.requestShizuku(REQ_SHIZUKU)
                }
                // m2：binder 常比进程启动晚几拍——没探到就再试两轮（1.5s / 4s），
                //     两轮里一旦探到活且未授权，自动弹授权请求
                if (!st0.shizukuAlive && shizukuInstalled()) {
                    var tries = 2
                    val re = object : Runnable {
                        override fun run() {
                            if (isFinishing) return
                            val st = Priv.status(this@MainActivity)
                            refreshChip()
                            if (st.shizukuAlive && !st.shizukuPerm) {
                                Priv.requestShizuku(REQ_SHIZUKU)
                            } else if (!st.shizukuAlive && --tries > 0) {
                                main.postDelayed(this, 2500)
                            }
                        }
                    }
                    main.postDelayed(re, 1500)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshChip()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            Shizuku.removeRequestPermissionResultListener(permListener)
        } catch (t: Throwable) {
        }
        try {
            Shizuku.removeBinderReceivedListener(liveListener)
        } catch (t: Throwable) {
        }
        io.shutdownNow()
    }

    // ---------- 导航 ----------

    private fun buildNav(bar: LinearLayout) {
        val items = listOf(
            Triple(R.drawable.ic_nav_home, "首页", 0),
            Triple(R.drawable.ic_nav_rules, "应用", 1),
            Triple(R.drawable.ic_nav_terminal, "通道", 2),
            Triple(R.drawable.ic_nav_mode, "记录", 3),
            Triple(R.drawable.ic_nav_settings, "设置", 4)
        )
        for ((iconRes, label, idx) in items) {
            val item = box(true)
            item.gravity = Gravity.CENTER
            item.setPadding(px(2f), px(5f), px(2f), px(5f))
            val holder = FrameLayout(this)
            val iv = ImageView(this)
            iv.setImageResource(iconRes)
            holder.addView(iv, FrameLayout.LayoutParams(px(21f), px(21f), Gravity.CENTER))
            holder.layoutParams = LinearLayout.LayoutParams(px(42f), px(30f))
            val t = tv(label, 10f, R.color.fg_2)
            t.gravity = Gravity.CENTER
            item.addView(holder)
            item.addView(t)
            item.isClickable = true
            item.setOnClickListener { select(idx) }
            val nlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            nlp.leftMargin = px(6f)
            nlp.rightMargin = px(6f)
            bar.addView(item, nlp)
            navViews.add(item)
        }
    }

    private fun select(idx: Int) {
        tab = idx
        for (i in navViews.indices) {
            val v = navViews[i]
            val on = i == idx
            val c = col(if (on) R.color.accent_purple else R.color.fg_2)
            val holder = v.getChildAt(0) as FrameLayout
            (holder.getChildAt(0) as ImageView).setColorFilter(c)
            (v.getChildAt(1) as TextView).setTextColor(c)
            holder.background = if (on) GradientDrawable().apply {
                cornerRadius = px(15f).toFloat()
                setColor(0x26FFFFFF)          // m10：玻璃胶囊——半透白底
                setStroke(px(1f), 0x47FFFFFF) // 白描边高光（ShizukuX 玻璃化同语言）
            } else null
            if (on) Anim.pop(holder) else {
                holder.scaleX = 1f
                holder.scaleY = 1f
            }
        }
        // v1.39：页面切换动画——旧页淡出，新页淡入上浮，首屏前 8 张卡错峰入场
        val swap = {
            content.removeAllViews()
            val v = when (idx) {
                0 -> buildHome()
                1 -> buildApps()
                2 -> buildDebug()
                3 -> buildLog()
                else -> buildSettings()
            }
            content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            Anim.pageIn(v, 200, 10f)
            val inner = (v as? ScrollView)?.getChildAt(0) as? LinearLayout
            if (inner != null) {
                val n = minOf(inner.childCount, 8)
                for (i in 0 until n) Anim.enterUp(inner.getChildAt(i), i, 35, 300, 12f)
            }
            if (idx == 1 && !Repo.loaded) showSkeleton()   // v1.39：骨架屏
            if (idx == 0 || idx == 2) refreshChip()
        }
        val old = if (content.childCount > 0) content.getChildAt(0) else null
        if (old != null) {
            Anim.Timeline()
                .add(80, 0, Ease::outCubic) { p ->
                    old.alpha = 1f - p
                    old.translationY = p * -6f
                }
                .at(80) { swap() }
                .run()
        } else {
            swap()
        }
    }

    /** v1.39：应用列表加载动画——转圈 + 7 行骨架流光（盖在页面上，列表装完 select 重建时自然消失） */
    private fun showSkeleton() {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.setBackgroundColor(col(R.color.bg_0))
        l.setPadding(px(16f), px(70f), px(16f), px(16f))
        val top = box(false)
        top.gravity = Gravity.CENTER_VERTICAL
        val pb = ProgressBar(this)
        pb.isIndeterminate = true
        pb.indeterminateTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        top.addView(pb, LinearLayout.LayoutParams(px(18f), px(18f)))
        top.addView(tv("正在加载应用列表…", 11.5f, R.color.fg_1).apply { setPadding(px(8f), 0, 0, 0) })
        l.addView(top)
        for (i in 0 until 7) {
            val row = box(false)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, px(10f), 0, px(10f))
            val ic = View(this)
            ic.background = round(R.color.card_alt, 0, 12f)
            row.addView(ic, LinearLayout.LayoutParams(px(40f), px(40f)))
            val col = box(true)
            val a = View(this)
            a.background = round(R.color.card_alt, 0, 6f)
            col.addView(a, LinearLayout.LayoutParams(px(120f), px(11f)))
            val b = View(this)
            b.background = round(R.color.card_alt, 0, 6f)
            col.addView(b, LinearLayout.LayoutParams(px(80f), px(9f)).apply { topMargin = px(6f) })
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = px(12f) })
            l.addView(row)
            Anim.pulse(row, 0.35f, 1f, 620L + i * 40)
        }
        content.addView(l, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun refreshChip() {
        val st = Priv.status(this)
        // m3 对齐原版：Shizuku 已授权 → 绿「Shizuku」；只有无线 ADB / 守护进程 / Root → 绿（通道名）；
        // Shizuku 在跑但没授权 → 红「未激活」（点右上角徽章去通道页请求授权）；啥都没有 → 红「无通道」
        val label = when {
            st.shizukuPerm -> "Shizuku"
            Adb.connected -> "无线 ADB"
            ShellDaemon.cached() -> "守护进程"
            st.root -> "Root"
            st.shizukuAlive -> "未激活"
            else -> "无通道"
        }
        chip.text = label
        chip.setTextColor(col(if (label == "未激活" || label == "无通道") R.color.err_red else R.color.ok_green))
    }

    // ---------- 首页 ----------

    private fun buildHome(): View {
        val sc = ScrollView(this)
        val root = box(true, 16f, 6f)

        val hero = LinearLayout(this)
        hero.orientation = LinearLayout.VERTICAL
        hero.setPadding(px(18f), px(18f), px(18f), px(16f))
        hero.background = resources.getDrawable(R.drawable.bg_hero, null)
        val st = Priv.status(this)
        // NekoType 同款：左边 48dp 圆形头像 + 右标题/副标题
        val headRow = box(false)
        headRow.gravity = Gravity.CENTER_VERTICAL
        val avatar = ImageView(this)
        avatar.setImageResource(R.drawable.avatar_art)
        avatar.clipToOutline = true
        avatar.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setOval(0, 0, view.width, view.height)
            }
        }
        headRow.addView(avatar, LinearLayout.LayoutParams(px(48f), px(48f)))
        val titleCol = box(true)
        titleCol.setPadding(px(12f), 0, 0, 0)
        titleCol.addView(tv("光 · 实验室", 22f, R.color.fg_0, true))
        titleCol.addView(tv("一键直写 · 冻结 · 卸载 · 免 root", 11f, R.color.fg_1))
        headRow.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hero.addView(headRow)
        val chips = box(false)
        chips.setPadding(0, px(12f), 0, 0)
        chips.addView(heroChip("Shizuku " + Lang.t(if (st.shizukuPerm) "就绪" else "未就绪")))
        chips.addView(heroChip("ADB " + Lang.t(if (st.adbConnected) "已连" else "未连")))
        chips.addView(heroChip("Root " + Lang.t(if (st.root) "可用" else "无")))
        hero.addView(chips)
        root.add(hero)

        root.add(section("一键操作"), 8f)
        var gridRow: LinearLayout? = null
        tiles().forEachIndexed { i, t ->
            if (i % 2 == 0) {
                gridRow = box(false)
                root.add(gridRow!!, 8f)
            }
            val cell = tile(t.first, t.second, t.third) { onTile(i) }
            gridRow!!.addCell(cell, 1f, if (i % 2 == 1) 8f else 0f)
            Anim.enterUp(cell, i, 55, 340, 16f, 2)   // v1.39：卡片错峰入场
        }

        root.add(section("最近记录"), 14f)
        val logCard = card(14f) { select(3) }
        val lines = Log.all().takeLast(4)
        if (lines.isEmpty()) {
            logCard.addView(tv("还没有操作记录", 12f, R.color.fg_2))
        } else {
            lines.forEach { logCard.addView(tv(it, 11f, R.color.fg_1).apply { setPadding(0, px(2f), 0, px(2f)) }) }
        }
        root.add(logCard)

        root.add(gap(20f))
        sc.addView(root)
        return sc
    }

    private fun tiles(): List<Triple<String, String, String>> = listOf(
        Triple("◎", "全部权限", "权限+AppOps+无障碍+通知+电池"),
        Triple("◉", "无障碍", "写入服务列表"),
        Triple("⬡", "Shizuku/ADB 授权", "非shizuku申请应用通过shizuku实现授权目标应用无线调试/电脑ADB"),
        Triple("❄", "冻结·解冻", "禁用 / 挂起 / 隐藏"),
        Triple("✕", "卸载系统&第三方", "系统应用可恢复"),
        Triple("↺", "恢复应用", "把卸载的装回来"),
        Triple("◐", "屏幕灰度", "一键变灰，防沉迷"),
        Triple("■", "强制停止", "立刻杀掉进程")
    )

    private fun heroChip(s: String): TextView {
        val t = tv(s, 10.5f, R.color.fg_0)
        t.setPadding(px(9f), px(4f), px(9f), px(4f))
        t.background = GradientDrawable().apply {
            cornerRadius = px(100f).toFloat()
            setColor(Color.parseColor("#2AC8A2FF"))
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.rightMargin = px(8f)
        t.layoutParams = lp
        return t
    }

    private fun tile(glyph: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val c = card(14f, onClick = onClick)
        val chip = FrameLayout(this)
        chip.background = GradientDrawable().apply {
            cornerRadius = px(12f).toFloat()
            setColor(Color.parseColor("#2AC8A2FF"))
        }
        val g = tv(glyph, 17f, R.color.accent_purple, true)
        g.gravity = Gravity.CENTER
        chip.addView(g, FrameLayout.LayoutParams(px(24f), px(24f), Gravity.CENTER))
        c.addView(chip, LinearLayout.LayoutParams(px(38f), px(38f)))
        c.addView(tv(title, 13.5f, R.color.fg_0, true).apply { setPadding(0, px(9f), 0, 0) })
        c.addView(tv(sub, 10.5f, R.color.fg_2).apply { setPadding(0, px(3f), 0, 0) })
        return c
    }

    private fun onTile(id: Int) {
        when (id) {
            0 -> autoGrantCard()   // m2①b：先按两勾选自动授权，否则落回②手动挑
            1 -> pickApp("选择要开启无障碍的应用") { doAcc(it) }
            2 -> pickApp("选择要授权的应用") { doShizuku(it) }
            3 -> pickApp("选择要冻结 / 解冻的应用") { freezePick(it) }   // v1.40：先报真值再选冻结/解冻
            4 -> pickApp("选择要卸载的应用（系统 / 第三方）") { doUninstall(it) }
            5 -> restorePick()
            6 -> grayDialog()
            7 -> forceStopCard()   // m1①：先自动刷新+按两勾选自动执行，否则落回②手动挑
        }
    }

    /**
     * m2①b：一键授权 · 新装应用自动化（用户需求：单个/批次两个勾选）。
     * 与强停同一套水位线逻辑，但线是独立的——勾了就自动对「上次之后新装」的应用
     * 直接执行「一键直写」全量授权；没勾/不满足条件 → 落回弹窗手动挑。
     */
    private fun autoGrantCard() {
        runBg {
            try {
                Repo.load(this)
            } catch (t: Throwable) {
            }
            val fresh = ModAuto.freshApps(this, forAuth = true)
            val acted = ModAuto.grantList(this, fresh)
            if (!acted) {
                main.post {
                    pickApp("选择要「一键直写」的应用") { doGrantAll(it) }
                }
            }
        }
    }

    /** v1.40：冻结卡片入口——先报当前系统真值，再选「冻结 / 解冻」 */
    private fun freezePick(e: AppEntry) {
        android.app.AlertDialog.Builder(this)
            .setTitle(e.label)
            .setMessage(if (e.enabled) Lang.t("当前：已启用") else Lang.t("当前：已停用（冻结中）"))
            .setPositiveButton(Lang.t("冻结")) { _, _ -> doFreeze(e, true) }
            .setNegativeButton(Lang.t("解冻")) { _, _ -> doFreeze(e, false) }
            .setNeutralButton(Lang.t("取消"), null)
            .show()
    }

    /**
     * m1①：强制停止卡片（需求①②）。
     * 点击卡片→强制刷新 Repo→看「上次之后新装」的应用：
     *  · 只有 1 个且勾了「单个」→ 自动强停它
     *  · 多个且勾了「批次」→ 全部自动强停
     *  · 不满足勾选条件（针对不确定安全的新装）→ 弹选择窗（自动刷新过、最新安装置顶、带历史/索引/🔄）
     */
    private fun forceStopCard() {
        runBg {
            try {
                Repo.load(this)
            } catch (t: Throwable) {
            }
            val fresh = ModAuto.freshApps(this)
            val doSingle = fresh.size == 1 && Prefs.fsAutoSingle(this)
            val doBatch = fresh.size > 1 && Prefs.fsAutoBatch(this)
            if (fresh.isNotEmpty() && (doSingle || doBatch)) {
                val sb = StringBuilder()
                for (e in fresh) sb.append(Ops.run(this, "forcestop", e.pkg).out)
                after(Priv.R(true, sb.toString(), Priv.lastChan), "自动强停新装 · " + fresh.size + " 个（" + fresh.joinToString("、") { it.label } + "）")
            } else {
                main.post {
                    pickApp("选择要强制停止的应用") { e ->
                        runBg { after(Ops.run(this, "forcestop", e.pkg), "强制停止 · " + e.label) }
                    }
                }
            }
        }
    }

    // ---------- 应用 ----------

    private fun buildApps(): View {
        val root = box(true)
        val top = box(true, 16f, 8f)
        val s = EditText(this).apply {
            hint = "搜索应用 / 包名"
            textSize = 14f
            setSingleLine()
            setText(search)
            setTextColor(col(R.color.fg_0))
            setHintTextColor(col(R.color.fg_2))
            background = GradientDrawable().apply {
                cornerRadius = px(12f).toFloat()
                setColor(col(R.color.card))
                setStroke(px(1f), col(R.color.border))
            }
            setPadding(px(12f), px(9f), px(12f), px(9f))
        }
        s.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun onTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {
                search = c?.toString().orEmpty()
                refreshApps()
            }

            override fun afterTextChanged(c: Editable?) {}
        })
        searchBox = s   // m6：索引条提示通道
        top.addView(s)

        val chipsRow = HorizontalScrollView(this)
        chipsRow.isHorizontalScrollBarEnabled = false
        val chips = box(false)
        chips.setPadding(0, px(8f), 0, 0)
        val names = listOf("全部", "用户", "系统", "已冻结", "已卸载")
        for (i in names.indices) {
            val on = filter == i
            val p = pill(
                names[i],
                if (on) R.color.bg_0 else R.color.fg_1,
                if (on) R.color.accent_purple else R.color.card_alt
            )
            p.isClickable = true
            p.setOnClickListener {
                filter = i
                select(1)
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.rightMargin = px(8f)
            chips.addView(p, lp)
        }
        // m1②：排序切换（名称 ↔ 最近安装）
        val recent = Prefs.appsRecentFirst(this)
        val sortP = pill(
            if (recent) "排序·最近安装" else "排序·名称",
            if (recent) R.color.bg_0 else R.color.fg_1,
            if (recent) R.color.accent_purple else R.color.card_alt
        )
        sortP.isClickable = true
        sortP.setOnClickListener {
            Prefs.setAppsRecentFirst(this, !Prefs.appsRecentFirst(this))
            select(1)   // 重建本页（搜索词/筛选字段都保留）
        }
        val lpS = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lpS.rightMargin = px(8f)
        chips.addView(sortP, lpS)
        // m1②：🔄 手动刷新兜底按钮（自动刷新失败时还有一双手动）
        val refreshP = pill("🔄", R.color.bg_0, R.color.accent_purple)
        refreshP.isClickable = true
        refreshP.setOnClickListener {
            runBg {
                try {
                    Repo.load(this)
                } catch (t: Throwable) {
                }
                uninstalledLoaded = false
                main.post {
                    refreshApps()
                    toast("列表已刷新")
                }
            }
        }
        chips.addView(refreshP)
        chipsRow.addView(chips)
        top.addView(chipsRow)

        // m1②：搜索历史 chips（搜索框为空时显示，点按回填）
        val histScroll = HorizontalScrollView(this)
        histScroll.isHorizontalScrollBarEnabled = false
        val hh = box(false)
        histScroll.addView(hh)
        histHolder = hh
        top.addView(histScroll)
        root.addView(top)

        val list = ListView(this).apply {
            divider = ColorDrawable(col(R.color.divider))
            dividerHeight = px(0.5f)
            setBackgroundColor(Color.TRANSPARENT)
            setSelector(ColorDrawable(Color.TRANSPARENT))
            setPadding(0, px(4f), px(16f), px(4f))   // 右侧留位给索引条（m1②）
            clipToPadding = false
        }
        val ad = AppAdapter()
        list.adapter = ad
        appsAdapter = ad
        list.setOnItemClickListener { _, _, pos, _ -> openDetail(ad.getItem(pos).pkg) }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            quickActions(ad.getItem(pos))
            true
        }
        // m1②：列表套一层 Frame，右侧叠字母索引条
        val frame = FrameLayout(this)
        frame.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val sh = FrameLayout(this)
        frame.addView(
            sh,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL)
        )
        stripHolder = sh
        listRef = list
        root.addFill(frame)
        refreshApps()
        return root
    }

    private fun openDetail(pkg: String) {
        if (search.isNotBlank()) Prefs.addSearch(this, search.trim())   // m1②：搜索历史记忆
        startActivity(Intent(this, DetailActivity::class.java).putExtra("pkg", pkg))
    }

    private fun quickActions(e: AppEntry) {
        val items = arrayOf(
            if (e.enabled) "冻结（禁用）" else "解冻（启用）",
            "强制停止",
            "卸载（--user 0）",
            "查看详情"
        )
        android.app.AlertDialog.Builder(this)
            .setTitle(e.label)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> doFreeze(e, e.enabled)
                    1 -> runBg { after(Ops.run(this, "forcestop", e.pkg), "强制停止 · " + e.label) }
                    2 -> doUninstall(e)
                    else -> openDetail(e.pkg)
                }
            }
            .show()
    }

    /** m7：❓ 操作说明（刷新按钮旁的提示按钮——把首页各控件与轮椅模式的操作方式说清） */
    private fun showHelp() {
        android.app.AlertDialog.Builder(this)
            .setTitle("操作说明")
            .setMessage(
                "【首页】\n" +
                        "· ⟳ 刷新：重探授权通道（Shizuku / 无线 ADB / Root）并重读应用列表；右侧徽章绿=有通道、红=无通道，点徽章去「通道」页\n" +
                        "· 搜索框：输入名称或包名即时过滤；搜索会记进历史，点历史条快速回填\n" +
                        "· 应用条目：单击看详情；长按出快捷菜单（冻结/解冻、强制停止、卸载、查看详情）\n" +
                        "· 导航：首页 / 应用 / 通道 / 记录 / 设置\n\n" +
                        "【右侧字母索引条】\n" +
                        "· 点字母：直达该字母段；数字/符号开头的应用在末尾「#」段\n" +
                        "· 长按约半秒（震动）后上下滑：调整字号 7–30f，松手生效并全局记忆（设置页也有滑块）\n" +
                        "· 页面矮装不下时自动收缩字号，全部字母始终可见可点\n" +
                        "· 缩放时的状态提示显示在搜索框里（金色高亮），松手自动还原\n\n" +
                        "【🦼 轮椅模式（无线调试配对）】\n" +
                        "· 第一击：武装 120 秒，自动打开开发者选项——设置自己滚到「无线调试」行并高亮，无障碍代点进去；开关没开替你开、代点「使用配对码配对设备」，弹码后自动读码自动配对（弹窗不发事件时每 0.4 秒补扫，不靠滚屏）\n" +
                        "· 第二击（备用）：万一自动链卡住，你在系统里手动点「使用配对码配对设备」，码照样自动读、自动配；配对码也会出现在系统通知里\n" +
                        "· m9：配对端口直接从弹窗里读（码下方那对 IP:端口），不再依赖 mDNS 找端口——旧端口正是配对报 BufferOverflowException 的根源\n" +
                        "· 每步点完自动验证，失败自动重试（有限次）；全程不发一屏滚动，不会再滑进已配对列表\n" +
                        "· 配对成功自动返回本应用，并顺手把本应用的权限一次配齐（本体自预设：通知/悬浮窗/电池白名单等；无障碍监听需手动开一次，静默写会被系统拦截）\n" +
                        "· 无障碍监听没开时会引导手动开启（开一次终身有效）；每次点击都带坐标点击兜底，页面卡住不再干等\n\n" +
                        "【设置页】应用预设（新装应用自动强停/授权，可单个/批次）· 索引字号滑块 · 保活开关"
            )
            .setPositiveButton("知道了", null)
            .show()
    }

    private fun refreshApps() {
        val ad = appsAdapter ?: return
        if (filter == 4) {
            if (!uninstalledLoaded) {
                ad.submit(emptyList())
                runBg {
                    val all = Ops.listPackages(this, "listuninstalled")
                    val installed = Repo.apps.map { it.pkg }.toSet()
                    val un = all.filter { it !in installed }
                    main.post {
                        uninstalled = un
                        uninstalledLoaded = true
                        if (filter == 4) refreshApps()
                    }
                }
                return
            }
            val data = uninstalled.filter { search.isEmpty() || it.contains(search, true) }
                .map { AppEntry(it, it, false, false, -1) }
            ad.submit(data)
            return
        }
        val q = search.trim().lowercase()
        var data: List<AppEntry> = Repo.apps
        data = when (filter) {
            1 -> data.filter { !it.system }
            2 -> data.filter { it.system }
            3 -> data.filter { !it.enabled }
            else -> data
        }
        if (q.isNotEmpty()) data = data.filter { it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) }
        if (Prefs.appsRecentFirst(this)) data = data.sortedByDescending { it.firstInstallTime }   // m1②：最新安装置顶
        ad.submit(data)
        rebuildHist()
        // m5：索引条恒显——「最近安装」排序下也保留：段位按当前顺序取首现位置，点字母跳得准；
        //     不再像 m4 那样整条隐藏（真机反馈：首页索引不见了）
        rebuildStrip()
    }

    /** m1②：搜索历史 chips（搜索词为空时显示，点按回填搜索框） */
    private fun rebuildHist() {
        val hh = histHolder ?: return
        hh.removeAllViews()
        if (search.isNotBlank()) return
        for (h in Prefs.searchHistory(this).take(6)) {
            val p = pill(h, R.color.fg_1, R.color.card_alt)
            p.isClickable = true
            p.setOnClickListener {
                search = h
                select(1)
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.rightMargin = px(8f)
            hh.addView(p, lp)
        }
    }

    /** m1②：重建右侧字母索引条（数据里实际出现的首字母）。
     *  m6：长按缩放提示发到搜索框（不弹窗、不被悬浮窗遮挡）；字号自适应全部字母可见 */
    private fun rebuildStrip() {
        val holder = stripHolder ?: return
        val ad = appsAdapter ?: return
        val lv = listRef ?: return
        holder.removeAllViews()
        val secs = ad.sections()
        val sb = searchBox
        if (secs.size >= 4) holder.addView(
            indexStrip(secs, lv, onHint = if (sb == null) null else { h, on ->
                // m7：缩放提示金色高亮在搜索框里，松手还原灰色 hint
                sb.hint = if (on) (h ?: "搜索应用 / 包名") else "搜索应用 / 包名"
                sb.setHintTextColor(col(if (on) R.color.accent_gold else R.color.fg_2))
            })
        )
    }

    private inner class AppAdapter : BaseAdapter() {
        private val data = ArrayList<AppEntry>()
        private val pool = Executors.newFixedThreadPool(3)

        fun submit(list: List<AppEntry>) {
            data.clear()
            data.addAll(list)
            notifyDataSetChanged()
        }

        /** m1②：当前列表的 (首字母 → 首个位置) 段表，供右侧索引条用 */
        fun sections(): List<Pair<String, Int>> = sectionsOf(data)

        override fun getCount(): Int = data.size
        override fun getItem(position: Int): AppEntry = data[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_pick, parent, false)
            val e = data[position]
            (v.findViewById<View>(R.id.name) as TextView).text = e.label
            (v.findViewById<View>(R.id.pkg) as TextView).text = e.pkg
            val tag = v.findViewById<View>(R.id.tag) as TextView
            val t = when {
                filter == 4 -> "已卸载"
                !e.enabled -> "已冻结"
                e.system -> "系统"
                else -> ""
            }
            if (t.isEmpty()) {
                tag.visibility = View.GONE
            } else {
                tag.text = t
                tag.setTextColor(col(if (t == "已冻结" || t == "已卸载") R.color.err_red else R.color.warn_amber))
                tag.visibility = View.VISIBLE
            }
            val iv = v.findViewById<View>(R.id.icon) as ImageView
            iv.tag = e.pkg
            val cached = Repo.icon(this@MainActivity, e.pkg)
            if (cached != null) {
                iv.setImageDrawable(cached)
            } else {
                iv.setImageDrawable(null)
                pool.execute {
                    val d = Repo.icon(this@MainActivity, e.pkg)
                    main.post { if (iv.tag == e.pkg) iv.setImageDrawable(d) }
                }
            }
            return v
        }
    }

    // ---------- 通道 ----------

    private fun buildDebug(): View {
        val sc = ScrollView(this)
        val root = box(true, 16f, 6f)
        val st = Priv.status(this)

        val c1 = card()
        c1.addView(tv("Shizuku", 15f, R.color.fg_0, true))
        c1.addView(
            tv(
                when {
                    !shizukuInstalled() -> "未安装。Shizuku 需要先用无线调试或 root 启动一次。"
                    st.shizukuPerm -> "已连接 · v" + st.shizukuVer + " · 通道可用"
                    st.shizukuAlive -> "服务在跑，但本应用还没拿到授权。"
                    else -> "服务未运行，请先打开 Shizuku 应用启动服务。"
                }, 11.5f, R.color.fg_1
            ).apply { setPadding(0, px(6f), 0, px(10f)) }
        )
        val r1 = box(false)
        r1.addCell(btn("请求授权", true) { Priv.requestShizuku(REQ_SHIZUKU) })
        r1.addCell(btn("打开 Shizuku") { launchShizukuManager() }, 1f, 8f)
        r1.addCell(btn("刷新") { select(2) }, 1f, 8f)
        c1.addView(r1)
        val srv = tv("服务端：检测中…", 11f, R.color.fg_2)
        srv.setPadding(0, px(8f), 0, 0)
        c1.addView(srv)
        runBg {
            val r = Ops.run(this, "server_state", "com.guang.lab")
            val list = r.out.lineSequence().map { it.trim() }.filter { it.startsWith("SRV|") }
                .map { it.removePrefix("SRV|") }.toList()
            main.post {
                srv.text = when {
                    list.isEmpty() -> "服务端：没有检测到 Shizuku / Stellar 进程"
                    list.size >= 2 -> "服务端：" + list.joinToString(" + ") + "（两个同时在跑，会互抢 binder —— 建议只留一个）"
                    else -> "服务端：" + list[0]
                }
                srv.setTextColor(col(if (list.size >= 2) R.color.warn_amber else R.color.fg_1))
            }
        }
        if (pkgInstalled("roro.stellar.manager")) {
            c1.add(btn("Stellar 授权页（询问/允许/拒绝）") { openStellarAuth(null) }, 8f)
        }
        // m2：装了但探不到时的健壮性提示（binder 常比进程启动晚，或需打开一次服务端 App）
        if (shizukuInstalled() && !st.shizukuAlive) {
            c1.add(
                tv(
                    "提示：刚换签名/刚装好后，Shizuku 或 Stellar 不会自动把连接送过来——" +
                            "打开一次 Shizuku 应用再回来点「刷新」；探到服务在跑时会自动弹授权请求。",
                    10.5f, R.color.warn_amber
                ).apply { setPadding(0, px(6f), 0, 0) }
            )
        }
        root.add(c1, 4f)

        val c2 = card()
        c2.addView(tv("无线调试 ADB（免 root · 免电脑）", 15f, R.color.fg_0, true))
        if (Adb.connected) PairNotify.cancel(this)   // v1.23：连上了就把配对通知撤掉
        c2.addView(
            tv(
                "打开开发者选项 → 无线调试 → 使用配对码配对设备。**配对码在系统通知里也会显示**（下拉通知栏即可，不用切走），" +
                        "或点「分屏配对」并排看。把 6 位码填进来，配对后本机直连 adbd，" +
                        "拿到 shell(2000) 权限 —— 和 Shizuku 同级，完全不需要 root，也不需要电脑。",
                11.5f, R.color.fg_1
            ).apply { setPadding(0, px(6f), 0, px(10f)) }
        )
        val ast = tv(
            when {
                !Adb.supported() -> "需要 Android 11 及以上"
                Adb.connected -> "已连接（无线调试）"
                else -> "未连接 · " + Adb.state
            }, 11f, if (Adb.connected) R.color.ok_green else R.color.fg_2
        )
        adbState = ast
        c2.addView(ast)
        val input = EditText(this).apply {
            hint = Lang.t("6 位配对码")
            inputType = InputType.TYPE_CLASS_NUMBER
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
        c2.add(input, 8f)
        // m4 轮椅模式：配对码由本应用无障碍自动读，两击完成（轮椅按钮 + 系统里点一下「使用配对码配对设备」）
        val rWheel = box(false)
        rWheel.setPadding(0, px(8f), 0, 0)
        rWheel.addView(
            btn("🦼 轮椅模式 · 两击配对", true) { wheelStart() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        c2.addView(rWheel)
        c2.addView(
            tv(
                "轮椅模式：无障碍读屏自动配对。第一击这里——自动打开开发者选项并定位到「无线调试」（设置自己滚过去）；开关没开由无障碍代开、代点「使用配对码配对设备」；配对码与配对端口都从弹窗里直接读（不再依赖 mDNS 找端口——旧端口正是配对报 BufferOverflowException 的根源）；配对成功自动返回本应用，并把本应用自己的权限一次配齐（本体自预设）。第二击是备用：万一自动链卡住，你手动点「使用配对码配对设备」，码照样自动读、自动配。无障碍监听没开时会引导手动开启（系统不允许静默写，开一次终身有效）。",
                10.5f, R.color.fg_2
            ).apply { setPadding(0, px(5f), 0, 0) }
        )
        // v1.23：配对辅助三连——上通知栏填码 / 撤通知 / 分屏看码
        val rPair = LinearLayout(this)
        rPair.orientation = LinearLayout.HORIZONTAL
        rPair.setPadding(0, px(8f), 0, 0)
        rPair.addCell(
            btn("上通知栏填码") {
                PairNotify.ready(this)
                toast("已挂到通知栏：下拉通知，点输入框填 6 位配对码")
            }
        )
        rPair.addCell(
            btn("下通知栏") {
                PairNotify.cancel(this)
                toast("通知已撤掉")
            }, 1f, 8f
        )
        rPair.addCell(
            btn("分屏配对") {
                toast("已分屏打开开发者选项，在下面那半屏点「无线调试」")
                runBg {
                    val r = Ops.run(this, "am_split", "com.guang.lab")
                    main.post { if (!r.ok) toast("分屏失败：需要 Shizuku / Root 通道") }
                }
            }, 1f, 8f
        )
        c2.add(rPair, 8f)
        val r2 = box(false)
        r2.addCell(btn("立即配对", true) {
            val code = input.text.toString().trim()
            if (code.length != 6) {
                // m5：没填码 → 当作轮椅模式第一击：自动跳开发者选项并定位到无线调试，码由无障碍读
                toast("没填 6 位码——走轮椅模式：已跳开发者选项并定位到「无线调试」")
                wheelStart()
            } else {
                toast("正在配对…")
                PairNotify.show(this, "正在配对…", "配对码 $code · 下拉通知栏可随时查看进度")
                runBg {
                    val msg = Adb.pair(this, code)
                    Log.add("ADB 配对：$msg")
                    main.post {
                        if (Adb.connected) {
                            PairNotify.cancel(this)
                            SelfPreset.run(this)   // m9：配对成功 → 本体自预设
                        } else {
                            PairNotify.show(this, "配对失败", msg)
                        }
                        adbState?.text = msg
                        adbState?.setTextColor(col(if (Adb.connected) R.color.ok_green else R.color.err_red))
                        toast(msg)
                        refreshChip()
                    }
                }
            }
        })
        r2.addCell(btn("断开") {
            Adb.disconnect()
            adbState?.text = Lang.t("未连接")
            refreshChip()
        }, 1f, 8f)
        c2.add(r2, 8f)
        root.add(c2, 12f)

        // v1.39/1.42：电脑 ADB 启动 · 守护进程（没无线调试也没 root 时的正解）
        val cDaemon = card()
        cDaemon.addView(tv("电脑 ADB 启动 · 守护进程", 15f, R.color.fg_0, true))
        cDaemon.addView(
            tv(
                "手机没有「无线调试」、也没 root 时的正解：在电脑上跑一行命令，本应用就获得一个 shell 身份的守护进程，之后所有一键操作都走它。\n重启手机后守护进程会没，再跑一次这条命令即可。",
                11.5f, R.color.fg_1
            ).apply { setPadding(0, px(6f), 0, 0) }
        )
        val daemonCmd = "adb shell sh " + ShellDaemon.scriptPath(this)
        val cmdTv = tv(daemonCmd, 10.5f, R.color.fg_0)
        cmdTv.typeface = Typeface.MONOSPACE
        cmdTv.setTextIsSelectable(true)
        cmdTv.setPadding(px(10f), px(9f), px(10f), px(9f))
        cmdTv.background = round(R.color.card_alt, R.color.border, 12f)
        cDaemon.add(cmdTv, 8f)
        val dState = tv("守护进程：检测中…", 11f, R.color.fg_2)
        dState.setPadding(0, px(8f), 0, 0)
        cDaemon.addView(dState)
        fun refreshDaemon() {
            runBg {
                val ok = ShellDaemon.refresh(this)
                main.post {
                    dState.text = if (ok) "守护进程：已连接（uid=2000 shell）" else "守护进程：未运行"
                    dState.setTextColor(col(if (ok) R.color.ok_green else R.color.fg_2))
                }
            }
        }
        refreshDaemon()
        val rD = LinearLayout(this)
        rD.orientation = LinearLayout.HORIZONTAL
        rD.setPadding(0, px(8f), 0, 0)
        rD.addCell(
            btn("生成启动脚本", true) {
                val p = ShellDaemon.writeStartScript(this)
                if (p == null) toast("写不了启动脚本（外置存储不可用？）") else toast("已写入：$p")
                refreshDaemon()
            }
        )
        rD.addCell(btn("复制命令") { copyText(daemonCmd) }, 1f, 8f)
        cDaemon.addView(rD)
        root.add(cDaemon, 12f)

        val c3 = card()
        c3.addView(tv("Root", 15f, R.color.fg_0, true))
        c3.addView(
            tv(
                if (st.root) "su 可用" else "未检测到 su（不影响 Shizuku / ADB 通道）",
                11.5f, if (st.root) R.color.ok_green else R.color.fg_2
            ).apply { setPadding(0, px(6f), 0, 0) }
        )
        root.add(c3, 12f)

        // 系统级（priv-app）：把本应用装成系统应用，冻结就不再需要任何通道
        val c3b = card()
        c3b.addView(tv("系统级（priv-app）", 15f, R.color.fg_0, true))
        val ready = Priv.privappReady(this)
        c3b.addView(
            tv(
                if (ready) "已获得 CHANGE_COMPONENT_ENABLED_STATE，冻结可直接走系统 API"
                else "未授权。装成系统应用后，「冻结方式 → 系统级」这一项才可用",
                11.5f, if (ready) R.color.ok_green else R.color.fg_2
            ).apply { setPadding(0, px(6f), 0, px(8f)) }
        )
        if (!ready) {
            c3b.add(btn(if (st.root) "装成系统应用（Root）" else "装成系统应用（需 Root）", st.root) {
                if (!st.root) {
                    toast("这一步必须 Root：要往 /data/adb/modules 写 Magisk 模块")
                } else {
                    confirm(
                        "装成系统应用",
                        "会用 root 在 /data/adb/modules/guanglab 生成一个 Magisk 模块（含本应用 APK + privapp 白名单），重启后生效。\n\n重启后「冻结方式」里就能选「系统级」。",
                        true
                    ) {
                        runBg { after(Ops.run(this, "install_priv", "com.guang.lab"), "系统级安装") }
                    }
                }
            }, 0f)
        }
        root.add(c3b, 12f)

        val c4 = card()
        c4.addView(tv("手动命令（实验）", 15f, R.color.fg_0, true))
        c4.addView(tv("走当前可用通道执行，输出原样返回。", 11.5f, R.color.fg_1).apply { setPadding(0, px(4f), 0, px(8f)) })
        val cmd = EditText(this).apply {
            hint = "例如：pm list packages -3"
            textSize = 13f
            setTextColor(col(R.color.fg_0))
            setHintTextColor(col(R.color.fg_2))
            background = GradientDrawable().apply {
                cornerRadius = px(12f).toFloat()
                setColor(col(R.color.card_alt))
                setStroke(px(1f), col(R.color.border))
            }
            setPadding(px(12f), px(9f), px(12f), px(9f))
        }
        c4.add(cmd, 6f)
        val out = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(col(R.color.fg_1))
            setTextIsSelectable(true)
            setPadding(0, px(8f), 0, 0)
        }
        c4.add(btn("执行", true) {
            val s = cmd.text.toString().trim()
            if (s.isNotEmpty()) {
                runBg {
                    val r = Priv.exec(this, s, 20_000)
                    Log.add("命令 " + s.take(30) + " → " + r.chan.title)
                    main.post {
                        out.text = if (r.ok) r.out.ifBlank { "（无输出）" } else "执行失败：" + r.out
                        refreshChip()
                    }
                }
            }
        }, 8f)
        c4.add(out)
        root.add(c4, 12f)

        root.add(gap(20f))
        sc.addView(root)
        return sc
    }

    /** 兼容 Shizuku / Stellar / 其它同 API 的服务端（它们共用 moe.shizuku 的 binder 与权限名） */
    private val SHIZUKU_PKGS = arrayOf(
        "moe.shizuku.privileged.api",
        "roro.stellar.manager",
        "moe.shizuku.privileged.api.stellar"
    )

    private fun pkgInstalled(pkg: String): Boolean = try {
        packageManager.getPackageInfo(pkg, 0)
        true
    } catch (t: Throwable) {
        false
    }

    private fun shizukuInstalled(): Boolean = SHIZUKU_PKGS.any {
        try {
            packageManager.getPackageInfo(it, 0)
            true
        } catch (t: Throwable) {
            false
        }
    }

    // ---------- m4 轮椅模式（配对辅助） ----------

    /** 轮椅模式入口：无障碍没绑就引导手动开（m10：不再静默写自家无障碍——
     *  给自己写 enabled_accessibility_services 会触发 HyperOS 拦杀，
     *  就是 Shizuku 授权后 3-4 秒整应用退回桌面那事）；绑着就直接武装 */
    private fun wheelStart() {
        if (!Adb.supported()) {
            toast("需要 Android 11 及以上")
            return
        }
        if (!A11yTools.boundBySystem(this)) {
            wheelGuide("系统不允许应用静默开启自己的无障碍（写了会被拦截）——手动开一次终身有效：")
        } else wheelArm()
    }

    private fun wheelArm() {
        Wheel.arm(this)
        toast("轮椅模式已武装（120 秒）：自动打开开发者选项并定位到「无线调试」，开关没开替你开、代点「使用配对码配对设备」，码与端口从弹窗里读，配对成功自动返回光实验室")
        if (!jumpWirelessDebugging()) {
            toast("打不开开发者选项，请手动前往：设置 → 系统 → 开发者选项 → 无线调试")
        }
    }

    /**
     * m8（ShizukuX 同款导航）：打开正常的开发者选项页，并带上
     * `:settings:fragment_args_key=toggle_adb_wireless`——设置应用自己滚到「无线调试」行
     * 并高亮（设置搜索跳转同款机制，全 ROM 通用，HyperOS 实测可用）。无障碍不再自己滚屏
     * （m6/m7 的「找不到无线调试」「滚到已配对列表」就是无障碍滚动一跳一整页导致的）。
     * m5 的 SubSettings + :settings:fragment 直跳在 HyperOS 上会「启动成功却黑屏」，已删。
     */
    private fun jumpWirelessDebugging(): Boolean = try {
        startActivity(
            Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
        )
        true
    } catch (t: Throwable) {
        false
    }

    private fun wheelGuide(reason: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle("轮椅模式需要本应用的无障碍")
            .setMessage(
                reason + "\n\n" +
                        "1. 长按本应用图标 → 应用信息\n" +
                        "2. HyperOS 提示「受限设置」时：先解除（安装来源限制，解除后才能开无障碍）\n" +
                        "3. 进「无障碍」→ 找到「光 · 实验室」→ 开启监听服务\n\n" +
                        "开好后再点「🦼 轮椅模式」。之后监听服务由通道/保活自动维持，不再需要重复这一步。"
            )
            .setPositiveButton("去应用详情") { _, _ ->
                try {
                    startActivity(
                        Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + packageName)
                        )
                    )
                } catch (t: Throwable) {
                }
            }
            .setNeutralButton("去无障碍设置") { _, _ ->
                try {
                    startActivity(Intent("android.settings.ACCESSIBILITY_SETTINGS"))
                } catch (t: Throwable) {
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun launchShizukuManager() {
        for (p in SHIZUKU_PKGS) {
            val i = try {
                packageManager.getLaunchIntentForPackage(p)
            } catch (t: Throwable) {
                null
            }
            if (i != null) {
                try {
                    startActivity(i)
                    return
                } catch (t: Throwable) {
                }
            }
        }
        toast("没装 Shizuku / Stellar")
    }

    // ---------- 记录 ----------

    private fun buildLog(): View {
        val sc = ScrollView(this)
        val root = box(true, 16f, 6f)
        val c = card()
        c.addView(tv("操作记录", 15f, R.color.fg_0, true))
        val lines = Log.all().takeLast(80)
        val body = tv(if (lines.isEmpty()) "还没有记录" else lines.reversed().joinToString("\n"), 10.5f, R.color.fg_1)
        body.typeface = Typeface.MONOSPACE
        body.setTextIsSelectable(true)
        body.setPadding(0, px(8f), 0, px(8f))
        c.addView(body)
        val row = box(false)
        row.addCell(btn("刷新") { select(3) })
        row.addCell(btn("清空") {
            Log.clear()
            select(3)
        }, 1f, 8f)
        row.addCell(btn("复制全部") { copyText(lines.joinToString("\n")) }, 1f, 8f)
        c.add(row, 4f)
        root.add(c)
        root.add(gap(20f))
        sc.addView(root)
        return sc
    }

    // ---------- 设置 ----------

    private fun buildSettings(): View {
        val sc = ScrollView(this)
        val root = box(true, 16f, 6f)

        val c1 = card()
        c1.addView(tv("通道优先级", 15f, R.color.fg_0, true))
        c1.addView(tv("脚本默认先走谁；失败自动降级到下一个。", 11f, R.color.fg_2).apply { setPadding(0, px(4f), 0, px(8f)) })
        val rg = RadioGroup(this)
        val names = listOf("自动（Shizuku → ADB → Root）", "只用 Shizuku", "只用无线 ADB", "只用 Root")
        val cur = Prefs.chan(this)
        names.forEachIndexed { i, n ->
            val rb = RadioButton(this)
            rb.text = n
            rb.id = 1000 + i
            rb.setTextColor(col(R.color.fg_0))
            rb.textSize = 13f
            rb.isChecked = cur == i
            rg.addView(rb)
        }
        rg.setOnCheckedChangeListener { _, id -> Prefs.setChan(this, id - 1000) }
        c1.addView(rg)
        root.add(c1)

        val c2 = card()
        val sw = Switch(this)
        sw.text = "危险操作二次确认"
        sw.textSize = 13f
        sw.setTextColor(col(R.color.fg_0))
        sw.isChecked = Prefs.confirm(this)
        sw.buttonTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        c2.addView(switchRow(sw) { b -> Prefs.setConfirm(this, b) })
        root.add(c2, 12f)

        // m1①：强制停止 · 新装应用自动化（单个/批次两个勾选，需求①）
        val cFs = card()
        cFs.addView(tv("强制停止 · 新装应用自动化", 15f, R.color.fg_0, true))
        cFs.addView(
            tv(
                "勾上后：打开本应用或点「强制停止」卡片时，自动对「上次之后新安装」的应用直接执行强制停止（针对确认安全的应用，不用再手动挑）。",
                11f, R.color.fg_2
            ).apply { setPadding(0, px(6f), 0, px(8f)) }
        )
        val swS = Switch(this)
        swS.text = "单个：新装 1 个 → 自动强停"
        swS.textSize = 12.5f
        swS.setTextColor(col(R.color.fg_0))
        swS.isChecked = Prefs.fsAutoSingle(this)
        swS.buttonTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        cFs.addView(switchRow(swS) { b -> Prefs.setFsAutoSingle(this, b) })
        val swB = Switch(this)
        swB.text = "批次：新装多个 → 全部强停"
        swB.textSize = 12.5f
        swB.setTextColor(col(R.color.fg_0))
        swB.isChecked = Prefs.fsAutoBatch(this)
        swB.buttonTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        cFs.addView(switchRow(swB) { b -> Prefs.setFsAutoBatch(this, b) })
        cFs.addView(
            tv(
                "不勾选时（针对不确定安全的新装应用）：打开卡片只自动刷新列表、最新安装置顶，由你手动挑。首次启用只建立水位基线不翻旧账；系统应用与 Shizuku 类服务端不参与。",
                10.5f, R.color.fg_2
            ).apply { setPadding(0, px(6f), 0, 0) }
        )
        root.add(cFs, 12f)

        // m2①b：一键授权 · 新装应用自动化（用户需求：单个/批次两个勾选）
        val cAu = card()
        cAu.addView(tv("一键授权 · 新装应用自动化", 15f, R.color.fg_0, true))
        cAu.addView(
            tv(
                "光实验室的本职就是一键授权：勾上后，对「上次之后新安装」的应用直接执行「一键直写」（权限+AppOps+无障碍+通知+电池全量），不用再手动挑。",
                11f, R.color.fg_2
            ).apply { setPadding(0, px(6f), 0, px(8f)) }
        )
        val swAS = Switch(this)
        swAS.text = "单个：新装 1 个 → 自动授权"
        swAS.textSize = 12.5f
        swAS.setTextColor(col(R.color.fg_0))
        swAS.isChecked = Prefs.auAutoSingle(this)
        swAS.buttonTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        cAu.addView(switchRow(swAS) { b -> Prefs.setAuAutoSingle(this, b) })
        val swAB = Switch(this)
        swAB.text = "批次：新装多个 → 全部授权"
        swAB.textSize = 12.5f
        swAB.setTextColor(col(R.color.fg_0))
        swAB.isChecked = Prefs.auAutoBatch(this)
        swAB.buttonTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        cAu.addView(switchRow(swAB) { b -> Prefs.setAuAutoBatch(this, b) })
        cAu.addView(
            tv(
                "不勾选时：打开本应用或点「全部权限」卡片只自动刷新列表、最新安装置顶，由你手动挑。授权水位线与强停独立，互不干扰；系统应用与 Shizuku 类服务端不参与。",
                10.5f, R.color.fg_2
            ).apply { setPadding(0, px(6f), 0, 0) }
        )
        root.add(cAu, 12f)

        // m4 保活：双前台服务互拉 + 开机/心跳/静态广播兑底（通知渠道静默）——也可给授权和停止用
        val cKeep = card()
        cKeep.addView(tv("保活 · 后台常驻", 15f, R.color.fg_0, true))
        cKeep.addView(
            tv(
                "双前台服务互拉 + 开机/心跳闹钟/静态广播四重兑底，通知走静默渠道（不响不弹）。新装应用的自动强停/自动授权也会在后台照常执行（这就是给授权和停止用的那条腿）。MIUI/HyperOS 建议顺手在安全中心允许本应用「自启动」，系统级省电策略仍是最终裁判。",
                11f, R.color.fg_2
            ).apply { setPadding(0, px(6f), 0, px(8f)) }
        )
        val keepState = tv(
            "服务：" + (if (Keep.aliveA || Keep.aliveB) "运行中（A/B 双值守）" else "未运行"),
            11f, if (Keep.aliveA || Keep.aliveB) R.color.ok_green else R.color.fg_2
        )
        val swKeep = Switch(this)
        swKeep.text = "保活开关"
        swKeep.textSize = 13f
        swKeep.setTextColor(col(R.color.fg_0))
        swKeep.isChecked = Prefs.keepOn(this)
        swKeep.buttonTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        cKeep.addView(switchRow(swKeep) { b ->
            Prefs.setKeepOn(this, b)
            if (b) Keep.start(this) else Keep.stop(this)
            keepState.text = if (b) "服务：启动中…" else "服务：已停止"
            keepState.setTextColor(col(if (b) R.color.warn_amber else R.color.fg_2))
        })
        keepState.setPadding(0, px(6f), 0, 0)
        cKeep.addView(keepState)
        val minChip = pill("心跳间隔：" + Prefs.keepMin(this) + " 分钟", R.color.fg_1)
        minChip.isClickable = true
        minChip.setPadding(px(12f), px(6f), px(12f), px(6f))
        minChip.setOnClickListener {
            val next = when (Prefs.keepMin(this)) {
                15 -> 30
                30 -> 60
                else -> 15
            }
            Prefs.setKeepMin(this, next)
            minChip.text = "心跳间隔：" + next + " 分钟"
            if (Prefs.keepOn(this)) Keep.schedule(this)
            toast("心跳间隔已设为 " + next + " 分钟")
        }
        val minRow = box(false)
        minRow.setPadding(0, px(8f), 0, 0)
        minRow.addView(minChip)
        cKeep.addView(minRow)
        root.add(cKeep, 12f)

        // v1.23：语言（简体 / 繁體 / English / 跟随系统）
        val cLang = card()
        cLang.addView(tv("语言", 15f, R.color.fg_0, true))
        cLang.addView(
            DocDialog.row(this, Lang.label(Prefs.lang(this))) {
                android.app.AlertDialog.Builder(this)
                    .setTitle(Lang.t("语言"))
                    .setItems(arrayOf(Lang.t("跟随系统"), "简体中文", "繁體中文", "English")) { _, i ->
                        Prefs.setLang(this, i)
                        Lang.init(this)
                        recreate()
                    }
                    .show()
            }
        )
        root.add(cLang, 12f)

        // m3：字母索引大小拨块（不用一遍遍提需求改字号，自己滑到多大算多大）
        val cIdx = card()
        cIdx.addView(tv("字母索引 · 大小拨块", 15f, R.color.fg_0, true))
        cIdx.addView(
            tv(
                "应用列表右侧的索引字母：汉字按拼音首字母归组；数字/符号/其他开头归末尾「#」段（有才显示）。" +
                        "本页滑块调字号（7–30f）；列表里长按索引条上下滑=缩放，提示直接显示在搜索框里（不弹窗、不被悬浮窗遮挡）。" +
                        "字母条按页面高度自适应——弹窗矮就自动缩小，全部字母恒可见、可点，不会再超出屏幕。",
                11f, R.color.fg_2
            ).apply { setPadding(0, px(6f), 0, px(6f)) }
        )
        val pvIdx = tv("A B C W X", Prefs.idxSize(this).toFloat(), R.color.accent_purple, bold = true)
        pvIdx.setPadding(0, px(4f), 0, px(4f))
        cIdx.addView(pvIdx)
        val sbIdx = SeekBar(this)
        sbIdx.max = 23
        sbIdx.progress = Prefs.idxSize(this) - 7
        sbIdx.thumbTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        sbIdx.progressTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        cIdx.addView(sbIdx)
        val sbVal = tv("当前 " + Prefs.idxSize(this) + "f", 10.5f, R.color.fg_2)
        cIdx.addView(sbVal)
        sbIdx.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val v = (p + 7).coerceIn(7, 30)
                Prefs.setIdxSize(this@MainActivity, v)
                pvIdx.textSize = v.toFloat()
                sbVal.text = "当前 " + v + "f"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.add(cIdx, 12f)

        // v1.13：应用预设 · 无障碍静默授权
        val cA11y = card()
        cA11y.addView(tv("应用预设 · 无障碍静默授权", 15f, R.color.fg_0, true))
        cA11y.addView(
            tv(
                if (Lang.isEn())
                    "Binds an app to its accessibility service: when that app comes to the foreground, the service is enabled silently (shell writes secure settings, no system page).\nThis app's own watcher service must be enabled manually once (silent self-enable is blocked by the system)."
                else "为指定应用绑定它的无障碍服务：那个应用一回到前台，就静默把服务打开（shizuku 直写 secure settings，不弹设置页）。\n本应用自己的监听服务需手动开一次（系统拦截静默自启，开好后终身有效）。",
                11.5f, R.color.fg_1
            ).apply { setPadding(0, px(6f), 0, 0) }
        )
        val swWatch = Switch(this)
        swWatch.text = Lang.t("自动授权开关")
        swWatch.textSize = 13f
        swWatch.setTextColor(col(R.color.fg_0))
        swWatch.isChecked = Prefs.a11yWatch(this)
        swWatch.buttonTintList = ColorStateList.valueOf(col(R.color.accent_purple))
        cA11y.addView(switchRow(swWatch) { b ->
            Prefs.setA11yWatch(this, b)
            if (b && !A11yTools.boundBySystem(this)) {
                // m10：不静默写自家无障碍（HyperOS 拦杀）——发引导通知，手动开一次
                PairNotify.nudgeA11y(this)
            }
        })
        val bindState = tv(Lang.t("监听服务：检测中…"), 11f, R.color.fg_2)
        bindState.setPadding(0, px(6f), 0, 0)
        cA11y.addView(bindState)
        val goBtn = btn("去设置里开启监听服务") {
            try {
                startActivity(Intent("android.settings.ACCESSIBILITY_SETTINGS"))
            } catch (t: Throwable) {
                toast("打不开无障碍设置页")
            }
        }
        cA11y.add(goBtn, 6f)
        Thread {
            val bound = A11yTools.boundBySystem(this)
            runOnUiThread {
                bindState.text = Lang.t(
                    if (bound) "监听服务：已绑定 ✓（预设与前台检测可用）"
                    else "监听服务：未开启 ✗ 安卓每次更新应用都会清空无障碍授权，点下面按钮在设置里开一次即可"
                )
                bindState.setTextColor(col(if (bound) R.color.ok_green else R.color.err_red))
                goBtn.visibility = if (bound) View.GONE else View.VISIBLE
            }
        }.start()
        val a11yHost = LinearLayout(this)
        a11yHost.orientation = LinearLayout.VERTICAL
        cA11y.addView(a11yHost)
        fun renderA11y() {
            a11yHost.removeAllViews()
            val map = Prefs.a11yMap(this)
            if (map.isEmpty()) {
                a11yHost.addView(tv(Lang.t("（还没有映射）"), 11.5f, R.color.fg_2).apply { setPadding(0, px(6f), 0, 0) })
            } else {
                for ((pkg, cls) in map) {
                    val label = try {
                        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
                    } catch (t: Throwable) {
                        pkg
                    }
                    val row = box(false)
                    row.gravity = Gravity.CENTER_VERTICAL
                    row.setPadding(0, px(8f), 0, 0)
                    row.addView(
                        tv(label + "\n" + cls.substringAfterLast('.'), 11.5f, R.color.fg_1),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    )
                    row.addView(
                        btn("删除") {
                            val m = Prefs.a11yMap(this)
                            m.remove(pkg)
                            Prefs.setA11yMap(this, m)
                            renderA11y()
                            toast("已删除：" + label)
                        }
                    )
                    a11yHost.addView(row)
                }
            }
        }
        renderA11y()
        cA11y.add(
            btn("+ 添加映射") {
                pickApp(Lang.t("选择要自动授权的应用")) { e ->
                    val svcs = A11yTools.servicesOf(this, e.pkg)
                    when {
                        svcs.isEmpty() -> toast(e.label + " 没有声明无障碍服务")
                        svcs.size == 1 -> {
                            val m = Prefs.a11yMap(this)
                            m[e.pkg] = svcs[0]
                            Prefs.setA11yMap(this, m)
                            renderA11y()
                            toast("已绑定：" + e.label)
                        }
                        else -> {
                            android.app.AlertDialog.Builder(this)
                                .setTitle(Lang.t("选择 ") + e.label + Lang.t(" 的无障碍服务"))
                                .setItems(svcs.toTypedArray()) { _, i ->
                                    val m = Prefs.a11yMap(this)
                                    m[e.pkg] = svcs[i]
                                    Prefs.setA11yMap(this, m)
                                    renderA11y()
                                    toast("已绑定：" + e.label)
                                }
                                .show()
                        }
                    }
                }
            }, 8f
        )
        root.add(cA11y, 12f)

        val c3 = card()
        c3.addView(tv("关于", 15f, R.color.fg_0, true))
        val verName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (t: Throwable) {
            ""
        }
        c3.addView(
            tv(
                if (Lang.isEn())
                    "Guang Lab $verName\nEvery action is written through shell — no settings pages, no simulated taps.\nChannels: Shizuku (newProcess) / wireless ADB / PC ADB daemon / Root.\nSignature-level permissions cannot be granted even by shell; failures are expected."
                else
                    "光 · 实验室 $verName（增强版）\n" +
                            "新装应用自动强停/自动授权 · 列表自动刷新/最新置顶/拼音索引(长按可调大小)/搜索历史 · 应用预设·无障碍静默授权 · 语言三选 · 电脑 ADB 守护进程 · ROM 拒写中文提示\n" +
                            "所有操作都通过 shell 写系统，不弹设置页、不模拟点击。\n" +
                            "通道：Shizuku（newProcess 直写）/ 无线调试 ADB / 电脑 ADB 守护进程 / Root。\n" +
                            "签名级权限 shell 也无权授予，失败属正常。",
                11.5f, R.color.fg_1
            ).apply { setPadding(0, px(6f), 0, 0) }
        )
        root.add(c3, 12f)

        val c4 = card()
        c4.addView(tv("法律与开源", 15f, R.color.fg_0, true))
        c4.addView(DocDialog.row(this, "免责声明") { DocDialog.showDoc(this, "免责声明", LegalDocs.disclaimer()) })
        c4.addView(DocDialog.row(this, "第三方共享清单") { DocDialog.showDoc(this, "第三方共享清单", LegalDocs.thirdParty()) })
        c4.addView(DocDialog.row(this, "开源许可") { DocDialog.showDoc(this, "开源许可", LegalDocs.licenses()) })
        root.add(c4, 12f)

        root.add(gap(20f))
        sc.addView(root)
        return sc
    }

    // ---------- 外链 ----------

    private fun openUrl(u: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u)))
        } catch (t: Throwable) {
            toast("没有可用的浏览器")
        }
    }

    // ---------- 动作 ----------

    private fun runBg(block: () -> Unit) {
        try {
            io.execute {
                try {
                    block()
                } catch (t: Throwable) {
                    main.post { toast("出错：" + (t.message ?: t.javaClass.simpleName)) }
                }
            }
        } catch (t: Throwable) {
            // 页面已销毁、线程池已关：静默丢弃
        }
    }

    private fun after(r: Priv.R, label: String, script: String? = null, pkg: String? = null) {
        Log.add("" + label + " → " + (if (r.ok) "ok" else "fail") + "（" + r.chan.title + "）")
        main.post {
            report(label, r, script, pkg)
            refreshChip()
        }
    }

    private fun doGrantAll(e: AppEntry) {
        runBg {
            val t = Repo.describe(this, e.pkg)
            if (t == null) {
                main.post { toast("读不到 " + e.pkg + " 的清单") }
                return@runBg
            }
            val script = Ops.grantScript(this, t, false) ?: return@runBg
            var r = Priv.exec(this, script, 90_000)
            // m4：AppOp 被 ROM 拒 && 有 root → 换 root 通道把被拒的补写一遍（shell 被拒的 op，root 常能过）
            try {
                val bad = Ops.parse(r.out).filter { it.group == "op" && it.state != St.OK }.map { it.key }
                if (bad.isNotEmpty() && Priv.probeRoot()) {
                    val sb = StringBuilder(r.out)
                    var fixed = 0
                    for (op in bad) {
                        val rr = Ops.run(this, "appops", e.pkg, op, Priv.Kind.ROOT)
                        sb.append(rr.out)
                        if (Ops.parse(rr.out).any { it.group == "op" && it.state == St.OK }) fixed++
                    }
                    if (fixed > 0) {
                        sb.append("R|sys|Root 补写|ok|已用 Root 通道补写 " + fixed + " 项被拒 AppOps\n")
                        r = Priv.R(r.ok, sb.toString(), Priv.Kind.ROOT)
                    }
                }
            } catch (t: Throwable) {
            }
            after(r, "全部权限 · " + e.label, script, e.pkg)
        }
    }


    private fun labelOf(pkg: String): String = Repo.find(this, pkg)?.label ?: pkg

    /** 通用授权：有脚本就跑脚本，然后授它申请过的 ADB/Shizuku 权限 + 关键 appops */
    private fun runAuth(pkg: String, name: String, script: String?) {
        runBg {
            val sb = StringBuilder()
            if (script != null) sb.append(Ops.run(this, "run_script", pkg, script).out)
            val perms = try {
                packageManager.getPackageInfo(pkg, android.content.pm.PackageManager.GET_PERMISSIONS)
                    .requestedPermissions?.toList().orEmpty()
            } catch (t: Throwable) {
                emptyList()
            }
            val szp = perms.filter { it.contains("shizuku", true) }
            val targets = if (szp.isNotEmpty()) szp else ADB_LEVEL.filter { it in perms }
            for (p in targets) sb.append(Ops.run(this, "perm_grant", pkg, p).out)
            for (op in arrayOf("GET_USAGE_STATS", "MANAGE_EXTERNAL_STORAGE", "SYSTEM_ALERT_WINDOW")) {
                sb.append(Ops.run(this, "appops", pkg, op).out)
            }
            after(Priv.R(true, sb.toString(), Priv.Kind.NONE), "授权 · " + name)
        }
    }
    /** pm grant 能授的「ADB 级」权限（都带 development 标记，shell 可授） */
    private val ADB_LEVEL = arrayOf(
        "android.permission.WRITE_SECURE_SETTINGS",
        "android.permission.PACKAGE_USAGE_STATS",
        "android.permission.GET_APP_OPS_STATS",
        "android.permission.CHANGE_CONFIGURATION",
        "android.permission.INTERACT_ACROSS_USERS",
        "android.permission.DUMP",
        "android.permission.READ_LOGS",
        "android.permission.BATTERY_STATS",
        "android.permission.SET_ANIMATION_SCALE",
        "android.permission.READ_PRECISE_PHONE_STATE"
    )

    /**
     * 给应用「shell 权限」。
     *
     * 关键：Android 只允许授「应用自己申请过的权限」。所以先看目标清单里有什么：
     *  · 申请了 moe.shizuku.*  → 授 Shizuku 权限（它就能走 Shizuku 通道）
     *  · 没申请 Shizuku（比如 Scene）→ 改授它的 ADB 级权限（WRITE_SECURE_SETTINGS 等），
     *    这才是那类应用说的「SHELL 权限」
     */
    /** 打开 Shizuku 官方的「应用管理」页 —— 只有在这里开关，Shizuku 才会把 App 登记进分发表 */
    private fun openShizukuAppManagement() {
        val i = Intent().setComponent(
            android.content.ComponentName(
                "moe.shizuku.privileged.api",
                "moe.shizuku.manager.management.ApplicationManagementActivity"
            )
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(i)
        } catch (t: Throwable) {
            // 退回到 Shizuku 主界面
            try {
                startActivity(packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api"))
            } catch (t2: Throwable) {
                toast("打不开 Shizuku")
            }
        }
    }
    /** 跳 Stellar 的「授权应用」页（它自己那份 询问/允许/拒绝 只能在那儿改） */
    private fun openStellarAuth(pkg: String? = null) {
        if (!pkgInstalled("roro.stellar.manager")) {
            toast("没装 Stellar")
            return
        }
        val i = Intent("roro.stellar.manager.intent.action.REQUEST_PERMISSION")
            .setPackage("roro.stellar.manager")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg != null) i.putExtra("moe.shizuku.privileged.api.intent.extra.PACKAGE_NAME", pkg)
        try {
            startActivity(i)
        } catch (t: Throwable) {
            // m5：专用 action 打不开（真机反馈「Stella 也是打不开授权页」）——退回 Stellar 主界面，人肉一步到位
            try {
                startActivity(packageManager.getLaunchIntentForPackage("roro.stellar.manager"))
                toast("已打开 Stellar——在「授权应用」里给光实验室选「允许」")
            } catch (t2: Throwable) {
                toast("打不开 Stellar 授权页")
            }
        }
    }

    /** 目标是不是 Shizuku / Stellar 服务端本身（给它授 API_V23 没有意义） */
    private fun isShizukuServer(pkg: String): Boolean = pkg in SHIZUKU_PKGS

    private fun doShizuku(e: AppEntry) {
        if (isShizukuServer(e.pkg)) {
            android.app.AlertDialog.Builder(this)
                .setTitle("这是服务端，不是客户端")
                .setMessage(
                    e.label + "（" + e.pkg + "）自己就是提供 shell 的那个服务端，它「声明」这个权限而不是「申请」它。\n\n" +
                            "所以给它授 moe.shizuku.manager.permission.API_V23：\n" +
                            "· 没有意义（它本来就有）\n" +
                            "· Android 会直接拒绝（has not requested permission）\n\n" +
                            "要授权的是**客户端应用** —— 像本应用、NekoType、Hail、AppManager 这种在清单里申请了 API_V23 的。"
                )
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        runBg {
            val sb = StringBuilder()

            // 1) 先扫这个应用自己的 ADB 激活脚本（/sdcard/Android/data/<pkg>/*.sh）
            val scan = Ops.run(this, "scan_pkg", e.pkg)
            if (!scan.ok) sb.append("R|sys|扫描脚本失败|skip|" + scan.out.take(80) + "\n")
            var best: String? = null
            var bestScore = 99
            for (line in scan.out.lineSequence()) {
                val t = line.trim()
                if (!t.startsWith("SCAN|")) continue
                val f = t.split("|")
                if (f.size < 3) continue
                val path = f[2]
                val name = path.substringAfterLast('/').lowercase()
                val sc = when {
                    name.contains("rish") -> -1
                    name.startsWith("up") -> 0
                    name.contains("adb") || name.contains("activ") || name.contains("init") -> 1
                    else -> -1
                }
                if (sc < 0) continue
                val cur = best
                if (cur == null || sc < bestScore || (sc == bestScore && path.length < cur.length)) {
                    best = path
                    bestScore = sc
                }
            }

            // 2) 它申请了哪些 ADB / Shizuku 权限
            val perms = try {
                packageManager.getPackageInfo(e.pkg, android.content.pm.PackageManager.GET_PERMISSIONS)
                    .requestedPermissions?.toList().orEmpty()
            } catch (t: Throwable) {
                emptyList()
            }
            val szp = perms.filter { it.contains("shizuku", true) }
            val adbPerms = ADB_LEVEL.filter { it in perms }

            // 只补「申请了但还没授予」的那几项 —— 这就是电脑 ADB 那条命令的等价物
            val missing = adbPerms.filter {
                packageManager.checkPermission(it, e.pkg) != android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            val targets = if (szp.isNotEmpty()) szp else missing
            // 状态快照：已经授权过的项也记一行，这样每次的报告项数固定，不会忽多忽少
            for (p in adbPerms) {
                if (p !in missing) sb.append("R|perm|" + p + "|ok|已有\n")
            }


            // 3) 有脚本先跑脚本（Scene 这类），再授权限
            val script = best
            if (script != null) sb.append(Ops.run(this, "run_script", e.pkg, script).out)
            for (p in targets) sb.append(Ops.run(this, "perm_grant", e.pkg, p).out)

            // 授权后重算，别用授权前的快照
            val stillMissing = adbPerms.filter {
                packageManager.checkPermission(it, e.pkg) != android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            val fixed = missing.size - stillMissing.count { it in missing }
            sb.append(
                "R|sys|ADB 级权限|" + (if (stillMissing.isEmpty()) "ok" else "skip") + "|申请 " +
                        adbPerms.size + " 项 · 本次补 " + fixed + " 项 · 仍缺 " + stillMissing.size + " 项\n"
            )
            for (op in arrayOf("GET_USAGE_STATS", "MANAGE_EXTERNAL_STORAGE", "SYSTEM_ALERT_WINDOW")) {
                sb.append(Ops.run(this, "appops", e.pkg, op).out)
            }
            // 黑阈有自己的启动器（/data/local/tmp/brevent.sh），不算「没有可用方式」
            val special = e.pkg == "me.piebridge.brevent"
            if (script == null && targets.isEmpty() && !special) {
                sb.append("R|sys|没有可用的授权方式|skip|它既没放激活脚本，也没申请 ADB / Shizuku 权限\n")
            }
            if (e.pkg == "me.piebridge.brevent") {
                sb.append(Ops.run(this, "brevent_up", e.pkg).out)
            }
            if (szp.isNotEmpty()) {
                Priv.dispatchPackageChanged(e.pkg)   // 尽力而为，不承诺效果
                if (pkgInstalled("roro.stellar.manager") && !pkgInstalled("moe.shizuku.privileged.api")) {
                    sb.append("R|sys|Stellar 那一层|skip|Stellar 的 询问/允许/拒绝 要在它的授权页点一次\n")
                } else {
                    sb.append("R|sys|Shizuku 分发|skip|权限已写；要让它真正把 binder 发给该应用，需在 Shizuku「应用管理」里勾一次（已帮你打开）\n")
                }
            }
            val label = "授权 · " + e.label + (if (script != null) "（" + script.substringAfterLast('/') + "）" else "")
            after(Priv.R(true, sb.toString(), Priv.Kind.NONE), label)
            if (szp.isNotEmpty()) {
                main.post {
                    if (pkgInstalled("roro.stellar.manager") && !pkgInstalled("moe.shizuku.privileged.api")) {
                        openStellarAuth(e.pkg)
                    } else if (pkgInstalled("moe.shizuku.privileged.api")) {
                        openShizukuAppManagement()
                    }
                }
            }
        }
    }
    private fun doAcc(e: AppEntry) {
        runBg {
            val t = Repo.describe(this, e.pkg)
            if (t == null || t.accessibility.isEmpty()) {
                main.post { toast(e.label + " 没有声明无障碍服务") }
                return@runBg
            }
            var last = Priv.R(false, "无服务", Priv.Kind.NONE)
            for (c in t.accessibility) last = Ops.run(this, "acc_on", e.pkg, c)
            after(last, "无障碍 · " + e.label)
            // m1⑤：写不进去时，引导用「无障碍管理器」补足（需求⑤）
            val failed = !last.ok || Ops.parse(last.out).any { it.state == St.FAIL }
            if (failed) {
                main.post { accFallback(e) }
            }
        }
    }

    /** m1⑤：无障碍写入失败 → 引导用无障碍管理器补足 */
    private fun accFallback(e: AppEntry) {
        android.app.AlertDialog.Builder(this)
            .setTitle("无障碍没写进去？")
            .setMessage(
                e.label + " 的无障碍服务没有写入成功——部分 ROM 不接受对无障碍服务列表的 shell 写入（需求④）。\n\n" +
                        "可以用「无障碍管理器」补足：它支持直接开关、锁定服务与保活（com.accessibilitymanager.pro），" +
                        "镜像在 adb 仓 mirror/accessibility-manager 分支。"
            )
            .setPositiveButton("打开无障碍管理器") { _, _ -> launchAccManager() }
            .setNegativeButton("知道了", null)
            .show()
    }

    private fun launchAccManager() {
        try {
            val i = packageManager.getLaunchIntentForPackage("com.accessibilitymanager.pro")
            if (i != null) {
                startActivity(i)
                return
            }
        } catch (t: Throwable) {
        }
        confirm("未安装「无障碍管理器」", "开源于 luqijun9/AccessibilityManager。现在去它的 GitHub 页面看看？", false) {
            openUrl("https://github.com/luqijun9/AccessibilityManager")
        }
    }


    /**
     * 冻结 / 解冻。冻结时先选「工作模式」，对应 Hail 的三种冻结方式：
     * disable-user（禁用，最通用）/ suspend（挂起，Android 12+）/ hide（隐藏）
     */
    /** 系统级冻结：直接调 PackageManager，不经过任何 shell；只有 priv-app 身份可用 */
    private fun sysFreeze(e: AppEntry, enable: Boolean) {
        runBg {
            val r = Priv.setEnabledPriv(this, e.pkg, enable)
            if (r == null) {
                main.post { showSysHint() }
                return@runBg
            }
            val label = (if (enable) "启用(系统级) · " else "禁用(系统级) · ") + e.label
            val out = "R|freeze|" + (if (enable) "系统级启用" else "系统级禁用") + "|" + (if (r.ok) "ok" else "fail") + "|" + (if (r.ok) "" else r.out) + "|"
            Log.add(label + " → " + (if (r.ok) "ok" else "fail"))
            main.post {
                report(label, Priv.R(r.ok, out, Priv.Kind.PRIVAPP))
                refreshChip()
            }
        }
    }

    private fun showSysHint() {
        android.app.AlertDialog.Builder(this)
            .setTitle("系统级冻结不可用")
            .setMessage(
                "本应用没有 CHANGE_COMPONENT_ENABLED_STATE 权限 —— 这个权限只发给系统应用。\n\n" +
                        "要用这一项，得把 APK 装进系统分区，例如 root / Magisk：\n" +
                        "/data/adb/modules/guanglab/system/priv-app/GuangLab/GuangLab.apk\n" +
                        "再在 /data/adb/modules/guanglab/system/etc/permissions/ 加一条 privapp 白名单，重启。\n\n" +
                        "不想动系统分区就走「Shizuku / Root · 禁用 / 挂起 / 隐藏」，效果一样。"
            )
            .setPositiveButton("知道了", null)
            .show()
    }
    private fun doFreeze(e: AppEntry, freeze: Boolean) {
        if (!freeze) {
            runBg { after(Ops.run(this, "unfreeze", e.pkg), "解冻 · " + e.label) }
            return
        }
        // 工作模式清单照 Hail（雹）的 WorkingMode：通道 × 方式
        val modes = arrayOf(
            "Shizuku · 禁用（pm disable-user）",
            "Shizuku · 挂起（pm suspend）",
            "Shizuku · 隐藏（pm hide）",
            "Shizuku · 强制停止",
            "Root · 禁用（pm disable-user）",
            "Root · 挂起（pm suspend）",
            "Root · 隐藏（pm hide）",
            "Root · 强制停止",
            "Dhizuku · 挂起（需安装 Dhizuku）",
            "Island/Insular · 挂起（需安装 Island）",
            "系统级 · 禁用（priv-app，无需通道）",
            "系统级 · 启用（priv-app）",
            "Device Owner · 挂起（需本应用为设备所有者）"
        )
        val acts = arrayOf("freeze", "suspend", "hide", "forcestop", "freeze", "suspend", "hide", "forcestop")
        android.app.AlertDialog.Builder(this)
            .setTitle("冻结方式 · " + e.label)
            .setItems(modes) { _, which ->
                when {
                    which < 8 -> {
                        val chan = if (which < 4) Priv.Kind.SHIZUKU else Priv.Kind.ROOT
                        danger("冻结 " + e.label, "工作模式：" + modes[which] + "\n应用会从桌面消失或无法启动，用「解冻」恢复。", false) {
                            runBg {
                                after(
                                    Ops.run(this, acts[which], e.pkg, "", chan),
                                    "冻结(" + modes[which].substringBefore("（") + ") · " + e.label
                                )
                            }
                        }
                    }
                    which == 8 -> sysFreeze(e, false)
                    which == 9 -> sysFreeze(e, true)
                    which == 10 -> toast("Dhizuku 未接入：需要安装 Dhizuku 并授权")
                    which == 11 -> toast("Island/Insular 未接入：需要安装 Island 并启用它的挂起权限")
                    else -> toast("Device Owner 未接入：需要把本应用设为设备所有者（dpm set-device-owner）")
                }
            }
            .show()
    }

    /** 从「已卸载」里挑一个装回来（Canta 的恢复） */
    private fun restorePick() {
        runBg {
            val all = Ops.listPackages(this, "listuninstalled")
            val installed = Repo.apps.map { it.pkg }.toSet()
            val un = all.filter { it !in installed }
            main.post {
                if (un.isEmpty()) {
                    toast("没有已卸载的应用")
                    return@post
                }
                android.app.AlertDialog.Builder(this)
                    .setTitle("恢复应用（共 " + un.size + " 个）")
                    .setItems(un.toTypedArray()) { _, i ->
                        val pkg = un[i]
                        runBg { after(Ops.run(this, "restore", pkg), "恢复 · " + pkg) }
                        uninstalledLoaded = false
                    }
                    .show()
            }
        }
    }

    /** 屏幕灰度：daltonizer 灰度模式，纯系统设置，不改屏幕亮度 */
    private fun grayDialog() {
        android.app.AlertDialog.Builder(this)
            .setTitle("屏幕灰度")
            .setItems(arrayOf("开启灰度", "关闭灰度（恢复彩色）")) { _, which ->
                runBg {
                    after(
                        Ops.run(this, if (which == 0) "gray_on" else "gray_off", "com.guang.lab"),
                        if (which == 0) "屏幕灰度 · 开" else "屏幕灰度 · 关"
                    )
                }
            }
            .show()
    }

    private fun doUninstall(e: AppEntry) {
        danger(
            "卸载 " + e.label,
            (if (e.system) "系统应用：pm uninstall --user 0，只对当前用户卸载，随时可用「恢复应用」装回。"
            else "第三方应用：pm uninstall --user 0 会真删 APK，无法恢复，请确认。"),
            true
        ) {
            runBg {
                after(Ops.run(this, "uninstall", e.pkg), "卸载 · " + e.label)
                uninstalled = emptyList()
                uninstalledLoaded = false
            }
        }
    }

    private fun danger(title: String, msg: String, warn: Boolean, body: () -> Unit) {
        if (Prefs.confirm(this)) confirm(title, msg, warn) { body() } else body()
    }

    private companion object {
        const val REQ_SHIZUKU = 4001
    }
}
