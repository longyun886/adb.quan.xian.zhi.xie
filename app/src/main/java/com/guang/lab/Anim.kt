package com.guang.lab

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 应用列表加载动画（上游 v1.39）：骨架流光 + 转圈 + 卡片入场。
 * 从 v1.60 release 反向重建。
 */
object Ease {
    fun linear(t: Float): Float = t
    fun outQuad(t: Float): Float = 1 - (1 - t) * (1 - t)
    fun outCubic(t: Float): Float { val f = 1 - t; return 1 - f * f * f }
    fun outQuart(t: Float): Float = 1 - (1 - t).pow(4)
    fun outExpo(t: Float): Float = if (t >= 1f) 1f else 1 - 2f.pow(t * -10f)
    fun inOutCubic(t: Float): Float =
        if (t < 0.5f) 4 * t * t * t else 1 - ((t * -2 + 2).pow(3)) / 2
    fun outBack(t: Float): Float { val f = t - 1; return 2.70158f * f * f * f + 1 + 1.70158f * f * f }
    fun outElastic(t: Float): Float {
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        return (1 - 2f.pow(-10f * t) * sin((t * 10 - 0.75f) * 2.0943951023931953)).toFloat()
    }
}

/** 弹簧物理（scale 弹入）：zeta<1 欠阻尼震荡，>=1 临界收敛 */
class Spring(
    private val mass: Float = 1f,
    private val stiffness: Float = 120f,
    private val damping: Float = 12f,
    private val velocity: Float = 0f
) {
    private val w0 = sqrt(stiffness / mass)
    private val zeta = damping / (sqrt(stiffness * mass) * 2)

    fun at(t: Float): Float {
        if (t <= 0f) return 0f
        if (zeta < 1f) {
            val wd = w0 * sqrt(1 - zeta * zeta)
            return 1f - exp(-zeta * w0 * t) * (cos(wd * t) + ((zeta * w0 - velocity) / wd) * sin(wd * t))
        }
        val e = exp(-w0 * t)
        return (1 - e) - (w0 * t * e) * 0.35f
    }

    fun durationMs(): Long = (6f / (zeta * w0)).coerceIn(0.12f, 1.2f).toLong() * 1000L
}

object Anim {

    private val ui = Handler(Looper.getMainLooper())

    fun stagger(i: Int, each: Long): Long = i * each

    /** 网格错峰：离中心列越远越晚，行比列再晚一点 */
    fun staggerGrid(i: Int, cols: Int, each: Long): Long =
        if (cols <= 1) stagger(i, each)
        else ((abs((i % cols) - ((cols - 1) / 2f)) + (i / cols) * 0.6f) * each).toLong()

    /** 通用时间线动画：0→1 走 ease，step 里拿到进度干正事 */
    fun run(ms: Long, delay: Long = 0, ease: (Float) -> Float = Ease::outCubic, step: (Float) -> Unit): ValueAnimator {
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = ms
        va.startDelay = delay
        va.addUpdateListener { step(ease(it.animatedFraction)) }
        va.start()
        return va
    }

    /** View 弹入（弹簧 scale） */
    fun spring(v: View?, from: Float = 0.86f, to: Float = 1f, sp: Spring = Spring()): ValueAnimator? {
        if (v == null) return null
        val d = sp.durationMs()
        val va = ValueAnimator.ofFloat(0f, 1f)
        va.duration = d
        va.addUpdateListener {
            val s = from + (to - from) * sp.at(it.animatedFraction * d / 1000f)
            v.scaleX = s
            v.scaleY = s
        }
        va.start()
        return va
    }

    /** 列表项入场：上浮 + 淡入 */
    fun enterUp(v: View?, i: Int, each: Long, ms: Long, dyDp: Float, cols: Int = 1) {
        if (v == null) return
        val dy = dyDp * v.resources.displayMetrics.density
        val delay = if (cols > 1) staggerGrid(i, cols, each) else stagger(i, each)
        v.alpha = 0f
        v.translationY = dy
        run(ms, delay, Ease::outCubic) { p ->
            v.alpha = p.coerceIn(0f, 1f)
            v.translationY = dy * (1 - p)
        }
    }

    fun pop(v: View?, ms: Long = 240) {
        spring(v, 0.86f, 1f, Spring())
    }

    /** 页面切换入场 */
    fun pageIn(v: View?, ms: Long = 200, dyDp: Float = 10f) {
        if (v == null) return
        val dy = dyDp * v.resources.displayMetrics.density
        v.alpha = 0f
        v.translationY = dy
        run(ms, 0, Ease::outCubic) { p ->
            v.alpha = p.coerceIn(0f, 1f)
            v.translationY = dy * (1 - p)
        }
    }

    /** 呼吸闪烁（骨架流光用） */
    fun pulse(v: View?, from: Float = 0.35f, to: Float = 1f, ms: Long = 700) {
        if (v == null) return
        val va = ValueAnimator.ofFloat(from, to)
        va.duration = ms
        va.repeatMode = ValueAnimator.REVERSE
        va.repeatCount = ValueAnimator.INFINITE
        va.addUpdateListener { v.alpha = it.animatedValue as Float }
        va.start()
    }

    /** 时间线：串行/错峰排一堆动画 */
    class Timeline(private val baseDelay: Long = 0) {
        private var cursor = 0L
        private val jobs = ArrayList<Pair<Long, () -> Unit>>()

        fun add(ms: Long, offset: Long = 0, ease: (Float) -> Float = Ease::outCubic, step: (Float) -> Unit): Timeline {
            val at = offset + cursor
            jobs.add(baseDelay + at to { run(ms, 0, ease, step) })
            cursor = at + ms
            return this
        }

        fun at(offset: Long = 0, action: () -> Unit): Timeline {
            val at = cursor + offset
            jobs.add(baseDelay + at to action)
            cursor = at
            return this
        }

        fun run() {
            for ((delay, job) in jobs) ui.postDelayed(job, delay.coerceAtLeast(0))
        }
    }
}
