package com.rahim.tempo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.TextView
import android.widget.LinearLayout
import android.os.Environment
import android.os.StatFs
import android.view.animation.DecelerateInterpolator

object Pal {
    var dark = true
    val bg get() = if (dark) 0xFF080B16.toInt() else 0xFFF4F6FD.toInt()
    val card get() = if (dark) 0xFF141A33.toInt() else 0xFFFFFFFF.toInt()
    val ink get() = if (dark) 0xFFE8ECFF.toInt() else 0xFF111633.toInt()
    val mut get() = if (dark) 0xFF8D96B8.toInt() else 0xFF5B6385.toInt()
    val IND = 0xFF6366F1.toInt()
    val CY = 0xFF22D3EE.toInt()
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun round(color: Int, r: Float, strokeW: Int = 0, strokeC: Int = 0) = GradientDrawable().apply {
    setColor(color); cornerRadius = r
    if (strokeW > 0) setStroke(strokeW, strokeC)
}

fun Context.label(s: String, size: Float = 15f, color: Int = Pal.ink, bold: Boolean = false) = TextView(this).apply {
    text = s; textSize = size; setTextColor(color)
    if (bold) setTypeface(typeface, Typeface.BOLD)
}

fun Context.pill(s: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
    text = s; textSize = 15f; gravity = Gravity.CENTER
    setTypeface(typeface, Typeface.BOLD)
    setPadding(dp(18), dp(14), dp(18), dp(14))
    if (filled) {
        setTextColor(Color.WHITE)
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.IND, Pal.CY))
            .apply { cornerRadius = dp(28).toFloat() }
    } else {
        setTextColor(Pal.IND)
        background = round(Color.TRANSPARENT, dp(28).toFloat(), dp(2), Pal.IND)
    }
    setOnClickListener { onClick() }
}

fun fmt(b: Long): String = when {
    b >= 1L shl 30 -> "%.2f Go".format(b / 1073741824.0)
    b >= 1L shl 20 -> "%.1f Mo".format(b / 1048576.0)
    b >= 1024 -> "${b / 1024} Ko"
    else -> "$b o"
}

fun dur(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

fun iconFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg", "png", "gif", "webp" -> "🖼"
    "mp4", "mkv", "3gp", "webm" -> "🎬"
    "mp3", "m4a", "wav", "ogg", "aac" -> "🎵"
    "apk" -> "🤖"
    "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "txt" -> "📄"
    "zip", "rar", "7z" -> "🗜"
    else -> "📁"
}

/** Radar animé : anneaux qui s'étendent pendant la recherche / la visibilité. */
class PulseView(c: Context) : View(c) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2600; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }
    var active = false
        set(v) {
            if (v == field) return
            field = v
            if (v) anim.start() else { anim.cancel(); t = 0f; invalidate() }
        }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val max = minOf(width, height) / 2f
        if (active) for (i in 0..2) {
            val k = (t + i / 3f) % 1f
            ring.color = Pal.CY
            ring.alpha = ((1f - k) * 170).toInt()
            canvas.drawCircle(cx, cy, max * (0.3f + 0.7f * k), ring)
        }
        val r = max * 0.28f
        core.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, Pal.IND, Pal.CY, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, core)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 5f }
        canvas.drawRoundRect(cx - r * .32f, cy - r * .55f, cx + r * .32f, cy + r * .55f, 8f, 8f, p)
    }

    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
}


/** Stockage interne : capacité réelle, utilisé, libre, et capacité « commerciale » estimée. */
object Storage {
    val total: Long; val free: Long
    init {
        val st = StatFs(Environment.getExternalStorageDirectory().path)
        total = st.blockCountLong * st.blockSizeLong; free = st.availableBytes
    }
    val used get() = total - free
    val nominalGb: Int get() {
        val gb = total / 1e9
        return listOf(8, 16, 32, 64, 128, 256, 512, 1024).firstOrNull { it >= gb } ?: gb.toInt()
    }
}

/** État vide : pastille dégradée + titre + explication. */
fun Context.emptyState(icon: String, title: String, sub: String): View = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
    setPadding(dp(24), dp(48), dp(24), dp(24))
    addView(TextView(context).apply {
        text = icon; textSize = 34f; gravity = Gravity.CENTER
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Pal.IND, Pal.CY)).apply { shape = GradientDrawable.OVAL }
    }, LinearLayout.LayoutParams(dp(88), dp(88)))
    addView(label(title, 18f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(6)) })
    addView(label(sub, 14f, Pal.mut).apply { gravity = Gravity.CENTER })
}

