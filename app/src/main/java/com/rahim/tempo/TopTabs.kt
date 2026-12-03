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
import kotlin.math.sin

/**
 * Barre d'onglets du haut (Photos, Vidéos, Musique, Apps, Fichiers), même mécanique que la barre du bas :
 * pastille dégradé qui glisse avec rebond et s'étire, nom affiché seulement sur l'onglet actif,
 * icône dessinée à la main avec sa propre animation, effet ressort à l'appui + vibration légère.
 */
class TopTabs(c: Context, private val labels: List<String>, private val iconIds: List<Int>? = null, private val onSelect: (Int) -> Unit) : View(c) {

    private val n = labels.size
    private var sel = 0
    private var selPos = 0f
    private var selAnim: ValueAnimator? = null

    private val prog = FloatArray(n)
    private val hop = FloatArray(n)
    private val press = FloatArray(n) { 1f }
    private val anims = arrayOfNulls<ValueAnimator>(n)
    private val pressAnims = arrayOfNulls<ValueAnimator>(n)
    private var downIdx = -1

    private val iconS = c.dp(24).toFloat()
    private val gap = c.dp(6).toFloat()
    private val pad = c.dp(6).toFloat()

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        strokeWidth = iconS * 0.085f
    }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = c.dp(12).toFloat() * c.resources.configuration.fontScale
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = Color.WHITE
    }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    init {
        elevation = c.dp(6).toFloat()
        isClickable = true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        background = GradientDrawable().apply {
            setColor(Pal.card)
            cornerRadius = h / 2f
            setStroke(context.dp(1), if (Pal.dark) 0x22FFFFFF else 0x14000000)
        }
    }

    /** Positionne la pastille sans animation. */
    fun jump(i: Int) { sel = i; selPos = i.toFloat(); invalidate() }

    val count: Int get() = n
    val index: Int get() = sel

    /** Changement d'onglet par glissement de doigt : même effet qu'un appui (vibration, explosion, pastille qui glisse). */
    fun select(i: Int) {
        if (i !in 0 until n || i == sel) return
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val e = edges()
        Fx.burstAt(this, (e[i] + e[i + 1]) / 2f, height / 2f, (e[i + 1] - e[i]) * 0.55f, height * 0.5f, "pon", true, 0.6f)
        setSelected(i); onSelect(i)
    }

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

    private fun playIcon(i: Int) {
        anims[i]?.cancel()
        val itp: Interpolator = when (i) {
            1 -> OvershootInterpolator(1.7f)
            3 -> AccelerateDecelerateInterpolator()
            else -> LinearInterpolator()
        }
        anims[i] = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (i == 1) 800 else 700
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

    private fun prox(i: Int): Float = max(0f, 1f - abs(i - selPos.coerceIn(0f, (n - 1).toFloat())))

    private fun edges(): FloatArray {
        val usable = width - 2 * pad
        val wts = FloatArray(n) { 1f + 0.9f * prox(it) }
        val total = wts.sum()
        val e = FloatArray(n + 1)
        e[0] = pad
        for (i in 0 until n) e[i + 1] = e[i] + usable * wts[i] / total
        return e
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val e = edges()
        val vInset = context.dp(7).toFloat()

        val i0 = floor(selPos.coerceIn(0f, (n - 1).toFloat())).toInt().coerceIn(0, n - 2)
        val f = selPos - i0
        val l = e[i0] + (e[i0 + 1] - e[i0]) * f
        val r = e[i0 + 1] + (e[i0 + 2] - e[i0 + 1]) * f
        rect.set(l + context.dp(2), vInset, r - context.dp(2), h - vInset)
        pill.shader = LinearGradient(rect.left, 0f, rect.right, 0f, Pal.IND, Pal.CY, Shader.TileMode.CLAMP)
        pill.alpha = 70
        canvas.drawRoundRect(rect.left - 3, rect.top - 3, rect.right + 3, rect.bottom + 3, h, h, pill)
        pill.alpha = 255
        canvas.drawRoundRect(rect, h, h, pill)

        for (i in 0 until n) {
            val p = prox(i)
            val cx = (e[i] + e[i + 1]) / 2f
            val labelW = txt.measureText(labels[i]) * p
            val contentW = iconS + (gap * p) + labelW
            val icx = cx - contentW / 2f + iconS / 2f
            val icy = h / 2f - context.dp(3) * sin(PI * hop[i]).toFloat()

            stroke.color = ColorUtils.blendARGB(Pal.mut, Color.WHITE, p)
            canvas.save()
            canvas.translate(icx, icy)
            val sc = press[i] * (1f + 0.06f * p)
            canvas.scale(sc, sc)
            drawIcon(canvas, iconIds?.get(i) ?: i, iconS, prog[i])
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
        val k = sin(PI * t).toFloat()
        when (i) {
            0 -> { // Photos : cadre, soleil qui pulse, montagnes
                rect.set(-s * 0.46f, -s * 0.38f, s * 0.46f, s * 0.38f)
                c.drawRoundRect(rect, s * 0.12f, s * 0.12f, stroke)
                c.drawCircle(-s * 0.17f, -s * 0.1f - s * 0.07f * k, s * 0.08f * (1f + 0.6f * k), stroke)
                path.reset()
                path.moveTo(-s * 0.44f, s * 0.26f); path.lineTo(-s * 0.1f, s * 0.0f); path.lineTo(s * 0.1f, s * 0.18f)
                path.lineTo(s * 0.2f, s * 0.08f); path.lineTo(s * 0.44f, s * 0.28f)
                c.drawPath(path, stroke)
            }
            1 -> { // Vidéos : écran, le triangle « play » grossit et pivote légèrement
                rect.set(-s * 0.46f, -s * 0.34f, s * 0.46f, s * 0.34f)
                c.drawRoundRect(rect, s * 0.14f, s * 0.14f, stroke)
                c.save()
                val sc = 1f + 0.35f * k
                c.scale(sc, sc); c.rotate(12f * k)
                path.reset()
                path.moveTo(-s * 0.09f, -s * 0.15f); path.lineTo(s * 0.17f, 0f); path.lineTo(-s * 0.09f, s * 0.15f); path.close()
                c.drawPath(path, stroke)
                c.restore()
            }
            2 -> { // Musique : la note se balance
                c.save()
                c.rotate(16f * sin(2.0 * PI * t).toFloat(), 0f, s * 0.3f)
                c.drawCircle(-s * 0.12f, s * 0.3f, s * 0.15f, stroke)
                path.reset()
                path.moveTo(s * 0.03f, s * 0.3f); path.lineTo(s * 0.03f, -s * 0.42f)
                path.quadTo(s * 0.1f, -s * 0.3f, s * 0.32f, -s * 0.24f)
                c.drawPath(path, stroke)
                c.restore()
            }
            3 -> { // Apps : le cube tourne
                c.save()
                c.rotate(120f * t)
                path.reset()
                path.moveTo(0f, -s * 0.46f); path.lineTo(s * 0.4f, -s * 0.23f); path.lineTo(s * 0.4f, s * 0.23f)
                path.lineTo(0f, s * 0.46f); path.lineTo(-s * 0.4f, s * 0.23f); path.lineTo(-s * 0.4f, -s * 0.23f); path.close()
                path.moveTo(-s * 0.4f, -s * 0.23f); path.lineTo(0f, 0f); path.lineTo(s * 0.4f, -s * 0.23f)
                path.moveTo(0f, 0f); path.lineTo(0f, s * 0.46f)
                c.drawPath(path, stroke)
                c.restore()
            }
            5 -> { // Reçu : la flèche descend dans le bac
                val d = s * 0.1f * k
                line(0f, -s * 0.36f + d, 0f, s * 0.14f + d, c)
                path.reset()
                path.moveTo(-s * 0.2f, -s * 0.06f + d); path.lineTo(0f, s * 0.14f + d); path.lineTo(s * 0.2f, -s * 0.06f + d)
                c.drawPath(path, stroke)
                path.reset()
                path.moveTo(-s * 0.4f, s * 0.12f); path.lineTo(-s * 0.4f, s * 0.38f); path.lineTo(s * 0.4f, s * 0.38f); path.lineTo(s * 0.4f, s * 0.12f)
                c.drawPath(path, stroke)
            }
            6 -> { // Envoyé : la flèche s'envole du bac
                val d = s * 0.1f * k
                line(0f, s * 0.2f, 0f, -s * 0.3f - d, c)
                path.reset()
                path.moveTo(-s * 0.2f, -s * 0.1f - d); path.lineTo(0f, -s * 0.3f - d); path.lineTo(s * 0.2f, -s * 0.1f - d)
                c.drawPath(path, stroke)
                path.reset()
                path.moveTo(-s * 0.4f, s * 0.12f); path.lineTo(-s * 0.4f, s * 0.38f); path.lineTo(s * 0.4f, s * 0.38f); path.lineTo(s * 0.4f, s * 0.12f)
                c.drawPath(path, stroke)
            }
            else -> { // Fichiers : dossier, une page en sort
                path.reset()
                path.moveTo(-s * 0.46f, -s * 0.3f); path.lineTo(-s * 0.12f, -s * 0.3f); path.lineTo(s * 0.02f, -s * 0.16f)
                path.lineTo(s * 0.46f, -s * 0.16f); path.lineTo(s * 0.46f, s * 0.36f); path.lineTo(-s * 0.46f, s * 0.36f); path.close()
                c.drawPath(path, stroke)
                val rise = s * 0.3f * k
                line(-s * 0.2f, s * 0.04f - rise, s * 0.2f, s * 0.04f - rise, c)
            }
        }
    }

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
