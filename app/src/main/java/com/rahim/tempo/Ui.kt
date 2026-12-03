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
    /** Mode turbo : toute l'appli passe en rouge feu. */
    private val t get() = Store.turbo
    val bg get() = if (t) (if (dark) 0xFF1A0605.toInt() else 0xFFFFF1ED.toInt()) else if (dark) 0xFF080B16.toInt() else 0xFFF4F6FD.toInt()
    val card get() = if (t) (if (dark) 0xFF2C0E0A.toInt() else 0xFFFFFFFF.toInt()) else if (dark) 0xFF141A33.toInt() else 0xFFFFFFFF.toInt()
    val ink get() = if (t) (if (dark) 0xFFFFEDE8.toInt() else 0xFF3A0B05.toInt()) else if (dark) 0xFFE8ECFF.toInt() else 0xFF111633.toInt()
    val mut get() = if (t) (if (dark) 0xFFD39A92.toInt() else 0xFF8A4A42.toInt()) else if (dark) 0xFF8D96B8.toInt() else 0xFF5B6385.toInt()
    val IND get() = if (t) 0xFFE8200C.toInt() else 0xFF6366F1.toInt()
    val CY get() = if (t) 0xFFFF7A00.toInt() else 0xFF22D3EE.toInt()
    /** Bordures, pistes de barres, champs de saisie, fond de sélection (suivent le mode turbo). */
    val line get() = if (t) (if (dark) 0xFF4A1A12.toInt() else 0xFFFFCFC4.toInt()) else if (dark) 0xFF232B4D.toInt() else 0xFFDDE2F3.toInt()
    val track get() = if (t) (if (dark) 0xFF4A1A12.toInt() else 0xFFFFD9CF.toInt()) else if (dark) 0xFF232B4D.toInt() else 0xFFE3E7F6.toInt()
    val field get() = if (t) (if (dark) 0xFF220806.toInt() else 0xFFFFE6E0.toInt()) else if (dark) 0xFF0E1329.toInt() else 0xFFF1F3FB.toInt()
    val tint get() = (IND and 0xFFFFFF) or 0x22000000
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
    Fx.squash(this)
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
    addView(GlyphView(context, when (icon) { "🔒" -> "lock"; "📂" -> "folder"; "📤" -> "up"; "📥" -> "down"; else -> "file" }).apply {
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
        background = round(Pal.card, dp(20).toFloat(), dp(1), Pal.line)
    }
    card.addView(label("Stockage du téléphone", 16f, bold = true))
    // deux gros chiffres bien visibles : ce qui est utilisé ET ce qui reste
    val stats = LinearLayout(this).apply { setPadding(0, dp(10), 0, dp(14)) }
    fun stat(title: String, value: String, color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(label(title, 12f, Pal.mut))
        addView(label(value, 22f, color, true))
    }
    stats.addView(stat("Utilisé", fmt(Storage.used), Pal.IND), LinearLayout.LayoutParams(0, -2, 1f))
    stats.addView(stat("Libre (il reste)", fmt(Storage.free), Pal.CY), LinearLayout.LayoutParams(0, -2, 1f))
    card.addView(stats, LinearLayout.LayoutParams(-1, -2))
    val bar = LinearLayout(this).apply { background = round(Pal.track, dp(5).toFloat()) }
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
    fun display(raw0: String): String {
        val raw = raw0.replace(Regex("~[A-Z0-9]{8}\$"), "")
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
        background = round(Pal.card, dp(26).toFloat(), dp(1), Pal.line)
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
 * Écran de lancement « sakuga » (3,2 s) : le « t » flotte en haut, tombe en accélérant, s'écrase au sol (arrêt sur image, pointes, nuages et ドン!), rebondit en ressort,
 * le point cyan tombe dessus avec des ondes, puis « empo » se trace. Un tap passe l'animation.
 */
class SplashView(c: Context, private val onDone: () -> Unit) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var fw = 0f    // chronologie totale (0..1)
    private val stem = Path().apply { moveTo(54.8f, 30.8f); lineTo(54.8f, 64.4f); quadTo(54.8f, 78.8f, 69.2f, 78.8f) }
    private val bar = Path().apply { moveTo(37.2f, 43.6f); lineTo(74f, 43.6f) }
    private val eP = Path().apply { moveTo(91.1f, 61.6f); lineTo(127.1f, 61.6f); arcTo(RectF(91.1f, 43.6f, 127.1f, 79.6f), 0f, -180f); arcTo(RectF(91.1f, 43.6f, 127.1f, 79.6f), -180f, -135f) }
    private val mP = Path().apply {
        moveTo(144.1f, 79.6f); lineTo(144.1f, 61.6f); arcTo(RectF(144.1f, 43.6f, 166.1f, 79.6f), 180f, 180f)
        lineTo(166.1f, 79.6f); lineTo(166.1f, 61.6f); arcTo(RectF(166.1f, 43.6f, 188.1f, 79.6f), 180f, 180f)
        lineTo(188.1f, 79.6f)
    }
    private val pP = Path().apply { moveTo(205.1f, 98f); lineTo(205.1f, 61.6f); arcTo(RectF(205.1f, 43.6f, 241.1f, 79.6f), 180f, 180f); arcTo(RectF(205.1f, 43.6f, 241.1f, 79.6f), 0f, 180f) }
    private val oP = Path().apply { moveTo(258.1f, 61.6f); arcTo(RectF(258.1f, 43.6f, 294.1f, 79.6f), 180f, 180f); arcTo(RectF(258.1f, 43.6f, 294.1f, 79.6f), 0f, 180f) }
    private val stemM = PathMeasure(stem, false)
    private val barM = PathMeasure(bar, false)
    private val eM = PathMeasure(eP, false)
    private val mM = PathMeasure(mP, false)
    private val pM = PathMeasure(pP, false)
    private val oM = PathMeasure(oP, false)
    private val seg = Path()
    private val spike = Path()
    private val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val lav = 0xFFEDE9FE.toInt()
    private var sfx: Bitmap? = null
    private val sfxPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3200; interpolator = LinearInterpolator()
        addUpdateListener { fw = it.animatedValue as Float; invalidate() }
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) { onDone() }
        })
    }
    init { isClickable = true; setOnClickListener { anim.end() }; anim.start() }

    private fun ph(a: Float, b: Float): Float = ((fw - a) / (b - a)).coerceIn(0f, 1f)
    private fun easeOut(x: Float): Float { val k = 1f - x; return 1f - k * k * k }
    private fun back(x: Float): Float { val k = x - 1f; return 1f + 2.7f * k * k * k + 1.7f * k * k }

    private fun trace(canvas: Canvas, m: PathMeasure, f: Float, w: Float, color: Int) {
        if (f <= 0f) return
        seg.reset()
        m.getSegment(0f, m.length * f, seg, true)
        seg.rLineTo(0f, 0f)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = w; p.color = color
        canvas.drawPath(seg, p)
    }

    /** Explosion « sakuga » (en unités du logo) : 12 pointes autour d'une zone bw × bh et 4 nuages aux coins. */
    private fun burst(canvas: Canvas, cx: Float, cy: Float, bw: Float, bh: Float, k: Float) {
        if (k <= 0f || k >= 1f) return
        val e = 1f - (1f - k) * (1f - k) * (1f - k)
        val fade = 1f - k
        val len = 26f * e
        for (i in 0 until 12) {
            val ang = Math.toRadians(i * 30.0 + 8.0); val half = Math.toRadians(8.0)
            val ca = Math.cos(ang).toFloat(); val sa = Math.sin(ang).toFloat()
            val rx = bw / 2f; val ry = bh / 2f
            spike.reset()
            spike.moveTo(cx + Math.cos(ang - half).toFloat() * rx, cy + Math.sin(ang - half).toFloat() * ry)
            spike.lineTo(cx + ca * (rx + len), cy + sa * (ry + len))
            spike.lineTo(cx + Math.cos(ang + half).toFloat() * rx, cy + Math.sin(ang + half).toFloat() * ry)
            spike.close()
            p.style = Paint.Style.FILL; p.color = lav; p.alpha = (fade * 255).toInt()
            canvas.drawPath(spike, p)
            q.strokeWidth = 1.4f; q.color = Pal.IND; q.alpha = (fade * 255).toInt()
            canvas.drawPath(spike, q)
        }
        val drift = 16f * e
        val r = 4f + 7f * e
        for ((sx, sy) in listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)) {
            val px = cx + sx * (bw / 2f * 0.85f + drift); val py = cy + sy * (bh / 2f * 0.8f + drift * 0.8f)
            p.style = Paint.Style.FILL; p.color = Color.WHITE; p.alpha = (fade * 235).toInt()
            canvas.drawCircle(px, py, r, p); canvas.drawCircle(px + sx * r * 0.7f, py, r * 0.65f, p); canvas.drawCircle(px, py + sy * r * 0.7f, r * 0.6f, p)
            q.strokeWidth = 1.2f; q.color = Pal.CY; q.alpha = (fade * 255).toInt()
            canvas.drawCircle(px, py, r, q)
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Pal.bg)
        val sc = minOf(minOf(width, height) * 0.46f / 108f, width * 0.84f / 268f)
        val cx = width / 2f
        val cy = height / 2f
        val ink = if (Pal.dark) Pal.IND else 0xFF3730A3.toInt()

        canvas.save()
        canvas.translate(cx - 165.6f * sc, cy - 64f * sc)
        canvas.scale(sc, sc)

        // 1) le « t » tombe en traînée (étiré), s'écrase en touchant le sol, puis rebondit en ressort
        // rythme : suspense en haut (le « t » flotte), chute qui accélère, arrêt sur image à l'impact, puis ressort
        val d = ph(0.07f, 0.20f)
        val v = ph(0.24f, 0.42f)
        val yoff: Float; val sx: Float; val sy: Float
        if (fw < 0.07f) { yoff = -90f - 8f * Math.sin(Math.PI * ph(0f, 0.07f).toDouble()).toFloat(); sy = 1f; sx = 1f }
        else if (fw < 0.20f) { yoff = -90f * (1f - d * d * d); sy = 1f + 0.8f * (1f - d); sx = 1f - 0.25f * (1f - d) }
        else if (fw < 0.24f) { yoff = 0f; sy = 0.62f; sx = 1.32f }
        else {
            val sq = (Math.exp(-4.0 * v) * Math.cos(v * 14.0)).toFloat()
            yoff = 0f; sy = 1f - 0.38f * sq; sx = 1f + 0.32f * sq
        }
        val tCol = (ink and 0xFFFFFF) or ((ph(0f, 0.03f) * 255).toInt() shl 24)
        canvas.save()
        canvas.translate(54.8f, 79f + yoff); canvas.scale(sx, sy); canvas.translate(-54.8f, -79f)
        trace(canvas, stemM, 1f, 12.8f, tCol)
        trace(canvas, barM, 1f, 11.2f, tCol)
        canvas.restore()

        // 2) l'impact : pointes + nuages, et le ドン! claque en haut
        burst(canvas, 54.8f, 70f, 56f, 20f, ph(0.20f, 0.42f))
        if (fw >= 0.21f) {
            val b = sfx ?: Fx.sfxBitmap(context, "don").also { sfx = it }
            if (b != null) {
                val sz = back(ph(0.21f, 0.29f))
                val al = if (fw < 0.62f) 255 else ((1f - ph(0.62f, 0.74f)) * 255).toInt()
                val ww = 64f; val hh = ww * b.height / b.width
                sfxPaint.alpha = al.coerceIn(0, 255)
                canvas.save()
                canvas.translate(112f, 22f); canvas.rotate(-9f); canvas.scale(sz, sz)
                dst.set(-ww / 2f, -hh / 2f, ww / 2f, hh / 2f)
                canvas.drawBitmap(b, null, dst, sfxPaint)
                canvas.restore()
            }
        }

        // 2b) ゴゴゴ : le lettrage tremble pendant le suspense, avant la chute
        if (fw < 0.22f) {
            val g = Fx.sfxBitmap(context, "gogo")
            if (g != null) {
                val ww = 60f; val hh = ww * g.height / g.width
                val jx = Math.sin(fw * 160.0).toFloat() * 2f; val jy = Math.sin(fw * 210.0 + 1.0).toFloat() * 2f
                sfxPaint.alpha = (if (fw < 0.16f) 255 else ((1f - ph(0.16f, 0.22f)) * 255).toInt()).coerceIn(0, 255)
                canvas.save()
                canvas.translate(124f + jx, 36f + jy); canvas.rotate(-6f)
                dst.set(-ww / 2f, -hh / 2f, ww / 2f, hh / 2f)
                canvas.drawBitmap(g, null, dst, sfxPaint)
                canvas.restore()
            }
        }

        // 2c) le point cyan atterrit : petite explosion et ポン
        burst(canvas, 72.4f, 32f, 14f, 10f, ph(0.46f, 0.68f))
        if (fw >= 0.47f) {
            val pb = Fx.sfxBitmap(context, "pon")
            if (pb != null) {
                val sz = back(ph(0.47f, 0.55f))
                val al = if (fw < 0.80f) 255 else ((1f - ph(0.80f, 0.92f)) * 255).toInt()
                val ww = 52f; val hh = ww * pb.height / pb.width
                sfxPaint.alpha = al.coerceIn(0, 255)
                canvas.save()
                canvas.translate(138f, 58f); canvas.rotate(8f); canvas.scale(sz, sz)
                dst.set(-ww / 2f, -hh / 2f, ww / 2f, hh / 2f)
                canvas.drawBitmap(pb, null, dst, sfxPaint)
                canvas.restore()
            }
        }

        // 3) le point cyan tombe sur le « t » (écrasement au contact) et des ondes partent
        for (i in 0..2) {
            val k = ph(0.48f + i * 0.05f, 0.84f)
            if (k > 0f && k < 1f) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.color = Pal.CY
                p.alpha = ((1f - k) * 150).toInt()
                canvas.drawCircle(72.4f, 30.8f, 6f + 64f * easeOut(k), p)
            }
        }
        if (fw >= 0.34f) {
            val dd = ph(0.34f, 0.48f)
            val grow = ph(0.34f, 0.37f)
            val y = 30.8f - 50f * (1f - dd * dd)
            val sq = if (dd < 1f) -0.25f * (1f - dd) else Math.sin(Math.PI * ph(0.48f, 0.58f).toDouble()).toFloat() * 0.9f
            val rx = 5.6f * grow * (1f + 0.25f * sq)
            val ry = 5.6f * grow * (1f - 0.3f * sq)
            val base = y + 5.6f * grow
            p.style = Paint.Style.FILL; p.color = Pal.CY
            canvas.drawOval(72.4f - rx, base - 2f * ry, 72.4f + rx, base, p)
        }

        // 4) les lettres e, m, p, o se tracent à la suite
        trace(canvas, eM, easeOut(ph(0.46f, 0.56f)), 11f, ink)
        trace(canvas, mM, easeOut(ph(0.50f, 0.60f)), 11f, ink)
        trace(canvas, pM, easeOut(ph(0.54f, 0.64f)), 11f, ink)
        trace(canvas, oM, easeOut(ph(0.58f, 0.68f)), 11f, ink)
        canvas.restore()
    }

    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
}


