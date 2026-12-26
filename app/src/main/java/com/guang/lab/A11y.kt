package com.guang.lab

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.content.Intent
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

    /** 经当前通道把本应用的监听服务打开（后台线程跑 shell）。
     *  m10 删除：给自己 settings put enabled_accessibility_services 会触发 HyperOS
     *  「应用擅自启用自身无障碍」拦杀（授权后 3-4 秒整应用退回桌面的主因）。
     *  自家监听只能手动开一次（系统记住后终身有效）；给「别的应用」写无障碍
     *  （GuangA11yService.onAccessibilityEvent → Ops.run(acc_on, 别包, 类)）不受影响，保留。 */

    fun selfName(ctx: Context): String = ctx.packageName + "/" + WATCHER

    fun isWatcherOn(ctx: Context): Boolean = try {
        val s = Settings.Secure.getString(ctx.contentResolver, "enabled_accessibility_services") ?: ""
        s.contains(selfName(ctx))
    } catch (t: Throwable) {
        false
    }
}

/**
 * m4 起 · 轮椅模式（配对辅助），m8 按 ShizukuX 的 AdbPairingAccessibilityService 架构重做：
 *
 * 之前的思路（m6/m7）是「无障碍自己滚屏找行」——真机上无障碍一滚一整页，要么滚过头
 * 落到「已配对设备」段，要么行始终不在视野里「找不到无线调试」。ShizukuX 从头到尾
 * 不滚一行屏：第一击就是带 `:settings:fragment_args_key=toggle_adb_wireless` 的开发者
 * 选项 intent——设置应用自己滚到「无线调试」行并高亮（设置搜索跳转同款机制，全 ROM
 * 通用，HyperOS 实测可用）。无障碍只做三件事：
 *   · 点行 / 保开关 / 点「使用配对码配对设备」——一次性点击标志，点过不重点，
 *     事后验证失败才自动作废标志重试（ShizukuX one-shot + verification 同款）；
 *   · 读弹窗里的 6 位码与配对端口——弹码可能一个无障碍事件都不发（HyperOS / Android 17 同款坑），
 *     所以事件停了码还没读到，就每 400ms 持续补扫活动窗口（ShizukuX readAgain 同款）；
 *     m9 起配对端口也从弹窗里读（码后那对 IP:端口优先）——无线调试每次重开端口都变，
 *     mDNS 会把旧端口交出来，连错端点就是 BufferOverflowException（ShizukuX 候选择优同款）；
 *   · 配对成功 → 自动返回光实验室（m9，ShizukuX 同款拉回主页）+ 本体自预设（SelfPreset）。
 *
 * 第一击：点「🦼 轮椅模式」——武装 120 秒，自动跳开发者选项（设置自己滚到无线调试行）；
 * 第二击（备用）：万一自动链卡住，你在系统里手动点「使用配对码配对设备」，码照样自动读、自动配。
 *
 * m10：每一步的点击都带坐标手势兜底（ACTION_CLICK 不接就 dispatchGesture 点屏幕坐标），
 * 页识别补全「开关关着的详情页」，代开开关后 6 秒内自动点系统确认框——真机三连
 * 「停在入口光标闪动处」「手动点进去没连上就返回」一并根治。
 *
 * 这也是「Shizuku ↔ 无障碍」回环的右半边：
 * 无障碍辅助拿到 ADB 通道 → 通道静默开无障碍（应用预设）→ 循环成立。
 */
object Wheel {

    private const val WINDOW_MS = 120_000L

    // ---------- m8：状态机（一次性点击 + 事后验证 + 有界重试；事件流只推进状态，不再节流重打） ----------

    /** 配对流程进行中（读到码后置位，防止 burst 与事件双路重入） */
    @Volatile
    private var busy = false

    /** 已点开发者选项页「无线调试」行（验证没进详情页才允许重试）。
     *  m10：上限 3→6——ACTION_CLICK 无效时第 2 次起升级坐标手势点击，深链高亮行必中 */
    @Volatile private var rowClicked = false
    private var rowTries = 0
    private const val ROW_MAX = 6

    /** 已点详情页总开关（验证没开上才允许重试）。m10：上限 3→5 */
    @Volatile private var switchClicked = false
    private var switchTries = 0
    private var lastSwitchAt = 0L
    private const val SWITCH_MAX = 5

