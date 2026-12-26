package com.guang.lab

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.graphics.drawable.Drawable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class AppEntry(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val enabled: Boolean,
    val uid: Int,
    /** m1②：新装应用置顶/排序用（ApplicationInfo.firstInstallTime，API 24+） */
    val firstInstallTime: Long = 0L
)

/** 目标应用的可写清单 */
data class Target(
    val pkg: String,
    val label: String,
    val perms: List<String>,
    val accessibility: List<String>,
    val listeners: List<String>,
    val admins: List<String>
)

object Repo {

    private val icons = ConcurrentHashMap<String, Drawable>()

    @Volatile var apps: List<AppEntry> = emptyList()
        private set
    @Volatile var loaded = false
        private set
    @Volatile var loading = false
        private set

    /** m1②：最后一次装载完成的时刻，用来判断快照是否“陈旧”到需要自动刷新 */
    @Volatile var loadedAt: Long = 0L
        private set

    private const val P_ACC = "android.permission.BIND_ACCESSIBILITY_SERVICE"
    private const val P_NL = "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
    private const val P_ADMIN = "android.permission.BIND_DEVICE_ADMIN"

    /** 非 dangerous、但 shell 有权授予的高价值权限 */
    private val SPECIAL = setOf(
        "android.permission.WRITE_SECURE_SETTINGS",
        "android.permission.PACKAGE_USAGE_STATS",
        "android.permission.READ_LOGS",
        "android.permission.DUMP",
        "android.permission.CHANGE_CONFIGURATION",
        "android.permission.BATTERY_STATS",
        "android.permission.SET_ANIMATION_SCALE",
        "android.permission.READ_PRECISE_PHONE_STATE"
    )

    fun load(ctx: Context) {
        loading = true
        val pm = ctx.packageManager
        val list = ArrayList<AppEntry>(256)
        try {
            // m1②：改用 getInstalledPackages——firstInstallTime 在 PackageInfo 上（ApplicationInfo 没有），
            //      一次调用同时拿到 flags 与安装时间，字段语义与上游 getInstalledApplications 版一致
            for (pi in pm.getInstalledPackages(0)) {
                val ai = pi.applicationInfo ?: continue
                if (ai.packageName == ctx.packageName) continue
                list.add(
                    AppEntry(
                        pkg = ai.packageName,
                        label = try {
                            pm.getApplicationLabel(ai).toString()
                        } catch (t: Throwable) {
                            ai.packageName
                        },
                        system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                        enabled = ai.enabled,
                        uid = ai.uid,
                        firstInstallTime = try {
                            pi.firstInstallTime
                        } catch (t: Throwable) {
                            0L
                        }
                    )
                )
            }
        } catch (t: Throwable) {
        }
        apps = list.sortedBy { sortKeyOf(it.label) }   // m3：拼音感知排序，与索引条一致
        loaded = true
        loadedAt = System.currentTimeMillis()   // m1②：记录快照时刻，供卡片打开时判断要不要自动刷新
        loading = false
    }

    fun find(ctx: Context, pkg: String): AppEntry? {
        apps.firstOrNull { it.pkg == pkg }?.let { return it }
        // 列表可能还没加载完，兜底现查
        val pm = ctx.packageManager
        return try {
            val ai = pm.getApplicationInfo(pkg, 0)
            AppEntry(pkg, pm.getApplicationLabel(ai).toString(), (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0, ai.enabled, ai.uid)
        } catch (t: Throwable) {
            null
        }
    }

    fun icon(ctx: Context, pkg: String): Drawable? {
        icons[pkg]?.let { return it }
        return try {
            ctx.packageManager.getApplicationIcon(pkg).also { icons[pkg] = it }
        } catch (t: Throwable) {
            null
        }
    }

    fun describe(ctx: Context, pkg: String): Target? {
        val pm = ctx.packageManager
        val pi = try {
            pm.getPackageInfo(
                pkg,
                PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS
            )
        } catch (t: Throwable) {
            return null
        }
        val perms = pi.requestedPermissions?.toList().orEmpty()
            .filter { grantable(pm, it) }
            .sorted()
        val services = pi.services?.toList().orEmpty()
        return Target(
            pkg = pkg,
            label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (t: Throwable) {
                pkg
            },
            perms = perms,
            accessibility = services.filter { it.permission == P_ACC }.mapNotNull { it.name },
            listeners = services.filter { it.permission == P_NL }.mapNotNull { it.name },
            admins = pi.receivers?.toList().orEmpty().filter { it.permission == P_ADMIN }.mapNotNull { it.name }
        )
    }

    /** 该应用声明过的全部权限 + 当前是否已授予 */
    fun permStates(ctx: Context, pkg: String): List<Pair<String, Boolean>> {
        val pm = ctx.packageManager
        val pi = try {
            pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        } catch (t: Throwable) {
            return emptyList()
        }
        return pi.requestedPermissions?.map { p ->
            p to (pm.checkPermission(p, pkg) == PackageManager.PERMISSION_GRANTED)
        }.orEmpty().sortedBy { it.first }
    }

    private fun grantable(pm: PackageManager, perm: String): Boolean {
        if (perm in SPECIAL) return true
        return try {
            val info = pm.getPermissionInfo(perm, 0)
            val base = info.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE
            val dev = info.protectionLevel and PermissionInfo.PROTECTION_FLAG_DEVELOPMENT != 0
            base == PermissionInfo.PROTECTION_DANGEROUS || dev
        } catch (t: Throwable) {
            false
        }
    }
}

object Log {
    private val buf = ArrayDeque<String>()
    /** m1③：带日期——持久化后跨重启的记录要能分清是哪天的 */
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    private const val MAX = 300

