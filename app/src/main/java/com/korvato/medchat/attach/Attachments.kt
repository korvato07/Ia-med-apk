package com.korvato.medchat.attach

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

sealed interface Attachment {
    val id: String
    val name: String
    /** Images envoyées au modèle (photo, ou pages d'un PDF scanné). */
    val imagePaths: List<String>
}

data class ImageAttachment(
    override val id: String,
    override val name: String,
    val path: String,
) : Attachment {
    override val imagePaths get() = listOf(path)
}

data class PdfAttachment(
    override val id: String,
    override val name: String,
    val pageCount: Int,
    /** Texte extrait (vide si le PDF est une image scannée). */
    val text: String,
    val truncated: Boolean,
    override val imagePaths: List<String>,
) : Attachment

object Attachments {
    /** Côté le plus long envoyé au modèle : bon compromis vitesse / détails. */
    private const val MAX_IMAGE_SIDE = 1024

    /** ~3 500 tokens max de texte PDF pour rester dans la fenêtre de 8 192 tokens. */
    private const val MAX_PDF_CHARS = 12_000

    /** Pages rendues en image quand le PDF ne contient pas de texte (scan). */
    private const val MAX_SCANNED_PAGES = 3

    const val MAX_IMAGES_PER_MESSAGE = 4

    private fun outDir(ctx: Context) = File(ctx.cacheDir, "attachments").apply { mkdirs() }

    fun displayName(ctx: Context, uri: Uri): String {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment ?: "fichier"
    }

    suspend fun loadImage(ctx: Context, uri: Uri): ImageAttachment = withContext(Dispatchers.IO) {
        val source = ImageDecoder.createSource(ctx.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val scale = min(1f, MAX_IMAGE_SIDE.toFloat() / max(w, h))
            if (scale < 1f) decoder.setTargetSize((w * scale).roundToInt(), (h * scale).roundToInt())
        }
        val id = UUID.randomUUID().toString()
        val file = File(outDir(ctx), "$id.jpg")
        saveJpeg(bitmap, file)
        bitmap.recycle()
        ImageAttachment(id = id, name = displayName(ctx, uri), path = file.absolutePath)
    }

    suspend fun loadPdf(ctx: Context, uri: Uri): PdfAttachment = withContext(Dispatchers.IO) {
        val name = displayName(ctx, uri)
        var pageCount = 0
        var text = ""

        ctx.contentResolver.openInputStream(uri)?.use { input ->
            PDDocument.load(input).use { doc ->
                pageCount = doc.numberOfPages
                val stripper = PDFTextStripper().apply {
                    startPage = 1
                    endPage = min(pageCount, 30)
                }
                text = stripper.getText(doc)
                    .replace(Regex("[ \\t]+"), " ")
                    .replace(Regex("\\n{3,}"), "\n\n")
                    .trim()
            }
        } ?: error("Impossible d'ouvrir le PDF")

        val truncated = text.length > MAX_PDF_CHARS
        if (truncated) text = text.take(MAX_PDF_CHARS)

        // PDF scanné (peu ou pas de texte) : on envoie les premières pages en image.
        val images = if (text.length < 200) renderPages(ctx, uri) else emptyList()

        PdfAttachment(
            id = UUID.randomUUID().toString(),
            name = name,
            pageCount = pageCount,
            text = text,
            truncated = truncated,
            imagePaths = images,
        )
    }

    private fun renderPages(ctx: Context, uri: Uri): List<String> {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return emptyList()
        val paths = mutableListOf<String>()
        PdfRenderer(pfd).use { renderer ->
            for (i in 0 until min(MAX_SCANNED_PAGES, renderer.pageCount)) {
                renderer.openPage(i).use { page ->
                    val scale = MAX_IMAGE_SIDE.toFloat() / max(page.width, page.height)
                    val w = (page.width * scale).roundToInt()
                    val h = (page.height * scale).roundToInt()
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val file = File(outDir(ctx), "${UUID.randomUUID()}.jpg")
                    saveJpeg(bmp, file)
                    bmp.recycle()
                    paths += file.absolutePath
                }
            }
        }
        return paths
    }

    private fun saveJpeg(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** Construit le texte envoyé au modèle : question + contenu des PDF. */
    fun buildPrompt(userText: String, attachments: List<Attachment>): String = buildString {
        append(userText.trim())
        attachments.filterIsInstance<PdfAttachment>().forEach { pdf ->
            append("\n\n")
            if (pdf.text.length >= 200) {
                append("--- Document PDF : ${pdf.name} (${pdf.pageCount} pages)")
                if (pdf.truncated) append(", extrait")
                append(" ---\n")
                append(pdf.text)
                append("\n--- Fin du document ---")
            } else {
                append(
                    "[Document PDF « ${pdf.name} » joint sous forme d'images " +
                        "(${pdf.imagePaths.size} première(s) page(s) sur ${pdf.pageCount}).]"
                )
            }
        }
    }

    fun clearCache(ctx: Context) {
        outDir(ctx).listFiles()?.forEach { it.delete() }
    }
}
