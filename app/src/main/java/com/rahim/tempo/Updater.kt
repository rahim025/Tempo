package com.rahim.tempo

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Mise à jour depuis la dernière Release GitHub (dépôt public). */
object Updater {
    private fun toast(a: AppCompatActivity, s: String) = Toast.makeText(a, s, Toast.LENGTH_LONG).show()

    fun check(a: AppCompatActivity, manual: Boolean) {
        if (BuildConfig.REPO.isEmpty()) {
            if (manual) toast(a, "Mises à jour disponibles uniquement avec l'APK construit par GitHub Actions")
            return
        }
        Thread {
            try {
                val c = URL("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest").openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.connectTimeout = 8000; c.readTimeout = 8000
                val j = JSONObject(c.inputStream.bufferedReader().readText())
                val code = j.getString("tag_name").removePrefix("v").toLong()
                val assets = j.getJSONArray("assets")
                var url = ""
                for (i in 0 until assets.length()) {
                    val o = assets.getJSONObject(i)
                    if (o.getString("name").endsWith(".apk")) url = o.getString("browser_download_url")
                }
                val mine = a.packageManager.getPackageInfo(a.packageName, 0).longVersionCode
                a.runOnUiThread {
                    if (code > mine && url.isNotEmpty()) ask(a, code, url)
                    else if (manual) toast(a, "Tempo est à jour")
                }
            } catch (e: Exception) {
                if (manual) a.runOnUiThread { toast(a, "Vérification impossible : ${e.message}") }
            }
        }.start()
    }

    private fun ask(a: AppCompatActivity, code: Long, url: String) {
        AlertDialog.Builder(a)
            .setTitle("Mise à jour disponible")
            .setMessage("Une nouvelle version de Tempo (build $code) est prête.")
            .setPositiveButton("Installer") { _, _ -> download(a, url) }
            .setNegativeButton("Plus tard", null).show()
    }

    private fun download(a: AppCompatActivity, url: String) {
        toast(a, "Téléchargement en cours…")
        Thread {
            try {
                val f = File(File(a.cacheDir, "updates").apply { mkdirs() }, "Tempo.apk")
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 30000
                c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                a.runOnUiThread { install(a, f) }
            } catch (e: Exception) {
                a.runOnUiThread { toast(a, "Téléchargement impossible : ${e.message}") }
            }
        }.start()
    }

    private fun install(a: AppCompatActivity, f: File) {
        if (!a.packageManager.canRequestPackageInstalls()) {
            toast(a, "Autorise Tempo à installer des apps, puis relance la mise à jour")
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            return
        }
        val u = FileProvider.getUriForFile(a, "${a.packageName}.fileprovider", f)
        a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
