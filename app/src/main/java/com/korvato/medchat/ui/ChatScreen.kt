package com.korvato.medchat.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.korvato.medchat.ChatMessage
import com.korvato.medchat.Role
import com.korvato.medchat.UiState
import com.korvato.medchat.attach.Attachment
import com.korvato.medchat.attach.Attachments
import com.korvato.medchat.attach.ImageAttachment
import com.korvato.medchat.attach.PdfAttachment
import java.io.File

private val SUGGESTIONS = listOf(
    "J'ai mal à la gorge depuis 3 jours avec 38,5 °C de fièvre, que faire ?",
    "Explique-moi mes résultats de prise de sang (joins le PDF)",
    "Que penses-tu de cette tache sur la peau ? (joins une photo)",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    state: UiState,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onNewChat: () -> Unit,
    onAddImages: (List<Uri>) -> Unit,
    onAddPdf: (Uri) -> Unit,
    onRemovePending: (String) -> Unit,
    newCameraUri: () -> Uri,
    onDeleteModel: () -> Unit,
    onNoticeShown: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var attachMenuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(Attachments.MAX_IMAGES_PER_MESSAGE)
    ) { onAddImages(it) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let { onAddImages(listOf(it)) }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onAddPdf)
    }

    LaunchedEffect(state.notice) {
        state.notice?.let { snackbar.showSnackbar(it); onNoticeShown() }
    }
    // Défilement automatique pendant le streaming
    val lastLen = state.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(state.messages.size, lastLen) {
        if (state.messages.isNotEmpty()) listState.scrollToItem(state.messages.lastIndex, Int.MAX_VALUE / 2)
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer le modèle ?") },
            text = { Text("Le fichier de ~4,7 Go sera effacé. Il faudra le retélécharger pour utiliser l'appli.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDeleteModel() }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("MedGemma Chat", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Hors ligne · ${state.backend}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { input = ""; onNewChat() }) {
                        Icon(Icons.Filled.AddComment, "Nouvelle conversation")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Supprimer le modèle") },
                                onClick = { menuOpen = false; confirmDelete = true },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            Text(
                "Information générale, pas un diagnostic. Urgence : 15 ou 112.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )

            Box(Modifier.weight(1f)) {
                if (state.messages.isEmpty()) {
                    EmptyState(onPick = { input = it })
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(state.messages, key = { it.id }) { MessageBubble(it) }
                    }
                }
            }

            if (state.attachmentBusy) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (state.pending.isNotEmpty()) {
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    items(state.pending, key = { it.id }) { att ->
                        PendingAttachment(att, onRemove = { onRemovePending(att.id) })
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    IconButton(onClick = { attachMenuOpen = true }, enabled = !state.generating) {
                        Icon(Icons.Filled.AttachFile, "Joindre")
                    }
                    DropdownMenu(expanded = attachMenuOpen, onDismissRequest = { attachMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Photo de la galerie") },
                            leadingIcon = { Icon(Icons.Filled.Photo, null) },
                            onClick = {
                                attachMenuOpen = false
                                pickImages.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Prendre une photo") },
                            leadingIcon = { Icon(Icons.Filled.PhotoCamera, null) },
                            onClick = {
                                attachMenuOpen = false
                                val uri = newCameraUri()
                                cameraUri = uri
                                takePicture.launch(uri)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Document PDF") },
                            leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null) },
                            onClick = {
                                attachMenuOpen = false
                                pickPdf.launch(arrayOf("application/pdf"))
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Décris tes symptômes ou pose ta question…") },
                    maxLines = 5,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(6.dp))
                if (state.generating) {
                    FilledIconButton(onClick = onStop) { Icon(Icons.Filled.Stop, "Arrêter") }
                } else {
                    FilledIconButton(
                        onClick = { onSend(input); input = "" },
                        enabled = !state.attachmentBusy && (input.isNotBlank() || state.pending.isNotEmpty()),
                    ) { Icon(Icons.AutoMirrored.Filled.Send, "Envoyer") }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onPick: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Comment puis-je t'aider ?", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.size(6.dp))
        Text(
            "Tes messages, photos et documents restent sur ton téléphone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(16.dp))
        SUGGESTIONS.forEach { s ->
            SuggestionChip(onClick = { onPick(s) }, label = { Text(s) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage) {
    val isUser = msg.role == Role.USER
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            color = when {
                msg.isError -> MaterialTheme.colorScheme.errorContainer
                isUser -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
            shape = RoundedCornerShape(
                topStart = 18.dp, topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp,
            ),
            modifier = Modifier.widthIn(max = 330.dp),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (msg.attachments.isNotEmpty()) {
                    msg.attachments.forEach { att ->
                        when (att) {
                            is ImageAttachment -> AsyncImage(
                                model = File(att.path),
                                contentDescription = att.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(160.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                            )
                            is PdfAttachment -> AssistChip(
                                onClick = {},
                                label = {
                                    Text(
                                        "${att.name} · ${att.pageCount} p.",
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null) },
                            )
                        }
                    }
                }
                if (msg.streaming && msg.text.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                        Text("Analyse en cours…", style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (msg.text.isNotEmpty()) {
                    SelectionContainer {
                        Text(
                            if (isUser) androidx.compose.ui.text.AnnotatedString(msg.text)
                            else markdownToAnnotated(msg.text),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingAttachment(att: Attachment, onRemove: () -> Unit) {
    Box {
        when (att) {
            is ImageAttachment -> AsyncImage(
                model = File(att.path),
                contentDescription = att.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
            is PdfAttachment -> Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(width = 150.dp, height = 64.dp),
            ) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PictureAsPdf, null)
                    Spacer(Modifier.size(6.dp))
                    Text(att.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Surface(
            onClick = onRemove,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.inverseSurface,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(2.dp)
                .size(20.dp),
        ) {
            Icon(
                Icons.Filled.Close, "Retirer",
                tint = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.padding(3.dp),
            )
        }
    }
}