/** Carte « Stockage » : barre animée, utilisé / libre / total exact en octets. */
fun Context.storageCard(): View {
    val t = Storage.total; val frac = (Storage.used.toFloat() / t).coerceIn(0.01f, 1f)
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(18))
        background = round(Pal.card, dp(20).toFloat(), dp(1), if (Pal.dark) 0xFF232B4D.toInt() else 0xFFDDE2F3.toInt())
    }
    card.addView(label("Stockage du téléphone", 16f, bold = true))
    card.addView(label("${fmt(Storage.used)} utilisés · ${fmt(Storage.free)} libres", 13f, Pal.mut).apply { setPadding(0, dp(2), 0, dp(12)) })
    val bar = LinearLayout(this).apply { background = round(if (Pal.dark) 0xFF232B4D.toInt() else 0xFFE3E7F6.toInt(), dp(5).toFloat()) }
    val fill = View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.IND, Pal.CY)).apply { cornerRadius = dp(5).toFloat() } }
    val rest = View(this)
    bar.addView(fill, LinearLayout.LayoutParams(0, -1, 0.001f)); bar.addView(rest, LinearLayout.LayoutParams(0, -1, 1f))
    card.addView(bar, LinearLayout.LayoutParams(-1, dp(10)))
    ValueAnimator.ofFloat(0.001f, frac).apply {
        duration = 800; interpolator = DecelerateInterpolator()
        addUpdateListener {
            val f = it.animatedValue as Float
            (fill.layoutParams as LinearLayout.LayoutParams).weight = f; (rest.layoutParams as LinearLayout.LayoutParams).weight = 1f - f
            bar.requestLayout()
        }; start()
    }
    card.addView(label("Capacité : ${fmt(t)} (%,d octets)".format(t), 13f).apply { setPadding(0, dp(12), 0, 0) })
    card.addView(label("Modèle vendu : ~${Storage.nominalGb} Go (le système en occupe une partie)", 12f, Pal.mut))
    return card
}


/** Avatars de profil : choisis dans Réglages, envoyés à l'autre téléphone avec le nom. */
object Avatars {
    val emojis = listOf("🦊", "🐼", "🐯", "🦁", "🐸", "🐙", "🦄", "🐵", "🐧", "🦉", "🐳", "🚀")
    private val cols = listOf(
        0xFFF97316 to 0xFFFBBF24, 0xFF64748B to 0xFF94A3B8, 0xFFEAB308 to 0xFFF59E0B, 0xFFD97706 to 0xFFFBBF24,
        0xFF10B981 to 0xFF34D399, 0xFF8B5CF6 to 0xFFA78BFA, 0xFFEC4899 to 0xFFF472B6, 0xFF92400E to 0xFFB45309,
        0xFF0EA5E9 to 0xFF22D3EE, 0xFF6366F1 to 0xFF818CF8, 0xFF3B82F6 to 0xFF22D3EE, 0xFFEF4444 to 0xFFF97316
    )
    fun colorPair(i: Int) = cols[i].first.toInt() to cols[i].second.toInt()
    /** Nom envoyé aux autres : « 3|Rahim ». */
    fun wire(): String = "${Store.avatar}|${Store.deviceName}"
    /** Nom reçu → « 🦁  Rahim » (anciens appareils sans avatar : 📱). */
    fun display(raw: String): String {
        val m = Regex("^(\\d{1,2})\\|(.*)$").find(raw)
        return if (m != null) "${emojis[m.groupValues[1].toInt() % emojis.size]}  ${m.groupValues[2]}" else "📱  $raw"
    }
}

fun Context.avatarView(i: Int, sizeDp: Int, selected: Boolean = false): TextView = TextView(this).apply {
    val k = ((i % Avatars.emojis.size) + Avatars.emojis.size) % Avatars.emojis.size
    text = Avatars.emojis[k]; textSize = sizeDp * 0.45f; gravity = Gravity.CENTER
    val c = Avatars.colorPair(k)
    background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c.first, c.second)).apply {
        shape = GradientDrawable.OVAL
        if (selected) setStroke(dp(3), Pal.IND)
    }
}