    /** 已点「使用配对码配对设备」（弹窗 8 秒没出码才允许重点）。m10：上限 2→4 */
    @Volatile private var pairClicked = false
    private var pairTries = 0
    private const val PAIR_MAX = 4

    /** 验证代数：新调度的验证自动作废旧的（ShizukuX timeoutGeneration 同款） */
    @Volatile private var verifyGen = 0

    /** 补扫 burst 代数：每个新事件重开一轮，旧轮自动作废 */
    @Volatile private var burstGen = 0
    @Volatile private var svcRef: AccessibilityService? = null

    // 兜底滚动（仅开发者选项页，fragment_args_key 失效的 ROM 才用得上）：5 屏一轮回（3 前 2 后）来回找行
    private var lastScrollAt = 0L
    private var scrolls = 0

    // 页识别关键词——详情页三件套：配对码入口 / IP 地址 / 已配对设备
    private val PAIR_ENTRY_KEYS = listOf("使用配对码", "配对码配对", "通过配对码", "pairing code", "Pair with code")
    private val DETAIL_KEYS = PAIR_ENTRY_KEYS + listOf("IP 地址", "IP address", "已配对设备", "Paired device")
    private val DEV_KEYS = listOf("开发者选项", "Developer options", "USB 调试", "USB debugging")
    private val WD_KEYS = listOf("无线调试", "Wireless debugging")

    // m10：列表页与详情页的分界——两词都在=开发者选项列表页，只有前者=无线调试详情页
    private val USB_KEYS = listOf("USB 调试", "USB debugging")

    // m10：代开开关后 HyperOS 可能弹「允许无线调试？」系统确认框——只在这一时间窗内找这些按钮
    private val CONFIRM_KEYS = listOf("允许", "确定", "开启", "Allow", "OK", "Turn on")

    fun arm(ctx: Context) {
        busy = false
        rowClicked = false; rowTries = 0
        switchClicked = false; switchTries = 0; lastSwitchAt = 0L
        pairClicked = false; pairTries = 0
        lastScrollAt = 0L; scrolls = 0
        verifyGen++
        burstGen++
        Prefs.setWheelUntil(ctx, System.currentTimeMillis() + WINDOW_MS)
    }

    fun armed(ctx: Context): Boolean = Prefs.wheelUntil(ctx) > System.currentTimeMillis()

    fun disarm(ctx: Context) {
        Prefs.setWheelUntil(ctx, 0L)
        verifyGen++
        burstGen++
    }

    /**
     * com.android.settings 的窗口事件到了。能走几步走几步（点行 → 保开关 → 点配对码入口 → 读码），
     * 每一步都是「一次性点击 + 事后验证」：验证失败自动作废标志，由下一帧（事件或补扫 burst）重试。
     * 必须在 armed 状态才会动手；120 秒内收敛，超时自然解除。
     */
    fun onSettings(svc: AccessibilityService, event: AccessibilityEvent) {
        svcRef = svc
        if (busy) return
        val root = try {
            svc.rootInActiveWindow
        } catch (t: Throwable) {
            null
        } ?: return
        try {
            if (process(svc, root)) return
        } catch (t: Throwable) {
        }
        // 事件停了码还没读到（弹码可能一个事件都不发）→ 持续补扫；补扫同时兼作卡住重试的驱动
        kickBurst()
    }

