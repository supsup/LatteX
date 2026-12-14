package com.lattex.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;

/// MathML for a text run (audit cb3b4518 F8). MathML trims the whitespace at both edges of a
/// token element, so an edge space of `\text{...}` is written as U+00A0 NO-BREAK SPACE, and a
/// non-roman text font rides as `mathvariant`. The text argument is copied verbatim by the
/// lexer, so the spaces typed here are the spaces the emitter sees.
class MathMLTextRunTest {

    /// U+00A0, built from its code point so this source stays ASCII.
    private static final String NBSP = Character.toString(0x00A0);

    @Test
    void edgeSpacesSurviveAsNoBreakSpaces() {
        // RED on 7e88a0f9: <mtext> if </mtext>, which a renderer trims to "if" with no gaps.
        String mml = LatteX.toMathML("x\\text{ if }y");
        assertTrue(mml.contains("<mtext>" + NBSP + "if" + NBSP + "</mtext>"), mml);
        assertFalse(mml.contains("<mtext> "), mml);
        assertFalse(mml.contains(" </mtext>"), mml);
    }

    @Test
    void everyEdgeSpaceIsMappedAndInteriorSpacesAreLeftAlone() {
        // RED on 7e88a0f9: two spaces at each edge, one inside.
        String mml = LatteX.toMathML("\\text{  a b  }");
        assertTrue(mml.contains("<mtext>" + NBSP + NBSP + "a b" + NBSP + NBSP + "</mtext>"), mml);
    }

    @Test
    void oneSidedEdgesAreMappedOnTheirOwnSide() {
        // RED on 7e88a0f9.
        String leading = LatteX.toMathML("\\text{ a}");
        assertTrue(leading.contains("<mtext>" + NBSP + "a</mtext>"), leading);
        String trailing = LatteX.toMathML("\\text{a }");
        assertTrue(trailing.contains("<mtext>a" + NBSP + "</mtext>"), trailing);
    }

    @Test
    void aSpaceOnlyRunKeepsItsSpace() {
        // RED on 7e88a0f9: <mtext> </mtext>, which renders as nothing at all.
        String mml = LatteX.toMathML("x\\text{ }y");
        assertTrue(mml.contains("<mtext>" + NBSP + "</mtext>"), mml);
    }

    @Test
    void textAroundANestedMathSpanKeepsItsGaps() {
        // The split path: \text{if $x>0$ then} is two runs, "if " and " then". RED on
        // 7e88a0f9: <mtext>if </mtext> and <mtext> then</mtext>.
        String mml = LatteX.toMathML("\\text{if $x>0$ then}");
        assertTrue(mml.contains("<mtext>if" + NBSP + "</mtext>"), mml);
        assertTrue(mml.contains("<mtext>" + NBSP + "then</mtext>"), mml);
    }

    @Test
    void plainRunsAndInteriorSpacesAreUnchanged() {
        // GREEN on 7e88a0f9 as well: a guard that only the edges move.
        String spaced = LatteX.toMathML("\\text{a b}");
        assertTrue(spaced.contains("<mtext>a b</mtext>"), spaced);
        String word = LatteX.toMathML("\\text{word}");
        assertTrue(word.contains("<mtext>word</mtext>"), word);
        assertFalse(spaced.contains(NBSP) || word.contains(NBSP));
    }

    @Test
    void edgeSpacesAreMappedAroundEscapedText() {
        // RED on 7e88a0f9. The escape of & is untouched; only the edge spaces change.
        String mml = LatteX.toMathML("\\text{ R\\&D }");
        assertTrue(mml.contains("<mtext>" + NBSP + "R&amp;D" + NBSP + "</mtext>"), mml);
    }

    @Test
    void aNonRomanTextFontRidesAsMathvariant() {
        // RED on 7e88a0f9: all three were a bare <mtext>a</mtext>.
        String bold = LatteX.toMathML("\\textbf{a}");
        assertTrue(bold.contains("<mtext mathvariant=\"bold\">a</mtext>"), bold);
        String italic = LatteX.toMathML("\\textit{a}");
        assertTrue(italic.contains("<mtext mathvariant=\"italic\">a</mtext>"), italic);
        String mono = LatteX.toMathML("\\texttt{a}");
        assertTrue(mono.contains("<mtext mathvariant=\"monospace\">a</mtext>"), mono);
    }

    @Test
    void romanTextAddsNoMathvariant() {
        // GREEN on 7e88a0f9 as well: roman is the mtext default, so it adds no attribute.
        for (String command : List.of("text", "textrm", "textnormal", "mathrm", "hbox")) {
            String mml = LatteX.toMathML("\\" + command + "{a}");
            assertTrue(mml.contains("<mtext>a</mtext>"), command + ": " + mml);
            assertFalse(mml.contains("mathvariant"), command + ": " + mml);
        }
    }

    @Test
    void fontAndEdgeSpacesCombine() {
        // RED on 7e88a0f9: <mtext> a </mtext>.
        String mml = LatteX.toMathML("x\\textbf{ a }y");
        assertTrue(mml.contains("<mtext mathvariant=\"bold\">" + NBSP + "a" + NBSP + "</mtext>"),
            mml);
    }

    @Test
    void theNewFormsAreWellFormedXml() {
        for (String latex : List.of("x\\text{ if }y", "\\text{  a b  }", "x\\text{ }y",
                "\\text{if $x>0$ then}", "\\text{ R\\&D }", "\\textbf{a}", "\\textit{a}",
                "\\texttt{a}", "x\\textbf{ a }y")) {
            String mml = LatteX.toMathML(latex);
            assertDoesNotThrow(() -> {
                DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
                f.setNamespaceAware(true);
                f.newDocumentBuilder().parse(
                    new ByteArrayInputStream(mml.getBytes(StandardCharsets.UTF_8)));
            }, () -> "MathML must be well-formed XML for " + latex + ": " + mml);
        }
    }
}