/** Boîte de dialogue aux couleurs de l'appli : carte arrondie, boutons pilule. */
fun android.app.Activity.styledDialog(title: String, msg: String? = null, body: View? = null,
    ok: String = "OK", cancel: String? = "Annuler", dismissOnOk: Boolean = true, onCancel: () -> Unit = {}, onOk: () -> Unit): android.app.Dialog {
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(22), dp(22), dp(18))
        background = round(Pal.card, dp(26).toFloat(), dp(1), if (Pal.dark) 0xFF2A3358.toInt() else 0xFFDDE2F3.toInt())
    }
    box.addView(label(title, 20f, bold = true))
    if (msg != null) box.addView(label(msg, 14f, Pal.mut).apply { setPadding(0, dp(10), 0, 0) })
    if (body != null) box.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
    val btns = LinearLayout(this)
    val d = android.app.Dialog(this)
    d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
    if (cancel != null) btns.addView(pill(cancel, false) { d.dismiss(); onCancel() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
    btns.addView(pill(ok, true) { if (dismissOnOk) d.dismiss(); onOk() }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = if (cancel != null) dp(6) else 0 })
    box.addView(btns, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
    d.setContentView(box)
    d.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        setLayout((resources.displayMetrics.widthPixels * 0.9f).toInt(), -2)
        setDimAmount(0.6f)
        setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    return d
}


/**
 * Écran de lancement : un homme en costume entre par la gauche (côté Envoyer), marche (jambes à genoux, bras opposés,
 * balancement du corps), se tourne face à l'écran, cligne des yeux, sort son téléphone de sa poche, le montre,
 * le lance en l'air en le suivant du regard puis repart à droite, passant derrière le logo qui prend sa place au milieu de l'écran. Un tap passe l'animation.
 */
class SplashView(c: Context, private val onDone: () -> Unit) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 6400; interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) { onDone() }
        })
    }
    init { isClickable = true; setOnClickListener { anim.end() }; anim.start() }

    private fun sn(x: Float) = Math.sin(x.toDouble()).toFloat()
    private fun cs(x: Float) = Math.cos(x.toDouble()).toFloat()
    private fun seg(v: Float, a: Float, b: Float) = ((v - a) / (b - a)).coerceIn(0f, 1f)
    private fun ease(x: Float) = x * x * (3f - 2f * x)
    private fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k

    // bras droit : angle d'épaule et pliure du coude, image par image (repos, poche, sortie, montre, élan, lancer, retour)
    private val kt = floatArrayOf(0f, 0.47f, 0.51f, 0.56f, 0.62f, 0.67f, 0.69f, 0.715f, 0.80f, 1f)
    private val ka = floatArrayOf(0.06f, 0.06f, 0.35f, 0.35f, 0.5f, 0.5f, 0.1f, 2.6f, 0.06f, 0.06f)
    private val kb = floatArrayOf(0.1f, 0.1f, -0.5f, -0.5f, 1.6f, 1.6f, 0.2f, 0.3f, 0.1f, 0.1f)
    private fun key(arr: FloatArray, v: Float): Float {
        var i = 0
        while (i < kt.size - 2 && v >= kt[i + 1]) i++
        return lerp(arr[i], arr[i + 1], ease(seg(v, kt[i], kt[i + 1])))
    }

    private fun fillP(col: Int, a: Int = 255) { p.style = Paint.Style.FILL; p.shader = null; p.color = col; p.alpha = a.coerceIn(0, 255) }
    private fun oval(cv: Canvas, x: Float, y: Float, rx: Float, ry: Float) { cv.drawOval(x - rx, y - ry, x + rx, y + ry, p) }
    private fun line(cv: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, w: Float, col: Int, a: Int = 255) {
        p.style = Paint.Style.STROKE; p.shader = null; p.strokeWidth = w; p.strokeCap = Paint.Cap.ROUND; p.color = col; p.alpha = a.coerceIn(0, 255)
        cv.drawLine(x1, y1, x2, y2, p)
    }

    override fun onDraw(cv: Canvas) {
        cv.drawColor(Pal.bg)
        // marche lente puis le reste de la scène : u = temps de scène (0..1)
        val u = if (t < 0.35f) t / 0.35f * 0.34f else 0.34f + (t - 0.35f) / 0.65f * 0.66f
        val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2
        val H = h * 0.30f; val feetY = h * 0.80f
        val logoR = minOf(w, h) * 0.15f; val logoY = h * 0.46f
        val suit = 0xFF4338CA.toInt(); val suitDk = 0xFF3730A3.toInt(); val pants = 0xFF312E81.toInt()
        val skin = 0xFFF2C6A0.toInt(); val hair = 0xFF1F2937.toInt()

        val walk = seg(u, 0f, 0.34f); val ew = ease(walk)
        val turn = ease(seg(u, 0.33f, 0.40f)) * (1f - ease(seg(u, 0.745f, 0.79f))); val sw = 1f - turn
        val xo = ease(seg(u, 0.745f, 0.99f))
        val x = if (u < 0.745f) lerp(-0.12f * w, cx, ew) else lerp(cx, w + 0.3f * H, xo)
        val ph = (ew + xo) * 4f * Math.PI.toFloat()
        val bob = Math.abs(sn(ph)) * 0.008f * H * sw
        val bx = x + 0.035f * H * sw
        val bw = 0.55f + 0.45f * turn
        val hipY = feetY - 0.42f * H - bob
        val topY = feetY - 0.76f * H - bob + sn(u * 50f) * 0.003f * H * turn
        val shY = topY + 0.05f * H
        val lx0 = bx - 0.14f * H * bw; val rx0 = bx + 0.14f * H * bw
        val seg1 = 0.16f * H

        // bras droit (clés) + bras gauche (relâché)
        val aR = key(ka, u) - sn(ph) * 0.5f * sw
        val bR = key(kb, u) + 0.35f * sw
        val eRx = rx0 + seg1 * sn(aR); val eRy = shY + seg1 * cs(aR)
        val hRx = eRx + seg1 * sn(aR + bR); val hRy = eRy + seg1 * cs(aR + bR)
        val dirL = lerp(1f, -1f, turn)
        val aL = 0.06f * turn + sn(ph) * 0.5f * sw
        val bL = 0.35f * sw + 0.1f * turn
        val eLx = lx0 + dirL * seg1 * sn(aL); val eLy = shY + seg1 * cs(aL)
        val hLx = eLx + dirL * seg1 * sn(aL + bL); val hLy = eLy + seg1 * cs(aL + bL)

        // regard et clignements
        val d1 = ease(seg(u, 0.55f, 0.59f)); val d2 = ease(seg(u, 0.67f, 0.72f))
        val d3 = ease(seg(u, 0.77f, 0.80f))
        val ly = 0.8f * d1 * (1f - d2) - 1f * d2 * (1f - d3)
        var blink = 0f
        for (cc in floatArrayOf(0.43f, 0.585f, 0.77f)) blink = Math.max(blink, 1f - Math.abs(u - cc) / 0.012f)
        val eyeOpen = 1f - blink.coerceIn(0f, 1f)

        val phW = 0.035f * H; val phH = 0.06f * H
        fun phone(px: Float, py: Float, rot: Float, sc: Float, al: Int, lit: Float) {
            cv.save(); cv.translate(px, py); cv.rotate(rot); cv.scale(sc, sc)
            fillP(0xFF111827.toInt(), al); cv.drawRoundRect(-phW, -phH, phW, phH, 6f, 6f, p)
            if (lit > 0f) {
                p.shader = LinearGradient(-phW, -phH, phW, phH, Pal.IND, Pal.CY, Shader.TileMode.CLAMP)
                p.alpha = (lit * al).toInt(); cv.drawRoundRect(-phW * 0.8f, -phH * 0.85f, phW * 0.8f, phH * 0.85f, 4f, 4f, p); p.shader = null
            }
            p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Pal.CY; p.alpha = al
            cv.drawRoundRect(-phW, -phH, phW, phH, 6f, 6f, p)
            cv.restore()
        }

        // ── l'homme (s'efface en douceur après le lancer) ──
        run {
            fillP(Pal.ink, 38); oval(cv, x, feetY + 0.012f * H, 0.17f * H, 0.03f * H)
            // jambes : cuisse + tibia, genou qui se plie pendant le pas, chaussures
            for (sd in intArrayOf(-1, 1)) {
                val hx = x + sd * 0.055f * H * (0.25f + 0.75f * turn)
                val th = sd * sn(ph) * 0.55f * sw + sd * 0.025f * turn
                val flex = 0.9f * Math.max(0f, sd * cs(ph)) * sw
                val kx = hx + 0.21f * H * sn(th); val ky = hipY + 0.21f * H * cs(th)
                val sh = th - flex
                val fx = kx + 0.21f * H * sn(sh); val fy = ky + 0.21f * H * cs(sh)
                line(cv, hx, hipY, kx, ky, 0.088f * H, pants); line(cv, kx, ky, fx, fy, 0.076f * H, pants)
                val off = 0.03f * H * sw
                fillP(0xFF111827.toInt()); cv.drawRoundRect(fx - 0.05f * H + off, fy - 0.012f * H, fx + 0.06f * H + off, fy + 0.03f * H, 9f, 9f, p)
            }
            // bras gauche (derrière le corps)
            line(cv, lx0, shY, eLx, eLy, 0.07f * H, suit); line(cv, eLx, eLy, hLx, hLy, 0.062f * H, suit)
            fillP(skin); cv.drawCircle(hLx, hLy, 0.032f * H, p)
            // torse, chemise, cravate, revers, pochette
            val tw = 0.135f * H * bw
            fillP(suit); cv.drawRoundRect(bx - tw, topY, bx + tw, hipY + 0.02f * H, 0.06f * H, 0.06f * H, p)
            if (turn > 0.5f) {
                val ca = ((turn - 0.5f) * 2f * 255).toInt()
                val v = Path().apply { moveTo(bx - 0.05f * H, topY); lineTo(bx + 0.05f * H, topY); lineTo(bx, topY + 0.12f * H); close() }
                fillP(Color.WHITE, ca); cv.drawPath(v, p)
                val tie = Path().apply { moveTo(bx - 0.013f * H, topY + 0.02f * H); lineTo(bx + 0.013f * H, topY + 0.02f * H); lineTo(bx + 0.02f * H, topY + 0.16f * H); lineTo(bx, topY + 0.2f * H); lineTo(bx - 0.02f * H, topY + 0.16f * H); close() }
                fillP(Pal.CY, ca); cv.drawPath(tie, p)
                line(cv, bx - 0.05f * H, topY, bx - 0.012f * H, topY + 0.22f * H, 0.012f * H, suitDk, ca)
                line(cv, bx + 0.05f * H, topY, bx + 0.012f * H, topY + 0.22f * H, 0.012f * H, suitDk, ca)
                fillP(0xFFE0F2FE.toInt(), ca); cv.drawRoundRect(bx - 0.095f * H, topY + 0.12f * H, bx - 0.055f * H, topY + 0.134f * H, 3f, 3f, p)
                fillP(suitDk, ca); cv.drawCircle(bx, topY + 0.27f * H, 0.008f * H, p); cv.drawCircle(bx, topY + 0.31f * H, 0.008f * H, p)
            }
            // cou, tête, cheveux, oreille
            val hy = topY - 0.078f * H - bob * 0.5f; val hr = 0.085f * H
            val hx0 = bx + 0.01f * H * sw
            fillP(skin); cv.drawRect(hx0 - 0.022f * H, hy + hr * 0.7f, hx0 + 0.022f * H, topY + 0.02f * H, p)
            fillP(skin); cv.drawCircle(hx0, hy, hr, p)
            fillP(0xFFE0B08A.toInt(), (sw * 255).toInt()); cv.drawCircle(hx0 - 0.012f * H, hy + 0.012f * H, 0.018f * H, p)
            fillP(0xFFE0B08A.toInt(), (turn * 255).toInt()); cv.drawCircle(hx0 - hr, hy + 0.01f * H, 0.016f * H, p); cv.drawCircle(hx0 + hr, hy + 0.01f * H, 0.016f * H, p)
            fillP(hair); cv.drawArc(RectF(hx0 - hr, hy - hr, hx0 + hr, hy + hr), 180f, 180f, true, p)
            oval(cv, hx0 - 0.04f * H * sw, hy - 0.012f * H, 0.052f * H, 0.062f * H)
            // visage : de profil pendant la marche, de face ensuite, yeux qui suivent le téléphone
            val fOff = 0.045f * H * sw; val fy = ly * 0.02f * H
            val ey = hy + 0.008f * H + fy; val er = 0.019f * H
            val np = Path().apply { moveTo(hx0 + hr - 0.004f * H, hy + 0.01f * H); lineTo(hx0 + hr + 0.022f * H, hy + 0.04f * H); lineTo(hx0 + hr - 0.004f * H, hy + 0.045f * H); close() }
            fillP(skin, (sw * 255).toInt()); cv.drawPath(np, p)
            for (sd in intArrayOf(-1, 1)) {
                val ea = if (sd == 1) 255 else (turn * 255).toInt()
                val ex = hx0 + fOff + sd * 0.032f * H * turn
                fillP(Color.WHITE, ea); oval(cv, ex, ey, er, Math.max(er * eyeOpen, 0.002f * H))
                if (eyeOpen > 0.3f) { fillP(hair, ea); oval(cv, ex + 0.004f * H * turn, ey + ly * 0.007f * H, 0.009f * H, 0.009f * H * eyeOpen) }
                line(cv, ex - 0.02f * H, ey - 0.032f * H + ly * 0.008f * H, ex + 0.02f * H, ey - 0.034f * H + ly * 0.012f * H, 0.008f * H, hair, ea)
            }
            p.style = Paint.Style.STROKE; p.strokeWidth = 0.007f * H; p.color = 0xFF92400E.toInt(); p.alpha = 255; p.strokeCap = Paint.Cap.ROUND
            cv.drawArc(RectF(hx0 + fOff - 0.025f * H, hy + 0.03f * H + fy, hx0 + fOff + 0.025f * H, hy + 0.06f * H + fy), 20f, 140f, false, p)
            // bras droit (au-dessus du torse) + téléphone en main
            line(cv, rx0, shY, eRx, eRy, 0.07f * H, suit); line(cv, eRx, eRy, hRx, hRy, 0.062f * H, suit)
            fillP(skin); cv.drawCircle(hRx, hRy, 0.032f * H, p)
            if (u >= 0.54f && u < 0.715f) phone(hRx, hRy - 0.045f * H, 8f, 1f, (seg(u, 0.54f, 0.57f) * 255).toInt(), seg(u, 0.58f, 0.64f))
        }

        // ── le téléphone vole puis devient le logo ──
        val k = seg(u, 0.715f, 0.89f); var m = 0f
        if (u >= 0.715f) {
            val ex = rx0 + seg1 * sn(2.6f); val ey2 = shY + seg1 * cs(2.6f)
            val sx = ex + seg1 * sn(2.9f); val sy = ey2 + seg1 * cs(2.9f) - 0.04f * H
            val e = ease(k)
            val px = lerp(sx, cx, e); val py = lerp(sy, logoY, 1f - (1f - k) * (1f - k)) - sn(k * 3.1416f) * 0.22f * H
            m = seg(k, 0.7f, 1f)
            if (m < 1f) phone(px, py, 720f * (1f - e), lerp(1f, logoR * 1.15f / phH, e), ((1f - m) * 255).toInt(), 1f - m)
        }
        if (m > 0f) {
            val e = ease(m); val r = logoR * e
            p.style = Paint.Style.FILL; p.shader = LinearGradient(cx - r, logoY - r, cx + r, logoY + r, Pal.IND, Pal.CY, Shader.TileMode.CLAMP)
            p.alpha = 255; cv.drawCircle(cx, logoY, r, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = Color.WHITE; p.alpha = 255
            cv.drawRoundRect(cx - r * .32f, logoY - r * .55f, cx + r * .32f, logoY + r * .55f, 10f, 10f, p)
        }
        for (i in 0..2) {
            val rk = seg(u, 0.86f + i * 0.03f, 0.99f + i * 0.03f)
            if (rk > 0f && rk < 1f) {
                p.style = Paint.Style.STROKE; p.shader = null; p.strokeWidth = 4f; p.color = Pal.CY; p.alpha = ((1f - rk) * 150).toInt()
                cv.drawCircle(cx, logoY, logoR * (1f + rk * 2.6f), p)
            }
        }
        val ta = seg(u, 0.89f, 0.96f)
        p.style = Paint.Style.FILL; p.shader = null; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
        p.textSize = context.dp(34).toFloat(); p.color = Pal.ink; p.alpha = (ta * 255).toInt()
        cv.drawText("Tempo", cx, logoY + logoR + context.dp(52) + (1f - ta) * context.dp(14), p)
    }

    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
}