    /** 处理一帧设置窗口树；返回 true = 已读到码、配对流程已接管 */
    @Synchronized
    private fun process(svc: AccessibilityService, root: AccessibilityNodeInfo): Boolean {
        // 1) 配对码弹窗：全树收文本，找「去掉空格后恰 6 位数字」的那个节点；
        //    同时收集弹窗里的 IP:端口候选，按 ShizukuX 择优规则送进 Adb.pair 直连（不再依赖 mDNS）
        val texts = ArrayList<CharSequence>()
        walk(root, texts, 0)
        var code: String? = null
        var codeIdx = -1
        val portCands = ArrayList<Pair<Int, Int>>()   // (端口, 文本序)
        for ((i, t) in texts.withIndex()) {
            if (code == null) {
                val c = codeOf(t)
                if (c != null) {
                    code = c
                    codeIdx = i
                }
            }
            for (m in ipPortRegex.findAll(t)) {
                val p = m.groupValues[1].toIntOrNull() ?: continue
                if (p in 1..65535) portCands.add(p to i)
            }
        }
        if (code != null) {
            var portHint = 0
            if (portCands.isNotEmpty()) {
                portHint = (portCands.firstOrNull { it.second > codeIdx } ?: portCands.last()).first
            }
            busy = true
            disarm(svc)
            Log.add("轮椅模式：读到配对码" + (if (portHint > 0) "（弹窗端口 $portHint）" else "") + "，自动配对中…")
            val ctx = svc.applicationContext
            val pairCode = code!!
            Thread {
                val msg = Adb.pair(ctx, pairCode, portHint)
                Log.add("轮椅配对：$msg")
                if (Adb.connected) {
                    PairNotify.show(ctx, "配对成功", "两击完成 · 已连接 adbd（无线 ADB 通道可用）")
                    SelfPreset.run(ctx)   // m9：本体自预设——通道活了顺手把自己的权限配齐
                    // m9：配对成功自动返回光实验室（ShizukuX 同款：拉回主页）
                    try {
                        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                        i?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        if (i != null) ctx.startActivity(i)
                    } catch (t: Throwable) {
                    }
                } else {
                    PairNotify.show(ctx, "配对失败", msg)
                }
                busy = false
            }.start()
            return true
        }

        // 2) 页识别（m7 + m10 补全）：详情页认 IP 地址/配对码入口/已配对设备；
        //    开发者选项页认标题与「USB 调试」。m10 补关键判据——无线调试开关 OFF 时
        //    详情页只有总开关一个可见项（配对入口/IP/已配对全部隐藏），原判据一个都命中不了，
        //    轮椅就在详情页干等死锁（真机「手动点进去没连上就返回」的根因）：
        //    「有无线调试字样且无 USB 调试字样」也是详情页（列表页两词都有，详情页只有前者）。
        val isDetail = hasText(root, DETAIL_KEYS) ||
                (hasText(root, WD_KEYS) && !hasText(root, USB_KEYS))
        val isDev = !isDetail && hasText(root, DEV_KEYS)

        // 3) 无线调试详情页：先保总开关 ON，再点「使用配对码配对设备」（全是一次性点击 + 验证）。
        //    m6/m7 教训：详情页上绝不滚动（一滚就滑过配对码入口、落进已配对列表）
        if (isDetail) {
            // m10：代开开关后的 6 秒内树里出现「允许/确定/开启」按钮 → 替用户点确认
            // （HyperOS 开无线调试可能弹系统确认框，没人点它开关就开不上，链断在这里）
            if (switchTries > 0 && System.currentTimeMillis() - lastSwitchAt < 6_000) {
                val okBtn = findRow(root, CONFIRM_KEYS)
                if (okBtn != null) {
                    clickNode(svc, okBtn)
                    Log.add("轮椅模式：已代点系统确认「" + (okBtn.text ?: okBtn.contentDescription ?: "允许") + "」")
                    return false
                }
            }
            val sw = findSwitch(root)
            if (sw != null) {
                val on = try {
                    sw.isChecked
                } catch (t: Throwable) {
                    false
                }
                if (on) {
                    clickPairEntry(svc, root)
                } else if (!switchClicked && switchTries < SWITCH_MAX) {
                    switchClicked = true
                    switchTries++
                    lastSwitchAt = System.currentTimeMillis()
                    clickNode(svc, sw)
                    Log.add("轮椅模式：已代开「无线调试」总开关（第 $switchTries 次）")
                    verify(2_500) { if (switchTries < SWITCH_MAX) switchClicked = false }   // 没开上 → 允许重试
                }
                return false
            }
            // 总开关没找到但配对码入口在（个别 ROM 布局）→ 直接点入口
            clickPairEntry(svc, root)
            return false
        }

        // 4) 开发者选项页：代点「无线调试」行进详情页（fragment_args_key 已让设置自己滚到并高亮该行）。
        //    m10：ACTION_CLICK 无效（HyperOS 高亮行点击容器不响应无障碍点击）时
        //    clickNode 自动降级坐标手势点击——真机「停在入口光标闪动处」的根因
        if (isDev) {
            if (!rowClicked && rowTries < ROW_MAX) {
                val node = findRow(root, WD_KEYS)
                if (node != null) {
                    rowClicked = true
                    rowTries++
                    clickNode(svc, node)
                    Log.add("轮椅模式：已代点「无线调试」进入开关页（第 $rowTries 次" + (if (rowTries > 1) "，坐标点击" else "") + "）")
                    verify(2_500) { if (rowTries < ROW_MAX) rowClicked = false }   // 没进详情页 → 允许重试
                    return false
                }
            }
            // 兜底：行确实不在视野（fragment_args_key 失效的 ROM 才会走到）→ 有界滚动来回找；
            // 2 秒一屏、最多 12 屏，5 屏一轮回（3 前 2 后）——不再一路 FORWARD 冲到底
            val now = System.currentTimeMillis()
            if (rowTries < ROW_MAX && scrolls < 12 && now - lastScrollAt > 2_000) {
                val sc = findScrollable(root) ?: return false
                lastScrollAt = now
                scrolls++
                val fwd = (scrolls - 1) % 5 < 3
                sc.performAction(
                    if (fwd) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                )
                Log.add("轮椅模式：兜底滚动找「无线调试」行（第 $scrolls 屏，无高亮定位的 ROM 才会走到）")
            }
            return false
        }

        // 5) 既不是开发者选项页也不是详情页（设置首页等）：等 fragment_args_key 落页 / 用户自己走到位
        return false
    }