/**
 * Nom de l'appli dessiné avec le même trait arrondi que le logo : le « t » (en dégradé indigo → cyan, avec son point cyan)
 * est mis en valeur, « empo » suit dans la couleur du texte.
 */
class WordmarkView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val stem = Path().apply { moveTo(54.8f, 30.8f); lineTo(54.8f, 64.4f); quadTo(54.8f, 78.8f, 69.2f, 78.8f) }
    private val bar = Path().apply { moveTo(37.2f, 43.6f); lineTo(74f, 43.6f) }
    private val eP = Path().apply { moveTo(91.1f, 61.6f); lineTo(127.1f, 61.6f); arcTo(RectF(91.1f, 43.6f, 127.1f, 79.6f), 0f, -180f); arcTo(RectF(91.1f, 43.6f, 127.1f, 79.6f), -180f, -135f) }
    private val mP = Path().apply {
        moveTo(144.1f, 79.6f); lineTo(144.1f, 61.6f); arcTo(RectF(144.1f, 43.6f, 166.1f, 79.6f), 180f, 180f)
        lineTo(166.1f, 79.6f); lineTo(166.1f, 61.6f); arcTo(RectF(166.1f, 43.6f, 188.1f, 79.6f), 180f, 180f)
        lineTo(188.1f, 79.6f)
    }
    private val pP = Path().apply { moveTo(205.1f, 98f); lineTo(205.1f, 61.6f); arcTo(RectF(205.1f, 43.6f, 241.1f, 79.6f), 180f, 180f); arcTo(RectF(205.1f, 43.6f, 241.1f, 79.6f), 0f, 180f) }
    private val oP = Path().apply { moveTo(258.1f, 61.6f); arcTo(RectF(258.1f, 43.6f, 294.1f, 79.6f), 180f, 180f); arcTo(RectF(258.1f, 43.6f, 294.1f, 79.6f), 0f, 180f) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = context.dp(48)
        setMeasuredDimension((h * 268f / 91f).toInt(), h)
    }

    override fun onDraw(canvas: Canvas) {
        val sc = height / 91f
        canvas.save()
        canvas.scale(sc, sc)
        canvas.translate(-31.6f, -13f)
        // le « t » en valeur : dégradé de la couleur du bouton Envoyer
        p.style = Paint.Style.STROKE
        p.shader = LinearGradient(31.6f, 24f, 80f, 86f, Pal.IND, Pal.CY, Shader.TileMode.CLAMP)
        p.strokeWidth = 12.8f; canvas.drawPath(stem, p)
        p.strokeWidth = 11.2f; canvas.drawPath(bar, p)
        // « empo » dans la couleur du texte
        p.shader = null; p.color = Pal.ink; p.strokeWidth = 11f
        canvas.drawPath(eP, p); canvas.drawPath(mP, p); canvas.drawPath(pP, p); canvas.drawPath(oP, p)
        // le point cyan du logo
        p.style = Paint.Style.FILL; p.color = Pal.CY
        canvas.drawCircle(72.4f, 30.8f, 5.6f, p)
        canvas.restore()
    }
}