    /** m1③：持久化目标文件（files/log.txt）。init 之后 add 自动落盘，重启读回 */
    @Volatile private var file: java.io.File? = null
    private var writes = 0

    /** 必须在入口 Activity onCreate 里先调用一次（记录持久化 · 需求③） */
    fun init(ctx: Context) {
        if (file != null) return
        val f = java.io.File(ctx.filesDir, "log.txt")
        try {
            if (f.exists()) {
                val lines = f.readLines().filter { it.isNotBlank() }
                if (lines.size > MAX) f.writeText(lines.takeLast(MAX).joinToString("\n") + "\n")
                synchronized(buf) {
                    buf.clear()
                    f.readLines().filter { it.isNotBlank() }.takeLast(MAX).forEach { buf.addLast(it) }
                }
            }
        } catch (t: Throwable) {
        }
        file = f
    }

    fun add(s: String) {
        synchronized(buf) {
            val line = fmt.format(Date()) + "  " + if (s.length > 90) s.take(90) + "…" else s
            buf.addLast(line)
            while (buf.size > MAX) buf.removeFirst()
            try {
                file?.appendText(line + "\n")
                if (++writes % 100 == 0) trim()
            } catch (t: Throwable) {
            }
        }
    }

    fun all(): List<String> = synchronized(buf) { buf.toList() }

    fun clear() = synchronized(buf) {
        buf.clear()
        try {
            file?.delete()
        } catch (t: Throwable) {
        }
    }

    /** 文件超限时截断头部，保留最近 MAX 条 */
    private fun trim() {
        val f = file ?: return
        try {
            val lines = f.readLines().filter { it.isNotBlank() }
            if (lines.size > MAX + 50) f.writeText(lines.takeLast(MAX).joinToString("\n") + "\n")
        } catch (t: Throwable) {
        }
    }
}

/**
 * m10 · 崩溃/异常退出自证：
 *
 * 三个历史难题（m3 Conscrypt、m5 BufferOverflow、m9 授权后 3-4 秒退桌面）都因
 * “没有留密的栈”只能靠推理定位。本对象把每次未捕获异常（任何线程）同步落盘
 * files/crash_last.txt，下次启动时写进 Log（记录页可见）后删除。
 * 写文件必须在默认处理器继续杀进程之前完成，所以这里是同步 writeText。
 */
object CrashGuard {
    private const val FILE = "crash_last.txt"
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    private var installed = false

    /** 入口 Activity onCreate 里调一次：先回收上次崩溃报告，再装默认未捕获处理器 */
    fun install(ctx: Context) {
        if (installed) return
        try {
            installed = true
        } catch (t: Throwable) {
        }
        val f = java.io.File(ctx.filesDir, FILE)
        if (f.exists()) {
            try {
                val s = f.readText()
                if (s.isNotBlank()) {
                    Log.add("上次异常退出（回收的崩溃报告）：" + s.lineSequence().take(3).joinToString(" ⏎ ").take(200))
                }
            } catch (t: Throwable) {
            }
            try {
                f.delete()
            } catch (t: Throwable) {
            }
        }
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                f.writeText(
                    "thread=" + t.name + " at " + fmt.format(Date()) + "\n" +
                            android.util.Log.getStackTraceString(e).take(1400)
                )
            } catch (t2: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
    }
}

object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("guang", Context.MODE_PRIVATE)

    /** 0=自动 1=Shizuku 2=ADB 3=Root */
    fun chan(ctx: Context): Int = sp(ctx).getInt("chan", 0)
    fun setChan(ctx: Context, v: Int) = sp(ctx).edit().putInt("chan", v).apply()

