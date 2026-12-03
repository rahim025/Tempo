package com.rahim.tempo

import android.content.ContentUris
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Catégories de l'onglet Fichiers : Documents, eBooks, Modules APK, Archives, Fichiers volumineux. */
object Cats {
    val titles = listOf("Documents", "eBooks", "Modules APK", "Archives", "Fichiers volumineux")
    val subs = listOf(
        "Word, PDF, Excel, PowerPoint…",
        "Livres .epub, .mobi, .txt, .chm…",
        "Installateurs .apk",
        "Fichiers .zip, .rar, .7z, .iso…",
        "Plus de 50 Mo"
    )
    private val doc = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "pdf", "odt", "ods", "odp", "wps", "csv", "rtf")
    private val book = setOf("epub", "mobi", "azw3", "txt", "umd", "ebk", "chm", "djvu", "fb2")
    private val arc = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "iso")
    private const val BIG = 50L * 1024 * 1024

    @Volatile var data: List<List<Item>>? = null
    @Volatile var everything: List<Item> = emptyList()

    /** Sans « accès à tous les fichiers », Android ne montre que photos/vidéos/musique. */
    fun hasAll(): Boolean = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    fun scan(c: Context) {
        val uri = MediaStore.Files.getContentUri("external")
        val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE)
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} NOT IN (1,2,3) OR ${MediaStore.MediaColumns.SIZE} >= $BIG"
        val lists = List(5) { ArrayList<Item>() }
        val all = LinkedHashMap<String, Item>()
        try {
            c.contentResolver.query(uri, cols, sel, null, MediaStore.MediaColumns.SIZE + " DESC")?.use { q ->
                var rows = 0
                while (q.moveToNext() && rows++ < 30000) {
                    val name = q.getString(1) ?: continue
                    val size = q.getLong(2)
                    if (size <= 0 || name.startsWith(".") || !name.contains('.')) continue
                    val ext = name.substringAfterLast('.').lowercase()
                    val it = Item(ContentUris.withAppendedId(uri, q.getLong(0)), name, size, 4)
                    var used = false
                    when {
                        ext in doc -> { lists[0].add(it); used = true }
                        ext in book -> { lists[1].add(it); used = true }
                        ext == "apk" -> { lists[2].add(it); used = true }
                        ext in arc -> { lists[3].add(it); used = true }
                    }
                    if (size >= BIG) { lists[4].add(it); used = true }
                    if (used) all[it.uri.toString()] = it
                }
            }
        } catch (e: Exception) { /* pas d'accès : listes vides */ }
        for (i in 0..3) lists[i].sortBy { it.name.lowercase() }
        everything = all.values.toList()
        data = lists
    }
}