/** Petite police « trait arrondi » (même style que le logo) pour les titres d'écran. Coordonnées en unités du logo. */
object TitleFont {
    class Gl(val w: Float, val ops: String)
    const val GAP = 15f   // distance entre deux lettres (axe à axe, en plus de la largeur de la lettre)
    const val TOP = 13f   // haut de la zone (accent de é)
    const val H = 91f     // hauteur de la zone (jusqu'au bas des jambages g, q)
    val glyphs: Map<Char, Gl> = mapOf(
        'o' to Gl(36f, "M 0 61.6 E 18 61.6 18 18 180 180 E 18 61.6 18 18 0 180"),
        'a' to Gl(36f, "M 36 43.6 L 36 79.6 M 0 61.6 E 18 61.6 18 18 180 180 E 18 61.6 18 18 0 180"),
        'q' to Gl(36f, "M 36 43.6 L 36 98 M 0 61.6 E 18 61.6 18 18 180 180 E 18 61.6 18 18 0 180"),
        'g' to Gl(36f, "M 0 61.6 E 18 61.6 18 18 180 180 E 18 61.6 18 18 0 180 M 36 43.6 L 36 80 E 18 80 18 18 0 140"),
        'e' to Gl(36f, "M 0 61.6 L 36 61.6 E 18 61.6 18 18 0 -315"),
        'é' to Gl(36f, "M 0 61.6 L 36 61.6 E 18 61.6 18 18 0 -315 M 13 28 L 23 19"),
        'c' to Gl(30.7f, "M 30.73 48.87 E 18 61.6 18 18 -45 -270"),
        'i' to Gl(0f, "M 0 43.6 L 0 79.6 M 0 28 L 0 28.01"),
        'l' to Gl(0f, "M 0 26 L 0 79.6"),
        'h' to Gl(22f, "M 0 26 L 0 79.6 M 0 61.6 E 11 61.6 11 18 180 180 L 22 79.6"),
        'r' to Gl(14.8f, "M 0 43.6 L 0 79.6 M 0 61.6 E 11 61.6 11 18 180 110"),
        's' to Gl(18f, "M 16.79 48.1 E 9 52.6 9 9 -30 -240 E 9 70.6 9 9 -90 240"),
        't' to Gl(36.8f, "M 17.6 30.8 L 17.6 64.4 Q 17.6 78.8 32 78.8 M 0 43.6 L 36.8 43.6"),
        'u' to Gl(22f, "M 0 43.6 L 0 61.6 E 11 61.6 11 18 180 -180 L 22 43.6 M 22 61.6 L 22 79.6"),
        'F' to Gl(30f, "M 0 26 L 0 79.6 M 0 26 L 30 26 M 0 52 L 24 52"),
        'H' to Gl(32f, "M 0 26 L 0 79.6 M 32 26 L 32 79.6 M 0 52 L 32 52"),
        'R' to Gl(32f, "M 0 79.6 L 0 26 L 18 26 E 18 40.5 14.5 14.5 -90 180 L 0 55 M 16 55 L 32 79.6"),
        ' ' to Gl(14f, "")
    )
    private val cache = HashMap<Char, Path>()
    fun path(ch: Char): Path = cache.getOrPut(ch) { build(glyphs[ch]?.ops ?: "") }
    fun adv(ch: Char): Float = (glyphs[ch]?.w ?: 20f) + GAP

