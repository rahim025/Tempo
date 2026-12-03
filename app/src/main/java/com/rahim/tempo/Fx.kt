package com.rahim.tempo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.RectF
import android.view.Gravity
import android.widget.TextView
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

    private val words = HashMap<String, Bitmap?>()
    /** Lettrage manga (ドン!, ポン, ズザッ…), peint par les auteurs de sakuga-vfx (MIT), avec un contour blanc. */
    fun sfxBitmap(c: Context, name: String): Bitmap? = words.getOrPut(name) {
        val id = c.resources.getIdentifier("sfx_$name", "drawable", c.packageName)
        if (id == 0) null else try { BitmapFactory.decodeResource(c.resources, id) } catch (e: Exception) { null }
    }

    private var lastBurst = 0L
    private var dX = 0f; private var dY = 0f; private var dT = 0L

    /** À appeler depuis dispatchTouchEvent (après super) : un simple appui n'importe où lance une petite explosion,
     *  sauf si le bouton touché en a déjà lancé une. Un glissement (défilement) n'en lance pas. */
    fun watchTap(act: Activity, ev: MotionEvent) {
        if (Store.turbo) return
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dX = ev.rawX; dY = ev.rawY; dT = android.os.SystemClock.uptimeMillis() }
            MotionEvent.ACTION_UP -> {
                val now = android.os.SystemClock.uptimeMillis()
                val slop = act.dp(12)
                if (now - dT < 450 && kotlin.math.abs(ev.rawX - dX) < slop && kotlin.math.abs(ev.rawY - dY) < slop && now - lastBurst > 150) {
                    val decor = act.window.decorView as? ViewGroup ?: return
                    val d = IntArray(2); decor.getLocationOnScreen(d)
                    burstAt(decor, ev.rawX - d[0], ev.rawY - d[1], act.dp(26).toFloat(), act.dp(26).toFloat(), null, true, 0.5f)
                }
            }
        }
    }

    private val optWords = listOf("pon", "don", "zuza", "kachi", "gogo", "shu")

    /** Explosion d'une option (onglet) : chaque option a son propre lettrage, son nombre de pointes et sa force,
     *  pour que deux options ne donnent jamais le même effet. kind : 0 barre du bas, 1 onglets du haut, 2 petite barre (2 options). */
    fun optionBurst(v: View, cx: Float, bw: Float, bh: Float, i: Int, kind: Int, withWord: Boolean) {
        val word = if (withWord) optWords[(i + kind * 2) % optWords.size] else null
        val spikes = (i + kind) % 3 != 1
        val power = 0.55f + 0.12f * ((i + kind) % 3)
        burstAt(v, cx, v.height / 2f, bw, bh, word, spikes, power)
    }

    fun burst(v: View, word: String? = "don", spikes: Boolean = true, power: Float = 1f) =
        burstAt(v, v.width / 2f, v.height / 2f, v.width.toFloat(), v.height.toFloat(), word, spikes, power)

    /** Explosion centrée sur le point (lx, ly) de la vue v, autour d'une zone de taille bw × bh. */
    fun burstAt(v: View, lx: Float, ly: Float, bw: Float, bh: Float, word: String? = null, spikes: Boolean = true, power: Float = 1f) {
        if (Store.turbo) return
        lastBurst = android.os.SystemClock.uptimeMillis()
        val act = v.context.activity() ?: return
        val actDecor = act.window.decorView as? ViewGroup ?: return
        val own = v.rootView as? ViewGroup
        val s = IntArray(2); v.getLocationOnScreen(s)
        // 1) dans la fenêtre du bouton (boîte de dialogue incluse), 2) dans l'écran principal : si la boîte
        // se ferme au clic, l'explosion reste visible juste après.
        val targets = if (own != null && own !== actDecor) listOf(own, actDecor) else listOf(actDecor)
        for (decor in targets) {
            val d = IntArray(2); decor.getLocationOnScreen(d)
            val bv = BurstView(act, (s[0] - d[0]) + lx, (s[1] - d[1]) + ly, bw, bh, word?.let { sfxBitmap(act, it) }, spikes, power)
            decor.addView(bv, ViewGroup.LayoutParams(-1, -1))
            bv.play { decor.removeView(bv) }
        }
    }

    /** Case cochée : le rond saute en ressort et des éclats partent autour. */
    fun checkPop(v: View) {
        if (Store.turbo) return
        v.scaleX = 0.55f; v.scaleY = 0.55f
        v.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(OvershootInterpolator(3.5f)).start()
        burst(v, null, true, 0.5f)
    }

    private var toastView: View? = null

    /** Message « sakuga » : il arrive en traînée, atterrit dans la poussière avec ズザッ, repart en rétrécissant. */
    fun toast(act: Activity, msg: String) {
        val decor = act.window.decorView as? ViewGroup
        if (Store.turbo || decor == null) { android.widget.Toast.makeText(act, msg, android.widget.Toast.LENGTH_SHORT).show(); return }
        toastView?.let { it.animate().cancel(); (it.parent as? ViewGroup)?.removeView(it) }
        val tv = TextView(act).apply {
            text = msg; textSize = 14f; setTextColor(Pal.ink); gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(act.dp(20), act.dp(12), act.dp(20), act.dp(12))
            background = round(Pal.card, act.dp(22).toFloat(), act.dp(2), Pal.IND)
            maxWidth = act.resources.displayMetrics.widthPixels - act.dp(48)
            elevation = act.dp(30).toFloat()
        }
        toastView = tv
        decor.addView(tv, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            .apply { bottomMargin = act.dp(130) })
        tv.alpha = 0f
        tv.post {
            tv.translationX = act.resources.displayMetrics.widthPixels.toFloat()
            tv.scaleX = 1.5f; tv.scaleY = 0.8f; tv.alpha = 1f
            tv.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(240)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .withEndAction {
                    burst(tv, "zuza", spikes = false)
                    tv.animate().scaleX(1.06f).scaleY(0.92f).setDuration(70).withEndAction {
                        tv.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(OvershootInterpolator(3f)).start()
                    }.start()
                    tv.postDelayed({
                        if (tv.parent != null) tv.animate().scaleX(0f).scaleY(0f).alpha(0f).setDuration(220)
                            .withEndAction { (tv.parent as? ViewGroup)?.removeView(tv); if (toastView === tv) toastView = null }.start()
                    }, 2200)
                }.start()
        }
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

class BurstView(c: Context, private val cx: Float, private val cy: Float, private val bw: Float, private val bh: Float,
                private val sfx: Bitmap? = null, private val spikes: Boolean = true, private val power: Float = 1f) : View(c) {
    private val dst = RectF()
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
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
        val len = context.dp(30) * e * power
        fill.color = lavender; fill.alpha = (fade * 255).toInt()
        line.color = Pal.IND; line.alpha = (fade * 255).toInt()
        if (spikes) for (k in 0 until n) {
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
        val drift = context.dp(20) * e * power
        val r = (context.dp(6) + context.dp(11) * e) * power
        fill.color = Color.WHITE; fill.alpha = (fade * 235).toInt()
        line.color = Pal.CY; line.alpha = (fade * 255).toInt()
        for ((sx, sy) in listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)) {
            val px = cx + sx * (dx + drift); val py = cy + sy * (dy + drift * 0.8f)
            canvas.drawCircle(px, py, r, fill); canvas.drawCircle(px, py, r, line)
            canvas.drawCircle(px + sx * r * 0.7f, py, r * 0.65f, fill)
            canvas.drawCircle(px, py + sy * r * 0.7f, r * 0.6f, fill)
        }

        // lettrage manga : il « claque » avec un petit dépassement, penché, puis s'efface
        sfx?.let { b ->
            val pop = (t / 0.2f).coerceIn(0f, 1f)
            val x1 = pop - 1f
            val sc = 1f + 2.7f * x1 * x1 * x1 + 1.7f * x1 * x1
            val ww = context.dp(70).toFloat()
            val hh = ww * b.height / b.width
            val sw = resources.displayMetrics.widthPixels.toFloat()
            val lx = (cx + bw * 0.28f).coerceIn(ww / 2f + context.dp(6), sw - ww / 2f - context.dp(6))
            val ly = (cy - bh / 2f - hh * 0.35f).coerceAtLeast(hh / 2f + context.dp(6))
            bmpPaint.alpha = (if (t < 0.65f) 255 else ((1f - t) / 0.35f * 255).toInt()).coerceIn(0, 255)
            canvas.save()
            canvas.translate(lx, ly); canvas.rotate(-9f); canvas.scale(sc, sc)
            dst.set(-ww / 2f, -hh / 2f, ww / 2f, hh / 2f)
            canvas.drawBitmap(b, null, dst, bmpPaint)
            canvas.restore()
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
    private var gogo: Bitmap? = null
    private val gogoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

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
        val top = h - bar - context.dp(6)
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

        val cy = top + bar / 2f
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

        // ゴゴゴゴ : le lettrage tremble au-dessus du nuage tant que le transfert avance
        val g = gogo ?: Fx.sfxBitmap(context, "gogo").also { gogo = it }
        if (g != null) {
            val ww = context.dp(44).toFloat()
            val hh = ww * g.height / g.width
            val gx = x.coerceIn(ww / 2f, w - ww / 2f)
            val gy = top - r - hh / 2f + context.dp(2)
            val jx = sin(phase * 6.0 * Math.PI).toFloat() * context.dp(1)
            val jy = sin(phase * 8.0 * Math.PI + 1.0).toFloat() * context.dp(1)
            gogoPaint.alpha = 235
            canvas.save()
            canvas.translate(gx + jx, gy + jy); canvas.rotate(-6f)
            rect.set(-ww / 2f, -hh / 2f, ww / 2f, hh / 2f)
            canvas.drawBitmap(g, null, rect, gogoPaint)
            canvas.restore()
        }
    }
}

/**
 * Interrupteur « sakuga », dessiné à la main : le bouton se trace en traînée, tape en bout de course avec un rebond,
 * la piste se remplit d'un coup (dégradé) et カチッ (activé) / シュ (désactivé) claque avec une éclaboussure.
 * En mode turbo : changement instantané, sans effet.
 */
class FxSwitch(c: Context) : View(c) {
    private var on = false
    private var pos = 0f          // 0 = gauche (éteint), 1 = droite (allumé), dépasse un peu pendant le rebond
    private var stretch = 0f      // étirement du bouton pendant le déplacement
    private var anim: ValueAnimator? = null
    private var listener: ((View, Boolean) -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val tw = c.dp(52); private val th = c.dp(30)

    var isChecked: Boolean
        get() = on
        set(v) { set(v, false) }

    fun setOnCheckedChangeListener(l: (View, Boolean) -> Unit) { listener = l }

    init { isClickable = true }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(tw, th)

    private fun set(v: Boolean, user: Boolean) {
        if (v == on) return
        on = v
        anim?.cancel()
        val to = if (v) 1f else 0f
        if (!user || Store.turbo || !isAttachedToWindow) { pos = to; stretch = 0f; invalidate(); return }
        val from = pos
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            addUpdateListener {
                val t = it.animatedValue as Float
                pos = from + (to - from) * OvershootInterpolator(2.2f).getInterpolation(t)
                stretch = sin(Math.PI * t).toFloat()
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { stretch = 0f; pos = to; invalidate() } })
            start()
        }
        val word = if (v) "kachi" else "shu"
        postDelayed({ if (isAttachedToWindow) Fx.burst(this, word) }, 240)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_UP && ev.x in 0f..width.toFloat() && ev.y in 0f..height.toFloat()) {
            performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
            set(!on, true)
            listener?.invoke(this, on)
        }
        return true
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        // piste éteinte
        rect.set(0f, 0f, w, h)
        paint.shader = null; paint.color = Pal.track
        canvas.drawRoundRect(rect, h, h, paint)
        // piste « inondée » : le dégradé apparaît avec la position du bouton
        val flood = pos.coerceIn(0f, 1f)
        if (flood > 0.01f) {
            paint.shader = android.graphics.LinearGradient(0f, 0f, w, 0f, Pal.IND, Pal.CY, android.graphics.Shader.TileMode.CLAMP)
            paint.alpha = (flood * 255).toInt()
            canvas.drawRoundRect(rect, h, h, paint)
            paint.shader = null; paint.alpha = 255
        }
        // bouton : traînée (étiré) pendant le déplacement
        val r = h / 2f - context.dp(4)
        val x0 = h / 2f; val x1 = w - h / 2f
        val cx = x0 + (x1 - x0) * pos
        val rx = r * (1f + 0.75f * stretch); val ry = r * (1f - 0.18f * stretch)
        paint.color = Color.WHITE
        rect.set(cx - rx, h / 2f - ry, cx + rx, h / 2f + ry)
        canvas.drawRoundRect(rect, ry, ry, paint)
    }
}

