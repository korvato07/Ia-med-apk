package com.korvato.medchat.model

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.korvato.medchat.formatBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Télécharge le modèle depuis Hugging Face en arrière-plan, avec reprise
 * automatique (en-tête Range) si la connexion est coupée.
 */
class ModelDownloadWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    private class HttpError(message: String) : Exception(message)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        if (ModelFiles.isReady(ctx)) return@withContext Result.success()

        val token = inputData.getString(KEY_TOKEN).orEmpty()
        val part = ModelFiles.partFile(ctx)
        runCatching { setForeground(foregroundInfo(part.length(), 0)) }

        try {
            download(token, part)
            if (part.length() < ModelFiles.MIN_VALID_SIZE) {
                part.delete()
                return@withContext failure("Fichier reçu incomplet ou invalide. Réessaie.")
            }
            val target = ModelFiles.modelFile(ctx)
            target.delete()
            if (!part.renameTo(target)) return@withContext failure("Impossible de finaliser le fichier du modèle.")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpError) {
            failure(e.message ?: "Erreur HTTP")
        } catch (e: IOException) {
            if (runAttemptCount < MAX_RETRIES) Result.retry()
            else failure("Erreur réseau : ${e.message}")
        }
    }

    private fun failure(msg: String) = Result.failure(workDataOf(KEY_ERROR to msg))

    private suspend fun download(token: String, part: File) {
        val existing = if (part.exists()) part.length() else 0L
        var url = URL(ModelFiles.DOWNLOAD_URL)
        var redirects = 0
        var conn: HttpURLConnection

        // Redirections gérées à la main : le token n'est envoyé qu'à huggingface.co,
        // jamais au CDN (les URL signées refusent un second en-tête Authorization).
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 30_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "MedGemmaChat-Android/1.0")
                if (token.isNotBlank() && url.host.endsWith("huggingface.co")) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
                if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
            }
            val code = conn.responseCode
            if (code in 300..399 && code != 304) {
                val location = conn.getHeaderField("Location") ?: throw HttpError("Redirection invalide.")
                conn.disconnect()
                url = URL(url, location)
                if (++redirects > 10) throw HttpError("Trop de redirections.")
                continue
            }
            break
        }

        val code = conn.responseCode
        when (code) {
            401, 403 -> {
                conn.disconnect()
                throw HttpError(
                    "Accès refusé ($code). Vérifie ton token Hugging Face et accepte les conditions " +
                        "HAI-DEF sur la page du modèle."
                )
            }
            404 -> { conn.disconnect(); throw HttpError("Modèle introuvable (404).") }
            416 -> { conn.disconnect(); return } // déjà entièrement téléchargé
        }
        if (code != 200 && code != 206) {
            conn.disconnect()
            throw IOException("HTTP $code")
        }

        val append = code == 206
        val start = if (append) existing else 0L
        val total = if (append) {
            conn.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
                ?: (start + conn.contentLengthLong)
        } else conn.contentLengthLong

        try {
            conn.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    val buffer = ByteArray(1 shl 20)
                    var done = start
                    var lastUpdate = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastUpdate > 700) {
                            lastUpdate = now
                            setProgress(workDataOf(KEY_DOWNLOADED to done, KEY_TOTAL to total))
                            runCatching { setForeground(foregroundInfo(done, total)) }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun foregroundInfo(done: Long, total: Long): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Téléchargement du modèle", NotificationManager.IMPORTANCE_LOW)
        )
        val pct = if (total > 0) (done * 100 / total).toInt() else 0
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Téléchargement de MedGemma 2")
            .setContentText(if (total > 0) "${formatBytes(done)} / ${formatBytes(total)}" else "Connexion…")
            .setProgress(100, pct, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Annuler",
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
            )
            .build()
        return ForegroundInfo(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val UNIQUE_NAME = "medgemma-download"
        const val KEY_TOKEN = "token"
        const val KEY_DOWNLOADED = "downloaded"
        const val KEY_TOTAL = "total"
        const val KEY_ERROR = "error"
        private const val CHANNEL_ID = "model_download"
        private const val NOTIF_ID = 4242
        private const val MAX_RETRIES = 8

        fun enqueue(ctx: Context, token: String) {
            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setInputData(workDataOf(KEY_TOKEN to token))
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(UNIQUE_NAME)
        }
    }
}
