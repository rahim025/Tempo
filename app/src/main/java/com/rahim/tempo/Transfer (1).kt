package com.rahim.tempo

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import java.io.File
import java.io.IOException

class Active(val name: String, val total: Long, val sent: Boolean, val peer: String) {
    var done = 0L
    var speed = 0.0          // octets/s, lissé
    var end = 0L
    private val t0 = System.currentTimeMillis()
    private var lastT = t0
    private var lastDone = 0L
    val avg get() = if (end > t0) total * 1000.0 / (end - t0) else 0.0
    fun update(d: Long) {
        val now = System.currentTimeMillis()
        if (now - lastT >= 500) {
            val inst = (d - lastDone) * 1000.0 / (now - lastT)
            speed = if (speed == 0.0) inst else speed * 0.6 + inst * 0.4
            lastT = now; lastDone = d
        }
        done = d
    }
    var ok = false
    var failed = false
    val pct get() = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
}

object Transfer {
    private const val SERVICE = "com.rahim.tempo"
    private val strategy get() = Strategy.P2P_POINT_TO_POINT
    private lateinit var app: Context
    private lateinit var client: ConnectionsClient
    private val main = Handler(Looper.getMainLooper())

    val connected = LinkedHashMap<String, String>()
    val found = LinkedHashMap<String, String>()
    val active = LinkedHashMap<Long, Active>()
    val queue = ArrayList<Item>()
    private val pendingNames = HashMap<String, String>()
    private val incoming = HashMap<Long, Payload>()
    private val finished = HashSet<Long>()
    private val pendingAuth = ArrayList<Pair<String, ConnectionInfo>>()

    /** 0 inactif, 1 visible (je reçois), 2 recherche (j'envoie) */
    var mode = 0
    /** Téléphones auxquels CE téléphone a demandé la connexion (celui qui reçoit) : il accepte tout seul, sans question. */
    private val outgoing = HashSet<String>()
    private val tried = HashSet<String>()
    var onChange: (() -> Unit)? = null
    var onMessage: ((String) -> Unit)? = null
    var onAuth: ((String, ConnectionInfo) -> Unit)? = null

    fun init(c: Context) {
        if (::client.isInitialized) return
        app = c.applicationContext
        client = Nearby.getConnectionsClient(app)
    }