/**
 * Curseur « sakuga » : le bouton s'étire en goutte et traîne derrière ton doigt (ressort), des petits nuages se
 * forment quand tu glisses vite, et une mini-explosion part quand tu relâches. En mode turbo : curseur simple.
 */
class FxSlider(c: Context) : View(c) {
    var max = 100
    private var p = 0
    var progress: Int
        get() = p
        set(v) {
            p = v.coerceIn(0, max.coerceAtLeast(1))
            if (!dragging) { targetX = xFor(frac()); if (Store.turbo || width == 0) x = targetX; invalidate() }
        }
    var onStart: (() -> Unit)? = null
    var onStop: ((Int) -> Unit)? = null
    var onMove: ((Int) -> Unit)? = null
    /** Couleur de la piste (par défaut celle du thème) : utile sur fond sombre comme la vidéo. */
    var trackColor: Int? = null

    private var x = 0f; private var vel = 0f; private var targetX = 0f
    private var dragging = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = c.dp(2).toFloat() }
    private val rect = RectF()
    private val pad = c.dp(14).toFloat()

    private fun frac() = if (max <= 0) 0f else p.toFloat() / max
    private fun xFor(f: Float) = pad + (width - 2 * pad) * f

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { targetX = xFor(frac()); x = targetX }

    private fun moveTo(px: Float) {
        val f = ((px - pad) / (width - 2 * pad)).coerceIn(0f, 1f)
        p = (f * max).toInt(); targetX = xFor(f)
        if (Store.turbo) x = targetX
        invalidate()
        onMove?.invoke(p)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragging = true; parent?.requestDisallowInterceptTouchEvent(true); onStart?.invoke(); moveTo(ev.x) }
            MotionEvent.ACTION_MOVE -> moveTo(ev.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false; invalidate()
                onStop?.invoke(p)
                if (ev.actionMasked == MotionEvent.ACTION_UP) Fx.burstAt(this, targetX, height / 2f, context.dp(18).toFloat(), context.dp(18).toFloat(), null, true, 0.55f)
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val cy = height / 2f
        val th = context.dp(6).toFloat()
        rect.set(pad, cy - th / 2f, w - pad, cy + th / 2f)
        paint.shader = null; paint.color = trackColor ?: Pal.track
        canvas.drawRoundRect(rect, th, th, paint)
        if (x > pad) {
            rect.set(pad, cy - th / 2f, x, cy + th / 2f)
            paint.shader = android.graphics.LinearGradient(pad, 0f, w - pad, 0f, Pal.IND, Pal.CY, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, th, th, paint)
            paint.shader = null
        }
        val stretch = if (Store.turbo) 0f else (kotlin.math.abs(vel) / context.dp(10)).coerceIn(0f, 1f)
        val r = context.dp(9) * (if (dragging) 1.15f else 1f)
        // petits nuages derrière le bouton quand ça va vite
        if (stretch > 0.35f) {
            val dir = if (vel > 0) -1f else 1f
            paint.color = Color.WHITE; ring.color = Pal.CY; ring.alpha = (stretch * 255).toInt()
            for (k in 1..3) {
                val px = x + dir * (r * (1f + 0.9f * stretch) + k * context.dp(7))
                val pr = context.dp(4) * stretch * (1.1f - k * 0.18f)
                canvas.drawCircle(px, cy - (k % 2) * context.dp(2), pr, paint)
                canvas.drawCircle(px, cy - (k % 2) * context.dp(2), pr, ring)
            }
        }
        // bouton en goutte
        val rx = r * (1f + 1.0f * stretch); val ry = r * (1f - 0.3f * stretch)
        rect.set(x - rx, cy - ry, x + rx, cy + ry)
        paint.color = Color.WHITE; ring.color = Pal.IND; ring.alpha = 255
        canvas.drawRoundRect(rect, ry, ry, paint); canvas.drawRoundRect(rect, ry, ry, ring)
        // ressort : le bouton rattrape sa cible avec un petit rebond
        if (!Store.turbo) {
            vel += (targetX - x) * 0.18f; vel *= 0.72f; x += vel
            if (kotlin.math.abs(targetX - x) > 0.4f || kotlin.math.abs(vel) > 0.4f) postInvalidateOnAnimation()
            else { x = targetX; vel = 0f }
        }
    }
}
