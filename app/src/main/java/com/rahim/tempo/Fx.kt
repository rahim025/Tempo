package com.rahim.tempo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.cos
import kotlin.math.sin

/**
 * Effets « sakuga » (inspirés de sakuga-vfx) dessinés en natif :
 *  - le bouton s'écrase à l'appui, puis rebondit en ressort au relâchement ;
 *  - une explosion de pointes + 4 nuages de fumée part des bords du bouton.
 * Désactivés en mode turbo (écran allégé).
 */
object Fx {
    private fun Context.activity(): Activity? {
        var c: Context? = this
        while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
        return null
    }

    fun burst(v: View) {
        if (Store.turbo) return
        val act = v.context.activity() ?: return
        val decor = act.window.decorView as? ViewGroup ?: return
        val a = IntArray(2); val b = IntArray(2)
        v.getLocationInWindow(a); decor.getLocationInWindow(b)
        val cx = (a[0] - b[0]) + v.width / 2f
        val cy = (a[1] - b[1]) + v.height / 2f
        val bv = BurstView(act, cx, cy, v.width.toFloat(), v.height.toFloat())
        decor.addView(bv, ViewGroup.LayoutParams(-1, -1))
        bv.play { decor.removeView(bv) }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun squash(v: View) {
        v.setOnTouchListener { view, ev ->
            if (!Store.turbo) when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    view.animate().scaleX(1.05f).scaleY(0.84f).setDuration(90).setInterpolator(DecelerateInterpolator()).start()
                MotionEvent.ACTION_UP -> {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(OvershootInterpolator(3.2f)).start()
                    if (ev.x in 0f..view.width.toFloat() && ev.y in 0f..view.height.toFloat()) burst(view)
                }
                MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2f)).start()
            }
            false // le clic normal continue de fonctionner
        }
    }
}

class BurstView(c: Context, private val cx: Float, private val cy: Float, private val bw: Float, private val bh: Float) : View(c) {
    private var t = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = c.dp(2).toFloat(); strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    init { isClickable = false; isFocusable = false; elevation = c.dp(40).toFloat() }

    fun play(onEnd: () -> Unit) {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { onEnd() } })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val e = 1f - (1f - t) * (1f - t) * (1f - t)       // sortie rapide, fin douce
        val fade = (1f - t).coerceIn(0f, 1f)
        val lavender = 0xFFEDE9FE.toInt()

        // 12 pointes qui jaillissent du contour du bouton
        val n = 12
        val len = context.dp(30) * e
        fill.color = lavender; fill.alpha = (fade * 255).toInt()
        line.color = Pal.IND; line.alpha = (fade * 255).toInt()
        for (k in 0 until n) {
            val ang = Math.toRadians(k * 360.0 / n + 8.0)
            val half = Math.toRadians(8.0)
            val ca = cos(ang).toFloat(); val sa = sin(ang).toFloat()
            val rx = bw / 2f * 0.92f; val ry = bh / 2f
            val bx1 = cx + cos(ang - half).toFloat() * rx; val by1 = cy + sin(ang - half).toFloat() * ry
            val bx2 = cx + cos(ang + half).toFloat() * rx; val by2 = cy + sin(ang + half).toFloat() * ry
            path.reset()
            path.moveTo(bx1, by1); path.lineTo(cx + ca * rx + ca * len, cy + sa * ry + sa * len); path.lineTo(bx2, by2); path.close()
            canvas.drawPath(path, fill); canvas.drawPath(path, line)
        }

        // 4 nuages de fumée aux coins, qui grossissent en s'éloignant
        val dx = bw / 2f * 0.85f; val dy = bh / 2f * 0.8f
        val drift = context.dp(20) * e
        val r = context.dp(6) + context.dp(11) * e
        fill.color = Color.WHITE; fill.alpha = (fade * 235).toInt()
        line.color = Pal.CY; line.alpha = (fade * 255).toInt()
        for ((sx, sy) in listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)) {
            val px = cx + sx * (dx + drift); val py = cy + sy * (dy + drift * 0.8f)
            canvas.drawCircle(px, py, r, fill); canvas.drawCircle(px, py, r, line)
            canvas.drawCircle(px + sx * r * 0.7f, py, r * 0.65f, fill)
            canvas.drawCircle(px, py + sy * r * 0.7f, r * 0.6f, fill)
        }
    }
}

