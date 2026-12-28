package dev.androidagent.app.ui;

import io.noties.prism4j.annotations.PrismBundle;

@PrismBundle(include = {"clike", "java", "kotlin", "python", "javascript", "json", "sql", "markup", "css"}, grammarLocatorClassName = ".CodeGrammarLocator")
public final class CodeLanguages {
    private CodeLanguages() {}
    /** The theme of a code block. What colours the code itself is ColouredCode, which keeps its results. */
    public static io.noties.markwon.MarkwonPlugin syntax() {
        return io.noties.markwon.syntax.SyntaxHighlightPlugin.create(
            new io.noties.prism4j.Prism4j(new CodeGrammarLocator()),
            io.noties.markwon.syntax.Prism4jThemeDarkula.create());
    }
    /** Here and not in Kotlin: the grammars are generated from this class, after Kotlin has compiled. */
    static io.noties.markwon.syntax.SyntaxHighlight colours() {
        return io.noties.markwon.syntax.Prism4jSyntaxHighlight.create(
            new io.noties.prism4j.Prism4j(new CodeGrammarLocator()),
            io.noties.markwon.syntax.Prism4jThemeDarkula.create());
    }
}
