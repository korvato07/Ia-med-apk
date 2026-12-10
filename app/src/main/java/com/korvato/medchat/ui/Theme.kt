package com.korvato.medchat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

@Composable
fun MedChatTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    MaterialTheme(colorScheme = scheme, content = content)
}

private val headingRegex = Regex("^#{1,6}\\s+")
private val bulletRegex = Regex("^\\s*[-*+]\\s+")

/** Rendu Markdown minimal : titres, listes à puces et **gras**. */
fun markdownToAnnotated(src: String): AnnotatedString = buildAnnotatedString {
    val lines = src.lines()
    lines.forEachIndexed { i, raw ->
        var line = raw
        var heading = false
        headingRegex.find(line)?.let { line = line.substring(it.range.last + 1); heading = true }
        bulletRegex.find(line)?.let { line = "  •  " + line.substring(it.range.last + 1) }
        if (heading) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(line) }
        } else {
            appendInline(line)
        }
        if (i < lines.lastIndex) append('\n')
    }
}

private fun AnnotatedString.Builder.appendInline(text: String) {
    text.split("**").forEachIndexed { idx, part ->
        if (idx % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part)
    }
}
