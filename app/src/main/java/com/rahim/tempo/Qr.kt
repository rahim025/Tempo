package com.rahim.tempo

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.security.MessageDigest
import java.security.SecureRandom

/** Code QR de connexion : le téléphone qui reçoit l'affiche, l'autre le scanne et se connecte tout seul. */
object Qr {
    private const val ALPHA = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val PREFIX = "TEMPO:"

    fun newCode(): String {
        val r = SecureRandom()
        return (1..8).map { ALPHA[r.nextInt(ALPHA.length)] }.joinToString("")
    }

    /** Empreinte courte du code : c'est elle (et pas le code) qui est diffusée dans le nom visible du téléphone. */
    fun tag(code: String): String =
        MessageDigest.getInstance("SHA-256").digest(code.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }.take(8)

    fun payload(code: String) = PREFIX + code

    fun parse(raw: String?): String? {
        val s = raw?.trim() ?: return null
        if (!s.startsWith(PREFIX)) return null
        val c = s.removePrefix(PREFIX)
        return if (c.length == 8 && c.all { ALPHA.indexOf(it) >= 0 }) c else null
    }

    fun bitmap(text: String, px: Int): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px, hints)
        val w = m.width; val h = m.height
        val pix = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) pix[y * w + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        return Bitmap.createBitmap(pix, w, h, Bitmap.Config.ARGB_8888)
    }
}
