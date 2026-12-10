package com.korvato.medchat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.korvato.medchat.ui.ChatScreen
import com.korvato.medchat.ui.MedChatTheme
import com.korvato.medchat.ui.SetupScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MedChatTheme { App() }
        }
    }
}

@Composable
private fun App(vm: ChatViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()

    if (state.phase == Phase.Ready) {
        ChatScreen(
            state = state,
            onSend = vm::send,
            onStop = vm::stopGeneration,
            onNewChat = vm::newConversation,
            onAddImages = vm::addImages,
            onAddPdf = vm::addPdf,
            onRemovePending = vm::removePending,
            newCameraUri = vm::newCameraUri,
            onDeleteModel = vm::deleteModel,
            onNoticeShown = vm::clearNotice,
        )
    } else {
        SetupScreen(
            state = state,
            onTokenChange = vm::setToken,
            onDownload = vm::startDownload,
            onCancelDownload = vm::cancelDownload,
            onImport = vm::importModel,
            onRetryLoad = vm::loadModel,
            onDeleteModel = vm::deleteModel,
        )
    }

    if (!state.disclaimerAccepted) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Avant de commencer") },
            text = {
                Text(
                    "Cette appli donne des informations générales produites par une IA (MedGemma 2 de Google). " +
                        "Google précise que ce modèle n'est pas validé pour prendre des décisions cliniques : " +
                        "les réponses peuvent être fausses et ne remplacent pas l'avis d'un médecin.\n\n" +
                        "En cas d'urgence, appelle le 15 ou le 112.\n\n" +
                        "Tes messages, photos et documents sont traités sur le téléphone et ne sont envoyés nulle part."
                )
            },
            confirmButton = { TextButton(onClick = vm::acceptDisclaimer) { Text("J'ai compris") } },
        )
    }
}
