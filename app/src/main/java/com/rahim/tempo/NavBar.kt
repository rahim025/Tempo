package com.rahim.tempo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Barre du bas flottante, dessinée à la main.
 *  - grandes icônes (28 dp) dessinées en vectoriel, une animation propre à chaque icône au toucher ;
 *  - une pastille dégradé qui glisse avec un petit rebond et s'étire pour montrer le nom de l'onglet ;
 *  - effet « ressort » à l'appui + vibration légère.
 */
class NavBar(c: Context, private val labels: List<String>, private val onSelect: (Int) -> Unit) : View(c) {

    private val n = labels.size
    private var sel = 0
    private var selPos = 0f
    private var selAnim: ValueAnimator? = null

    private val prog = FloatArray(n)          // progression « interpolée » de l'animation de chaque icône
    private val hop = FloatArray(n)           // progression linéaire (pour le petit saut)
    private val press = FloatArray(n) { 1f }  // échelle d'appui
    private val anims = arrayOfNulls<ValueAnimator>(n)
    private val pressAnims = arrayOfNulls<ValueAnimator>(n)
    private var downIdx = -1

    private val iconS = c.dp(28).toFloat()
    private val gap = c.dp(8).toFloat()
    private val pad = c.dp(8).toFloat()

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        strokeWidth = iconS * 0.085f
    }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = c.dp(13).toFloat() * c.resources.configuration.fontScale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = Color.WHITE
    }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    init {
        elevation = c.dp(10).toFloat()
        isClickable = true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        background = GradientDrawable().apply {
            setColor(Pal.card)
            cornerRadius = h / 2f
            setStroke(context.dp(1), if (Pal.dark) 0x22FFFFFF else 0x14000000)
        }
    }

    // ───────── API ─────────
    /** Positionne la pastille sans animation (démarrage). */
    fun jump(i: Int) { sel = i; selPos = i.toFloat(); invalidate() }

    fun setSelected(i: Int) {
        if (i == sel) return
        sel = i
        selAnim?.cancel()
        selAnim = ValueAnimator.ofFloat(selPos, i.toFloat()).apply {
            duration = 520; interpolator = OvershootInterpolator(1.1f)
            addUpdateListener { selPos = it.animatedValue as Float; invalidate() }
            start()
        }
        playIcon(i)
    }

    // ───────── Animations ─────────
    private fun playIcon(i: Int) {
        anims[i]?.cancel()
        val itp: Interpolator = when (i) {
            2 -> AccelerateDecelerateInterpolator()
            3 -> OvershootInterpolator(1.7f)
            else -> LinearInterpolator()
        }
        anims[i] = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (i == 3) 800 else 700
            interpolator = itp
            addUpdateListener { prog[i] = it.animatedValue as Float; hop[i] = it.animatedFraction; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { prog[i] = 0f; hop[i] = 0f; invalidate() }
                override fun onAnimationCancel(a: android.animation.Animator) { prog[i] = 0f; hop[i] = 0f }
            })
            start()
        }
    }

    private fun pressTo(i: Int, to: Float, itp: Interpolator, ms: Long) {
        pressAnims[i]?.cancel()
        pressAnims[i] = ValueAnimator.ofFloat(press[i], to).apply {
            duration = ms; interpolator = itp
            addUpdateListener { press[i] = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    // ───────── Géométrie ─────────
    private fun prox(i: Int): Float = max(0f, 1f - abs(i - selPos.coerceIn(0f, (n - 1).toFloat())))

    /** Bords gauches des n cellules (+ bord droit final). La cellule active est plus large. */
    private fun edges(): FloatArray {
        val usable = width - 2 * pad
        val wts = FloatArray(n) { 1f + 0.9f * prox(it) }
        val total = wts.sum()
        val e = FloatArray(n + 1)
        e[0] = pad
        for (i in 0 until n) e[i + 1] = e[i] + usable * wts[i] / total
        return e
    }

    // ───────── Dessin ─────────
    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val e = edges()
        val vInset = context.dp(9).toFloat()

        // pastille glissante (s'étire pendant le déplacement)
        val i0 = floor(selPos.coerceIn(0f, (n - 1).toFloat())).toInt().coerceIn(0, n - 2)
        val f = selPos - i0
        val l = e[i0] + (e[i0 + 1] - e[i0]) * f
        val r = e[i0 + 1] + (e[i0 + 2] - e[i0 + 1]) * f
        rect.set(l + context.dp(2), vInset, r - context.dp(2), h - vInset)
        pill.shader = LinearGradient(rect.left, 0f, rect.right, 0f, Pal.IND, Pal.CY, Shader.TileMode.CLAMP)
        pill.alpha = 70
        canvas.drawRoundRect(rect.left - 3, rect.top - 3, rect.right + 3, rect.bottom + 3, h, h, pill) // halo
        pill.alpha = 255
        canvas.drawRoundRect(rect, h, h, pill)

        for (i in 0 until n) {
            val p = prox(i)
            val cx = (e[i] + e[i + 1]) / 2f
            val labelW = txt.measureText(labels[i]) * p
            val contentW = iconS + (gap * p) + labelW
            val icx = cx - contentW / 2f + iconS / 2f
            val icy = h / 2f - context.dp(4) * sin(PI * hop[i]).toFloat() // petit saut

            stroke.color = ColorUtils.blendARGB(Pal.mut, Color.WHITE, p)
            canvas.save()
            canvas.translate(icx, icy)
            val sc = press[i] * (1f + 0.06f * p)
            canvas.scale(sc, sc)
            drawIcon(canvas, i, iconS, prog[i])
            canvas.restore()

            if (p > 0.02f) {
                txt.alpha = (p * p * 255).toInt().coerceIn(0, 255)
                val x = icx + iconS / 2f + gap
                val y = h / 2f - (txt.ascent() + txt.descent()) / 2f
                canvas.save()
                canvas.clipRect(x, 0f, x + labelW + 2, h)
                canvas.drawText(labels[i], x, y, txt)
                canvas.restore()
            }
        }
    }

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float, c: Canvas) = c.drawLine(x1, y1, x2, y2, stroke)

    /** Icônes centrées sur (0,0). t = progression de l'animation propre à l'icône. */
    private fun drawIcon(c: Canvas, i: Int, s: Float, t: Float) {
        when (i) {
            0 -> { // Transfert : deux flèches qui se croisent
                val off = sin(PI * t).toFloat() * s * 0.16f
                val hh = s * 0.15f
                path.reset()
                val yT = -s * 0.17f; val xr = s * 0.42f + off
                path.moveTo(-s * 0.42f + off, yT); path.lineTo(xr, yT)
                path.moveTo(xr - hh, yT - hh); path.lineTo(xr, yT); path.lineTo(xr - hh, yT + hh)
                val yB = s * 0.17f; val xl = -s * 0.42f - off
                path.moveTo(s * 0.42f - off, yB); path.lineTo(xl, yB)
                path.moveTo(xl + hh, yB - hh); path.lineTo(xl, yB); path.lineTo(xl + hh, yB + hh)
                c.drawPath(path, stroke)
            }
            1 -> { // Fichiers : 4 tuiles qui rebondissent l'une après l'autre
                val q = s * 0.17f
                val centers = arrayOf(-q to -q, q to -q, q to q, -q to q)
                for (k in 0..3) {
                    val u = ((t - k * 0.12f) / 0.5f).coerceIn(0f, 1f)
                    val sc = 1f + 0.32f * sin(PI * u).toFloat()
                    val half = s * 0.15f * sc
                    val (cx, cy) = centers[k]
                    rect.set(cx - half, cy - half, cx + half, cy + half)
                    c.drawRoundRect(rect, s * 0.07f, s * 0.07f, stroke)
                }
            }
            2 -> { // Historique : l'horloge tourne
                c.drawCircle(0f, 0f, s * 0.44f, stroke)
                val a = Math.toRadians((-90.0 + 360.0 * t))
                val ah = Math.toRadians(30.0 * t)
                line(0f, 0f, (kotlin.math.cos(a) * s * 0.28f).toFloat(), (sin(a) * s * 0.28f).toFloat(), c)
                line(0f, 0f, (kotlin.math.cos(ah) * s * 0.18f).toFloat(), (sin(ah) * s * 0.18f).toFloat(), c)
            }
            else -> { // Réglages : l'engrenage pivote avec un petit dépassement
                c.save()
                c.rotate(90f * t)
                c.drawCircle(0f, 0f, s * 0.28f, stroke)
                c.drawCircle(0f, 0f, s * 0.11f, stroke)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    val ca = kotlin.math.cos(a).toFloat(); val sa = sin(a).toFloat()
                    line(ca * s * 0.36f, sa * s * 0.36f, ca * s * 0.5f, sa * s * 0.5f, c)
                }
                c.restore()
            }
        }
    }

    // ───────── Toucher ─────────
    private fun indexAt(x: Float): Int {
        val e = edges()
        for (i in 0 until n) if (x >= e[i] && x < e[i + 1]) return i
        return -1
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downIdx = indexAt(ev.x)
                if (downIdx >= 0) pressTo(downIdx, 0.84f, DecelerateInterpolator(), 110)
            }
            MotionEvent.ACTION_UP -> {
                val i = downIdx
                if (i >= 0) {
                    pressTo(i, 1f, OvershootInterpolator(3.2f), 320)
                    if (indexAt(ev.x) == i) {
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        val e = edges(); val tw = e[i + 1] - e[i]
                        Fx.burstAt(this, (e[i] + e[i + 1]) / 2f, height / 2f, tw * 0.55f, height * 0.5f, if (i != sel) "pon" else null, true, 0.6f)
                        if (i != sel) { setSelected(i); onSelect(i) } else playIcon(i)
                    }
                }
                downIdx = -1
            }
            MotionEvent.ACTION_CANCEL -> {
                if (downIdx >= 0) pressTo(downIdx, 1f, OvershootInterpolator(3.2f), 320)
                downIdx = -1
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        selAnim?.cancel(); anims.forEach { it?.cancel() }; pressAnims.forEach { it?.cancel() }
        super.onDetachedFromWindow()
    }
}
