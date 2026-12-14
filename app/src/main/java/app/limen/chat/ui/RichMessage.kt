package app.limen.chat.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.Spanned
import android.text.SpannableString
import android.util.TypedValue
import android.widget.TextView
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.limen.chat.syntax.CodeGrammars
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.ext.latex.JLatexMathPlugin
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.inlineparser.MarkwonInlineParserPlugin
import io.noties.markwon.syntax.Prism4jSyntaxHighlight
import io.noties.markwon.syntax.Prism4jThemeDarkula
import io.noties.markwon.syntax.Prism4jThemeDefault
import io.noties.markwon.syntax.SyntaxHighlightPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.node.Document
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Node

private data class MarkdownPiece(
    val rendered: Spanned,
    val code: String? = null,
    val language: String = "",
    val nestedCode: List<String> = emptyList(),
)

@Composable
internal fun RichMessage(source: String, copy: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val dark = colors.surface.luminance() < 0.4f
    val textColor = colors.onSurface.toArgb()
    val accent = colors.primary.toArgb()
    val codeBackground = colors.surfaceContainerHigh.toArgb()
    val mathSize = with(density) { 16.sp.toPx() }
    val prism = remember { CodeGrammars.create() }
    val prismTheme = remember(dark) { if (dark) Prism4jThemeDarkula.create() else Prism4jThemeDefault.create() }
    val syntax = remember(prism, prismTheme) { Prism4jSyntaxHighlight.create(prism, prismTheme) }
    val markwon = remember(context, colors, mathSize, syntax) {
        Markwon.builder(context)
            .usePlugin(MarkwonInlineParserPlugin.create())
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create(context))
            .usePlugin(JLatexMathPlugin.create(mathSize) { builder ->
                builder.inlinesEnabled(true)
                builder.theme().textColor(textColor)
            })
            .usePlugin(SyntaxHighlightPlugin.create(prism, prismTheme))
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureTheme(builder: MarkwonTheme.Builder) {
                    builder.linkColor(accent).codeBackgroundColor(codeBackground).codeBlockBackgroundColor(codeBackground)
                }

                override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                    builder.linkResolver { view, link ->
                        val uri = Uri.parse(link)
                        if (uri.scheme == "https" || uri.scheme == "http") {
                            try {
                                view.context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            } catch (_: ActivityNotFoundException) {
                                android.widget.Toast.makeText(view.context, "Браузер недоступен", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            })
            .build()
    }
    val pieces by produceState<List<MarkdownPiece>>(emptyList(), source, markwon) {
        value = withContext(Dispatchers.Default) {
            synchronized(markwon) {
                try {
                    render(markwon, syntax, source)
                } catch (_: RuntimeException) {
                    listOf(MarkdownPiece(SpannableString(source)))
                }
            }
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        if (pieces.isEmpty()) Text(source)
        pieces.forEach { piece ->
            if (piece.code == null) {
                MarkdownText(markwon, piece.rendered, textColor, false, Modifier.fillMaxWidth())
                piece.nestedCode.forEachIndexed { index, snippet ->
                    TextButton(onClick = { copy(snippet) }) {
                        Text(if (piece.nestedCode.size == 1) "Копировать код" else "Копировать код ${index + 1}")
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.surfaceContainerLow,
                    shape = RoundedCornerShape(15.dp),
                ) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                piece.language.ifBlank { "Код" }, Modifier.weight(1f), color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace,
                            )
                            TextButton(onClick = { copy(piece.code) }) { Text("Копировать код") }
                        }
                        MarkdownText(
                            markwon, piece.rendered, textColor, true,
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 11.dp, end = 11.dp, bottom = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownText(markwon: Markwon, rendered: Spanned, color: Int, code: Boolean, modifier: Modifier) {
    val face = when {
        code -> Typeface.MONOSPACE
        MaterialTheme.typography.bodyLarge.fontFamily == FontFamily.Serif -> Typeface.SERIF
        MaterialTheme.typography.bodyLarge.fontFamily == FontFamily.Monospace -> Typeface.MONOSPACE
        else -> Typeface.DEFAULT
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextView(context).apply {
                setTextIsSelectable(true)
                includeFontPadding = false
                if (code) {
                    setHorizontallyScrolling(true)
                    typeface = Typeface.MONOSPACE
                }
            }
        },
        update = { view ->
            view.typeface = face
            view.setTextColor(color)
            view.setLineSpacing(0f, if (code) 1.18f else 1.35f)
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (code) 14f else 17f)
            if (view.tag !== rendered) {
                markwon.setParsedMarkdown(view, rendered)
                view.tag = rendered
            }
        },
    )
}

private fun render(markwon: Markwon, syntax: Prism4jSyntaxHighlight, source: String): List<MarkdownPiece> {
    val pieces = mutableListOf<MarkdownPiece>()
    val parsed = markwon.parse(normalizeMath(source))
    var group = Document()
    val nested = mutableListOf<String>()

    fun flush() {
        if (group.firstChild != null) pieces.add(MarkdownPiece(markwon.render(group), nestedCode = nested.toList()))
        group = Document()
        nested.clear()
    }

    var node = parsed.firstChild
    while (node != null) {
        val next = node.next
        val code = literal(node)
        if (code == null) {
            collectCode(node, nested)
            group.appendChild(node)
        } else {
            flush()
            val language = (node as? FencedCodeBlock)?.info.orEmpty().trim().substringBefore(' ').take(30)
            val prismLanguage = when (language.lowercase()) {
                "kt", "kts" -> "kotlin"
                "py" -> "python"
                "ts", "typescript", "jsx", "tsx" -> "javascript"
                "yml" -> "yaml"
                else -> language.lowercase()
            }
            // shortcut: skip grammar matching for very long snippets until highlighting can be paged.
            val rendered = if (code.length in 1..45_000 && prismLanguage.isNotEmpty())
                syntax.highlight(prismLanguage, code) else code
            pieces.add(MarkdownPiece(SpannableString(rendered), code, language))
        }
        node = next
    }
    flush()
    return pieces
}

private fun literal(node: Node): String? = when (node) {
    is FencedCodeBlock -> node.literal
    is IndentedCodeBlock -> node.literal
    else -> null
}

private fun collectCode(node: Node, result: MutableList<String>) {
    var child = node.firstChild
    while (child != null) {
        val code = literal(child)
        if (code != null) result.add(code) else collectCode(child, result)
        child = child.next
    }
}

private val mathSource = Regex(
    """(?m)(^[ ]{0,3}([```]{3,}|~{3,})[^\n]*(?:\n[\s\S]*?(?:^[ ]{0,3}\2[ ]*$|\z)|\z))|(([`]{1,})[^`\n]*?\4)|(\\\[[\s\S]*?\\])|(\\\([^\n]*?\\\))|((?<![\\$])\$(?!\$|\s)[^$\n]+?(?<!\\|\s)\$(?!\$))""",
)

internal fun normalizeMath(markdown: String): String = mathSource.replace(markdown) { match ->
    val value = match.value
    when {
        match.groups[1] != null || match.groups[3] != null -> value
        match.groups[5] != null -> "\n\n\$\$\n" + value.drop(2).dropLast(2).trim() + "\n\$\$\n\n"
        match.groups[6] != null -> "\$\$" + value.drop(2).dropLast(2) + "\$\$"
        else -> "\$\$" + value.drop(1).dropLast(1) + "\$\$"
    }
}
