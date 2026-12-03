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
