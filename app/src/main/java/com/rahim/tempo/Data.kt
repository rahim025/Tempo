package com.rahim.tempo

import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** kind : 0 photo, 1 vidéo, 2 musique, 3 appli, 4 fichier */
data class Item(val uri: Uri, val name: String, val size: Long, val kind: Int, val dur: Long = 0, val pkg: String? = null)

data class Entry(val name: String, val size: Long, val sent: Boolean, val time: Long, val uri: String, val peer: String)

object Sel {
    val items = LinkedHashMap<Uri, Item>()
    fun has(i: Item) = items.containsKey(i.uri)
    fun toggle(i: Item) { if (has(i)) items.remove(i.uri) else items[i.uri] = i }
    fun total() = items.values.sumOf { it.size }
}

object Store {
    private lateinit var sp: SharedPreferences
    fun init(c: Context) { sp = c.getSharedPreferences("tempo", 0); Pal.dark = dark }
    var dark: Boolean
        get() = sp.getBoolean("dark", true)
        set(v) { sp.edit().putBoolean("dark", v).apply(); Pal.dark = v }
    var hideSmall: Boolean
        get() = sp.getBoolean("hideSmall", false)
        set(v) { sp.edit().putBoolean("hideSmall", v).apply() }
    var transition: Int
        get() = sp.getInt("trans", 0).coerceIn(0, 3)
        set(v) { sp.edit().putInt("trans", v).apply() }
    var fastMode: Boolean
        get() = sp.getBoolean("fast", true)
        set(v) { sp.edit().putBoolean("fast", v).apply() }
    var askedPerms: Boolean
        get() = sp.getBoolean("askedPerms", false)
        set(v) { sp.edit().putBoolean("askedPerms", v).apply() }
    var turbo: Boolean
        get() = sp.getBoolean("turbo", false)
        set(v) { sp.edit().putBoolean("turbo", v).apply() }
    var avatar: Int
        get() = sp.getInt("avatar", 0).coerceIn(0, 11)
        set(v) { sp.edit().putInt("avatar", v).apply() }
    var deviceName: String
        get() = sp.getString("name", null) ?: Build.MODEL
        set(v) { sp.edit().putString("name", v).apply() }

    fun history(): List<Entry> {
        val a = JSONArray(sp.getString("history", "[]"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Entry(o.getString("n"), o.getLong("s"), o.getBoolean("o"), o.getLong("t"), o.optString("u"), o.optString("p"))
        }
    }

    fun add(e: Entry) {
        val a = JSONArray()
        (listOf(e) + history()).take(300).forEach {
            a.put(JSONObject().put("n", it.name).put("s", it.size).put("o", it.sent)
                .put("t", it.time).put("u", it.uri).put("p", it.peer))
        }
        sp.edit().putString("history", a.toString()).apply()
    }

    fun clear() { sp.edit().remove("history").apply() }
}

object Media {
    fun load(c: Context, kind: Int): List<Item> {
        if (kind == 3) {
            val pm = c.packageManager
            return pm.getInstalledApplications(0)
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != c.packageName }
                .mapNotNull {
                    val f = File(it.sourceDir)
                    if (!f.exists()) null
                    else Item(Uri.fromFile(f), pm.getApplicationLabel(it).toString() + ".apk", f.length(), 3, pkg = it.packageName)
                }
                .sortedBy { it.name.lowercase() }
        }
        val base = when (kind) {
            0 -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            1 -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val cols = if (kind == 0)
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE)
        else
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DURATION)
        val out = ArrayList<Item>()
        c.contentResolver.query(base, cols, null, null, MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { q ->
            while (q.moveToNext() && out.size < 3000) {
                val size = q.getLong(2)
                if (kind == 0 && Store.hideSmall && size < 50 * 1024) continue
                val d = if (kind == 0) 0L else q.getLong(3)
                out.add(Item(ContentUris.withAppendedId(base, q.getLong(0)), q.getString(1) ?: "fichier", size, kind, d))
            }
        }
        return out
    }
}

