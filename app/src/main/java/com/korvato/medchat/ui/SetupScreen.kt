package com.korvato.medchat.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.korvato.medchat.Phase
import com.korvato.medchat.UiState
import com.korvato.medchat.formatBytes
import com.korvato.medchat.model.ModelFiles

@Composable
fun SetupScreen(
    state: UiState,
    onTokenChange: (String) -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onImport: (Uri) -> Unit,
    onRetryLoad: () -> Unit,
    onDeleteModel: () -> Unit,
) {
    val ctx = LocalContext.current
    fun open(url: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onDownload()
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onImport)
    }
    var showToken by remember { mutableStateOf(false) }

    Scaffold { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.LocalHospital, null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
                Spacer(Modifier.size(10.dp))
                Text("MedGemma Chat", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            Text(
                "Assistant d'avis médical qui fonctionne entièrement sur ton téléphone, sans Internet, " +
                    "avec le modèle MedGemma 2 E4B de Google. Il accepte les photos et les PDF.",
                style = MaterialTheme.typography.bodyMedium,
            )

            when (val phase = state.phase) {
                is Phase.Loading -> Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(20.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Chargement du modèle en mémoire…")
                        Text(
                            "Premier lancement : jusqu'à 30 secondes.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                is Phase.Downloading -> ProgressCard(
                    title = "Téléchargement du modèle",
                    done = phase.done,
                    total = phase.total,
                    hint = "Tu peux quitter l'appli : le téléchargement continue et reprend en cas de coupure.",
                    onCancel = onCancelDownload,
                )

                is Phase.Importing -> ProgressCard(
                    title = "Import du modèle",
                    done = phase.done,
                    total = phase.total,
                    hint = null,
                    onCancel = null,
                )

                else -> {
                    if (state.modelPresent) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Le modèle est présent mais n'a pas pu être chargé.", fontWeight = FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = onRetryLoad) { Text("Réessayer") }
                                    OutlinedButton(onClick = onDeleteModel) { Text("Supprimer le modèle") }
                                }
                            }
                        }
                    } else {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Prérequis", fontWeight = FontWeight.SemiBold)
                                Text("• ~4,7 Go à télécharger une seule fois (Wi-Fi conseillé)")
                                Text("• 6 Go d'espace libre et 8 Go de RAM conseillés")
                                Text("• Un compte Hugging Face gratuit (le modèle est protégé)")
                            }
                        }

                        Text("1. Accepte les conditions d'utilisation", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Connecte-toi sur Hugging Face et accepte les conditions HAI-DEF sur la page du modèle.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(onClick = { open(ModelFiles.MODEL_PAGE) }) {
                            Text("Ouvrir la page du modèle")
                        }

                        Text("2. Colle un token d'accès (lecture)", fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = state.hfToken,
                            onValueChange = onTokenChange,
                            label = { Text("Token Hugging Face (hf_…)") },
                            singleLine = true,
                            visualTransformation = if (showToken) VisualTransformation.None
                            else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showToken = !showToken }) {
                                    Icon(
                                        if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        "Afficher le token"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(onClick = { open(ModelFiles.TOKEN_PAGE) }) { Text("Créer un token") }

                        Button(
                            onClick = {
                                val needsPermission = Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
                                    PackageManager.PERMISSION_GRANTED
                                if (needsPermission) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else onDownload()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Filled.Download, null)
                            Spacer(Modifier.size(8.dp))
                            Text("Télécharger le modèle")
                        }

                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Filled.FolderOpen, null)
                            Spacer(Modifier.size(8.dp))
                            Text("J'ai déjà le fichier .litertlm")
                        }
                    }
                }
            }

            state.setupError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun ProgressCard(title: String, done: Long, total: Long, hint: String?, onCancel: (() -> Unit)?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            val fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            Text("${formatBytes(done)} / ${formatBytes(total)}  (${(fraction * 100).toInt()} %)")
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            onCancel?.let { TextButton(onClick = it) { Text("Annuler") } }
        }
    }
}