    fun confirm(ctx: Context): Boolean = sp(ctx).getBoolean("confirm", true)
    fun setConfirm(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("confirm", v).apply()

    // ---------- v1.60：应用预设 · 无障碍静默授权 ----------

    /** 包名 → 无障碍服务类名 的映射（“;”分隔的 k=v 串） */
    fun a11yMap(ctx: Context): MutableMap<String, String> {
        val m = LinkedHashMap<String, String>()
        for (seg in sp(ctx).getString("a11ymap", "").orEmpty().split(";")) {
            val i = seg.indexOf('=')
            if (i > 0) m[seg.substring(0, i)] = seg.substring(i + 1)
        }
        return m
    }

    fun setA11yMap(ctx: Context, m: Map<String, String>) {
        sp(ctx).edit().putString("a11ymap", m.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
    }

    /** 监听服务总开关（开着才会对前台变化做静默授权） */
    fun a11yWatch(ctx: Context): Boolean = sp(ctx).getBoolean("a11ywatch", true)
    fun setA11yWatch(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("a11ywatch", v).apply()

    /** 语言：0=跟随系统 1=简体 2=繁體 3=English */
    fun lang(ctx: Context): Int = sp(ctx).getInt("lang", 0)
    fun setLang(ctx: Context, v: Int) = sp(ctx).edit().putInt("lang", v).apply()

    /** m3：字母索引字号（sp，7..30；设置页拨块 / 索引条长按可调） */
    fun idxSize(ctx: Context): Int = sp(ctx).getInt("idxsize", 11)
    fun setIdxSize(ctx: Context, v: Int) = sp(ctx).edit().putInt("idxsize", v.coerceIn(7, 30)).apply()

    // ---------- m6：索引自适应 ----------

    /**
     * m5 的「idx_off 平移量」已随 m6 自适应一并删除：
     * 字号渲染 = 用户偏好与「父容器放得下」取小，字母永远全部可见，不存在需要拨回屏内的超出部分。
     */

    // ---------- m1：新键 ----------

    /** ② 搜索历史（\u0001 分隔，最多 15 条） */
    fun searchHistory(ctx: Context): List<String> =
        sp(ctx).getString("search_hist", "").orEmpty().split('\u0001').filter { it.isNotBlank() }

    fun addSearch(ctx: Context, q: String) {
        val q0 = q.trim()
        if (q0.isEmpty()) return
        val l = searchHistory(ctx).toMutableList()
        l.removeAll { it.equals(q0, true) }
        l.add(0, q0)
        while (l.size > 15) l.removeAt(l.size - 1)
        sp(ctx).edit().putString("search_hist", l.joinToString("\u0001")).apply()
    }

    fun clearSearch(ctx: Context) = sp(ctx).edit().putString("search_hist", "").apply()

    /** ② 应用页排序：默认按名称，可切「最近安装优先」 */
    fun appsRecentFirst(ctx: Context): Boolean = sp(ctx).getBoolean("apps_recent", false)
    fun setAppsRecentFirst(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("apps_recent", v).apply()

    /** ② 选应用弹窗排序：卡片默认「最近安装优先」（最新装的应用置顶显示） */
    fun pickRecentFirst(ctx: Context): Boolean = sp(ctx).getBoolean("pick_recent", true)
    fun setPickRecentFirst(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("pick_recent", v).apply()

    /** ① 强停自动化两个勾选：单个 / 批次 */
    fun fsAutoSingle(ctx: Context): Boolean = sp(ctx).getBoolean("fs_auto_single", false)
    fun setFsAutoSingle(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("fs_auto_single", v).apply()

    fun fsAutoBatch(ctx: Context): Boolean = sp(ctx).getBoolean("fs_auto_batch", false)
    fun setFsAutoBatch(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("fs_auto_batch", v).apply()

    /** ① 新装水位基线：只处理 firstInstallTime 大于它的应用；首次调用只立基线 */
    fun fsBaseline(ctx: Context): Long = sp(ctx).getLong("fs_baseline", 0L)
    fun setFsBaseline(ctx: Context, v: Long) = sp(ctx).edit().putLong("fs_baseline", v).apply()

    // ---------- m2：新装应用自动授权（用户需求：单个/批次） ----------

    fun auAutoSingle(ctx: Context): Boolean = sp(ctx).getBoolean("au_auto_single", false)
    fun setAuAutoSingle(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("au_auto_single", v).apply()

    fun auAutoBatch(ctx: Context): Boolean = sp(ctx).getBoolean("au_auto_batch", false)
    fun setAuAutoBatch(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("au_auto_batch", v).apply()

    /** 自动授权与强停的水位线各用各的，互不干扰 */
    fun auBaseline(ctx: Context): Long = sp(ctx).getLong("au_baseline", 0L)
    fun setAuBaseline(ctx: Context, v: Long) = sp(ctx).edit().putLong("au_baseline", v).apply()

    // ---------- m4：轮椅模式 / 保活 ----------

    /** 轮椅模式武装截止时刻（毫秒）；过期自动解除 */
    fun wheelUntil(ctx: Context): Long = sp(ctx).getLong("wheel_until", 0L)
    fun setWheelUntil(ctx: Context, v: Long) = sp(ctx).edit().putLong("wheel_until", v).apply()

    /** 保活总开关（默认开：双前台互拉 + 开机/心跳兜底，通知静默） */
    fun keepOn(ctx: Context): Boolean = sp(ctx).getBoolean("keep_on", true)
    fun setKeepOn(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("keep_on", v).apply()

    /** 心跳间隔（分钟） */
    fun keepMin(ctx: Context): Int = sp(ctx).getInt("keep_min", 15)
    fun setKeepMin(ctx: Context, v: Int) = sp(ctx).edit().putInt("keep_min", v).apply()
}