    /** M x y · L x y · Q cx cy x y · E cx cy rx ry départ(°) balayage(°) — les arcs sont découpés en morceaux de 180° max. */
    private fun build(ops: String): Path {
        val p = Path()
        val t = ops.split(" ").filter { it.isNotEmpty() }
        var i = 0
        while (i < t.size) {
            when (t[i]) {
                "M" -> { p.moveTo(t[i + 1].toFloat(), t[i + 2].toFloat()); i += 3 }
                "L" -> { p.lineTo(t[i + 1].toFloat(), t[i + 2].toFloat()); i += 3 }
                "Q" -> { p.quadTo(t[i + 1].toFloat(), t[i + 2].toFloat(), t[i + 3].toFloat(), t[i + 4].toFloat()); i += 5 }
                "E" -> {
                    val cx = t[i + 1].toFloat(); val cy = t[i + 2].toFloat()
                    val rx = t[i + 3].toFloat(); val ry = t[i + 4].toFloat()
                    var a = t[i + 5].toFloat(); var rem = t[i + 6].toFloat()
                    val r = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
                    while (Math.abs(rem) > 0.01f) {
                        val st = if (rem > 0f) minOf(rem, 180f) else maxOf(rem, -180f)
                        p.arcTo(r, a, st); a += st; rem -= st
                    }
                    i += 7
                }
                else -> i++
            }
        }
        return p
    }
}

