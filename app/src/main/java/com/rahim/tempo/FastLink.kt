package com.rahim.tempo

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Environment
import android.os.Looper
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.*
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32

/**
 * Liaison rapide Tempo (comme Xender / SHAREit) :
 *  - l'ENVOYEUR crée un groupe Wi-Fi Direct en 5 GHz (nom + mot de passe aléatoires) ;
 *  - le RECEVEUR s'y connecte (Android demande une confirmation) ;
 *  - les fichiers passent en TCP brut (tampon 1 Mo), vérifiés par CRC32, écrits directement dans Téléchargements/Tempo.
 * Le nom/mot de passe voyagent par Nearby (Bluetooth). Si quoi que ce soit échoue, Transfer.kt retombe sur Nearby.
 */
object FastLink {
    const val PORT = 47831
    private const val MAGIC = 0x54454D50
    private const val BUF = 1 shl 20
    val supported get() = Build.VERSION.SDK_INT >= 29

    @Volatile private var cancelled = false
    private var server: ServerSocket? = null
    private var wm: WifiP2pManager? = null
    private var ch: WifiP2pManager.Channel? = null
    private var cm: ConnectivityManager? = null
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var counter = 0L
    private fun nextId() = -1_000_000L - (++counter)

    @Suppress("DEPRECATION")
    fun has5(ctx: Context): Boolean = try {
        (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).is5GHzBandSupported
    } catch (e: Throwable) { false }

    fun cancel() {
        cancelled = true
        try { server?.close() } catch (e: Throwable) { }
        server = null
        try { val m = wm; val c = ch; if (m != null && c != null) m.removeGroup(c, null) } catch (e: Throwable) { }
        wm = null; ch = null
        try { netCb?.let { cm?.unregisterNetworkCallback(it) } } catch (e: Throwable) { }
        netCb = null
    }

    // ───────────────────────── ENVOYEUR ─────────────────────────

