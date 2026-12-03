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