/** Grille d'applications : 4 colonnes, vraie icône, nom, taille, pastille de sélection animée. */
class AppsAdapter(private val ctx: Context, private val onSel: () -> Unit) :
    RecyclerView.Adapter<AppsAdapter.VH>() {

    var data: List<Item> = emptyList()

    class VH(v: View, val icon: ImageView, val name: TextView, val size: TextView, val chk: TextView) : RecyclerView.ViewHolder(v)

    override fun getItemCount() = data.size

    override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
        val w = (ctx.resources.displayMetrics.widthPixels - ctx.dp(16)) / 4
        val icon = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, v.width * 0.26f) }
            }
        }
        val chk = TextView(ctx).apply {
            gravity = Gravity.CENTER; textSize = 12f; setTextColor(Color.WHITE); visibility = View.GONE
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Pal.IND); setStroke(ctx.dp(2), Pal.bg) }
            text = "✓"
        }
        val box = FrameLayout(ctx)
        box.addView(icon, FrameLayout.LayoutParams(ctx.dp(56), ctx.dp(56), Gravity.CENTER_HORIZONTAL))
        box.addView(chk, FrameLayout.LayoutParams(ctx.dp(22), ctx.dp(22), Gravity.TOP or Gravity.END).apply { setMargins(0, 0, ctx.dp(2), 0) })
        val name = ctx.label("", 12f).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER
        }
        val size = ctx.label("", 11f, Pal.mut).apply { gravity = Gravity.CENTER }
        val cell = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(4), ctx.dp(10), ctx.dp(4), ctx.dp(8))
            layoutParams = RecyclerView.LayoutParams(w, -2)
        }
        cell.addView(box, LinearLayout.LayoutParams(-1, ctx.dp(56)))
        cell.addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(6) })
        cell.addView(size, LinearLayout.LayoutParams(-1, -2))
        return VH(cell, icon, name, size, chk)
    }

    private fun render(h: VH, on: Boolean, animate: Boolean) {
        h.itemView.background = if (on) round(Pal.IND and 0x00FFFFFF or 0x26000000, ctx.dp(16).toFloat()) else null
        if (on) {
            h.chk.visibility = View.VISIBLE
            if (animate) { h.chk.scaleX = 0f; h.chk.scaleY = 0f
                h.chk.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(3f)).start() }
            h.icon.animate().scaleX(0.9f).scaleY(0.9f).setDuration(if (animate) 180 else 0).start()
        } else {
            h.chk.visibility = View.GONE
            h.icon.animate().scaleX(1f).scaleY(1f).setDuration(if (animate) 180 else 0).start()
        }
    }

    override fun onBindViewHolder(h: VH, pos: Int) {
        val it = data[pos]
        Thumbs.load(ctx, it, h.icon)
        h.name.text = it.name.removeSuffix(".apk")
        h.size.text = fmt(it.size)
        render(h, Sel.has(it), false)
        h.itemView.setOnClickListener {
            val p = h.bindingAdapterPosition
            if (p >= 0) { Sel.toggle(data[p]); render(h, Sel.has(data[p]), true); onSel() }
        }
    }
}

/** Icône de catégorie : carré dégradé arrondi + pictogramme tracé à la main. */
class CatIcon(c: Context, private val kind: Int, private val c1: Int, private val c2: Int) : View(c) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.WHITE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        bg.shader = LinearGradient(0f, 0f, w, h, c1, c2, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(0f, 0f, w, h, w * 0.3f, w * 0.3f, bg)
        st.strokeWidth = w * 0.06f
        canvas.save(); canvas.translate(w / 2, h / 2)
        val s = w * 0.5f
        path.reset()
        when (kind) {
            0 -> { // page + coin plié + lignes
                path.moveTo(-s * .32f, -s * .5f); path.lineTo(s * .1f, -s * .5f); path.lineTo(s * .34f, -s * .26f)
                path.lineTo(s * .34f, s * .5f); path.lineTo(-s * .32f, s * .5f); path.close()
                path.moveTo(s * .1f, -s * .5f); path.lineTo(s * .1f, -s * .26f); path.lineTo(s * .34f, -s * .26f)
                path.moveTo(-s * .16f, s * .02f); path.lineTo(s * .18f, s * .02f)
                path.moveTo(-s * .16f, s * .26f); path.lineTo(s * .18f, s * .26f)
            }
            1 -> { // livre ouvert
                path.moveTo(0f, -s * .3f); path.lineTo(0f, s * .42f)
                path.moveTo(0f, -s * .3f); path.quadTo(-s * .25f, -s * .46f, -s * .5f, -s * .36f)
                path.lineTo(-s * .5f, s * .34f); path.quadTo(-s * .25f, s * .24f, 0f, s * .42f)
                path.moveTo(0f, -s * .3f); path.quadTo(s * .25f, -s * .46f, s * .5f, -s * .36f)
                path.lineTo(s * .5f, s * .34f); path.quadTo(s * .25f, s * .24f, 0f, s * .42f)
            }
            2 -> { // colis (module)
                path.moveTo(0f, -s * .5f); path.lineTo(s * .44f, -s * .25f); path.lineTo(s * .44f, s * .25f)
                path.lineTo(0f, s * .5f); path.lineTo(-s * .44f, s * .25f); path.lineTo(-s * .44f, -s * .25f); path.close()
                path.moveTo(-s * .44f, -s * .25f); path.lineTo(0f, 0f); path.lineTo(s * .44f, -s * .25f)
                path.moveTo(0f, 0f); path.lineTo(0f, s * .5f)
            }
            3 -> { // archive à fermeture
                path.addRoundRect(RectF(-s * .4f, -s * .46f, s * .4f, s * .46f), s * .1f, s * .1f, Path.Direction.CW)
                path.moveTo(0f, -s * .46f); path.lineTo(0f, -s * .1f)
                path.moveTo(-s * .1f, -s * .3f); path.lineTo(s * .1f, -s * .3f)
                path.moveTo(-s * .1f, -s * .1f); path.lineTo(s * .1f, -s * .1f)
                path.addRoundRect(RectF(-s * .1f, s * .02f, s * .1f, s * .26f), s * .05f, s * .05f, Path.Direction.CW)
            }
            4 -> { // gros fichier : flèche vers un plateau
                path.moveTo(0f, -s * .5f); path.lineTo(0f, s * .16f)
                path.moveTo(-s * .24f, -s * .08f); path.lineTo(0f, s * .16f); path.lineTo(s * .24f, -s * .08f)
                path.moveTo(-s * .44f, s * .2f); path.lineTo(-s * .44f, s * .46f); path.lineTo(s * .44f, s * .46f); path.lineTo(s * .44f, s * .2f)
            }
            else -> { // dossier
                path.moveTo(-s * .5f, -s * .3f); path.lineTo(-s * .12f, -s * .3f); path.lineTo(s * .02f, -s * .14f)
                path.lineTo(s * .5f, -s * .14f); path.lineTo(s * .5f, s * .38f); path.lineTo(-s * .5f, s * .38f); path.close()
            }
        }
        canvas.drawPath(path, st)
        canvas.restore()
    }
}