    /** 点「使用配对码配对设备」：一次性点击 + 8 秒验证（弹窗没出码 → 作废标志允许重点） */
    @Synchronized
    private fun clickPairEntry(svc: AccessibilityService, root: AccessibilityNodeInfo) {
        if (pairClicked || pairTries >= PAIR_MAX) return
        val node = findRow(root, PAIR_ENTRY_KEYS) ?: return
        pairClicked = true
        pairTries++
        clickNode(svc, node)
        Log.add("轮椅模式：已代点「使用配对码配对设备」（第 $pairTries 次）")
        verify(8_000) {
            if (!busy && pairTries < PAIR_MAX) {
                pairClicked = false
                Log.add("轮椅模式：配对码弹窗未出现，准备重点")
            }
        }
    }

    /**
     * m10：统一点击——先 ACTION_CLICK，节点不接（返回 false）就降级坐标手势点击
     * （dispatchGesture 点节点屏幕中心，物理点击必中）。HyperOS 开发者选项页的
     * 深链高亮行、部分不可点击容器里的行，ACTION_CLICK 常常无效——m8 及之前轮椅
     * 点三下没反应就永远干等（真机「停在入口光标闪动处」），就是它。手势只在设置窗口树内执行，不会误触其它应用。
     */
    private fun clickNode(svc: AccessibilityService, node: AccessibilityNodeInfo?): Boolean {
        val n = node ?: return false
        val ok = try {
            n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } catch (t: Throwable) {
            false
        }
        return ok || tapNode(svc, n)
    }