    /** Lance l'envoi en Wi-Fi Direct. [done] reçoit les fichiers NON livrés (vide = tout est passé). */
    fun send(ctx: Context, items: List<Item>, peer: String, use5: Boolean,
             offer: (String, String) -> Unit, notify: (String) -> Unit, done: (List<Item>) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            cancelled = false
            val rest = ArrayList(items)
            try {
                val (ssid, pass) = createGroup(app, use5)
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(PORT))
                ss.soTimeout = 60_000
                server = ss
                offer(ssid, pass)
                notify("Liaison rapide prête : accepte la demande Wi-Fi sur l'autre téléphone")
                val s = ss.accept()
                s.tcpNoDelay = true
                s.soTimeout = 30_000
                val out = DataOutputStream(BufferedOutputStream(s.getOutputStream(), BUF))
                val inp = DataInputStream(s.getInputStream())
                out.writeInt(MAGIC); out.writeInt(items.size); out.flush()
                sendAll(app, s, out, inp, items, rest, peer)
            } catch (e: Throwable) {
                if (!cancelled) notify("Liaison rapide : ${e.message ?: e.javaClass.simpleName}")
            } finally {
                cancel()
                done(rest)
            }
        }.start()
    }

    /** Envoie les fichiers à la suite ; les accusés de réception sont lus en parallèle (aucune pause entre deux fichiers). */
    private fun sendAll(ctx: Context, s: Socket, out: DataOutputStream, inp: DataInputStream,
                        items: List<Item>, rest: MutableList<Item>, peer: String) {
        val sent = LinkedBlockingQueue<Pair<Item, Active>>()
        val allSent = java.util.concurrent.atomic.AtomicBoolean(false)
        val acks = Thread {
            var got = 0; var idle = 0
            try {
                while (got < items.size) {
                    val r = try { inp.read() } catch (e: SocketTimeoutException) {
                        if (allSent.get() && ++idle >= 2) break
                        continue
                    }
                    if (r != 1) break
                    val (item, a) = sent.take()
                    val now = System.currentTimeMillis()
                    a.done = a.total; a.end = now; a.ok = true
                    rest.remove(item)
                    Store.add(Entry(item.name, item.size, true, now, item.uri.toString(), peer))
                    Transfer.refresh()
                    got++; idle = 0
                }
            } catch (e: Throwable) { }
            // refus ou liaison morte : on débloque l'écriture
            if (got < items.size) try { s.close() } catch (e: Throwable) { }
        }
        acks.start()
        var current: Active? = null
        try {
            for (item in items) {
                val a = Active(item.name, item.size, true, peer)
                current = a
                Transfer.register(nextId(), a)
                val src: InputStream = if (item.pkg != null) FileInputStream(File(item.uri.path!!))
                    else ctx.contentResolver.openInputStream(item.uri) ?: throw IOException("Lecture impossible")
                src.use { i ->
                    out.writeUTF(item.name); out.writeLong(item.size)
                    sent.put(item to a)
                    val crc = pump(i, out, item.size) { a.update(it); Transfer.refresh() }
                    out.writeLong(crc); out.flush()
                }
            }
            allSent.set(true)
            acks.join()
            if (rest.isNotEmpty()) throw IOException("Fichier mal reçu")
        } finally {
            if (acks.isAlive) { acks.join(2000); try { s.close() } catch (e: Throwable) { }; acks.join() }
            sent.forEach { it.second.failed = true }
            current?.let { if (!it.ok) it.failed = true }
            Transfer.refresh()
        }
    }

    /** Lit et écrit en parallèle (4 tampons) : le disque et le Wi-Fi ne s'attendent plus. Renvoie le CRC32. */
    private fun pump(src: InputStream, dst: OutputStream, size: Long, progress: (Long) -> Unit): Long {
        val free = ArrayBlockingQueue<ByteArray>(4)
        val full = ArrayBlockingQueue<Pair<ByteArray, Int>>(4)
        repeat(4) { free.put(ByteArray(BUF)) }
        val reader = Thread {
            try {
                var read = 0L
                while (read < size) {
                    val buf = free.take()
                    val n = src.read(buf, 0, minOf(buf.size.toLong(), size - read).toInt())
                    if (n < 0) throw EOFException("Données incomplètes")
                    read += n
                    full.put(buf to n)
                }
            } catch (e: InterruptedException) {
            } catch (e: Throwable) {
                try { full.put(ByteArray(0) to -1) } catch (x: InterruptedException) { }
            }
        }
        reader.start()
        try {
            val crc = CRC32(); var done = 0L
            while (done < size) {
                val (buf, n) = full.take()
                if (n < 0) throw IOException("Lecture interrompue")
                dst.write(buf, 0, n); crc.update(buf, 0, n); done += n
                free.put(buf)
                progress(done)
            }
            return crc.value
        } finally {
            reader.interrupt()
        }
    }

    private fun await(call: (WifiP2pManager.ActionListener) -> Unit): Boolean {
        val latch = CountDownLatch(1); val ok = BooleanArray(1)
        call(object : WifiP2pManager.ActionListener {
            override fun onSuccess() { ok[0] = true; latch.countDown() }
            override fun onFailure(reason: Int) { latch.countDown() }
        })
        latch.await(10, TimeUnit.SECONDS)
        return ok[0]
    }

    @SuppressLint("MissingPermission")
    private fun createGroup(ctx: Context, use5: Boolean): Pair<String, String> {
        val m = ctx.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager ?: throw IOException("Wi-Fi Direct indisponible")
        val c = m.initialize(ctx, Looper.getMainLooper(), null) ?: throw IOException("Wi-Fi Direct indisponible")
        wm = m; ch = c
        await { l -> m.removeGroup(c, l) }          // nettoie un ancien groupe (échec sans importance)
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        fun rnd(n: Int) = (1..n).map { chars.random() }.joinToString("")
        val name = "DIRECT-Tp-" + rnd(6)
        val pass = rnd(12)
        val bands = if (use5) intArrayOf(WifiP2pConfig.GROUP_OWNER_BAND_5GHZ, WifiP2pConfig.GROUP_OWNER_BAND_AUTO) else intArrayOf(WifiP2pConfig.GROUP_OWNER_BAND_AUTO)
        for (band in bands) {
            val cfg = WifiP2pConfig.Builder().setNetworkName(name).setPassphrase(pass)
                .enablePersistentMode(false).setGroupOperatingBand(band).build()
            if (await { l -> m.createGroup(c, cfg, l) }) return name to pass
        }
        throw IOException("Impossible de créer la liaison Wi-Fi Direct (Wi-Fi activé ?)")
    }

    // ───────────────────────── RECEVEUR ─────────────────────────

    fun receive(ctx: Context, ssid: String, pass: String, port: Int, peer: String,
                notify: (String) -> Unit, fail: () -> Unit) {
        val app = ctx.applicationContext
        cancelled = false
        val conn = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm = conn
        val spec = WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase(pass).build()
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(spec).build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            @Volatile private var started = false
            override fun onAvailable(network: Network) {
                if (started) return
                started = true
                Thread { run(app, conn, network, port, peer, notify, fail) }.start()
            }
            override fun onUnavailable() { notify("Liaison rapide refusée ou introuvable"); cancel(); fail() }
        }
        netCb = cb
        notify("Connexion Wi-Fi rapide… accepte la demande Android")
        try { conn.requestNetwork(req, cb, 40_000) } catch (e: Throwable) { notify("Liaison rapide : ${e.message}"); cancel(); fail() }
    }

    private fun gateway(lp: LinkProperties?): String? =
        lp?.routes?.firstOrNull { it.hasGateway() && it.gateway is Inet4Address }?.gateway?.hostAddress

    private fun run(ctx: Context, conn: ConnectivityManager, network: Network, port: Int, peer: String,
                    notify: (String) -> Unit, fail: () -> Unit) {
        var ok = false
        try {
            var sock: java.net.Socket? = null
            for (i in 0 until 12) {
                if (cancelled) return
                val host = gateway(conn.getLinkProperties(network)) ?: "192.168.49.1"
                try {
                    val s = network.socketFactory.createSocket()
                    s.connect(InetSocketAddress(host, port), 3000)
                    sock = s; break
                } catch (e: Throwable) { Thread.sleep(700) }
            }
            val s = sock ?: throw IOException("Téléphone introuvable sur la liaison")
            s.tcpNoDelay = true; s.soTimeout = 30_000
            val inp = DataInputStream(BufferedInputStream(s.getInputStream(), BUF))
            val out = DataOutputStream(s.getOutputStream())
            if (inp.readInt() != MAGIC) throw IOException("Protocole inconnu")
            val count = inp.readInt()
            for (n in 0 until count) receiveOne(ctx, inp, out, peer)
            ok = true
            try { s.close() } catch (e: Throwable) { }
        } catch (e: Throwable) {
            if (!cancelled) notify("Liaison rapide : ${e.message ?: e.javaClass.simpleName}")
        } finally {
            val stopped = cancelled
            cancel()
            if (!ok && !stopped) fail()
        }
    }

    private fun receiveOne(ctx: Context, inp: DataInputStream, out: DataOutputStream, peer: String) {
        val name = inp.readUTF(); val size = inp.readLong()
        val a = Active(name, size, false, peer)
        Transfer.register(nextId(), a)
        val cr = ctx.contentResolver
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val dest = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Tempo")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }) ?: throw IOException("Création impossible")
        try {
            val crc = (cr.openOutputStream(dest) ?: throw IOException("Écriture impossible")).use { o ->
                pump(inp, o, size) { a.update(it); Transfer.refresh() }
            }
            val good = inp.readLong() == crc
            out.writeByte(if (good) 1 else 0); out.flush()
            if (!good) throw IOException("Fichier corrompu")
            cr.update(dest, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            val now = System.currentTimeMillis()
            a.done = a.total; a.end = now; a.ok = true
            Store.add(Entry(name, size, false, now, dest.toString(), peer))
            Transfer.refresh()
        } catch (e: Throwable) {
            try { cr.delete(dest, null, null) } catch (x: Throwable) { }
            a.failed = true; Transfer.refresh()
            throw e
        }
    }
}