/** Titre d'écran discret : même alphabet arrondi que le logo mais en trait fin, petit et légèrement estompé, pour laisser le nom « Tempo » au premier plan. */
class TitleView(c: Context, private val text: String) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 7f
    }
    private val total: Float = run {
        var s = 0f
        for (ch in text) s += TitleFont.adv(ch)
        s - TitleFont.GAP + 7f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = context.dp(36)
        setMeasuredDimension((total * h / TitleFont.H).toInt() + 1, h)
    }

    override fun onDraw(canvas: Canvas) {
        val sc = height / TitleFont.H
        canvas.save()
        canvas.scale(sc, sc)
        canvas.translate(3.5f, -TitleFont.TOP)
        var x = 0f
        for (ch in text) {
            canvas.save()
            canvas.translate(x, 0f)
            p.color = Pal.ink; p.alpha = 205
            canvas.drawPath(TitleFont.path(ch), p)
            canvas.restore()
            x += TitleFont.adv(ch)
        }
        canvas.restore()
    }
}


/** Pictogrammes dessinés (contour blanc arrondi) : même écriture graphique que la barre de navigation. */
class GlyphView(c: Context, private val kind: String) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height) / 100f
        canvas.save(); canvas.scale(s, s)
        when (kind) {
            "lock" -> {
                canvas.drawRoundRect(RectF(30f, 46f, 70f, 76f), 6f, 6f, p)
                canvas.drawArc(RectF(36f, 24f, 64f, 52f), 180f, 180f, false, p)
                canvas.drawLine(36f, 38f, 36f, 46f, p); canvas.drawLine(64f, 38f, 64f, 46f, p)
                canvas.drawLine(50f, 58f, 50f, 64f, p)
            }
            "folder" -> {
                canvas.drawRoundRect(RectF(24f, 40f, 76f, 72f), 6f, 6f, p)
                val tab = Path().apply { moveTo(24f, 40f); lineTo(24f, 30f); lineTo(42f, 30f); lineTo(48f, 40f) }
                canvas.drawPath(tab, p)
            }
            "up", "down" -> {
                val up = kind == "up"
                canvas.drawLine(50f, 30f, 50f, 62f, p)
                val head = Path().apply {
                    if (up) { moveTo(38f, 42f); lineTo(50f, 30f); lineTo(62f, 42f) }
                    else { moveTo(38f, 50f); lineTo(50f, 62f); lineTo(62f, 50f) }
                }
                canvas.drawPath(head, p)
                val tray = Path().apply { moveTo(32f, 60f); lineTo(32f, 72f); lineTo(68f, 72f); lineTo(68f, 60f) }
                canvas.drawPath(tray, p)
            }
            else -> {
                val sheet = Path().apply {
                    moveTo(34f, 24f); lineTo(56f, 24f); lineTo(68f, 36f); lineTo(68f, 76f); lineTo(34f, 76f); close()
                    moveTo(56f, 24f); lineTo(56f, 36f); lineTo(68f, 36f)
                }
                canvas.drawPath(sheet, p)
            }
        }
        canvas.restore()
    }
}
