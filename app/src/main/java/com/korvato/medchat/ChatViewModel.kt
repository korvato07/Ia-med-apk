package com.korvato.medchat

import android.app.Application
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.korvato.medchat.attach.Attachment
import com.korvato.medchat.attach.Attachments
import com.korvato.medchat.llm.LlmEngine
import com.korvato.medchat.llm.Prompts
import com.korvato.medchat.model.ModelDownloadWorker
import com.korvato.medchat.model.ModelFiles
import com.korvato.medchat.model.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

enum class Role { USER, ASSISTANT }

data class ChatMessage(
    val id: Long,
    val role: Role,
    val text: String,
    val attachments: List<Attachment> = emptyList(),
    val streaming: Boolean = false,
    val isError: Boolean = false,
)

sealed interface Phase {
    data object NeedsModel : Phase
    data class Downloading(val done: Long, val total: Long) : Phase
    data class Importing(val done: Long, val total: Long) : Phase
    data object Loading : Phase
    data object Ready : Phase
}

data class UiState(
    val phase: Phase = Phase.NeedsModel,
    val modelPresent: Boolean = false,
    val hfToken: String = "",
    val setupError: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val pending: List<Attachment> = emptyList(),
    val attachmentBusy: Boolean = false,
    val generating: Boolean = false,
    val backend: String = "",
    val notice: String? = null,
    val disclaimerAccepted: Boolean = false,
)