/** Liste d'un dossier : dossiers d'abord (on entre dedans), fichiers sélectionnables. */
class FolderAdapter(private val ctx: Context, private val onDir: (java.io.File) -> Unit, private val onSel: () -> Unit) :
    RecyclerView.Adapter<FolderAdapter.VH>() {

    var data: List<java.io.File> = emptyList()
    class VH(v: View, val img: ImageView, val name: TextView, val info: TextView, val end: TextView) : RecyclerView.ViewHolder(v)

    override fun getItemCount() = data.size

    override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
        val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val name = ctx.label("", 15f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val info = ctx.label("", 12f, Pal.mut)
        val end = TextView(ctx).apply { gravity = Gravity.CENTER; textSize = 13f; setTextColor(Color.WHITE) }
        val row = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(8))
            layoutParams = RecyclerView.LayoutParams(-1, -2)
        }
        row.addView(img, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(12), 0, ctx.dp(8), 0) }
        col.addView(name); col.addView(info)
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(end, LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24)))
        return VH(row, img, name, info, end)
    }

    private fun item(f: java.io.File) = Item(android.net.Uri.fromFile(f), f.name, f.length(), 4)

    override fun onBindViewHolder(h: VH, pos: Int) {
        val f = data[pos]
        h.name.text = f.name
        if (f.isDirectory) {
            val n = f.list()?.size ?: 0
            h.info.text = if (n == 0) "Dossier vide" else "$n élément(s)"
            h.img.tag = null; h.img.setImageDrawable(null)
            h.img.setImageBitmap(Thumbs.folder())
            h.end.text = "›"; h.end.textSize = 22f; h.end.setTextColor(Pal.mut); h.end.background = null
            h.itemView.setOnClickListener { onDir(f) }
        } else {
            val it = item(f)
            h.info.text = fmt(f.length())
            Thumbs.load(ctx, it, h.img)
            h.end.textSize = 13f; ctx.setCheck(h.end, Sel.has(it))
            h.itemView.setOnClickListener {
                val p = h.bindingAdapterPosition
                if (p >= 0) { val i = item(data[p]); Sel.toggle(i); ctx.setCheck(h.end, Sel.has(i)); onSel() }
            }
        }
    }
}
