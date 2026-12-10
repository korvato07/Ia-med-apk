package com.korvato.medchat.llm

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.SamplerConfig
import com.korvato.medchat.model.ModelFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Enveloppe autour de LiteRT-LM : un seul moteur chargé pour toute l'appli,
 * une conversation active qui garde l'historique (et donc le contexte) en mémoire.
 */
object LlmEngine {
    private const val TAG = "LlmEngine"

    /** Fenêtre de contexte (recommandation Google pour MedGemma 2 E4B). */
    private const val MAX_TOKENS = 8192

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private val mutex = Mutex()

    var backendLabel: String = ""
        private set

    val isLoaded: Boolean get() = engine != null

    private enum class Attempt(val label: String, val gpu: Boolean, val mtp: Boolean) {
        GPU_MTP("GPU · MTP", gpu = true, mtp = true),
        GPU("GPU", gpu = true, mtp = false),
        CPU("CPU", gpu = false, mtp = false),
    }

    /** Charge le modèle (5 à 30 s selon le téléphone). Essaie GPU + MTP, puis GPU, puis CPU. */
    suspend fun ensureLoaded(context: Context) = mutex.withLock {
        withContext(Dispatchers.Default) {
            if (engine != null) return@withContext
            val path = ModelFiles.modelFile(context).absolutePath
            var lastError: Throwable? = null
            for (attempt in Attempt.entries) {
                try {
                    engine = createEngine(context, path, attempt)
                    backendLabel = attempt.label
                    Log.i(TAG, "Modèle chargé sur ${attempt.label}")
                    return@withContext
                } catch (t: Throwable) {
                    lastError = t
                    Log.w(TAG, "Échec du chargement sur ${attempt.label}", t)
                }
            }
            throw IllegalStateException(
                "Impossible de charger le modèle : ${lastError?.message ?: "erreur inconnue"}",
                lastError
            )
        }
    }

    @OptIn(ExperimentalApi::class)
    private fun createEngine(context: Context, path: String, attempt: Attempt): Engine {
        val config = EngineConfig(
            modelPath = path,
            backend = if (attempt.gpu) Backend.GPU() else Backend.CPU(),
            visionBackend = if (attempt.gpu) Backend.GPU() else Backend.CPU(),
            maxNumTokens = MAX_TOKENS,
            cacheDir = context.cacheDir.path,
        )
        val e = Engine(config)
        try {
            // Multi-Token Prediction : décodage nettement plus rapide sur GPU.
            ExperimentalFlags.enableSpeculativeDecoding = attempt.mtp
            e.initialize()
        } catch (t: Throwable) {
            runCatching { e.close() }
            throw t
        } finally {
            ExperimentalFlags.enableSpeculativeDecoding = false
        }
        return e
    }

    /** Démarre une nouvelle conversation (efface l'historique et libère le contexte). */
    fun newConversation(): Conversation {
        val e = engine ?: error("Modèle non chargé")
        conversation?.let { runCatching { it.close() } }
        val c = e.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(Content.Text(Prompts.SYSTEM)),
                samplerConfig = SamplerConfig(topK = 64, topP = 0.95, temperature = 0.4),
            )
        )
        conversation = c
        return c
    }

    /**
     * Envoie un message (images + texte) et renvoie la réponse en flux, morceau par morceau.
     * Le mode « réflexion » est désactivé pour un premier mot plus rapide.
     */
    fun send(imagePaths: List<String>, text: String): Flow<String> {
        val c = conversation ?: newConversation()
        val parts = mutableListOf<Content>()
        imagePaths.forEach { parts += Content.ImageFile(it) }
        if (text.isNotBlank()) parts += Content.Text(text)
        return c.sendMessageAsync(
            Contents.of(parts),
            extraContext = mapOf("enable_thinking" to false),
        ).map { it.toString() }
    }

    fun stop() {
        runCatching { conversation?.cancelProcess() }
    }

    fun release() {
        runCatching { conversation?.close() }
        runCatching { engine?.close() }
        conversation = null
        engine = null
        backendLabel = ""
    }
}
