package com.rahim.tempo

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.*
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Lecteur de musique de l'appli : une file d'attente, lecture continue pendant la navigation. */
object MusicPlayer {
    private var mp: MediaPlayer? = null
    private var ready = false
    var queue: List<Item> = emptyList()
    var index = -1
    var playing = false
    var onChange: (() -> Unit)? = null

    val current: Item? get() = queue.getOrNull(index)
    val position: Int get() = try { if (ready) mp?.currentPosition ?: 0 else 0 } catch (e: Exception) { 0 }
    val duration: Int get() = try { if (ready) mp?.duration ?: 0 else 0 } catch (e: Exception) { 0 }

    fun play(c: Context, q: List<Item>, i: Int) {
        if (i !in q.indices) return
        if (q === queue && i == index && mp != null) { toggle(); return }
        release()
        queue = q; index = i
        val ctx = c.applicationContext
        try {
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).setUsage(AudioAttributes.USAGE_MEDIA).build())
                setDataSource(ctx, q[i].uri)
                setOnPreparedListener { ready = true; it.start(); playing = true; onChange?.invoke() }
                setOnCompletionListener { next(ctx) }
                setOnErrorListener { _, _, _ -> playing = false; ready = false; onChange?.invoke(); true }
                prepareAsync()
            }
        } catch (e: Exception) { playing = false }
        onChange?.invoke()
    }

    fun toggle() {
        val m = mp ?: return
        if (!ready) return
        if (m.isPlaying) { m.pause(); playing = false } else { m.start(); playing = true }
        onChange?.invoke()
    }

    fun pause() { val m = mp; if (m != null && ready && m.isPlaying) { m.pause(); playing = false; onChange?.invoke() } }

    fun next(c: Context) { if (queue.isNotEmpty()) play(c, queue, (index + 1) % queue.size) }
    fun prev(c: Context) {
        if (queue.isEmpty()) return
        if (position > 3000) { mp?.seekTo(0); return }
        play(c, queue, (index - 1 + queue.size) % queue.size)
    }

    fun seekTo(ms: Int) { if (ready) mp?.seekTo(ms) }

    private fun release() {
        try { mp?.release() } catch (e: Exception) { }
        mp = null; ready = false; playing = false
    }

    fun stop() { release(); queue = emptyList(); index = -1; onChange?.invoke() }
}

