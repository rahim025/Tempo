package com.rahim.tempo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.TextView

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
