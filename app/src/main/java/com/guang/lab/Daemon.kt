package com.guang.lab

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * 电脑 ADB 守护进程（上游 v1.39 通道，v1.42 脚本重做版）：
 *
 * 手机没有无线调试（Android 10 及以下）、没 root 时——电脑 USB 连一根线，
 * `adb shell sh .../start.sh` 用 app_process 把本 APK 里的 DaemonMain 跑成
 * 一个 uid=2000(shell) 身份的常驻进程，监听 127.0.0.1:4790x。
 * 之后所有一键操作都走这条本地 socket 通道（见 ShellDaemon）。
 */
object DaemonMain {

    private const val BASE_PORT = 47901

    @JvmStatic
    fun main(args: Array<String>) {
        val portFile = args.firstOrNull()
        var port = BASE_PORT
        var server: ServerSocket? = null
        // 47901..47910 里挑一个能绑的（重启残留 / 多开都能活）
        while (port < 47910) {
            try {
                server = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
                break
            } catch (t: Throwable) {
                port++
            }
        }
        val ss = server ?: return
        if (portFile != null) {
            try {
                File(portFile).writeText(port.toString())
            } catch (t: Throwable) {
            }
        }
        while (true) {
            try {
                val c = ss.accept()
                thread { serve(c) }
            } catch (t: Throwable) {
                return
            }
        }
    }

    /** 协议：[int len][script bytes] → [int exit][int outLen][out bytes] */
    private fun serve(c: Socket) {
        try {
            c.soTimeout = 120_000
            val di = DataInputStream(c.getInputStream())
            val dos = DataOutputStream(c.getOutputStream())
            val len = di.readInt()
            if (len <= 0 || len > 1_048_576) {
                c.close()
                return
            }
            val buf = ByteArray(len)
            di.readFully(buf)
            val p = ProcessBuilder("/system/bin/sh", "-c", String(buf, Charsets.UTF_8))
                .redirectErrorStream(true)
                .start()
            val out = p.inputStream.readBytes()
            dos.writeInt(p.waitFor())
            dos.writeInt(out.size)
            dos.write(out)
            dos.flush()
            c.close()
        } catch (t: Throwable) {
            try {
                c.close()
            } catch (t2: Throwable) {
            }
        }
    }
}

/** App 侧的守护进程客户端：找端口（先读缓存文件，再 47901..47904 兜底探测）+ 本地 socket 执行 */
object ShellDaemon {

    private const val BASE_PORT = 47901

    @Volatile private var cachedPort = 0
    @Volatile private var cachedAt = 0L
    @Volatile private var lastKnown = false

    /** 上次探活的结论（不真连，给 status() 亮灯用） */
    fun cached(): Boolean = lastKnown

    /** 后台线程里真探一次端口 */
    fun refresh(ctx: Context): Boolean {
        val ok = port(ctx) != null
        lastKnown = ok
        return ok
    }

    fun available(): Boolean = port(null) != null
    fun available(ctx: Context): Boolean = port(ctx) != null

    fun exec(script: String, timeoutMs: Long = 60_000): String? = run(null, script, timeoutMs)
    fun exec(ctx: Context, script: String, timeoutMs: Long = 60_000): String? = run(ctx, script, timeoutMs)

    private fun run(ctx: Context?, script: String, timeoutMs: Long): String? {
        val p = port(ctx) ?: return null
        return try {
            val s = Socket()
            s.connect(InetSocketAddress("127.0.0.1", p), 600)
            s.soTimeout = timeoutMs.toInt()
            val b = script.toByteArray(Charsets.UTF_8)
            val dos = DataOutputStream(s.getOutputStream())
            dos.writeInt(b.size)
            dos.write(b)
            dos.flush()
            val di = DataInputStream(s.getInputStream())
            val exit = di.readInt()
            var n = di.readInt()
            if (n < 0 || n >= 1_048_577) n = 0
            val out = ByteArray(n)
            if (n != 0) di.readFully(out)
            s.close()
            val str = String(out, Charsets.UTF_8)
            android.util.Log.i("GuangLab", "exec via Daemon port=$p len=${str.length} head=${str.lineSequence().firstOrNull().orEmpty().take(100)}")
            if (exit != 0 && str.isEmpty()) "exit=$exit" else str
        } catch (t: Throwable) {
            null
        }
    }

    /** 端口缓存 10 秒；port 文件优先，没文件就 47901..47904 一个个试 */
    private fun port(ctx: Context?): Int? {
        val now = System.currentTimeMillis()
        if (cachedPort != 0 && now - cachedAt < 10_000) return cachedPort
        val f = (ctx?.getExternalFilesDir(null))?.let { File(it, "port") }
        if (f != null && f.exists()) {
            val v = try {
                f.readText().trim().toInt()
            } catch (t: Throwable) {
                0
            }
            if (v > 0 && canProbe(v)) {
                cachedPort = v
                cachedAt = now
                return v
            }
        }
        for (p in BASE_PORT until 47905) {
            if (canProbe(p)) {
                cachedPort = p
                cachedAt = now
                return p
            }
        }
        return null
    }

    private fun canProbe(p: Int): Boolean = try {
        val s = Socket()
        s.connect(InetSocketAddress("127.0.0.1", p), 150)
        s.close()
        true
    } catch (t: Throwable) {
        false
    }

    /** v1.42 版启动脚本：pm path 解析真实 APK、--nice-name=guang-daemon、日志统一 */
    fun writeStartScript(ctx: Context): String? {
        return try {
            val dir = ctx.getExternalFilesDir(null) ?: return null
            val portPath = File(dir, "port").absolutePath
            val f = File(dir, "start.sh")
            // 原始字符串里 $ 是模板符：用 @X@ 占位再替换成 shell 变量
            val d = "${'$'}"
            f.writeText(
                """
                #!/system/bin/sh
                # 光 · 实验室 守护进程启动脚本
                # 用法（电脑 USB + adb，跑这一行即可）：
                #   adb shell sh ${f.absolutePath}
                PKG=com.guang.lab
                LOG=/data/local/tmp/guang-daemon.log
                APK=$($d(pm path "@PKG@" 2>/dev/null | sed -n 's/^package://p' | head -n 1))
                if [ -z "@APK@" ] || [ ! -f "@APK@" ]; then
                  echo "guang-daemon: cannot resolve apk of @PKG@" >> "@LOG@"
                  exit 1
                fi
                echo "guang-daemon: apk=@APK@" >> "@LOG@"
                CLASSPATH="@APK@" exec /system/bin/app_process /system/bin \
                  --nice-name=guang-daemon com.guang.lab.DaemonMain "$portPath" 2>>"@LOG@"
                """.trimIndent()
                    .replace("@PKG@", d + "PKG")
                    .replace("@APK@", d + "APK")
                    .replace("@LOG@", d + "LOG")
                    .replace("@PORT@", d + "PORT") + "\n"
            )
            f.setReadable(true, false)
            f.absolutePath
        } catch (t: Throwable) {
            null
        }
    }

    fun scriptPath(ctx: Context): String =
        (ctx.getExternalFilesDir(null) ?: File("/sdcard")).absolutePath + "/start.sh"
}