class ChatViewModel(private val app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(
        UiState(
            modelPresent = ModelFiles.isReady(app),
            hfToken = Prefs.hfToken(app),
            disclaimerAccepted = Prefs.disclaimerAccepted(app),
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var genJob: Job? = null
    private var nextId = 0L

    init {
        if (ModelFiles.isReady(app)) loadModel()
        observeDownload()
    }

    // ---------- Modèle ----------

    private fun observeDownload() = viewModelScope.launch {
        WorkManager.getInstance(app)
            .getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_NAME)
            .collect { infos ->
                val info = infos.firstOrNull() ?: return@collect
                when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED -> {
                        val done = info.progress.getLong(ModelDownloadWorker.KEY_DOWNLOADED, -1)
                        val total = info.progress.getLong(ModelDownloadWorker.KEY_TOTAL, 0)
                        _state.update { s ->
                            val prev = s.phase as? Phase.Downloading
                            val d = if (done >= 0) done else prev?.done ?: ModelFiles.partFile(app).length()
                            val t = if (total > 0) total else prev?.total ?: ModelFiles.APPROX_SIZE
                            if (s.phase is Phase.Ready || s.phase is Phase.Loading) s
                            else s.copy(phase = Phase.Downloading(d, t), setupError = null)
                        }
                    }
                    WorkInfo.State.SUCCEEDED -> if (ModelFiles.isReady(app)) loadModel()
                    WorkInfo.State.FAILED -> _state.update {
                        if (it.phase is Phase.Downloading) it.copy(
                            phase = Phase.NeedsModel,
                            setupError = info.outputData.getString(ModelDownloadWorker.KEY_ERROR)
                                ?: "Le téléchargement a échoué."
                        ) else it
                    }
                    WorkInfo.State.CANCELLED -> _state.update {
                        if (it.phase is Phase.Downloading) it.copy(phase = Phase.NeedsModel) else it
                    }
                }
            }
    }

    fun setToken(token: String) = _state.update { it.copy(hfToken = token) }

    fun startDownload() {
        val token = _state.value.hfToken.trim()
        if (token.isBlank()) {
            _state.update { it.copy(setupError = "Colle d'abord ton token Hugging Face (accès en lecture).") }
            return
        }
        Prefs.setHfToken(app, token)
        _state.update {
            it.copy(
                phase = Phase.Downloading(ModelFiles.partFile(app).length(), ModelFiles.APPROX_SIZE),
                setupError = null,
            )
        }
        ModelDownloadWorker.enqueue(app, token)
    }

    fun cancelDownload() {
        ModelDownloadWorker.cancel(app)
        _state.update { it.copy(phase = Phase.NeedsModel) }
    }

    /** Import d'un fichier .litertlm déjà téléchargé (navigateur, PC…). */
    fun importModel(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(phase = Phase.Importing(0, ModelFiles.APPROX_SIZE), setupError = null) }
            try {
                withContext(Dispatchers.IO) {
                    val total = app.contentResolver.openAssetFileDescriptor(uri, "r")
                        ?.use { it.length }?.takeIf { it > 0 } ?: ModelFiles.APPROX_SIZE
                    val part = ModelFiles.partFile(app)
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(part).use { out ->
                            val buffer = ByteArray(1 shl 20)
                            var done = 0L
                            var last = 0L
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                done += n
                                if (done - last > 50_000_000) {
                                    last = done
                                    _state.update { it.copy(phase = Phase.Importing(done, total)) }
                                }
                            }
                        }
                    } ?: error("Fichier illisible")
                    if (part.length() < ModelFiles.MIN_VALID_SIZE) {
                        part.delete()
                        error("Ce fichier est trop petit pour être le modèle MedGemma 2 E4B.")
                    }
                    val target = ModelFiles.modelFile(app)
                    target.delete()
                    check(part.renameTo(target)) { "Impossible d'enregistrer le modèle." }
                }
                loadModel()
            } catch (e: Exception) {
                ModelFiles.partFile(app).delete()
                _state.update { it.copy(phase = Phase.NeedsModel, setupError = "Import impossible : ${e.message}") }
            }
        }
    }

    fun loadModel() {
        if (LlmEngine.isLoaded) {
            _state.update { it.copy(phase = Phase.Ready, modelPresent = true, backend = LlmEngine.backendLabel) }
            return
        }
        if (loadJob?.isActive == true) return
        _state.update { it.copy(phase = Phase.Loading, modelPresent = true, setupError = null) }
        loadJob = viewModelScope.launch {
            try {
                LlmEngine.ensureLoaded(app)
                LlmEngine.newConversation()
                _state.update { it.copy(phase = Phase.Ready, backend = LlmEngine.backendLabel) }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                _state.update {
                    it.copy(
                        phase = Phase.NeedsModel,
                        setupError = (e.message ?: "Erreur de chargement") +
                            "\nLe téléphone manque peut-être de mémoire (8 Go de RAM conseillés).",
                    )
                }
            }
        }
    }

    fun deleteModel() {
        stopGeneration()
        LlmEngine.release()
        ModelDownloadWorker.cancel(app)
        ModelFiles.deleteAll(app)
        _state.update {
            it.copy(phase = Phase.NeedsModel, modelPresent = false, messages = emptyList(), pending = emptyList())
        }
    }

    fun acceptDisclaimer() {
        Prefs.setDisclaimerAccepted(app)
        _state.update { it.copy(disclaimerAccepted = true) }
    }

    // ---------- Pièces jointes ----------

    private fun pendingImageCount() = _state.value.pending.sumOf { it.imagePaths.size }

    fun addImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val room = Attachments.MAX_IMAGES_PER_MESSAGE - pendingImageCount()
        if (room <= 0) {
            notice("Maximum ${Attachments.MAX_IMAGES_PER_MESSAGE} images par message.")
            return
        }
        if (uris.size > room) notice("Seules les $room première(s) image(s) ont été ajoutées.")
        addAttachments { uris.take(room).map { Attachments.loadImage(app, it) } }
    }

    fun addPdf(uri: Uri) {
        addAttachments {
            val pdf = Attachments.loadPdf(app, uri)
            if (pendingImageCount() + pdf.imagePaths.size > Attachments.MAX_IMAGES_PER_MESSAGE) {
                error("Trop d'images pour ce message : envoie ce PDF scanné séparément.")
            }
            listOf(pdf)
        }
    }

    private fun addAttachments(block: suspend () -> List<Attachment>) {
        viewModelScope.launch {
            _state.update { it.copy(attachmentBusy = true) }
            try {
                val added = block()
                _state.update { it.copy(pending = it.pending + added) }
            } catch (e: Exception) {
                notice("Fichier non pris en charge : ${e.message}")
            } finally {
                _state.update { it.copy(attachmentBusy = false) }
            }
        }
    }

    fun removePending(id: String) = _state.update { s -> s.copy(pending = s.pending.filterNot { it.id == id }) }

    /** Fichier de destination pour une photo prise avec l'appareil photo. */
    fun newCameraUri(): Uri {
        val dir = File(app.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}.jpg")
        return FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
    }

    // ---------- Chat ----------

    fun send(text: String) {
        val s = _state.value
        if (s.generating || s.attachmentBusy || s.phase != Phase.Ready) return
        val attachments = s.pending
        if (text.isBlank() && attachments.isEmpty()) return

        val question = text.ifBlank { Prompts.DEFAULT_ATTACHMENT_QUESTION }
        val prompt = Attachments.buildPrompt(question, attachments)
        val images = attachments.flatMap { it.imagePaths }

        val userMsg = ChatMessage(nextId++, Role.USER, text.trim(), attachments)
        val botId = nextId++
        _state.update {
            it.copy(
                messages = it.messages + userMsg + ChatMessage(botId, Role.ASSISTANT, "", streaming = true),
                pending = emptyList(),
                generating = true,
            )
        }

        genJob = viewModelScope.launch {
            try {
                LlmEngine.send(images, prompt).collect { chunk ->
                    updateBot(botId) { it.copy(text = it.text + chunk) }
                }
                updateBot(botId) { it.copy(streaming = false) }
            } catch (e: Throwable) {
                if (e is CancellationException) {
                    updateBot(botId) { it.copy(streaming = false, text = it.text.ifBlank { "Réponse interrompue." }) }
                    if (!currentCoroutineContext().isActive) throw e
                } else {
                    val msg = e.message.orEmpty()
                    val full = msg.contains("token", true) || msg.contains("context", true) ||
                        msg.contains("exceed", true)
                    updateBot(botId) {
                        it.copy(
                            streaming = false,
                            isError = true,
                            text = if (full) "La conversation est trop longue pour la mémoire du modèle. " +
                                "Démarre une nouvelle conversation avec le bouton ＋ en haut."
                            else "Erreur : ${msg.ifBlank { e.javaClass.simpleName }}",
                        )
                    }
                }
            } finally {
                _state.update { it.copy(generating = false) }
            }
        }
    }

    private fun updateBot(id: Long, transform: (ChatMessage) -> ChatMessage) {
        _state.update { s -> s.copy(messages = s.messages.map { if (it.id == id) transform(it) else it }) }
    }

    fun stopGeneration() {
        LlmEngine.stop()
    }

    fun newConversation() {
        stopGeneration()
        genJob?.cancel()
        if (LlmEngine.isLoaded) LlmEngine.newConversation()
        Attachments.clearCache(app)
        _state.update { it.copy(messages = emptyList(), pending = emptyList(), generating = false) }
    }

    fun notice(msg: String) = _state.update { it.copy(notice = msg) }

    fun clearNotice() = _state.update { it.copy(notice = null) }

    override fun onCleared() {
        // Libère les ~4-5 Go de RAM quand l'écran est fermé.
        LlmEngine.release()
        super.onCleared()
    }
}
