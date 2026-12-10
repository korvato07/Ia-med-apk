package com.korvato.medchat.model

import android.content.Context
import java.io.File

/** Emplacement et source du modèle MedGemma 2 E4B (format LiteRT-LM). */
object ModelFiles {
    const val REPO = "litert-community/medgemma-2-e4b-it-litert-lm"
    const val FILE_NAME = "medgemma-2-e4b-it.litertlm"
    const val DOWNLOAD_URL = "https://huggingface.co/$REPO/resolve/main/$FILE_NAME?download=true"
    const val MODEL_PAGE = "https://huggingface.co/$REPO"
    const val TOKEN_PAGE = "https://huggingface.co/settings/tokens"

    /** Taille annoncée par Google (~4,69 Go). */
    const val APPROX_SIZE = 4_690_000_000L

    /** En dessous, le fichier est considéré comme incomplet. */
    const val MIN_VALID_SIZE = 1_000_000_000L

    private fun dir(ctx: Context): File = File(ctx.filesDir, "models").apply { mkdirs() }

    fun modelFile(ctx: Context): File = File(dir(ctx), FILE_NAME)

    fun partFile(ctx: Context): File = File(dir(ctx), "$FILE_NAME.part")

    fun isReady(ctx: Context): Boolean = modelFile(ctx).let { it.exists() && it.length() >= MIN_VALID_SIZE }

    fun deleteAll(ctx: Context) {
        modelFile(ctx).delete()
        partFile(ctx).delete()
    }
}

/** Stockage simple du token Hugging Face (lecture du dépôt protégé). */
object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("medchat", Context.MODE_PRIVATE)

    fun hfToken(ctx: Context): String = sp(ctx).getString("hf_token", "").orEmpty()

    fun setHfToken(ctx: Context, token: String) {
        sp(ctx).edit().putString("hf_token", token.trim()).apply()
    }

    fun disclaimerAccepted(ctx: Context): Boolean = sp(ctx).getBoolean("disclaimer_ok", false)

    fun setDisclaimerAccepted(ctx: Context) {
        sp(ctx).edit().putBoolean("disclaimer_ok", true).apply()
    }
}
