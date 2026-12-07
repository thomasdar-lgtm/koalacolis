package com.koala.colis

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Lecture d'une photo d'étiquette : numéro (code-barres) + code postal du destinataire (texte). */
object Label {
    data class Read(val guess: Guess?, val postcode: String)

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(it) }
    }

    suspend fun read(ctx: Context, uri: Uri): Read {
        val img = InputImage.fromFilePath(ctx, uri)
        val codes = runCatching { BarcodeScanning.getClient().process(img).await() }.getOrDefault(emptyList())
        // Codes-barres classiques d'abord (le DataMatrix / QR contient souvent autre chose)
        val ordered = codes.sortedBy { if (it.format == Barcode.FORMAT_QR_CODE || it.format == Barcode.FORMAT_DATA_MATRIX) 1 else 0 }
        val guess = ordered.firstNotNullOfOrNull { ShareParser.fromBarcode(it.rawValue ?: "") }
        val text = runCatching { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(img).await().text }.getOrDefault("")
        return Read(guess, postcode(text))
    }

    private val cpRe = Regex("(?<![\\d-])(\\d{5})\\s+([A-ZÀ-Ü][A-ZÀ-Ü' -]{2,})")

    /**
     * Code postal du destinataire : « 17200 ROYAN » (code + ville en majuscules), de préférence après « Destinataire ».
     * L'expéditeur est écrit « FR-40465 » sur les étiquettes Mondial Relay : le tiret l'écarte.
     */
    fun postcode(text: String): String {
        val i = text.indexOf("Destinataire", ignoreCase = true)
        val after = if (i >= 0) cpRe.find(text, i) else null
        return (after ?: cpRe.find(text))?.groupValues?.get(1) ?: ""
    }
}