    /** Nearby exige la Position sur beaucoup de téléphones, même récents (Bluetooth/Wi-Fi Direct) : on la demande toujours. */
    fun perms(): Array<String> {
        val l = arrayListOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) l.addAll(listOf(Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        return l.toTypedArray()
    }
    /** Appelé quand Nearby signale une permission manquante (erreur 8034 et voisines). */
    var onPermission: (() -> Unit)? = null
    private fun fail(e: Exception) {
        if (e.message?.contains("MISSING_PERMISSION") == true) onPermission?.invoke() else say("Erreur : ${e.message}")
    }

    private var changePending = false
    /** Rafraîchit l'écran au plus toutes les 150 ms (évite de reconstruire l'écran à chaque octet reçu). */
    private fun changed() {
        if (changePending) return
        changePending = true
        main.postDelayed({
            changePending = false
            try { onChange?.invoke() } catch (e: Throwable) { onMessage?.invoke("Erreur d'affichage : ${e.message}") }
        }, if (active.values.any { !it.ok && !it.failed }) 500L else 150L)
    }
    private fun say(s: String) = main.post { onMessage?.invoke(s) }
    /** Appelés par FastLink (depuis un thread de travail). */
    fun refresh() = main.post { changed() }
    fun register(id: Long, a: Active) { main.post { active[id] = a; changed() } }
    private fun sendControl(id: String, text: String) {
        try { client.sendPayload(id, Payload.fromBytes(text.toByteArray(Charsets.UTF_8))) } catch (e: Throwable) { }
    }

    // ── liaison rapide (Wi-Fi Direct + TCP), avec retour automatique sur Nearby ──
    private var fastBusy = false
    private var fastFails = 0
    private val fastQueue = ArrayList<Item>()

    private fun dispatch(items: List<Item>) {
        if (items.isEmpty()) return
        if (fastFails < 2 && FastLink.supported && connected.size == 1) {
            if (fastBusy) { fastQueue.addAll(items); return }
            fastSend(items)
        } else items.forEach { sendItem(it) }
    }

    /** Réponse du receveur à « PING » : (5 GHz ?, Wi-Fi allumé ?, économiseur de batterie ?) */
    private var capWait: ((Boolean, Boolean, Boolean) -> Unit)? = null

    private fun fastSend(items: List<Item>) {
        fastBusy = true
        val peerId = connected.keys.first()
        val peerName = connected[peerId] ?: peerId
        say("Préparation de la liaison rapide…")
        val finish: (List<Item>) -> Unit = { rest ->
            main.post {
                fastBusy = false
                if (rest.isNotEmpty()) {
                    fastFails++
                    say("Liaison rapide indisponible : envoi standard")
                    if (connected.isEmpty()) queue.addAll(rest) else rest.forEach { sendItem(it) }
                }
                else fastFails = 0
                val q = fastQueue.toList(); fastQueue.clear()
                if (q.isNotEmpty()) { if (connected.isEmpty()) queue.addAll(q) else dispatch(q) }
                changed()
            }
        }
        capWait = { r5, wifi, save ->
            when {
                !wifi -> { say("Active le Wi-Fi sur l'autre téléphone pour la liaison rapide"); finish(items) }
                save -> { say("Désactive l'économiseur de batterie de l'autre téléphone (il bloque le Wi-Fi Direct)"); finish(items) }
                else -> FastLink.send(app, items, peerName, r5 && FastLink.has5(app),
                    offer = { ssid, pass -> main.post { sendControl(peerId, "TPL|OFFER|$ssid|$pass|${FastLink.PORT}") } },
                    notify = { say(it) }, done = finish)
            }
        }
        sendControl(peerId, "TPL|PING")
        // ancienne version de Tempo (ou pas de réponse) : on n'attend pas, envoi Nearby tout de suite
        main.postDelayed({ if (capWait != null) { capWait = null; finish(items) } }, 3000)
    }

    private fun control(id: String, txt: String) {
        val p = txt.split("|", limit = 5)
        when (p.getOrNull(1)) {
            "PING" -> {
                val wm = app.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
                val pm = app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                sendControl(id, "TPL|PONG|${if (FastLink.has5(app)) 1 else 0}|${if (wm.isWifiEnabled) 1 else 0}|${if (pm.isPowerSaveMode) 1 else 0}")
            }
            "PONG" -> if (p.size >= 5) capWait?.let { capWait = null; it(p[2] == "1", p[3] == "1", p[4] == "1") }
            "OFFER" -> if (p.size >= 5) FastLink.receive(app, p[2], p[3], p[4].toIntOrNull() ?: FastLink.PORT, connected[id] ?: id,
                notify = { say(it) }, fail = { main.post { sendControl(id, "TPL|FAIL") } })
            "FAIL" -> FastLink.cancel()
        }
    }

    /** Celui qui ENVOIE se rend visible : l'autre téléphone, qui appuie sur Recevoir, le trouve tout seul. */
    fun advertise() {
        client.stopDiscovery(); found.clear()
        val o = AdvertisingOptions.Builder().setStrategy(strategy).build()
        client.startAdvertising(Avatars.wire(), SERVICE, connectionCb, o)
            .addOnSuccessListener { mode = 1; changed() }
            .addOnFailureListener {
                if (it.message?.contains("ALREADY_ADVERTISING") == true) { mode = 1 } else { mode = 0; fail(it) }
                changed()
            }
    }

    fun search() {
        tried.clear()
        client.stopAdvertising(); found.clear()
        val o = DiscoveryOptions.Builder().setStrategy(strategy).build()
        client.startDiscovery(SERVICE, discoveryCb, o)
            .addOnSuccessListener { mode = 2; changed() }
            .addOnFailureListener {
                if (it.message?.contains("ALREADY_DISCOVERING") == true) { mode = 2 } else { mode = 0; fail(it) }
                changed()
            }
    }

    private val connecting = HashSet<String>()
    fun connect(id: String) {
        // déjà connecté ou demande déjà en cours (connexion automatique) : on ne redemande pas -> évite l'erreur 8003
        if (connected.containsKey(id) || !connecting.add(id)) return
        outgoing.add(id)
        client.requestConnection(Avatars.wire(), id, connectionCb)
            .addOnFailureListener {
                if (it.message?.contains("ALREADY_CONNECTED") == true) return@addOnFailureListener
                connecting.remove(id); outgoing.remove(id); say("Connexion impossible : ${it.message}")
            }
    }

    fun accept(id: String) { client.acceptConnection(id, payloadCb) }
    fun reject(id: String) { client.rejectConnection(id) }

    fun drainAuth() {
        val l = pendingAuth.toList(); pendingAuth.clear()
        l.forEach { (id, info) -> onAuth?.invoke(id, info) }
    }

    fun stopAll() {
        client.stopAllEndpoints(); client.stopAdvertising(); client.stopDiscovery()
        connected.clear(); found.clear(); queue.clear(); incoming.clear(); finished.clear(); mode = 0
        outgoing.clear(); tried.clear(); connecting.clear(); releaseLocks(); FastLink.cancel(); capWait = null; fastBusy = false; fastFails = 0; fastQueue.clear()
        changed()
    }

    fun clearDone() { active.entries.removeAll { it.value.ok || it.value.failed }; changed() }

    fun send(items: List<Item>) {
        if (connected.isEmpty()) { queue.addAll(items); changed() } else dispatch(items)
    }

    private fun sendItem(item: Item) {
        try {
            val pfd = if (item.pkg != null)
                ParcelFileDescriptor.open(File(item.uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
            else app.contentResolver.openFileDescriptor(item.uri, "r") ?: throw IOException("Lecture impossible")
            val payload = Payload.fromFile(pfd)
            val ids = connected.keys.toList()
            client.sendPayload(ids, Payload.fromBytes("${payload.id}:${item.size}:${item.name}".toByteArray(Charsets.UTF_8)))
            client.sendPayload(ids, payload)
            active[payload.id] = Active(item.name, item.size, true, connected.values.joinToString(", ")).also { it.done = 0 }
            sentUris[payload.id] = item.uri.toString()
            changed()
        } catch (e: Exception) { say("Erreur d'envoi : ${e.message}") }
    }

    private val sentUris = HashMap<Long, String>()

    /** Qualité de la liaison Nearby : LOW = Bluetooth (lent), HIGH = Wi-Fi (rapide). */
    var link = 0
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null
    private var cpuLock: android.os.PowerManager.WakeLock? = null
    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        try {
            if (wifiLock == null) {
                val wm = app.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
                wifiLock = wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tempo:wifi").apply { setReferenceCounted(false); acquire() }
            }
            if (cpuLock == null) {
                val pm = app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                cpuLock = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "tempo:cpu").apply { setReferenceCounted(false); acquire(60 * 60 * 1000L) }
            }
        } catch (e: Throwable) { }
    }
    private fun releaseLocks() {
        try { wifiLock?.takeIf { it.isHeld }?.release() } catch (e: Throwable) { }
        try { cpuLock?.takeIf { it.isHeld }?.release() } catch (e: Throwable) { }
        wifiLock = null; cpuLock = null; link = 0
    }

    private val discoveryCb = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            try {
                found[id] = Avatars.display(info.endpointName)
                changed()
                // un seul téléphone trouvé : on se connecte tout seul (rapide) ; plusieurs : on laisse choisir dans la liste
                main.postDelayed({
                    if (mode == 2 && connected.isEmpty() && found.size == 1 && found.containsKey(id) && tried.add(id)) connect(id)
                }, 900)
            } catch (e: Throwable) { say("Erreur : ${e.message}") }
        }
        override fun onEndpointLost(id: String) { found.remove(id); changed() }
    }

    private val connectionCb = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            try {
                pendingNames[id] = Avatars.display(info.endpointName)
                // celui qui reçoit a demandé la connexion : il accepte tout seul ; celui qui envoie confirme d'un appui
                if (outgoing.remove(id)) { accept(id); return }
                if (onAuth != null) onAuth?.invoke(id, info) else pendingAuth.add(id to info)
            } catch (e: Throwable) { say("Erreur de connexion : ${e.message}") }
        }

        override fun onConnectionResult(id: String, result: ConnectionResolution) {
            connecting.remove(id)
            try {
            if (result.status.isSuccess) {
                connected[id] = pendingNames[id] ?: id
                acquireLocks()
                found.remove(id)
                if (mode == 2) client.stopDiscovery()
                if (mode == 1) client.stopAdvertising()
                tried.clear()
                say("Connecté à ${connected[id]}")
                val q = queue.toList(); queue.clear()
                dispatch(q)
            } else say("Connexion refusée ou échouée")
            changed()
            } catch (e: Throwable) { say("Erreur après connexion : ${e.message}") }
        }

        override fun onDisconnected(id: String) {
            say("Déconnecté de ${connected[id] ?: id}")
            connected.remove(id); connecting.remove(id)
            if (connected.isEmpty()) { releaseLocks(); if (mode == 1) advertise() }
            changed()
        }

        override fun onBandwidthChanged(id: String, info: BandwidthInfo) {
            link = info.quality
            say(when (info.quality) {
                BandwidthInfo.Quality.HIGH -> "Liaison Wi-Fi rapide activée"
                BandwidthInfo.Quality.MEDIUM -> "Liaison moyenne"
                else -> "Liaison Bluetooth lente : active le Wi-Fi et la Position sur les deux téléphones"
            })
            changed()
        }
    }

    private val payloadCb = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, payload: Payload) {
            try { when (payload.type) {
                Payload.Type.BYTES -> {
                    val txt = String(payload.asBytes() ?: return, Charsets.UTF_8)
                    if (txt.startsWith("TPL|")) { control(id, txt); return }
                    val p = txt.split(":", limit = 3)
                    if (p.size < 3) return
                    val pid = p[0].toLongOrNull() ?: return
                    active[pid] = Active(p[2], p[1].toLongOrNull() ?: 0L, false, connected[id] ?: id)
                    changed(); trySave(pid)
                }
                Payload.Type.FILE -> { incoming[payload.id] = payload; trySave(payload.id) }
                else -> {}
            } } catch (e: Throwable) { say("Erreur de réception : ${e.message}") }
        }

        override fun onPayloadTransferUpdate(id: String, u: PayloadTransferUpdate) {
            try {
            val a = active[u.payloadId]
            when (u.status) {
                PayloadTransferUpdate.Status.IN_PROGRESS -> a?.update(u.bytesTransferred)
                PayloadTransferUpdate.Status.SUCCESS -> {
                    if (a != null) {
                        a.done = a.total; a.end = System.currentTimeMillis()
                        if (a.sent) {
                            if (!a.ok) Store.add(Entry(a.name, a.total, true, System.currentTimeMillis(), sentUris[u.payloadId] ?: "", a.peer))
                            a.ok = true
                        } else { finished.add(u.payloadId); trySave(u.payloadId) }
                    } else finished.add(u.payloadId)
                }
                PayloadTransferUpdate.Status.FAILURE, PayloadTransferUpdate.Status.CANCELED -> a?.failed = true
                else -> {}
            }
            changed()
            } catch (e: Throwable) { say("Erreur de transfert : ${e.message}") }
        }
    }

    private fun trySave(pid: Long) {
        val payload = incoming[pid] ?: return
        val a = active[pid] ?: return
        if (!finished.contains(pid)) return
        incoming.remove(pid); finished.remove(pid)
        Thread {
            try {
                val src = payload.asFile()?.asUri() ?: throw IOException("Fichier introuvable")
                val dest = saveToDownloads(src, a.name)
                try {
                    if (src.scheme == "file") File(src.path!!).delete() else app.contentResolver.delete(src, null, null)
                } catch (e: Exception) { /* tant pis */ }
                Store.add(Entry(a.name, a.total, false, System.currentTimeMillis(), dest.toString(), a.peer))
                main.post { a.ok = true; changed() }
            } catch (e: Exception) {
                main.post { a.failed = true; say("Erreur d'enregistrement : ${e.message}"); changed() }
            }
        }.start()
    }

    private fun saveToDownloads(src: Uri, name: String): Uri {
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val cr = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Tempo")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val dest = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Création impossible")
        cr.openInputStream(src)?.use { i -> cr.openOutputStream(dest)?.use { o -> i.copyTo(o, 4 shl 20) } }
        cr.update(dest, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        return dest
    }
}
