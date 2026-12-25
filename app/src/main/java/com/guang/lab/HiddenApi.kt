package com.guang.lab

import android.os.Build
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * m5：隐藏 API 解封。
 *
 * 根因：libadb-android 的无线调试配对是「SPAKE2 over TLS」，配对指纹要用平台隐藏接口
 * com.android.org.conscrypt.Conscrypt.exportKeyingMaterial(...) 从 TLS 通道里导 keying material；
 * com.android.org.conscrypt.* 整域位于隐藏 API 黑名单（unsupported），
 * targetSdk >= 28 的普通应用反射查找会直接抛
 * NoSuchMethodException —— 即真机上「轮椅配对：配对异常：java.lang.NoSuchMethodException:
 * com.android.org.conscrypt.Conscrypt.exportKeyin…」。
 *
 * 为什么 ShizukuX 轮椅模式没事：它是 LSPosed 模块，跑在宿主（系统）进程上下文里，
 * 不受隐藏 API 限制；我们作为普通应用，必须在进程早期自己解封。
 *
 * 修法：VMRuntime.setHiddenApiExemptions 一把解开全部（LSPosed HiddenApiBypass，纯 Java 无 native，
 * Maven Central 6.1）。MainActivity 启动时调一次；Adb.pair/connect 前再兜底调一次（幂等）。
 */
object HiddenApi {

    @Volatile private var done = false
    @Volatile private var ok = false

    /** 解封全部隐藏 API；幂等，失败下次还能重试（如 ROM 抖动） */
    fun unseal(): Boolean {
        if (done) return ok
        if (Build.VERSION.SDK_INT < 28) {   // P 以下没有隐藏 API 限制
            done = true
            ok = true
            return true
        }
        ok = try {
            // "L" = 全部类描述符前缀（Lcom/...；Ldalvik/...），等价于整包放行
            HiddenApiBypass.addHiddenApiExemptions("L", "")
        } catch (t: Throwable) {
            android.util.Log.w("GuangLab", "hiddenapi unseal fail: " + t)
            false
        }
        done = ok
        if (ok) android.util.Log.i("GuangLab", "hiddenapi unsealed")
        return ok
    }
}