object Thumbs {
    private val cache = LruCache<String, Bitmap>(250)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    private fun toBitmap(d: Drawable, px: Int): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        d.setBounds(0, 0, px, px); d.draw(cv)
        return b
    }

    /** Pastille de fichier au style Tempo : dégradé indigo → cyan, feuille blanche, extension en dessous. */
    fun badge(name: String): Bitmap {
        val ext = name.substringAfterLast('.', "").uppercase().take(4).ifEmpty { "FILE" }
        val px = 160
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), Pal.IND, Pal.CY, Shader.TileMode.CLAMP)
        cv.drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), 40f, 40f, p)
        p.shader = null
        p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 6f
        p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND
        val sheet = Path().apply {
            moveTo(49f, 24f); lineTo(91f, 24f); lineTo(111f, 44f); lineTo(111f, 98f); lineTo(49f, 98f); close()
            moveTo(91f, 24f); lineTo(91f, 44f); lineTo(111f, 44f)
        }
        cv.drawPath(sheet, p)
        p.style = Paint.Style.FILL; p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = if (ext.length > 3) 26f else 30f; p.textAlign = Paint.Align.CENTER
        cv.drawText(ext, px / 2f, 140f, p)
        return b
    }

    private var folderBmp: Bitmap? = null
    /** Dossier au même style : dégradé Tempo et contour blanc. */
    fun folder(): Bitmap = folderBmp ?: run {
        val px = 160; val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), Pal.IND, Pal.CY, Shader.TileMode.CLAMP)
        cv.drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), 40f, 40f, p)
        p.shader = null
        p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 6f
        p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND
        cv.drawRoundRect(RectF(34f, 62f, 126f, 118f), 12f, 12f, p)
        val tab = Path().apply { moveTo(34f, 62f); lineTo(34f, 46f); lineTo(66f, 46f); lineTo(78f, 62f) }
        cv.drawPath(tab, p)
        b.also { folderBmp = it }
    }

    fun load(c: Context, item: Item, iv: ImageView) {
        val key = item.uri.toString()
        iv.tag = key
        iv.setImageDrawable(null)
        cache.get(key)?.let { iv.setImageBitmap(it); return }
        pool.execute {
            try {
                val b: Bitmap = when {
                    item.kind == 3 -> toBitmap(c.packageManager.getApplicationIcon(item.pkg!!), 160)
                    item.kind == 4 && item.name.substringAfterLast('.', "").lowercase() !in
                        setOf("jpg", "jpeg", "png", "gif", "webp", "mp4", "mkv", "3gp", "webm") -> badge(item.name)
                    else -> try {
                        c.contentResolver.loadThumbnail(item.uri, Size(240, 240), null)
                    } catch (e: Exception) { badge(item.name) }
                }
                cache.put(key, b)
                main.post { if (iv.tag == key) iv.setImageBitmap(b) }
            } catch (e: Exception) { /* pas de miniature */ }
        }
    }

    private val bigCache = LruCache<String, Bitmap>(24)

    /** Grande image pour l'historique : la vraie photo, nette, pas une petite vignette. */
    fun loadBig(c: Context, uriStr: String, name: String, iv: ImageView, px: Int = 900) {
        val key = "big:$uriStr"
        iv.tag = key
        iv.setImageDrawable(null)
        bigCache.get(key)?.let { iv.setImageBitmap(it); return }
        pool.execute {
            try {
                val uri = Uri.parse(uriStr)
                val b: Bitmap = try {
                    c.contentResolver.loadThumbnail(uri, Size(px, px), null)
                } catch (e: Exception) {
                    decode(c, uri, px) ?: badge(name)
                }
                bigCache.put(key, b)
                main.post { if (iv.tag == key) iv.setImageBitmap(b) }
            } catch (e: Exception) { /* fichier introuvable */ }
        }
    }

    private fun decode(c: Context, uri: Uri, px: Int): Bitmap? = try {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
        var k = 1
        while (o.outWidth / (k * 2) >= px && o.outHeight / (k * 2) >= px) k *= 2
        val o2 = android.graphics.BitmapFactory.Options().apply { inSampleSize = k }
        c.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o2) }
    } catch (e: Exception) { null }
}