    /** m10：坐标手势点击（点节点屏幕中心，短按 48ms） */
    private fun tapNode(svc: AccessibilityService, node: AccessibilityNodeInfo?): Boolean {
        val n = node ?: return false
        return try {
            val r = Rect()
            n.getBoundsInScreen(r)
            if (r.isEmpty) return false
            val p = Path()
            p.moveTo(r.exactCenterX(), r.exactCenterY())
            val g = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(p, 0, 48))
                .build()
            svc.dispatchGesture(g, null, null)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** 延时验证：新调度的验证自动作废旧的（ShizukuX timeoutGeneration 同款） */
    private fun verify(ms: Long, block: () -> Unit) {
        val g = ++verifyGen
        Thread {
            try {
                Thread.sleep(ms)
            } catch (t: Throwable) {
                return@Thread
            }
            if (g != verifyGen) return@Thread
            try {
                block()
            } catch (t: Throwable) {
            }
        }.apply { isDaemon = true }.start()
    }

    /**
     * 补扫 burst（ShizukuX readAgain 同款）：事件流停了码还没读到，每 400ms 重读活动窗口，
     * 一轮最多 12 秒（新事件会重开一轮）。弹码在 HyperOS / Android 17 上一个事件都不发，
     * 没有补扫就读不到码；每帧都会重新推进状态机，卡住的步骤也因此自动重试。
     * 只在设置应用的窗口里动手，不碰其它应用。
     */
    private fun kickBurst() {
        val g = ++burstGen
        Thread {
            var n = 0
            while (n++ < 30) {
                try {
                    Thread.sleep(400)
                } catch (t: Throwable) {
                    return@Thread
                }
                if (g != burstGen) return@Thread
                val svc = svcRef ?: return@Thread
                if (busy || !armed(svc)) return@Thread
                val root = try {
                    svc.rootInActiveWindow
                } catch (t: Throwable) {
                    null
                } ?: continue
                val pkg = try {
                    root.packageName?.toString()
                } catch (t: Throwable) {
                    null
                } ?: continue
                if (!pkg.contains("settings", true)) continue
                try {
                    if (process(svc, root)) return@Thread
                } catch (t: Throwable) {
                }
            }
        }.apply { isDaemon = true }.start()
    }

    /**
     * "123 456"/"123456"/"配对码：123456" 都认（ShizukuX passwordRegex 同思路：文本里找 6 位数字）；
     * 带 (?<!\d)(?!\d) 数字边界——端口（5 位）、IP、时间戳等长数字串内部的一 6 位不会误中；
     * 含汉字/字母而不含 6 位数字的一律不算。
     */
    private val codeRegex = Regex("(?<!\\d)\\d{6}(?!\\d)")

    /**
     * m9：弹窗里的 IP:端口候选（ShizukuX ipPortRegex 同思路）；
     * 择优规则也同款——HyperOS 弹窗与页面共用一个窗口，树里有两对 IP:端口
     * （页面自己的连接地址 + 弹窗的配对地址），优先取「6 位码之后出现的那对」
     * （弹窗把地址印在码下方），平手取最后一对（弹窗后渲染）。
     */
    private val ipPortRegex = Regex("(?:\\d{1,3}\\.){3}\\d{1,3}:(\\d{2,5})")

    private fun codeOf(cs: CharSequence?): String? {
        if (cs.isNullOrEmpty()) return null
        val t = cs.toString().replace(" ", "").replace("\u00A0", "").replace("-", "")
        return codeRegex.find(t)?.value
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

    // ---------- 节点匹配（设置页的行 = 文字子节点 + 可点击容器父行） ----------

    /** 树上有没有这些字（页识别用） */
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
     * 代点目标的行——先命中文字，再向上爬最近的可点击祖先（≤6 层）。
     * 设置页文字在子 TextView、点击容器在父行（m6「文字+可点击同节点」的假设真机永不成立）。
     * 爬不到可点击的返回文字节点本身（performAction 不成也无妨，验证后帧会重试）。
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
     * m8：总开关——ShizukuX findWirelessSwitch 同款结构：全树收集 Switch 类节点
     * （android.widget.Switch / SwitchCompat / ROM 变体一网打尽），从开关向上爬 ≤4 层，
     * 行文字或开关自身 contentDescription 带「无线/Wireless」的优先；整页只有一个 Switch
     * 时直接认（无线调试详情页独苗就是总开关）。m7 的「文字节点行子树浅搜」在 HyperOS
     * 布局上不稳（开关在行容器外层），弃用。只在详情页调用，绝不误开开发者选项页的 USB 调试。
     */
    private fun findSwitch(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val switches = ArrayList<AccessibilityNodeInfo>()
        collectSwitch(root, switches, 0)
        if (switches.isEmpty()) return null
        for (sw in switches) {
            var cur: AccessibilityNodeInfo? = sw
            var up = 0
            while (cur != null && up < 4) {
                val txt = ((cur.text?.toString()) ?: "") + " " + ((cur.contentDescription?.toString()) ?: "")
                if (txt.contains("无线", true) || txt.contains("Wireless", true)) return sw
                cur = try {
                    cur.parent
                } catch (t: Throwable) {
                    null
                }
                up++
            }
        }
        return if (switches.size == 1) switches[0] else null
    }

    /** 收集 Switch 类节点（类名含 Switch 即认，大小写不敏感） */
    private fun collectSwitch(n: AccessibilityNodeInfo?, out: ArrayList<AccessibilityNodeInfo>, depth: Int) {
        if (n == null || depth > 22 || out.size > 12) return
        val cls = try {
            n.className?.toString() ?: ""
        } catch (t: Throwable) {
            ""
        }
        if (cls.contains("Switch", true)) out.add(n)
        for (i in 0 until n.childCount) {
            try {
                collectSwitch(n.getChild(i), out, depth + 1)
            } catch (t: Throwable) {
            }
        }
    }

    /** 找可滚动容器（开发者选项页 RecyclerView），仅供第 4 步兜底滚动 */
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
