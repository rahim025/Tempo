package com.rahim.tempo

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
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

    companion object { var lastTab = 0; var fkind = 0; var histSent = false }

    private lateinit var content: FrameLayout
    private lateinit var selBar: LinearLayout
    private lateinit var selText: TextView
    private lateinit var navs: List<TextView>
    private var refresh: (() -> Unit)? = null
    private var pending: (() -> Unit)? = null

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val a = pending; pending = null
        if (r.values.all { it }) a?.invoke() else toast("Permission refusée")
    }
    private val picker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach { addUri(it) }
        show(1)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        AppCompatDelegate.setDefaultNightMode(if (Pal.dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
        super.onCreate(savedInstanceState)
        Transfer.init(this)
        window.statusBarColor = Pal.bg
        window.navigationBarColor = Pal.card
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
        val nav = LinearLayout(this).apply { setBackgroundColor(Pal.card) }
        navs = listOf("⇄\nTransfert", "▦\nFichiers", "◷\nHistorique", "⚙\nRéglages").mapIndexed { i, s ->
            label(s, 12f).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(10))
                setOnClickListener { show(i) }
            }.also { nav.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }
        root.addView(nav)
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
        AlertDialog.Builder(this)
            .setTitle("Connexion avec ${info.endpointName}")
            .setMessage("Code : ${info.authenticationDigits}\n\nVérifie que le même code s'affiche sur l'autre téléphone.")
            .setPositiveButton("Accepter") { _, _ -> Transfer.accept(id) }
            .setNegativeButton("Refuser") { _, _ -> Transfer.reject(id) }
            .setCancelable(false).show()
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

    private fun show(i: Int) {
        lastTab = i; refresh = null
        content.removeAllViews()
        content.addView(when (i) { 0 -> homeScreen(); 1 -> filesScreen(); 2 -> historyScreen(); else -> settingsScreen() })
        navs.forEachIndexed { k, t -> t.setTextColor(if (k == i) Pal.CY else Pal.mut) }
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
            if (t.found.isNotEmpty()) {
                list.addView(label("Appareils trouvés", 13f, Pal.mut).apply { setPadding(0, dp(18), 0, dp(6)) })
                t.found.forEach { (id, n) ->
                    list.addView(label("📱  $n", 16f).apply {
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

    private fun filesScreen(): View {
        val col = screen("Fichiers")
        val tabs = LinearLayout(this)
        val names = listOf("Photos", "Vidéos", "Musique", "Apps", "Fichiers")
        val rvHolder = FrameLayout(this)
        fun draw() {
            tabs.removeAllViews()
            names.forEachIndexed { i, n ->
                tabs.addView(label(n, 14f, if (i == fkind) android.graphics.Color.WHITE else Pal.mut, true).apply {
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                    background = if (i == fkind) round(Pal.IND, dp(20).toFloat()) else null
                    setOnClickListener { fkind = i; show(1) }
                })
            }
        }
        draw()
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs); setPadding(0, dp(12), 0, dp(8)) })
        col.addView(rvHolder, LinearLayout.LayoutParams(-1, 0, 1f))
        col.setPadding(dp(8), dp(24), dp(8), 0)
        val k = fkind
        val grid = k <= 1
        val adapter = FilesAdapter(this, grid) { updateSelBar() }
        val rv = RecyclerView(this).apply {
            layoutManager = if (grid) GridLayoutManager(this@MainActivity, 3) else LinearLayoutManager(this@MainActivity)
            this.adapter = adapter
        }
        if (k == 4) {
            rvHolder.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(pill("Parcourir les fichiers…", false) { picker.launch("*/*") }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(8)) })
                adapter.data = Sel.items.values.filter { it.kind == 4 }
                addView(rv, LinearLayout.LayoutParams(-1, -1))
            })
        } else {
            rvHolder.addView(rv)
            withPerms(mediaPerms(k)) {
                Thread {
                    val l = Media.load(this, k)
                    runOnUiThread { if (fkind == k && lastTab == 1) { adapter.data = l; adapter.notifyDataSetChanged() } }
                }.start()
            }
        }
        return col
    }

    // ───────── Historique ─────────
    private fun historyScreen(): View {
        val col = screen("Historique")
        val toggle = LinearLayout(this).apply { setPadding(0, dp(12), 0, dp(4)) }
        toggle.addView(pill("↓ Reçu", !histSent) { histSent = false; show(2) }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        toggle.addView(pill("↑ Envoyé", histSent) { histSent = true; show(2) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        col.addView(toggle)
        val list = Store.history().filter { it.sent == histSent }
        if (list.isEmpty()) col.addView(label("Rien ici pour l'instant.", 14f, Pal.mut).apply { setPadding(0, dp(24), 0, 0) })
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

    private fun settingsScreen(): View {
        val col = screen("Réglages")
        col.addView(setRow("Nom de l'appareil", Store.deviceName, null) {
            val et = EditText(this).apply { setText(Store.deviceName) }
            AlertDialog.Builder(this).setTitle("Nom de l'appareil").setView(et)
                .setPositiveButton("OK") { _, _ -> et.text.toString().trim().takeIf { it.isNotEmpty() }?.let { Store.deviceName = it; show(3) } }
                .setNegativeButton("Annuler", null).show()
        })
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
        col.addView(setRow("Effacer l'historique", "Les fichiers reçus restent dans Téléchargements/Tempo", null) {
            AlertDialog.Builder(this).setMessage("Effacer tout l'historique ?")
                .setPositiveButton("Effacer") { _, _ -> Store.clear(); toast("Historique effacé") }
                .setNegativeButton("Annuler", null).show()
        })
        col.addView(setRow("Rechercher une mise à jour", "Version installée : 0.2.1", null) { Updater.check(this, true) })
        col.addView(setRow("À propos", "Tempo 0.2.1 · transfert Nearby (Wi-Fi Direct / hotspot / Bluetooth) · sans publicité", null, null))
        return ScrollView(this).apply { addView(col) }
    }
}
