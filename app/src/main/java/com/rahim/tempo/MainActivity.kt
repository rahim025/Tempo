package com.rahim.tempo

import android.Manifest
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import androidx.activity.OnBackPressedCallback
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import java.io.File
import android.webkit.MimeTypeMap
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.gms.nearby.connection.ConnectionInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object { var lastTab = 0; var fkind = 0; var fcat = -1; var fdir: String? = null; var histSent = false }

    private lateinit var content: FrameLayout
    private lateinit var selBar: LinearLayout
    private lateinit var selText: TextView
    private lateinit var navBar: NavBar
    private var waitingAllFiles = false
    private var refresh: (() -> Unit)? = null
    private var pending: (() -> Unit)? = null

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val a = pending; pending = null
        if (r.values.all { it }) a?.invoke() else toast("Permission refusée")
    }
    private val picker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach { addUri(it) }
        fkind = 4; fcat = 5
        show(1)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        AppCompatDelegate.setDefaultNightMode(if (Pal.dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
        super.onCreate(savedInstanceState)
        Transfer.init(this)
        window.statusBarColor = Pal.bg
        window.navigationBarColor = Pal.bg
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !Pal.dark; isAppearanceLightNavigationBars = !Pal.dark
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Pal.bg) }
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        selBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(Pal.card); visibility = View.GONE
        }
        selText = label("", 14f)
        selBar.addView(selText, LinearLayout.LayoutParams(0, -2, 1f))
        selBar.addView(pill("Envoyer", true) { sendSelection() })
        root.addView(selBar)
        navBar = NavBar(this, listOf("Transfert", "Fichiers", "Historique", "Réglages")) { show(it) }
        navBar.jump(lastTab)
        val navWrap = FrameLayout(this).apply {
            setPadding(dp(14), dp(6), dp(14), dp(10)); setBackgroundColor(Pal.bg)
        }
        navWrap.addView(navBar, FrameLayout.LayoutParams(-1, dp(68)))
        root.addView(navWrap)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (lastTab == 1 && fkind == 4 && fcat == 6) { folderUp(); show(1) }
                else if (lastTab == 1 && fkind == 4 && fcat >= 0) { fcat = -1; show(1) }
                else { isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true }
            }
        })
        setContentView(root)
        show(lastTab)
        if (savedInstanceState == null) Updater.check(this, false)
    }

    override fun onResume() {
        super.onResume()
        Transfer.onChange = { refresh?.invoke(); updateSelBar() }
        Transfer.onMessage = { toast(it) }
        Transfer.onAuth = { id, info -> askAuth(id, info) }
        Transfer.drainAuth()
        if (waitingAllFiles && Cats.hasAll()) { waitingAllFiles = false; if (lastTab == 1 && fkind == 4) show(1) }
    }

    override fun onPause() {
        Transfer.onChange = null; Transfer.onMessage = null; Transfer.onAuth = null
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing) Transfer.stopAll()
        super.onDestroy()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun askAuth(id: String, info: ConnectionInfo) {
        val d = styledDialog("Connexion avec ${Avatars.display(info.endpointName)}",
            "Code : ${info.authenticationDigits}\n\nVérifie que le même code s'affiche sur l'autre téléphone.",
            ok = "Accepter", cancel = "Refuser", onCancel = { Transfer.reject(id) }) { Transfer.accept(id) }
        d.setCancelable(false)
        d.show()
    }

    private fun withPerms(perms: Array<String>, action: () -> Unit) {
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) action() else { pending = action; permLauncher.launch(missing.toTypedArray()) }
    }

    private fun addUri(uri: Uri) {
        var name = "fichier_${System.currentTimeMillis()}"; var size = 0L
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).let { if (it >= 0) name = c.getString(it) }
                c.getColumnIndex(OpenableColumns.SIZE).let { if (it >= 0) size = c.getLong(it) }
            }
        }
        val it = Item(uri, name, size, 4)
        if (!Sel.has(it)) Sel.toggle(it)
    }

    /** Transition entre onglets : 0 glissement, 1 zoom + fondu, 2 cascade, 3 aucune. */
    private fun show(i: Int) {
        val prev = lastTab
        val changed = prev != i
        lastTab = i; refresh = null
        while (content.childCount > 1) { content.getChildAt(0).animate().cancel(); content.removeViewAt(0) }
        val old = content.getChildAt(0)
        val v = when (i) { 0 -> homeScreen(); 1 -> filesScreen(); 2 -> historyScreen(); else -> settingsScreen() }
        content.addView(v)
        val style = Store.transition
        if (!changed || old == null || style == 3) {
            if (old != null) content.removeView(old)
        } else when (style) {
            0 -> { // glissement dans le sens du déplacement (A → B vers la droite, B → A vers la gauche)
                val dx = content.width * 0.28f * (if (i > prev) 1 else -1)
                v.alpha = 0f; v.translationX = dx
                v.animate().alpha(1f).translationX(0f).setDuration(320).setInterpolator(DecelerateInterpolator(2f)).start()
                old.animate().alpha(0f).translationX(-dx).setDuration(240).setInterpolator(AccelerateInterpolator())
                    .withEndAction { content.removeView(old) }.start()
            }
            1 -> { // l'ancien écran s'efface en grossissant, le nouveau arrive en se posant
                v.alpha = 0f; v.scaleX = 0.92f; v.scaleY = 0.92f
                v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(DecelerateInterpolator()).start()
                old.animate().alpha(0f).scaleX(1.06f).scaleY(1.06f).setDuration(200)
                    .withEndAction { content.removeView(old) }.start()
            }
            else -> { // cascade : chaque bloc de l'écran monte l'un après l'autre
                content.removeView(old)
                val g = (if (v is ScrollView) v.getChildAt(0) else v) as? ViewGroup
                if (g != null) for (k in 0 until g.childCount) {
                    val c = g.getChildAt(k)
                    c.alpha = 0f; c.translationY = dp(22).toFloat()
                    c.animate().alpha(1f).translationY(0f).setStartDelay(35L * k).setDuration(320)
                        .setInterpolator(DecelerateInterpolator()).start()
                }
            }
        }
        navBar.setSelected(i)
        updateSelBar()
    }

    private fun updateSelBar() {
        val n = Sel.items.size
        selBar.visibility = if (n > 0 && lastTab == 1) View.VISIBLE else View.GONE
        selText.text = "$n sélectionné(s) · ${fmt(Sel.total())}"
    }

    private fun sendSelection() {
        if (Sel.items.isEmpty()) { toast("Choisis d'abord des fichiers"); show(1); return }
        withPerms(Transfer.perms()) {
            if (Transfer.connected.isEmpty()) Transfer.search()
            Transfer.send(Sel.items.values.toList()); Sel.items.clear()
            show(0)
        }
    }

    private fun screen(title: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(12))
        addView(label(title, 28f, bold = true))
    }

    // ───────── Transfert ─────────
    private fun homeScreen(): View {
        val col = screen("Tempo")
        val status = label("", 14f, Pal.mut)
        col.addView(status)
        val pulse = PulseView(this)
        col.addView(pulse, LinearLayout.LayoutParams(-1, dp(220)))
        val btns = LinearLayout(this)
        btns.addView(pill("ENVOYER", true) { sendSelection() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        btns.addView(pill("RECEVOIR", false) { withPerms(Transfer.perms()) { Transfer.receive() } }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        col.addView(btns)
        val selInfo = label("", 13f, Pal.mut).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
        col.addView(selInfo)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list)
        refresh = {
            val t = Transfer
            status.text = when {
                t.connected.isNotEmpty() -> "Connecté à : " + t.connected.values.joinToString(", ")
                t.mode == 1 -> "Visible sous le nom « ${Store.deviceName} »"
                t.mode == 2 -> "Recherche d'appareils…"
                else -> "Prêt · choisis des fichiers puis Envoyer, ou Recevoir"
            }
            pulse.active = t.mode != 0
            selInfo.text = if (Sel.items.isEmpty()) "" else "${Sel.items.size} fichier(s) prêt(s) à envoyer · ${fmt(Sel.total())}"
            list.removeAllViews()
            if (t.found.isEmpty() && t.active.isEmpty() && t.queue.isEmpty() && t.mode == 0 && t.connected.isEmpty()) {
                val g = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(16))
                    background = round(Pal.card, dp(20).toFloat(), dp(1), if (Pal.dark) 0xFF232B4D.toInt() else 0xFFDDE2F3.toInt())
                }
                g.addView(label("Comment ça marche", 16f, bold = true))
                listOf("1  Choisis tes fichiers dans l'onglet Fichiers", "2  Appuie sur Envoyer sur ce téléphone", "3  Appuie sur Recevoir sur l'autre", "4  Les fichiers reçus vont dans Téléchargements/Tempo")
                    .forEach { g.addView(label(it, 14f, Pal.mut).apply { setPadding(0, dp(8), 0, 0) }) }
                list.addView(g, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
            }
            if (t.found.isNotEmpty()) {
                list.addView(label("Appareils trouvés", 13f, Pal.mut).apply { setPadding(0, dp(18), 0, dp(6)) })
                t.found.forEach { (id, n) ->
                    list.addView(label(n, 16f).apply {
                        setPadding(dp(16), dp(14), dp(16), dp(14)); background = round(Pal.card, dp(14).toFloat())
                        setOnClickListener { Transfer.connect(id) }
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                }
            }
            if (t.queue.isNotEmpty()) list.addView(label("${t.queue.size} fichier(s) en attente de connexion…", 13f, Pal.mut).apply { setPadding(0, dp(12), 0, 0) })
            if (t.active.isNotEmpty()) {
                list.addView(label("Transferts", 13f, Pal.mut).apply { setPadding(0, dp(18), 0, dp(6)) })
                t.active.values.reversed().take(30).forEach { a ->
                    val card = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(12)); background = round(Pal.card, dp(14).toFloat())
                    }
                    card.addView(label((if (a.sent) "↑ " else "↓ ") + a.name, 14f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    val st = when { a.failed -> "Échec"; a.ok -> "Terminé · ${fmt(a.total)} · %.1f Mo/s en moyenne".format(a.avg / 1048576); else -> "${a.pct}% · ${fmt(a.done)} / ${fmt(a.total)} · %.1f Mo/s".format(a.speed / 1048576) }
                    card.addView(label(st, 12f, if (a.failed) 0xFFF87171.toInt() else Pal.mut))
                    card.addView(ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                        max = 100; progress = a.pct
                        progressTintList = android.content.res.ColorStateList.valueOf(Pal.CY)
                    })
                    list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                }
            }
            if (t.mode != 0 || t.connected.isNotEmpty() || t.active.isNotEmpty()) {
                list.addView(label("Tout arrêter", 14f, Pal.IND, true).apply {
                    gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(8))
                    setOnClickListener { Transfer.stopAll(); Transfer.active.clear(); Transfer.onChange?.invoke() }
                })
            }
        }
        refresh!!()
        return ScrollView(this).apply { addView(col) }
    }

    // ───────── Fichiers ─────────
    private fun mediaPerms(k: Int): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) when (k) {
            0 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            1 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            2 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
            else -> emptyArray()
        } else if (k <= 2) arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE) else emptyArray()

    private fun checkCircle(tv: TextView, on: Boolean) {
        tv.text = if (on) "✓" else ""
        tv.gravity = Gravity.CENTER; tv.textSize = 13f; tv.setTextColor(android.graphics.Color.WHITE)
        tv.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (on) setColor(Pal.IND) else { setColor(0); setStroke(dp(2), Pal.mut) }
        }
    }

    private fun pressable(v: View) {
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
            }
            false
        }
    }

    private fun askAllFiles() {
        waitingAllFiles = true
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (e2: Exception) { toast("Active l'accès aux fichiers dans les réglages") }
        }
    }

    private fun filesScreen(): View {
        val col = screen("Fichiers")
        val tabs = LinearLayout(this)
        val names = listOf("Photos", "Vidéos", "Musique", "Apps", "Fichiers")
        names.forEachIndexed { i, n ->
            tabs.addView(label(n, 14f, if (i == fkind) android.graphics.Color.WHITE else Pal.mut, true).apply {
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = if (i == fkind) round(Pal.IND, dp(20).toFloat()) else null
                setOnClickListener { if (fkind != i) { fkind = i; fcat = -1; show(1) } }
            })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs); setPadding(0, dp(12), 0, dp(8)) })
        col.setPadding(dp(8), dp(24), dp(8), 0)
        val k = fkind

        if (k == 4) { col.addView(filesHome(), LinearLayout.LayoutParams(-1, 0, 1f)); return col }

        val rv = RecyclerView(this)
        if (k == 3) {
            // Apps : grille de 4 colonnes avec les vraies icônes
            val apps = AppsAdapter(this) { updateSelBar() }
            val title = label("Mes applications", 14f, Pal.mut, true)
            val all = TextView(this); checkCircle(all, false)
            val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(2), dp(12), dp(8)) }
            head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(all, LinearLayout.LayoutParams(dp(24), dp(24)))
            col.addView(head)
            rv.layoutManager = GridLayoutManager(this, 4); rv.adapter = apps
            all.setOnClickListener {
                val allOn = apps.data.isNotEmpty() && apps.data.all { Sel.has(it) }
                apps.data.forEach { if (Sel.has(it) == allOn) Sel.toggle(it) }
                apps.notifyDataSetChanged(); checkCircle(all, !allOn && apps.data.isNotEmpty()); updateSelBar()
            }
            col.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))
            Thread {
                val l = Media.load(this, 3)
                runOnUiThread {
                    if (fkind == 3 && lastTab == 1) {
                        apps.data = l; apps.notifyDataSetChanged()
                        title.text = "Mes applications · ${l.size}"
                        checkCircle(all, l.isNotEmpty() && l.all { Sel.has(it) })
                    }
                }
            }.start()
            return col
        }

        val grid = k <= 1
        val adapter = FilesAdapter(this, grid) { updateSelBar() }
        rv.layoutManager = if (grid) GridLayoutManager(this, 3) else LinearLayoutManager(this)
        rv.adapter = adapter
        col.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))
        withPerms(mediaPerms(k)) {
            Thread {
                val l = Media.load(this, k)
                runOnUiThread { if (fkind == k && lastTab == 1) { adapter.data = l; adapter.notifyDataSetChanged() } }
            }.start()
        }
        return col
    }

    /** Onglet « Fichiers » : recherche, mémoire du téléphone, catégories. */
    private fun filesHome(): View {
        if (fcat == 6) return filesFolder()
        if (fcat >= 0) return filesCategory(fcat)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; isFocusableInTouchMode = true }
        val search = EditText(this).apply {
            hint = "Rechercher un fichier"; setHintTextColor(Pal.mut); setTextColor(Pal.ink); textSize = 15f
            maxLines = 1; inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = round(Pal.card, dp(26).toFloat()); setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        root.addView(search, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(10)) })
        val holder = FrameLayout(this)
        root.addView(holder, LinearLayout.LayoutParams(-1, 0, 1f))
        val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), dp(24)) }
        sv.addView(body); holder.addView(sv)
        val results = RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@MainActivity); visibility = View.GONE }
        val ra = FilesAdapter(this, false) { updateSelBar() }
        results.adapter = ra
        holder.addView(results)

        // Mémoire du téléphone
        val st = StatFs(Environment.getDataDirectory().path)
        val total = st.blockCountLong * st.blockSizeLong
        val used = total - st.availableBytes
        val frac = (used.toFloat() / total).coerceIn(0.01f, 1f)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(18))
            background = round(Pal.card, dp(20).toFloat())
        }
        card.addView(label("Mémoire du téléphone", 16f, bold = true))
        card.addView(label("${fmt(used)} utilisés sur ${fmt(total)}", 13f, Pal.mut).apply { setPadding(0, dp(2), 0, dp(12)) })
        val bar = LinearLayout(this).apply { background = round(if (Pal.dark) 0xFF232B4D.toInt() else 0xFFE3E7F6.toInt(), dp(5).toFloat()) }
        val fill = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.IND, Pal.CY)).apply { cornerRadius = dp(5).toFloat() }
        }
        val rest = View(this)
        bar.addView(fill, LinearLayout.LayoutParams(0, -1, 0.001f))
        bar.addView(rest, LinearLayout.LayoutParams(0, -1, 1f))
        card.addView(bar, LinearLayout.LayoutParams(-1, dp(10)))
        card.addView(label("Toucher pour parcourir les dossiers  ›", 13f, Pal.IND, true).apply { setPadding(0, dp(12), 0, 0) })
        card.setOnClickListener { fdir = null; fcat = 6; show(1) }
        pressable(card)
        body.addView(card)
        android.animation.ValueAnimator.ofFloat(0.001f, frac).apply {
            duration = 800; interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                (fill.layoutParams as LinearLayout.LayoutParams).weight = f
                (rest.layoutParams as LinearLayout.LayoutParams).weight = 1f - f
                bar.requestLayout()
            }
            start()
        }

        // Accès à tous les fichiers (Android 11+)
        if (Build.VERSION.SDK_INT >= 30 && !Cats.hasAll()) {
            val ban = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(14), dp(18), dp(16))
                background = round(Pal.card, dp(20).toFloat(), dp(1), Pal.IND)
            }
            ban.addView(label("Accès aux fichiers désactivé", 15f, bold = true))
            ban.addView(label("Autorise Tempo à voir tes documents, archives et APK pour les lister ici.", 13f, Pal.mut).apply { setPadding(0, dp(4), 0, dp(12)) })
            ban.addView(pill("Autoriser", true) { askAllFiles() })
            body.addView(ban, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }

        // Catégories
        val rows = ArrayList<View>()
        fun addRow(kind: Int, c1: Int, c2: Int, title: String, sub: String, go: () -> Unit): TextView {
            val r = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(14))
                background = round(Pal.card, dp(20).toFloat()); setOnClickListener { go() }
            }
            pressable(r)
            r.addView(CatIcon(this, kind, c1, c2), LinearLayout.LayoutParams(dp(52), dp(52)))
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(8), 0) }
            val t = label(title, 16f, bold = true)
            c.addView(t); c.addView(label(sub, 12f, Pal.mut))
            r.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(label("›", 22f, Pal.mut))
            body.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            rows.add(r)
            return t
        }
        val cols = listOf(
            0xFF3B82F6 to 0xFF60A5FA, 0xFF8B5CF6 to 0xFFA78BFA, 0xFF10B981 to 0xFF34D399,
            0xFFF59E0B to 0xFFFBBF24, 0xFFEF4444 to 0xFFF87171
        )
        val tvs = (0..4).map { i ->
            addRow(i, cols[i].first.toInt(), cols[i].second.toInt(), Cats.titles[i], Cats.subs[i]) { fcat = i; show(1) }
        }
        val selCount = Sel.items.values.count { it.kind == 4 }
        if (selCount > 0) addRow(6, Pal.IND, Pal.CY, "Sélectionnés ($selCount)", "Fichiers choisis, prêts à envoyer") { fcat = 5; show(1) }

        fun setCounts() {
            val d = Cats.data ?: return
            for (i in 0..4) tvs[i].text = "${Cats.titles[i]} (${d[i].size})"
        }
        setCounts()
        if (Cats.hasAll()) Thread {
            Cats.scan(this)
            runOnUiThread { if (lastTab == 1 && fkind == 4 && fcat == -1) setCounts() }
        }.start()

        // Entrée en cascade
        (listOf<View>(card) + rows).forEachIndexed { i, v ->
            v.alpha = 0f; v.translationY = dp(16).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(55L * i).setDuration(300)
                .setInterpolator(DecelerateInterpolator()).start()
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                if (q.isEmpty()) { results.visibility = View.GONE; sv.visibility = View.VISIBLE }
                else {
                    ra.data = Cats.everything.filter { it.name.contains(q, true) }.take(300)
                    ra.notifyDataSetChanged()
                    results.visibility = View.VISIBLE; sv.visibility = View.GONE
                }
            }
        })
        root.requestFocus()
        return root
    }

    private fun filesCategory(cat: Int): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(8)) }
        head.addView(label("‹", 30f, Pal.IND, true).apply {
            setPadding(dp(8), 0, dp(14), dp(4)); setOnClickListener { fcat = -1; show(1) }
        })
        head.addView(label(if (cat == 5) "Sélectionnés" else Cats.titles[cat], 18f, bold = true))
        root.addView(head)
        val adapter = FilesAdapter(this, false) { updateSelBar() }
        val rv = RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@MainActivity); this.adapter = adapter }
        adapter.data = if (cat == 5) Sel.items.values.filter { it.kind == 4 } else (Cats.data?.get(cat) ?: emptyList())
        root.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))
        if (cat < 5 && Cats.data == null && Cats.hasAll()) Thread {
            Cats.scan(this)
            runOnUiThread {
                if (lastTab == 1 && fkind == 4 && fcat == cat) {
                    adapter.data = Cats.data?.get(cat) ?: emptyList(); adapter.notifyDataSetChanged()
                }
            }
        }.start()
        return root
    }

    private fun folderUp() {
        val base = Environment.getExternalStorageDirectory()
        val d = File(fdir ?: base.path); val p = d.parentFile
        if (p != null && d.path != base.path && p.path.startsWith(base.path)) fdir = p.path else { fcat = -1; fdir = null }
    }

    /** Explorateur : stockage interne, dossier par dossier. */
    private fun filesFolder(): View {
        val base = Environment.getExternalStorageDirectory()
        var dir = File(fdir ?: base.path)
        if (!dir.path.startsWith(base.path)) dir = base
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(8)) }
        head.addView(label("‹", 30f, Pal.IND, true).apply { setPadding(dp(8), 0, dp(14), dp(4)); setOnClickListener { folderUp(); show(1) } })
        val rel = dir.path.removePrefix(base.path).trim('/')
        head.addView(label(if (rel.isEmpty()) "Stockage interne" else rel.replace("/", "  ›  "), 16f, bold = true).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(head)
        if (Build.VERSION.SDK_INT >= 30 && !Cats.hasAll()) {
            root.addView(emptyState("🔒", "Accès aux fichiers désactivé", "Autorise Tempo à parcourir le stockage pour explorer tes dossiers."))
            root.addView(pill("Autoriser", true) { askAllFiles() }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(40), dp(8), dp(40), 0) })
            return root
        }
        val list = (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        if (list.isEmpty()) { root.addView(emptyState("📂", "Dossier vide", "Aucun fichier ici.")); return root }
        val ad = FolderAdapter(this, { fdir = it.path; show(1) }) { updateSelBar() }
        ad.data = list
        root.addView(RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@MainActivity); adapter = ad }, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    // ───────── Historique ─────────
    private fun historyScreen(): View {
        val col = screen("Historique")
        val toggle = LinearLayout(this).apply { setPadding(0, dp(12), 0, dp(4)) }
        toggle.addView(pill("↓ Reçu", !histSent) { histSent = false; show(2) }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        toggle.addView(pill("↑ Envoyé", histSent) { histSent = true; show(2) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        col.addView(toggle)
        val list = Store.history().filter { it.sent == histSent }
        if (list.isEmpty()) col.addView(emptyState(if (histSent) "📤" else "📥",
            if (histSent) "Aucun fichier envoyé" else "Aucun fichier reçu",
            if (histSent) "Les fichiers que tu envoies apparaîtront ici." else "Les fichiers reçus apparaîtront ici, et restent dans Téléchargements/Tempo."))
        val df = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        val tf = SimpleDateFormat("HH:mm", Locale.getDefault())
        var last = ""
        for (e in list) {
            val d = df.format(Date(e.time))
            if (d != last) { col.addView(label(d, 13f, Pal.mut).apply { setPadding(0, dp(16), 0, dp(6)) }); last = d }
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)); background = round(Pal.card, dp(14).toFloat())
            }
            row.addView(label(iconFor(e.name), 24f))
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
            c.addView(label(e.name, 14f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            c.addView(label("${fmt(e.size)} · ${e.peer} · ${tf.format(Date(e.time))}", 12f, Pal.mut))
            row.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
            if (!e.sent) row.addView(label("Ouvrir", 14f, Pal.IND, true).apply { setOnClickListener { open(e) } })
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        return ScrollView(this).apply { addView(col) }
    }

    private fun open(e: Entry) {
        try {
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(e.name.substringAfterLast('.', "").lowercase()) ?: "*/*"
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(e.uri), mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (ex: Exception) { toast("Impossible d'ouvrir ce fichier") }
    }

    // ───────── Réglages ─────────
    private fun setRow(title: String, sub: String, trailing: View?, onClick: (() -> Unit)?): View {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(14), 0, dp(14)) }
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(label(title, 16f)); if (sub.isNotEmpty()) c.addView(label(sub, 13f, Pal.mut))
        row.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        trailing?.let { row.addView(it) }
        onClick?.let { row.setOnClickListener { _ -> it() } }
        return row
    }

    private fun editProfile() {
        var pick = Store.avatar
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cells = ArrayList<TextView>()
        for (r in 0..1) {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
            for (c in 0..5) {
                val i = r * 6 + c
                val cell = FrameLayout(this)
                fun draw() { cell.removeAllViews(); cell.addView(avatarView(i, 44, pick == i), FrameLayout.LayoutParams(dp(44), dp(44))) }
                draw()
                cell.setOnClickListener { pick = i; for (rr in 0 until body.childCount) { val rw = body.getChildAt(rr) as? LinearLayout ?: continue
                    for (cc in 0 until rw.childCount) { val f = rw.getChildAt(cc) as? FrameLayout ?: continue; f.removeAllViews(); f.addView(avatarView(rr * 6 + cc, 44, pick == rr * 6 + cc), FrameLayout.LayoutParams(dp(44), dp(44))) } } }
                row.addView(cell, LinearLayout.LayoutParams(dp(48), dp(48)).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) })
            }
            body.addView(row)
        }
        val et = EditText(this).apply {
            setText(Store.deviceName); setSelection(text.length); hint = "Nom de l'appareil"
            setTextColor(Pal.ink); setHintTextColor(Pal.mut); textSize = 16f; maxLines = 1; inputType = InputType.TYPE_CLASS_TEXT
            background = round(if (Pal.dark) 0xFF0E1329.toInt() else 0xFFF1F3FB.toInt(), dp(26).toFloat())
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        body.addView(et, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        styledDialog("Mon profil", "Ton avatar et ton nom s'affichent sur l'autre téléphone.", body) {
            Store.avatar = pick
            et.text.toString().trim().takeIf { it.isNotEmpty() }?.let { Store.deviceName = it }
            show(3)
        }.show()
    }

    private fun settingsScreen(): View {
        val col = screen("Réglages")
        col.addView(storageCard(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val prof = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
            background = round(Pal.card, dp(20).toFloat(), dp(1), if (Pal.dark) 0xFF232B4D.toInt() else 0xFFDDE2F3.toInt())
            setOnClickListener { editProfile() }
        }
        pressable(prof)
        prof.addView(avatarView(Store.avatar, 56), LinearLayout.LayoutParams(dp(56), dp(56)))
        val pc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(8), 0) }
        pc.addView(label(Store.deviceName, 17f, bold = true)); pc.addView(label("Toucher pour changer l'avatar ou le nom", 12f, Pal.mut))
        prof.addView(pc, LinearLayout.LayoutParams(0, -2, 1f))
        prof.addView(label("›", 22f, Pal.mut))
        col.addView(prof, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        col.addView(setRow("Thème sombre", "", SwitchCompat(this).apply {
            isChecked = Pal.dark
            setOnCheckedChangeListener { _, v -> Store.dark = v; AppCompatDelegate.setDefaultNightMode(if (v) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO); recreate() }
        }, null))
        col.addView(setRow("Masquer les petites images", "Images de moins de 50 Ko", SwitchCompat(this).apply {
            isChecked = Store.hideSmall; setOnCheckedChangeListener { _, v -> Store.hideSmall = v }
        }, null))
        col.addView(setRow("Vitesse max (1 téléphone)", "Débit maximal vers un seul appareil. Les DEUX téléphones doivent avoir le même réglage ; décoche pour le mode groupe.", SwitchCompat(this).apply {
            isChecked = Store.fastMode
            setOnCheckedChangeListener { _, v -> Store.fastMode = v; Transfer.stopAll(); toast(if (v) "Mode 1 téléphone (rapide)" else "Mode groupe") }
        }, null))
        val tnames = listOf("Glissement", "Zoom et fondu", "Cascade", "Aucune")
        col.addView(setRow("Animation des onglets", tnames[Store.transition], null) {
            AlertDialog.Builder(this).setTitle("Animation des onglets")
                .setSingleChoiceItems(tnames.toTypedArray(), Store.transition) { d, w -> Store.transition = w; d.dismiss(); show(3) }
                .show()
        })
        col.addView(setRow("Effacer l'historique", "Les fichiers reçus restent dans Téléchargements/Tempo", null) {
            styledDialog("Effacer l'historique ?", "Les fichiers déjà reçus restent dans Téléchargements/Tempo.", ok = "Effacer") { Store.clear(); toast("Historique effacé") }.show()
        })
        col.addView(setRow("Rechercher une mise à jour", "Version installée : 0.2.1", null) { Updater.check(this, true) })
        col.addView(setRow("À propos", "Tempo 0.2.1 · transfert Nearby (Wi-Fi Direct / hotspot / Bluetooth) · sans publicité", null, null))
        return ScrollView(this).apply { addView(col) }
    }
}