/** Bouton vectoriel des lecteurs : 0 précédent, 1 lecture, 2 pause, 3 suivant, 4 fermer, 5 retour, 6 -10 s, 7 +10 s. */
class GlyphBtn(c: Context, var kind: Int, private val big: Boolean = false, private val ink: Int = Pal.ink) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        isClickable = true
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.84f).scaleY(0.84f).setDuration(100).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
            }
            false
        }
    }

    fun set(k: Int) { if (kind != k) { kind = k; invalidate() } }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val cy = h / 2
        var col = ink
        if (big) {
            p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, 0f, w, h, Pal.IND, Pal.CY, Shader.TileMode.CLAMP)
            cv.drawCircle(cx, cy, w / 2f, p); p.shader = null
            col = Color.WHITE
        }
        val s = w * (if (big) 0.3f else 0.26f)
        p.color = col; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.strokeWidth = w * 0.07f
        cv.save(); cv.translate(cx, cy)
        path.reset()
        when (kind) {
            1 -> { p.style = Paint.Style.FILL
                path.moveTo(-s * 0.7f, -s); path.lineTo(s * 1.05f, 0f); path.lineTo(-s * 0.7f, s); path.close(); cv.drawPath(path, p) }
            2 -> { p.style = Paint.Style.FILL
                cv.drawRoundRect(-s * 0.85f, -s, -s * 0.2f, s, s * 0.2f, s * 0.2f, p)
                cv.drawRoundRect(s * 0.2f, -s, s * 0.85f, s, s * 0.2f, s * 0.2f, p) }
            0 -> { p.style = Paint.Style.FILL
                cv.drawRoundRect(-s, -s * 0.8f, -s * 0.65f, s * 0.8f, s * 0.15f, s * 0.15f, p)
                path.moveTo(s, -s * 0.85f); path.lineTo(-s * 0.5f, 0f); path.lineTo(s, s * 0.85f); path.close(); cv.drawPath(path, p) }
            3 -> { p.style = Paint.Style.FILL
                cv.drawRoundRect(s * 0.65f, -s * 0.8f, s, s * 0.8f, s * 0.15f, s * 0.15f, p)
                path.moveTo(-s, -s * 0.85f); path.lineTo(s * 0.5f, 0f); path.lineTo(-s, s * 0.85f); path.close(); cv.drawPath(path, p) }
            4 -> { p.style = Paint.Style.STROKE
                cv.drawLine(-s * 0.7f, -s * 0.7f, s * 0.7f, s * 0.7f, p); cv.drawLine(s * 0.7f, -s * 0.7f, -s * 0.7f, s * 0.7f, p) }
            5 -> { p.style = Paint.Style.STROKE
                cv.drawLine(s * 0.8f, 0f, -s * 0.8f, 0f, p)
                cv.drawLine(-s * 0.1f, -s * 0.75f, -s * 0.8f, 0f, p); cv.drawLine(-s * 0.1f, s * 0.75f, -s * 0.8f, 0f, p) }
            else -> { // ±10 s : flèche circulaire + « 10 »
                p.style = Paint.Style.STROKE
                val left = kind == 6
                val r = s * 1.15f
                val rc = RectF(-r, -r, r, r)
                if (left) { cv.drawArc(rc, -60f, 290f, false, p); path.moveTo(r * 0.5f, -r * 0.87f - s * 0.45f); path.lineTo(r * 0.5f - s * 0.1f, -r * 0.87f + s * 0.1f) }
                else { cv.drawArc(rc, -230f, 290f, false, p) }
                p.style = Paint.Style.FILL; p.textSize = s * 0.95f; p.textAlign = Paint.Align.CENTER
                p.typeface = Typeface.DEFAULT_BOLD
                cv.drawText("10", 0f, s * 0.33f, p)
                p.style = Paint.Style.FILL
                val ax = if (left) r * Math.cos(Math.toRadians(-60.0)).toFloat() else r * Math.cos(Math.toRadians(-230.0)).toFloat()
                val ay = if (left) r * Math.sin(Math.toRadians(-60.0)).toFloat() else r * Math.sin(Math.toRadians(-230.0)).toFloat()
                val d = if (left) 1f else -1f
                path.reset()
                path.moveTo(ax + d * s * 0.05f, ay - s * 0.45f); path.lineTo(ax + d * s * 0.05f, ay + s * 0.35f); path.lineTo(ax - d * s * 0.5f, ay - s * 0.05f); path.close()
                cv.drawPath(path, p)
            }
        }
        cv.restore()
    }
}

fun fmtTime(ms: Int): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

/** Lecteur vidéo plein écran aux couleurs de l'appli. */
class PlayerActivity : AppCompatActivity() {
    private lateinit var vv: VideoView
    private lateinit var controls: FrameLayout
    private lateinit var seek: SeekBar
    private lateinit var cur: TextView
    private lateinit var tot: TextView
    private lateinit var play: GlyphBtn
    private val h = Handler(Looper.getMainLooper())
    private var shown = true
    private var dragging = false
    private var started = false

