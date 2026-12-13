package app.limen.chat.ui

import app.limen.chat.syntax.CodeGrammars

import org.junit.Assert.*
import org.junit.Test

class MarkdownTest {
    @Test fun preservesCodeAndNormalizesCommonMathDelimiters() {
        val ticks = 96.toChar().toString()
        val fence = ticks.repeat(3)
        val input = "\$x^2\$ and \\(y\\)\\n\\[z\\]\\n" +
            "$fence\n\$literal\$\n$fence\n" + ticks + "\$inline\$" + ticks
        val normalized = normalizeMath(input.replace("\\n", "\n"))
        assertTrue(normalized.contains("\$\$x^2\$\$ and \$\$y\$\$"))
        assertTrue(normalized.contains("\$\$\nz\n\$\$"))
        assertTrue(normalized.contains("$fence\n\$literal\$\n$fence"))
        assertTrue(normalized.endsWith(ticks + "\$inline\$" + ticks))
    }

    @Test fun bundlesRealPrismGrammars() {
        val prism = CodeGrammars.create()
        for (language in listOf("kotlin", "python", "javascript", "sql", "json", "html")) {
            assertNotNull(language, prism.grammar(language))
        }
    }
}
