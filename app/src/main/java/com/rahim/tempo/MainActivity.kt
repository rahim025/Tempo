package com.rahim.tempo

import android.view.MotionEvent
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
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import java.io.File
import android.webkit.MimeTypeMap
import android.widget.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private var topTabs: TopTabs? = null
    private var swX = 0f; private var swY = 0f; private var swT = 0L; private var swOk = false

    private fun inside(v: View?, x: Float, y: Float): Boolean {
        if (v == null || v.width == 0) return false
        val l = IntArray(2); v.getLocationOnScreen(l)
        return x >= l[0] && x <= l[0] + v.width && y >= l[1] && y <= l[1] + v.height
    }

    /** Glisser à gauche / à droite pour changer d'option : onglets du haut (Photos, Vidéos, Musique…), puis onglets du bas. */
    private fun swipe(dir: Int) {
        val t = topTabs
        if (t != null && (lastTab == 1 || lastTab == 2)) {
            val tgt = t.index + dir
            if (tgt in 0 until t.count) { t.select(tgt); return }
        }
        val nt = lastTab + dir
        if (nt in 0..3) show(nt)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swX = ev.rawX; swY = ev.rawY; swT = android.os.SystemClock.uptimeMillis()
                // seulement un glissement qui commence dans la zone de contenu (pas sur les barres, curseurs, lecteur)
                swOk = ::content.isInitialized && inside(content, ev.rawX, ev.rawY) && !inside(topTabs, ev.rawX, ev.rawY)
            }
            MotionEvent.ACTION_UP -> {
                val dx = ev.rawX - swX; val dy = ev.rawY - swY
                if (swOk && android.os.SystemClock.uptimeMillis() - swT < 700 && kotlin.math.abs(dx) > dp(80) && kotlin.math.abs(dx) > 2 * kotlin.math.abs(dy)) {
                    swOk = false
                    val r = super.dispatchTouchEvent(MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL })
                    swipe(if (dx < 0) 1 else -1)
                    return r
                }
            }
            MotionEvent.ACTION_CANCEL -> swOk = false
        }
        val r = super.dispatchTouchEvent(ev)
        Fx.watchTap(this, ev)
        return r
    }


    companion object { var lastTab = 0; var fkind = 0; var fcat = -1; var fdir: String? = null; var histSent = false }

    private lateinit var content: FrameLayout
    private lateinit var selBar: LinearLayout
    private lateinit var selText: TextView
    private lateinit var navBar: NavBar
    private var waitingAllFiles = false
    private var refresh: (() -> Unit)? = null
    private var pending: (() -> Unit)? = null

    // ───────── Suppression ─────────
    private var pendingDelete: List<Item> = emptyList()
    private val uninstallQueue = ArrayList<Item>()

    /** Photos, vidéos, musique : Android affiche sa propre confirmation avant d'effacer. */
    private val deleteLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == RESULT_OK) {
            pendingDelete.forEach { Sel.items.remove(it.uri) }
            toast("${pendingDelete.size} fichier(s) supprimé(s)")
        }
        pendingDelete = emptyList()
        if (uninstallQueue.isNotEmpty()) nextUninstall() else show(1)
    }

    /** Apps : désinstallation une par une (Android demande confirmation pour chaque). */
    private val uninstallLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { nextUninstall() }

    private fun nextUninstall() {
        if (uninstallQueue.isEmpty()) { show(1); return }
        val a = uninstallQueue.removeAt(0)
        Sel.items.remove(a.uri)
        try {
            uninstallLauncher.launch(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}")).putExtra(Intent.EXTRA_RETURN_RESULT, true))
        } catch (e: Exception) { toast("Désinstallation impossible : ${e.message}"); nextUninstall() }
    }

    private fun deleteSelection() {
        val list = Sel.items.values.toList()
        if (list.isEmpty()) return
        val apps = list.count { it.kind == 3 }
        val msg = if (apps == list.size) "Ces applications seront désinstallées du téléphone."
            else "Ces fichiers (${fmt(Sel.total())}) seront effacés du téléphone. Cette action est définitive."
        styledDialog("Supprimer ${list.size} élément(s) ?", msg, ok = "Supprimer", cancel = "Annuler") { doDelete(list) }.show()
    }

    /** Avec « accès à tous les fichiers », on efface directement : plus de fenêtre de confirmation Android. */
    private fun deleteDirect(item: Item): Boolean {
        return try {
            var path: String? = null
            contentResolver.query(item.uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst()) path = c.getString(0)
            }
            val f = path?.let { p -> File(p) } ?: return false
            val ok = !f.exists() || f.delete()
            if (ok) {
                try { contentResolver.delete(item.uri, null, null) } catch (e: Exception) {}
                android.media.MediaScannerConnection.scanFile(this, arrayOf(f.absolutePath), null, null)
            }
            ok
        } catch (e: Exception) { false }
    }

    private fun doDelete(list: List<Item>) {
        var media = list.filter { it.kind in 0..2 }
        var direct = 0
        if (Cats.hasAll()) {
            val rest = ArrayList<Item>()
            media.forEach { if (deleteDirect(it)) { direct++; Sel.items.remove(it.uri) } else rest.add(it) }
            media = rest
        }
        var done = direct; var fail = 0
        list.filter { it.kind == 4 }.forEach { f ->
            val ok = try {
                if (f.uri.scheme == "file") File(f.uri.path!!).delete() else contentResolver.delete(f.uri, null, null) > 0
            } catch (e: Exception) { false }
            if (ok) { done++; Sel.items.remove(f.uri) } else fail++
        }
        uninstallQueue.clear(); uninstallQueue.addAll(list.filter { it.kind == 3 })
        if (media.isNotEmpty()) {
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    pendingDelete = media
                    val pi = MediaStore.createDeleteRequest(contentResolver, media.map { it.uri })
                    deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    if (done > 0) toast("$done fichier(s) supprimé(s)")
                    return
                } catch (e: Exception) { pendingDelete = emptyList(); fail += media.size }
            } else media.forEach { m ->
                try { if (contentResolver.delete(m.uri, null, null) > 0) { done++; Sel.items.remove(m.uri) } else fail++ } catch (e: Exception) { fail++ }
            }
        }
        if (done > 0) toast("$done fichier(s) supprimé(s)")
        if (fail > 0) toast("$fail fichier(s) n'ont pas pu être supprimés")
        if (uninstallQueue.isNotEmpty()) nextUninstall() else show(1)
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val a = pending; pending = null
        if (needed(r.keys.toList()).isEmpty()) a?.invoke()
        else permDialog(r.keys.any { it.startsWith("android.permission.READ_") })
    }
    private val picker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach { addUri(it) }
        fkind = 4; fcat = 5
        show(1)
    }

    /** Si l'appli plante, on garde l'erreur et on l'affiche à la prochaine ouverture (pour pouvoir la corriger). */
    private fun installCrashLog() {
        val f = File(filesDir, "crash.txt")
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { f.writeText(android.util.Log.getStackTraceString(e).take(4000)) } catch (x: Throwable) {}
            old?.uncaughtException(t, e)
        }
    }

    private fun showLastCrash() {
        val f = File(filesDir, "crash.txt")
        if (!f.exists()) return
        val txt = try { f.readText() } catch (e: Exception) { "" }
        f.delete()
        if (txt.isBlank()) return
        val tv = label(txt.take(900), 11f, Pal.mut).apply { maxLines = 16; ellipsize = android.text.TextUtils.TruncateAt.END }
        content.post {
            styledDialog("Tempo s'est fermé", "Voici l'erreur. Appuie sur Copier et envoie-la moi.", tv, ok = "Copier", cancel = "Fermer") {
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("erreur Tempo", txt))
                toast("Copié")
            }.show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashLog()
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
        buildMini()
        root.addView(mini, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(6)) })
        selBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(Pal.card); visibility = View.GONE
        }
        selText = label("", 14f)
        selBar.addView(selText, LinearLayout.LayoutParams(0, -2, 1f))
        val red = 0xFFF87171.toInt()
        selBar.addView(pill("Supprimer", false) { deleteSelection() }.apply {
            textSize = 14f; setPadding(dp(14), dp(10), dp(14), dp(10)); setTextColor(red)
            background = round(android.graphics.Color.TRANSPARENT, dp(28).toFloat(), dp(2), red)
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        selBar.addView(pill("Envoyer", true) { sendSelection() }.apply { textSize = 14f; setPadding(dp(14), dp(10), dp(14), dp(10)) })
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
        val frame = FrameLayout(this).apply { setBackgroundColor(Pal.bg) }
        frame.addView(root, FrameLayout.LayoutParams(-1, -1))
        // Écran de lancement animé (le « t » se trace, le point cyan jaillit, des ondes partent) : une fois par ouverture de l'appli
        if (savedInstanceState == null && !Store.turbo) {
            var gone = false
            var splash: SplashView? = null
            splash = SplashView(this) {
                val sv = splash
                if (!gone && sv != null) {
                    gone = true
                    sv.animate().alpha(0f).setDuration(260).withEndAction { frame.removeView(sv) }.start()
                }
            }
            frame.addView(splash!!, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(frame)
        showLastCrash()
        MusicPlayer.onChange = { updateMini() }
        updateMini()
        miniTick.post(miniRun)
        show(lastTab)
        if (savedInstanceState == null) Updater.check(this, false)
        if (savedInstanceState == null && !Store.askedPerms) {
            Store.askedPerms = true
            val all = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
                else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            withPerms(all) { if (Build.VERSION.SDK_INT >= 30 && !Cats.hasAll()) askAllFiles() }
        }
    }

    override fun onResume() {
        super.onResume()
        Transfer.onChange = { refresh?.invoke(); updateSelBar() }
        Transfer.onMessage = { toast(it) }
        Transfer.onAuth = { id, info -> askAuth(id, info) }
        Transfer.onPermission = { runOnUiThread { permDialog() } }
        Transfer.drainAuth()
        if (waitingAllFiles && Cats.hasAll()) { waitingAllFiles = false; if (lastTab == 1 && fkind == 4) show(1) }
    }

    override fun onPause() {
        Transfer.onChange = null; Transfer.onMessage = null; Transfer.onAuth = null; Transfer.onPermission = null
        super.onPause()
    }

    override fun onDestroy() {
        miniTick.removeCallbacksAndMessages(null)
        MusicPlayer.onChange = null; musicAdapter = null
        if (isFinishing) { Transfer.stopAll(); MusicPlayer.stop() }
        super.onDestroy()
    }

    private fun toast(s: String) = Fx.toast(this, s)

    private fun askAuth(id: String, info: ConnectionInfo) {
        val d = styledDialog("Connexion avec ${Avatars.display(info.endpointName)}",
            "Code : ${info.authenticationDigits}\n\nVérifie que le même code s'affiche sur l'autre téléphone.",
            ok = "Accepter", cancel = "Refuser", onCancel = { Transfer.reject(id) }) { Transfer.accept(id) }
        d.setCancelable(false)
        d.show()
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Permissions encore manquantes. La Position « précise » est facultative si l'« approximative » est accordée (Android 12+). */
    private fun needed(perms: List<String>): List<String> {
        val coarse = granted(Manifest.permission.ACCESS_COARSE_LOCATION)
        return perms.filter { !granted(it) && !(it == Manifest.permission.ACCESS_FINE_LOCATION && coarse) }
    }

    private fun withPerms(perms: Array<String>, action: () -> Unit) {
        val missing = needed(perms.toList())
        if (missing.isEmpty()) action() else { pending = action; permLauncher.launch(missing.toTypedArray()) }
    }

    /** Permission refusée (ou refusée définitivement) : on explique et on ouvre les réglages de l'appli. */
    private fun permDialog(storage: Boolean = false) {
        styledDialog("Autorisation nécessaire",
            if (storage) "Tempo a besoin d'accéder à tes photos, vidéos et musique pour les afficher et les envoyer.\n\nActive l'autorisation dans les réglages de l'appli."
            else "Pour trouver l'autre téléphone, Tempo a besoin des autorisations « Position » et « Appareils à proximité ». Aucune position n'est enregistrée ni envoyée.\n\nActive-les dans les réglages de l'appli, et vérifie que la localisation du téléphone est activée.",
            ok = "Ouvrir les réglages", cancel = "Plus tard") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }.show()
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
        lastTab = i; refresh = null; topTabs = null
        val v = when (i) { 0 -> homeScreen(); 1 -> filesScreen(); 2 -> historyScreen(); else -> settingsScreen() }
        transit(content, v, if (i > prev) 1 else -1, changed)
        navBar.setSelected(i)
        updateSelBar()
    }

    /** Remplace le contenu d'un conteneur avec l'animation choisie dans les réglages (utilisée par les deux barres). */
    private fun transit(box: FrameLayout, v: View, dir: Int, animate: Boolean = true) {
        while (box.childCount > 1) { box.getChildAt(0).animate().cancel(); box.removeViewAt(0) }
        val old = box.getChildAt(0)
        box.addView(v)
        val style = if (Store.turbo) 3 else Store.transition
        if (!animate || old == null || style == 3) {
            if (old != null) box.removeView(old)
            return
        }
        when (style) {
            0 -> { // glissement dans le sens du déplacement
                val dx = box.width * 0.28f * dir
                v.alpha = 0f; v.translationX = dx
                v.animate().alpha(1f).translationX(0f).setDuration(320).setInterpolator(DecelerateInterpolator(2f)).start()
                old.animate().alpha(0f).translationX(-dx).setDuration(240).setInterpolator(AccelerateInterpolator())
                    .withEndAction { box.removeView(old) }.start()
            }
            1 -> { // l'ancien écran s'efface en grossissant, le nouveau arrive en se posant
                v.alpha = 0f; v.scaleX = 0.92f; v.scaleY = 0.92f
                v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(DecelerateInterpolator()).start()
                old.animate().alpha(0f).scaleX(1.06f).scaleY(1.06f).setDuration(200)
                    .withEndAction { box.removeView(old) }.start()
            }
            else -> { // cascade : chaque bloc monte l'un après l'autre
                box.removeView(old)
                val g = (if (v is ScrollView) v.getChildAt(0) else v) as? ViewGroup
                if (g != null) for (k in 0 until g.childCount) {
                    val c = g.getChildAt(k)
                    c.alpha = 0f; c.translationY = dp(22).toFloat()
                    c.animate().alpha(1f).translationY(0f).setStartDelay(35L * k).setDuration(320)
                        .setInterpolator(DecelerateInterpolator()).start()
                }
            }
        }
    }

    // ───────── Mini-lecteur de musique ─────────
    private lateinit var mini: LinearLayout
    private lateinit var miniTitle: TextView
    private lateinit var miniSub: TextView
    private lateinit var miniSeek: FxSlider
    private lateinit var miniPlay: GlyphBtn
    private var miniDrag = false
    private val miniTick = android.os.Handler(android.os.Looper.getMainLooper())
    private val miniRun = object : Runnable {
        override fun run() {
            if (mini.visibility == View.VISIBLE && !miniDrag && MusicPlayer.duration > 0) {
                miniSeek.max = MusicPlayer.duration; miniSeek.progress = MusicPlayer.position
                miniSub.text = "${fmtTime(MusicPlayer.position)} / ${fmtTime(MusicPlayer.duration)}"
            }
            miniTick.postDelayed(this, 500)
        }
    }

    private fun buildMini() {
        mini = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            setPadding(dp(16), dp(10), dp(8), dp(4))
            background = round(Pal.card, dp(24).toFloat(), dp(1), Pal.line)
        }
        miniTitle = label("", 14f, Pal.ink, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        miniSub = label("", 11f, Pal.mut)
        val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        txt.addView(miniTitle); txt.addView(miniSub)
        miniPlay = GlyphBtn(this, 1, true).apply { setOnClickListener { MusicPlayer.toggle() } }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(GlyphBtn(this, 0).apply { setOnClickListener { MusicPlayer.prev(this@MainActivity) } }, LinearLayout.LayoutParams(dp(38), dp(38)))
        row.addView(miniPlay, LinearLayout.LayoutParams(dp(44), dp(44)).apply { setMargins(dp(4), 0, dp(4), 0) })
        row.addView(GlyphBtn(this, 3).apply { setOnClickListener { MusicPlayer.next(this@MainActivity) } }, LinearLayout.LayoutParams(dp(38), dp(38)))
        row.addView(GlyphBtn(this, 4, false, Pal.mut).apply { setOnClickListener { MusicPlayer.stop() } }, LinearLayout.LayoutParams(dp(34), dp(34)))
        miniSeek = FxSlider(this).apply {
            onStart = { miniDrag = true }
            onStop = { p -> miniDrag = false; MusicPlayer.seekTo(p) }
        }
        mini.addView(row); mini.addView(miniSeek, LinearLayout.LayoutParams(-1, dp(34)))
    }

    private fun updateMini() {
        val it = MusicPlayer.current
        musicAdapter?.let { a -> a.playingUri = it?.uri; a.notifyDataSetChanged() }
        if (it == null) { mini.visibility = View.GONE; return }
        miniTitle.text = it.name.substringBeforeLast('.')
        miniPlay.set(if (MusicPlayer.playing) 2 else 1)
        if (mini.visibility != View.VISIBLE) {
            mini.visibility = View.VISIBLE
            mini.alpha = 0f; mini.translationY = dp(30).toFloat()
            mini.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(DecelerateInterpolator(2f)).start()
        }
    }

    private fun updateSelBar() {
        val n = Sel.items.size
        selBar.visibility = if (n > 0 && lastTab == 1) View.VISIBLE else View.GONE
        selText.text = "$n sélectionné(s) · ${fmt(Sel.total())}"
    }

    private var qrCode: String? = null
    private var qrBmp: android.graphics.Bitmap? = null
    private fun qrBitmap(code: String): android.graphics.Bitmap {
        if (qrCode != code || qrBmp == null) { qrBmp = Qr.bitmap(Qr.payload(code), 640); qrCode = code }
        return qrBmp!!
    }

    /** RECEVOIR : on scanne le QR affiché par le téléphone qui envoie, puis la connexion se fait toute seule. */
    private fun scanQr() {
        withPerms(Transfer.perms()) {
            val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            GmsBarcodeScanning.getClient(this, opts).startScan()
                .addOnSuccessListener { b ->
                    val code = Qr.parse(b.rawValue)
                    if (code == null) toast("Ce n'est pas un code Tempo")
                    else {
                        Transfer.search(code)
                        show(0)
                        toast("Connexion en cours…")
                    }
                }
                .addOnFailureListener {
                    // scanner indisponible : on cherche l'autre téléphone dans une liste
                    Transfer.search()
                    show(0)
                    toast("Scan impossible : choisis l'autre téléphone dans la liste")
                }
        }
    }

    private fun sendSelection() {
        if (Sel.items.isEmpty()) { toast("Choisis d'abord des fichiers"); show(1); return }
        withPerms(Transfer.perms()) {
            if (Transfer.connected.isEmpty()) Transfer.advertise()
            Transfer.send(Sel.items.values.toList()); Sel.items.clear()
            show(0)
        }
    }

    private fun screen(title: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(12))
        if (title == "Tempo") {
            // le nom de l'appli reste toujours au premier plan : lettres épaisses, « t » en dégradé, point cyan, petite barre
            addView(WordmarkView(this@MainActivity))
            val accent = View(this@MainActivity).apply {
                background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.IND, Pal.CY)
                ).apply { cornerRadius = dp(2).toFloat() }
            }
            addView(accent, LinearLayout.LayoutParams(dp(40), dp(4)).apply { topMargin = dp(2); bottomMargin = dp(10) })
        } else {
            // les autres écrans : titre fin et discret, sans barre
            addView(TitleView(this@MainActivity, title), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8); bottomMargin = dp(10) })
        }
    }

    // ───────── Transfert ─────────
    private fun homeScreen(): View {
        val col = screen("Tempo")
        val status = label("", 14f, Pal.mut)
        col.addView(status)
        // pastille « TURBO » : même dégradé indigo → cyan que les boutons
        val chip = label("TURBO", 11f, android.graphics.Color.WHITE, true).apply {
            setPadding(dp(12), dp(4), dp(12), dp(4)); visibility = View.GONE
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.IND, Pal.CY)).apply { cornerRadius = dp(14).toFloat() }
        }
        col.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        val pulse = PulseView(this)
        col.addView(pulse, LinearLayout.LayoutParams(-1, dp(220)))
        val btns = LinearLayout(this)
        btns.addView(pill("ENVOYER", true) { sendSelection() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        btns.addView(pill("RECEVOIR", false) { scanQr() }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        col.addView(btns)
        val selInfo = label("", 13f, Pal.mut).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
        col.addView(selInfo)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list)
        refresh = {
            val t = Transfer
            status.text = when {
                t.connected.isNotEmpty() -> "Connecté à : " + t.connected.values.joinToString(", ")
                t.mode == 1 -> "En attente · fais scanner le code QR par l'autre téléphone"
                t.mode == 2 -> "Recherche d'appareils…"
                else -> "Prêt · choisis des fichiers puis Envoyer, ou Recevoir"
            }
            chip.visibility = if (Store.turbo) View.VISIBLE else View.GONE
            pulse.active = t.mode != 0 && !Store.turbo
            selInfo.text = if (Sel.items.isEmpty()) "" else "${Sel.items.size} fichier(s) prêt(s) à envoyer · ${fmt(Sel.total())}"
            list.removeAllViews()
            val pc = t.pairCode
            if (t.mode == 1 && t.connected.isEmpty() && pc != null) {
                val qc = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(18), dp(16), dp(18), dp(16))
                    background = round(Pal.card, dp(20).toFloat(), dp(1), Pal.line)
                }
                qc.addView(label("Code QR de connexion", 16f, bold = true))
                qc.addView(View(this@MainActivity).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.IND, Pal.CY)).apply { cornerRadius = dp(2).toFloat() }
                }, LinearLayout.LayoutParams(dp(40), dp(4)).apply { topMargin = dp(6) })
                qc.addView(label("Sur l'autre téléphone, appuie sur Recevoir et vise ce code.", 13f, Pal.mut).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(14)) })
                val img = ImageView(this@MainActivity).apply {
                    setImageBitmap(qrBitmap(pc))
                    background = round(android.graphics.Color.WHITE, dp(18).toFloat())
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                }
                qc.addView(img, LinearLayout.LayoutParams(dp(232), dp(232)))
                list.addView(qc, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            }
            if (t.found.isEmpty() && t.active.isEmpty() && t.queue.isEmpty() && t.mode == 0 && t.connected.isEmpty()) {
                val g = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(16))
                    background = round(Pal.card, dp(20).toFloat(), dp(1), Pal.line)
                }
                g.addView(label("Comment ça marche", 16f, bold = true))
                listOf("1  Choisis tes fichiers dans l'onglet Fichiers", "2  Appuie sur Envoyer : un code QR s'affiche", "3  Sur l'autre téléphone, appuie sur Recevoir et scanne ce code", "4  Les fichiers reçus vont dans Téléchargements/Tempo")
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
                    val st = when { a.failed -> "Échec"; a.ok -> "Terminé · ${fmt(a.total)} · " + "%.1f".format(a.avg / 1048576) + " Mo/s en moyenne"; else -> "${a.pct}% · ${fmt(a.done)} / ${fmt(a.total)} · " + "%.1f".format(a.speed / 1048576) + " Mo/s" }
                    card.addView(label(st, 12f, if (a.failed) 0xFFF87171.toInt() else Pal.mut))
                    card.addView(SakugaProgress(this@MainActivity, a, a.pct, a.ok, a.end), LinearLayout.LayoutParams(-1, dp(46)))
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

    private var musicAdapter: FilesAdapter? = null

    private fun filesScreen(): View {
        val col = screen("Fichiers")
        val names = listOf("Photos", "Vidéos", "Musique", "Apps", "Fichiers")
        val body = FrameLayout(this)
        var shown = fkind
        val tabs = TopTabs(this, names) { i ->
            val dir = if (i > shown) 1 else -1
            shown = i; fkind = i; fcat = -1
            transit(body, filesBody(i), dir)
            updateSelBar()
        }
        tabs.jump(fkind); topTabs = tabs
        col.addView(tabs, LinearLayout.LayoutParams(-1, dp(54)).apply { setMargins(dp(4), dp(12), dp(4), dp(8)) })
        col.setPadding(dp(8), dp(24), dp(8), 0)
        body.addView(filesBody(fkind))
        col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        return col
    }

    /** Contenu d'un onglet du haut (sans la barre), pour pouvoir l'animer seul. */
    private fun filesBody(k: Int): View {
        if (k == 4) return filesHome()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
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
        // Vidéos et Musique : toucher lit le fichier, le rond à droite sélectionne pour l'envoi
        val onOpen: ((List<Item>, Int) -> Unit)? = when (k) {
            1 -> ({ l: List<Item>, i: Int -> startActivity(Intent(this, PlayerActivity::class.java).setData(l[i].uri).putExtra("name", l[i].name)) })
            2 -> ({ l: List<Item>, i: Int -> MusicPlayer.play(this, l, i) })
            else -> null
        }
        val adapter = FilesAdapter(this, grid, onOpen) { updateSelBar() }
        if (k == 2) { musicAdapter = adapter; adapter.playingUri = MusicPlayer.current?.uri }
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
        val bar = LinearLayout(this).apply { background = round(Pal.track, dp(5).toFloat()) }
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
        val body = FrameLayout(this)
        var shown = if (histSent) 1 else 0
        // mêmes onglets animés que Fichiers : la pastille glisse, le contenu change avec l'animation choisie
        val tabs = TopTabs(this, listOf("Reçu", "Envoyé"), listOf(5, 6)) { i ->
            val dir = if (i > shown) 1 else -1
            shown = i; histSent = i == 1
            transit(body, historyBody(histSent), dir)
        }
        tabs.jump(shown); topTabs = tabs
        col.addView(tabs, LinearLayout.LayoutParams(-1, dp(54)).apply { setMargins(dp(4), dp(12), dp(4), dp(8)) })
        body.addView(historyBody(histSent))
        col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        return col
    }

    private fun historyBody(sent: Boolean): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val list = Store.history().filter { it.sent == sent }
        if (list.isEmpty()) col.addView(emptyState(if (sent) "📤" else "📥",
            if (sent) "Aucun fichier envoyé" else "Aucun fichier reçu",
            if (sent) "Les fichiers que tu envoies apparaîtront ici." else "Les fichiers reçus apparaîtront ici, et restent dans Téléchargements/Tempo."))
        val df = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        val tf = SimpleDateFormat("HH:mm", Locale.getDefault())
        var last = ""
        for (e in list) {
            val d = df.format(Date(e.time))
            if (d != last) { col.addView(label(d, 13f, Pal.mut).apply { setPadding(0, dp(16), 0, dp(6)) }); last = d }
            val ext = e.name.substringAfterLast('.', "").lowercase()
            val isImg = ext in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")
            val isVid = ext in setOf("mp4", "mkv", "3gp", "webm")
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
            c.addView(label(e.name, 14f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            c.addView(label("${fmt(e.size)} · ${e.peer} · ${tf.format(Date(e.time))}", 12f, Pal.mut))
            if (isImg || isVid) {
                // la photo (ou la vidéo) elle-même, en grand, dans une carte
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(6))
                    background = round(Pal.card, dp(20).toFloat(), dp(1), Pal.line)
                }
                val frame = FrameLayout(this)
                val img = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Pal.field)
                }
                roundClip(frame, dp(14))
                frame.addView(img, FrameLayout.LayoutParams(-1, -1))
                if (isVid) frame.addView(label("▶", 22f, android.graphics.Color.WHITE).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99000000.toInt()) }
                }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))
                frame.setOnClickListener { open(e) }
                Thumbs.loadBig(this, e.uri, e.name, img)
                card.addView(frame, LinearLayout.LayoutParams(-1, dp(240)))
                val meta = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), dp(8), dp(6)) }
                meta.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
                meta.addView(label("Ouvrir", 14f, Pal.IND, true).apply { setOnClickListener { open(e) } })
                card.addView(meta)
                col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            } else {
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)); background = round(Pal.card, dp(14).toFloat())
                }
                row.addView(ImageView(this).apply { setImageBitmap(Thumbs.badge(e.name)) }, LinearLayout.LayoutParams(dp(44), dp(44)))
                row.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
                if (!e.sent) row.addView(label("Ouvrir", 14f, Pal.IND, true).apply { setOnClickListener { open(e) } })
                col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            }
        }
        return ScrollView(this).apply { addView(col) }
    }

    /** Coins arrondis qui découpent vraiment l'image (la photo suit la forme de la carte). */
    private fun roundClip(v: View, r: Int) {
        v.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, r.toFloat())
            }
        }
        v.clipToOutline = true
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
        // 12 avatars en 2 rangées dans une zone qu'on fait glisser horizontalement
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cells = ArrayList<FrameLayout>()
        fun redraw() {
            cells.forEachIndexed { i, f -> f.removeAllViews(); f.addView(avatarView(i, 44, pick == i), FrameLayout.LayoutParams(dp(44), dp(44))) }
        }
        for (r in 0..1) {
            val row = LinearLayout(this)
            for (c in 0..5) {
                val i = r * 6 + c
                val cell = FrameLayout(this)
                cells.add(cell)
                cell.setOnClickListener { pick = i; redraw() }
                row.addView(cell, LinearLayout.LayoutParams(dp(48), dp(48)).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) })
            }
            grid.addView(row)
        }
        redraw()
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            addView(grid)
            // fait défiler jusqu'à l'avatar actuel
            post { scrollTo(maxOf(0, dp(52) * (pick % 6) - dp(60)), 0) }
        }
        body.addView(scroller, LinearLayout.LayoutParams(-1, -2))
        val et = EditText(this).apply {
            setText(Store.deviceName); setSelection(text.length); hint = "Nom de l'appareil"
            setTextColor(Pal.ink); setHintTextColor(Pal.mut); textSize = 16f; maxLines = 1; inputType = InputType.TYPE_CLASS_TEXT
            background = round(Pal.field, dp(26).toFloat())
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
            background = round(Pal.card, dp(20).toFloat(), dp(1), Pal.line)
            setOnClickListener { editProfile() }
        }
        pressable(prof)
        prof.addView(avatarView(Store.avatar, 56), LinearLayout.LayoutParams(dp(56), dp(56)))
        val pc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(8), 0) }
        pc.addView(label(Store.deviceName, 17f, bold = true)); pc.addView(label("Toucher pour changer l'avatar ou le nom", 12f, Pal.mut))
        prof.addView(pc, LinearLayout.LayoutParams(0, -2, 1f))
        prof.addView(label("›", 22f, Pal.mut))
        col.addView(prof, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        col.addView(setRow("Thème sombre", "", FxSwitch(this).apply {
            isChecked = Pal.dark
            setOnCheckedChangeListener { _, v -> Store.dark = v; AppCompatDelegate.setDefaultNightMode(if (v) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO); recreate() }
        }, null))
        col.addView(setRow("Masquer les petites images", "Images de moins de 50 Ko", FxSwitch(this).apply {
            isChecked = Store.hideSmall; setOnCheckedChangeListener { _, v -> Store.hideSmall = v }
        }, null))
        col.addView(setRow("Vitesse max (1 téléphone)", "Débit maximal vers un seul appareil. Les DEUX téléphones doivent avoir le même réglage ; décoche pour le mode groupe.", FxSwitch(this).apply {
            isChecked = Store.fastMode
            setOnCheckedChangeListener { _, v -> Store.fastMode = v; Transfer.stopAll(); toast(if (v) "Mode 1 téléphone (rapide)" else "Mode groupe") }
        }, null))
        col.addView(setRow("Mode turbo", "Tout va plus vite : connexion directe 1 téléphone, écran allégé (sans animations), enregistrement accéléré. À activer sur les DEUX téléphones.", FxSwitch(this).apply {
            isChecked = Store.turbo
            setOnCheckedChangeListener { _, v -> Store.turbo = v; Transfer.stopAll(); toast(if (v) "Mode turbo activé 🔥" else "Mode turbo désactivé"); recreate() }
        }, null))
        val tnames = listOf("Glissement", "Zoom et fondu", "Cascade", "Aucune")
        col.addView(setRow("Animation des onglets", if (Store.turbo) "Désactivée (mode turbo)" else tnames[Store.transition], null) {
            var dlg: android.app.Dialog? = null
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            tnames.forEachIndexed { i, n ->
                val sel = i == Store.transition
                list.addView(label(n, 16f, if (sel) Pal.IND else Pal.ink, sel).apply {
                    setPadding(dp(16), dp(13), dp(16), dp(13))
                    background = round(if (sel) Pal.tint else android.graphics.Color.TRANSPARENT, dp(16).toFloat(), if (sel) dp(2) else 0, Pal.IND)
                    setOnClickListener { Store.transition = i; dlg?.dismiss(); show(3) }
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            }
            dlg = styledDialog("Animation des onglets", body = list, ok = "Fermer", cancel = null) {}
            dlg?.show()
        })
        col.addView(setRow("Effacer l'historique", "Les fichiers reçus restent dans Téléchargements/Tempo", null) {
            styledDialog("Effacer l'historique ?", "Les fichiers déjà reçus restent dans Téléchargements/Tempo.", ok = "Effacer") { Store.clear(); toast("Historique effacé") }.show()
        })
        col.addView(setRow("Rechercher une mise à jour", "Version installée : 0.3.0", null) { Updater.check(this, true) })
        col.addView(setRow("À propos", "Tempo 0.3.0 · transfert Nearby (Wi-Fi Direct / hotspot / Bluetooth) · sans publicité", null, null))
        return ScrollView(this).apply { addView(col) }
    }
}
