package com.echonet.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.echonet.app.ui.theme.Accent
import com.echonet.app.ui.theme.CardElevated

/**
 * A highly optimized, lightweight Markdown parser designed specifically 
 * for real-time streaming AI responses.
 * 
 * It handles unclosed tags gracefully so that text formatting applies 
 * immediately while the AI is still generating the tokens.
 */
@Composable
fun MarkdownText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val parsedText = remember(text) {
        runCatching { parseStreamingMarkdown(text) }
            .getOrElse { AnnotatedString(text) }
    }
    Text(
        text = parsedText,
        color = color,
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier
    )
}

fun parseStreamingMarkdown(text: String): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            when {
                // Bold: **text**
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end != -1) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        // Unclosed bold (streaming)
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(text.substring(i + 2))
                        }
                        i = text.length
                    }
                }
                
                // Italic: *text* (must not be part of **)
                text.startsWith("*", i) && (i + 1 == text.length || text[i+1] != '*') && (i == 0 || text[i-1] != '*') -> {
                    // Check if it's a bullet point instead of italic
                    if (i + 1 < text.length && text[i+1] == ' ' && (i == 0 || text[i-1] == '\n')) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Accent)) {
                            append("• ")
                        }
                        i += 2
                    } else {
                        val end = text.indexOf("*", i + 1)
                        if (end != -1 && (end + 1 == text.length || text[end+1] != '*')) {
                            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                append(text.substring(i + 1, end))
                            }
                            i = end + 1
                        } else if (end == -1) {
                            // Unclosed italic (streaming)
                            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                                append(text.substring(i + 1))
                            }
                            i = text.length
                        } else {
                            append(text[i])
                            i++
                        }
                    }
                }

                // Inline Code: `code`
                text.startsWith("`", i) && !text.startsWith("```", i) -> {
                    val end = text.indexOf("`", i + 1)
                    if (end != -1) {
                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = CardElevated.copy(alpha = 0.5f))) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        // Unclosed code (streaming)
                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = CardElevated.copy(alpha = 0.5f))) {
                            append(text.substring(i + 1))
                        }
                        i = text.length
                    }
                }
                
                // Bullet points: - item
                text.startsWith("- ", i) && (i == 0 || text[i-1] == '\n') -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Accent)) {
                        append("• ")
                    }
                    i += 2
                }
                
                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }
}
