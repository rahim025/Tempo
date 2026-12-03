package com.rahim.tempo

import android.content.ContentValues
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import java.io.File

/** Paliers de capacité (octets). Le premier est gratuit ; les autres sont « demandés » puis activés par toi dans la console Firebase. */
object Plans {
    const val GO = 1073741824L
    val list = listOf(
        1 * GO to "1 Go · Gratuit",
        2 * GO to "2 Go",
        5 * GO to "5 Go",
        10 * GO to "10 Go",
        25 * GO to "25 Go"
    )
}

data class CloudFile(val id: String, val name: String, val size: Long, val path: String, val time: Long)

/** Écran « Obtenir une capacité » : sauvegarde cloud (Firebase Auth + Firestore + Storage). */
class CloudActivity : AppCompatActivity() {

    private lateinit var col: LinearLayout
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }
    private val storage by lazy { FirebaseStorage.getInstance() }

    private var plan = Plans.GO
    private var requested = 0L
    private var files = listOf<CloudFile>()
    private var uploading: String? = null
    private var progressTv: TextView? = null

    private val picker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) upload(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(Pal.bg); addView(col) })
        if (FirebaseApp.getApps(this).isEmpty()) { render(); return }
        if (auth.currentUser == null) render() else load()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun border() = if (Pal.dark) 0xFF232B4D.toInt() else 0xFFDDE2F3.toInt()

    // ───────── Données ─────────
    private fun load() {
        val uid = auth.currentUser?.uid ?: return render()
        val userRef = db.collection("users").document(uid)
        userRef.get().addOnSuccessListener { d ->
            if (!d.exists()) {
                userRef.set(hashMapOf<String, Any>("plan" to Plans.GO, "requested" to 0L))
                plan = Plans.GO; requested = 0L
            } else {
                plan = d.getLong("plan") ?: Plans.GO
                requested = d.getLong("requested") ?: 0L
            }
            userRef.collection("files").get().addOnSuccessListener { q ->
                files = q.documents.map {
                    CloudFile(it.id, it.getString("name") ?: "fichier", it.getLong("size") ?: 0L,
                        it.getString("path") ?: "", it.getLong("time") ?: 0L)
                }.sortedByDescending { it.time }
                render()
            }.addOnFailureListener { toast("Lecture impossible : ${it.message}"); render() }
        }.addOnFailureListener { toast("Connexion impossible : ${it.message}"); render() }
    }

    private fun request(bytes: Long) {
        val uid = auth.currentUser?.uid ?: return
        db.collection("users").document(uid).update("requested", bytes).addOnSuccessListener {
            requested = bytes
            styledDialog("Demande envoyée", "Le palier de ${fmt(bytes)} a été demandé. Il sera activé après validation.",
                ok = "OK", cancel = null) {}.show()
            render()
        }.addOnFailureListener { toast("Échec : ${it.message}") }
    }

    private fun sizeOf(u: Uri): Long = contentResolver.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
    } ?: 0L

    private fun nameOf(u: Uri): String = contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null
    } ?: "fichier"

    // ───────── Envoi ─────────
    private fun upload(uris: List<Uri>) {
        val uid = auth.currentUser?.uid ?: return
        val infos = uris.map { Triple(it, nameOf(it), sizeOf(it)) }
        val used = files.sumOf { it.size }
        val add = infos.sumOf { it.third }
        if (used + add > plan) {
            styledDialog("Espace insuffisant",
                "Il te reste ${fmt(maxOf(0L, plan - used))} et il en faut ${fmt(add)}. Choisis une capacité plus grande.",
                ok = "OK", cancel = null) {}.show()
            return
        }
        uploadNext(uid, infos, 0)
    }

    private fun uploadNext(uid: String, infos: List<Triple<Uri, String, Long>>, i: Int) {
        if (i >= infos.size) { uploading = null; toast("Envoi terminé"); load(); return }
        val (uri, name, size) = infos[i]
        val docRef = db.collection("users").document(uid).collection("files").document()
        val path = "users/$uid/${docRef.id}_$name"
        uploading = "Envoi ${i + 1}/${infos.size} : $name"
        render()
        storage.reference.child(path).putFile(uri)
            .addOnProgressListener { t ->
                val p = if (t.totalByteCount > 0) (t.bytesTransferred * 100 / t.totalByteCount).toInt() else 0
                progressTv?.text = "$p %"
            }
            .addOnSuccessListener {
                docRef.set(hashMapOf<String, Any>("name" to name, "size" to size, "path" to path, "time" to System.currentTimeMillis()))
                    .addOnSuccessListener { uploadNext(uid, infos, i + 1) }
                    .addOnFailureListener { fail(it) }
            }
            .addOnFailureListener { fail(it) }
    }

    private fun fail(e: Exception) { uploading = null; toast("Échec de l'envoi : ${e.message}"); load() }

    // ───────── Récupération / suppression ─────────
    private fun download(f: CloudFile) {
        val tmp = File(cacheDir, "dl_${f.id}")
        toast("Téléchargement…")
        storage.reference.child(f.path).getFile(tmp).addOnSuccessListener {
            try {
                saveToDownloads(tmp, f.name)
                toast("Enregistré dans Téléchargements/Tempo")
            } catch (e: Exception) {
                toast("Échec : ${e.message}")
            } finally { tmp.delete() }
        }.addOnFailureListener { tmp.delete(); toast("Échec : ${it.message}") }
    }

    private fun saveToDownloads(src: File, name: String) {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Tempo")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val dest = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw java.io.IOException("Création impossible")
        contentResolver.openOutputStream(dest)?.use { out -> src.inputStream().use { it.copyTo(out) } }
        contentResolver.update(dest, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
    }

    private fun delete(f: CloudFile) {
        val uid = auth.currentUser?.uid ?: return
        storage.reference.child(f.path).delete().addOnCompleteListener {
            db.collection("users").document(uid).collection("files").document(f.id).delete()
                .addOnCompleteListener { load() }
        }
    }

    private fun openFile(f: CloudFile) {
        styledDialog(f.name, "${fmt(f.size)} · sauvegardé dans le cloud",
            ok = "Récupérer", cancel = "Supprimer", onCancel = {
                styledDialog("Supprimer du cloud ?", "Ce fichier sera effacé définitivement du cloud.", ok = "Supprimer") { delete(f) }.show()
            }) { download(f) }.show()
    }

    // ───────── Affichage ─────────
    private fun field(hint: String, password: Boolean) = EditText(this).apply {
        this.hint = hint; setTextColor(Pal.ink); setHintTextColor(Pal.mut); textSize = 16f; maxLines = 1
        inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        background = round(if (Pal.dark) 0xFF0E1329.toInt() else 0xFFF1F3FB.toInt(), dp(26).toFloat())
        setPadding(dp(20), dp(12), dp(20), dp(12))
    }

    private fun header() {
        col.addView(label("‹  Retour", 15f, Pal.mut).apply {
            setPadding(0, dp(6), dp(16), dp(10)); setOnClickListener { finish() }
        })
        col.addView(label("Obtenir une capacité", 24f, bold = true))
    }

    private fun render() {
        col.removeAllViews(); progressTv = null
        header()
        when {
            FirebaseApp.getApps(this).isEmpty() -> renderNotConfigured()
            auth.currentUser == null -> renderLogin()
            else -> renderMain()
        }
    }

    private fun renderNotConfigured() {
        col.addView(label("Le cloud n'est pas encore configuré dans cette version de Tempo.\n\nAjoute le fichier google-services.json (voir FIREBASE.md), puis recompile l'appli.", 15f, Pal.mut),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
    }

    private fun renderLogin() {
        col.addView(label("Connecte-toi pour sauvegarder tes vidéos et fichiers dans le cloud, les supprimer de ton téléphone et les récupérer quand tu veux.", 14f, Pal.mut),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val email = field("Email", false)
        val pass = field("Mot de passe (6 caractères minimum)", true)
        col.addView(email, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        col.addView(pass, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val row = LinearLayout(this)
        row.addView(pill("Créer un compte", false) {
            val e = email.text.toString().trim(); val p = pass.text.toString()
            if (e.isEmpty() || p.length < 6) { toast("Email et mot de passe (6 caractères minimum)"); return@pill }
            auth.createUserWithEmailAndPassword(e, p).addOnSuccessListener { load() }
                .addOnFailureListener { toast("Échec : ${it.message}") }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        row.addView(pill("Se connecter", true) {
            val e = email.text.toString().trim(); val p = pass.text.toString()
            if (e.isEmpty() || p.isEmpty()) { toast("Entre ton email et ton mot de passe"); return@pill }
            auth.signInWithEmailAndPassword(e, p).addOnSuccessListener { load() }
                .addOnFailureListener { toast("Email ou mot de passe incorrect") }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
    }

    private fun renderMain() {
        val used = files.sumOf { it.size }
        // carte d'espace utilisé
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(16))
            background = round(Pal.card, dp(20).toFloat(), dp(1), border())
        }
        card.addView(label("${fmt(used)} utilisés sur ${fmt(plan)}", 16f, bold = true))
        val track = LinearLayout(this).apply {
            weightSum = 1000f
            background = round(if (Pal.dark) 0xFF0E1329.toInt() else 0xFFE6E9F5.toInt(), dp(6).toFloat())
        }
        val frac = if (plan > 0) (used.toDouble() / plan).coerceIn(0.0, 1.0) else 0.0
        val w = (frac * 1000).toFloat().let { if (used > 0) maxOf(it, 12f) else 0f }
        val fill = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.IND, Pal.CY))
                .apply { cornerRadius = dp(6).toFloat() }
        }
        track.addView(fill, LinearLayout.LayoutParams(0, -1, w))
        card.addView(track, LinearLayout.LayoutParams(-1, dp(10)).apply { topMargin = dp(12) })
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        // paliers
        col.addView(label("Choisir une capacité", 17f, bold = true), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(22) })
        Plans.list.forEach { (bytes, title) -> col.addView(planRow(bytes, title), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }) }

        // fichiers
        col.addView(label("Mes fichiers dans le cloud", 17f, bold = true), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(24) })
        val up = uploading
        if (up != null) {
            col.addView(label(up, 14f, Pal.mut), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
            val ptv = label("0 %", 14f, Pal.IND, true)
            progressTv = ptv
            col.addView(ptv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        } else {
            col.addView(pill("Envoyer des fichiers", true) { picker.launch("*/*") }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        if (files.isEmpty() && up == null) {
            col.addView(label("Aucun fichier pour l'instant. Envoie ici ce que tu veux garder, puis supprime-le de ton téléphone pour libérer de la place.", 13f, Pal.mut),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        files.forEach { f ->
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
                background = round(Pal.card, dp(16).toFloat(), dp(1), border())
                setOnClickListener { openFile(f) }
            }
            row.addView(label(iconFor(f.name), 20f), LinearLayout.LayoutParams(dp(34), -2))
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(label(f.name, 15f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
            c.addView(label(fmt(f.size), 12f, Pal.mut))
            row.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label("›", 20f, Pal.mut))
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }

        col.addView(label("Se déconnecter", 14f, Pal.mut).apply {
            setPadding(0, dp(12), 0, dp(12))
            setOnClickListener { auth.signOut(); files = emptyList(); render() }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(18) })
    }

    private fun planRow(bytes: Long, title: String): View {
        val current = bytes == plan
        val asked = requested == bytes && bytes > plan
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
            background = round(if (current) 0x226366F1 else Pal.card, dp(18).toFloat(), if (current) dp(2) else dp(1), if (current) Pal.IND else border())
        }
        row.addView(label(title, 16f, if (current) Pal.IND else Pal.ink, current), LinearLayout.LayoutParams(0, -2, 1f))
        val status = when {
            current -> "Actuel"
            asked -> "Demandé"
            bytes > plan -> "Demander"
            else -> ""
        }
        if (status.isNotEmpty()) row.addView(label(status, 14f, if (current || asked) Pal.IND else Pal.mut, true))
        if (bytes > plan && !asked) row.setOnClickListener { request(bytes) }
        return row
    }
}
