package app.limen.chat.syntax;

import io.noties.prism4j.Prism4j;
import io.noties.prism4j.annotations.PrismBundle;

@PrismBundle(
    include = {
        "c", "cpp", "csharp", "css", "dart", "go", "groovy", "java", "javascript", "json",
        "kotlin", "latex", "makefile", "markdown", "markup", "python", "scala", "sql", "swift", "yaml"
    },
    grammarLocatorClassName = ".LimenGrammarLocator"
)
public final class CodeGrammars {
    private CodeGrammars() {}

    public static Prism4j create() {
        return new Prism4j(new LimenGrammarLocator());
    }
}