    private val tick = object : Runnable {
        override fun run() {
            if (started && !dragging) { seek.progress = vv.currentPosition; cur.text = fmtTime(vv.currentPosition) }
            h.postDelayed(this, 250)
        }
    }
    private val hide = Runnable { if (vv.isPlaying) setControls(false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        super.onCreate(savedInstanceState)
        MusicPlayer.pause()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val uri: Uri = intent.data ?: run { finish(); return }
        val name = intent.getStringExtra("name") ?: ""

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        vv = VideoView(this)
        root.addView(vv, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))

        controls = FrameLayout(this)
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(28), dp(16), dp(24))
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC000000.toInt(), 0))
        }
        top.addView(GlyphBtn(this, 5, false, Color.WHITE).apply { setOnClickListener { finish() } }, LinearLayout.LayoutParams(dp(44), dp(44)))
        top.addView(label(name, 16f, Color.WHITE, true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(8), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(40), dp(18), dp(22))
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xDD000000.toInt(), 0))
        }
        seek = SeekBar(this).apply {
            progressTintList = ColorStateList.valueOf(Pal.CY)
            thumbTintList = ColorStateList.valueOf(Pal.IND)
            progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) cur.text = fmtTime(p) }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true; h.removeCallbacks(hide) }
                override fun onStopTrackingTouch(s: SeekBar) { dragging = false; vv.seekTo(s.progress); schedule() }
            })
        }
        cur = label("0:00", 12f, Color.WHITE); tot = label("0:00", 12f, Color.WHITE)
        val times = LinearLayout(this).apply { setPadding(dp(4), 0, dp(4), 0) }
        times.addView(cur, LinearLayout.LayoutParams(0, -2, 1f)); times.addView(tot)
        bottom.addView(seek); bottom.addView(times)
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }
        row.addView(GlyphBtn(this, 6, false, Color.WHITE).apply { setOnClickListener { jump(-10000) } }, LinearLayout.LayoutParams(dp(56), dp(56)))
        play = GlyphBtn(this, 2, true).apply { setOnClickListener { toggle() } }
        row.addView(play, LinearLayout.LayoutParams(dp(68), dp(68)).apply { setMargins(dp(22), 0, dp(22), 0) })
        row.addView(GlyphBtn(this, 7, false, Color.WHITE).apply { setOnClickListener { jump(10000) } }, LinearLayout.LayoutParams(dp(56), dp(56)))
        bottom.addView(row)
        controls.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))
        root.setOnClickListener { setControls(!shown) }
        setContentView(root)

        vv.setOnPreparedListener {
            started = true; seek.max = vv.duration; tot.text = fmtTime(vv.duration)
            val pos = savedInstanceState?.getInt("pos") ?: 0
            if (pos > 0) vv.seekTo(pos)
            vv.start(); play.set(2); schedule()
        }
        vv.setOnCompletionListener { play.set(1); setControls(true) }
        vv.setOnErrorListener { _, _, _ ->
            styledDialog("Lecture impossible", "Ce format n'est pas pris en charge par le lecteur de Tempo. Tu peux l'ouvrir avec une autre application.",
                ok = "Ouvrir avec…", cancel = "Fermer", onCancel = { finish() }) {
                try { startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) } catch (e: Exception) { }
                finish()
            }.show()
            true
        }
        vv.setVideoURI(uri)
        h.post(tick)
    }

    private fun toggle() {
        if (!started) return
        if (vv.isPlaying) { vv.pause(); play.set(1); h.removeCallbacks(hide) }
        else { if (vv.currentPosition >= vv.duration - 300) vv.seekTo(0); vv.start(); play.set(2); schedule() }
    }

    private fun jump(d: Int) {
        if (!started) return
        vv.seekTo((vv.currentPosition + d).coerceIn(0, vv.duration)); schedule()
    }

    private fun schedule() { h.removeCallbacks(hide); h.postDelayed(hide, 3000) }

    private fun setControls(on: Boolean) {
        shown = on
        controls.animate().alpha(if (on) 1f else 0f).setDuration(220).withStartAction { if (on) controls.visibility = View.VISIBLE }
            .withEndAction { if (!shown) controls.visibility = View.GONE }.start()
        if (on && vv.isPlaying) schedule()
    }

    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); if (started) o.putInt("pos", vv.currentPosition) }

    override fun onPause() { if (started && vv.isPlaying) { vv.pause(); play.set(1) }; super.onPause() }

    override fun onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy() }
}