/** Mémoire courte des barres de progression (les écrans sont reconstruits à chaque mise à jour). */
object FxMemo {
    val lastPct = java.util.WeakHashMap<Any, Float>()
    val celebrated: MutableSet<Any> = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Any, Boolean>())
}

/**
 * Barre de progression « sakuga » : un nuage d'orage roule sur le bord avant, des cailloux décollent derrière lui ;
 * à 100 %, une explosion part de la barre. En mode turbo : simple barre dégradée, sans animation.
 */
class SakugaProgress(c: Context, private val key: Any, private val target: Int, private val finished: Boolean, private val endTime: Long = 0L) : View(c) {
    private var shown = FxMemo.lastPct[key] ?: 0f
    private var phase = 0f
    private var fillAnim: ValueAnimator? = null
    private var loop: ValueAnimator? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = c.dp(1).toFloat() + 1f }
    private val rect = android.graphics.RectF()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        fillAnim = ValueAnimator.ofFloat(shown, target.toFloat()).apply {
            duration = if (Store.turbo) 0 else 320
            interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; FxMemo.lastPct[key] = shown; invalidate() }
            start()
        }
        if (!Store.turbo && target < 100) {
            loop = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 900; repeatCount = ValueAnimator.INFINITE; interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { phase = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        if (finished && !Store.turbo && endTime > 0 && System.currentTimeMillis() - endTime < 3000 && FxMemo.celebrated.add(key)) {
            postDelayed({ if (isAttachedToWindow) Fx.burst(this) }, 280)
        }
    }

    override fun onDetachedFromWindow() {
        fillAnim?.cancel(); loop?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val bar = context.dp(10).toFloat()
        val top = (h - bar) / 2f
        rect.set(0f, top, w, top + bar)
        fill.shader = null; fill.color = Pal.track
        canvas.drawRoundRect(rect, bar, bar, fill)

        val x = (w * (shown / 100f)).coerceIn(0f, w)
        if (x > bar / 2f) {
            rect.set(0f, top, x, top + bar)
            fill.shader = android.graphics.LinearGradient(0f, 0f, w, 0f, Pal.IND, Pal.CY, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, bar, bar, fill)
            fill.shader = null
        }
        if (Store.turbo || shown <= 1f || shown >= 99.5f) return

        val cy = h / 2f
        val r = context.dp(7).toFloat()
        // cailloux qui décollent derrière le nuage
        fill.color = Pal.IND; fill.alpha = 200
        for (k in 0 until 3) {
            val u = (phase + k / 3f) % 1f
            val px = x - r * 1.4f - u * context.dp(26)
            if (px < 0f) continue
            val py = top - u * context.dp(9) * sin(Math.PI * u).toFloat() * 1.4f
            canvas.drawCircle(px, py, context.dp(2).toFloat() * (1f - u * 0.5f), fill)
        }
        fill.alpha = 255
        // nuage : trois boules qui ballottent
        val bob = sin(phase * 2.0 * Math.PI).toFloat() * context.dp(1)
        fill.color = Color.WHITE; line.color = Pal.CY
        val puffs = arrayOf(floatArrayOf(-0.9f, 0.25f, 0.8f), floatArrayOf(0f, -0.2f, 1f), floatArrayOf(0.9f, 0.2f, 0.75f))
        for (p in puffs) {
            val px = x + p[0] * r; val py = cy + p[1] * r + bob * (if (p[0] == 0f) -1 else 1)
            canvas.drawCircle(px, py, r * p[2], fill); canvas.drawCircle(px, py, r * p[2], line)
        }
        for (p in puffs) canvas.drawCircle(x + p[0] * r, cy + p[1] * r + bob * (if (p[0] == 0f) -1 else 1), r * p[2] * 0.92f, fill.apply { alpha = 255 })
    }
}
