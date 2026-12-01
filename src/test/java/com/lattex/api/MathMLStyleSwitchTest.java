package com.lattex.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;

/// An explicit TeX math style in MathML (audit cb3b4518 F4, slice A2; needs-fix 1795 P2b). The
/// SVG lays out a style switch's content at that style, so the MathML now carries it as
/// <mstyle displaystyle=".." scriptlevel="n">, with the MathML Core 2.1.6 pairs: display true
/// and 0, text false and 0, script false and 1, scriptscript false and 2. A string test cannot
/// observe where a renderer then puts a limit (beside or stacked); these pin the carrier that
/// tells it. "RED on the hold" means d781fff6, where every switch was transparent; it is traced,
/// not run.
class MathMLStyleSwitchTest {

    private static final String M = "<math xmlns=\"http://www.w3.org/1998/Math/MathML\">";
    private static final String E = "</math>";
    private static final String LIM_N_X = "<mrow><munder><mo movablelimits=\"true\">lim</mo>"
        + "<mi>n</mi></munder><mi>x</mi></mrow>";

    @Test
    void textStyleIsCarriedAroundALimitName() {
        // RED on the hold: no mstyle, so a display host stacked n under lim while the SVG sets
        // it beside. 1795's P2b case.
        assertMathML("<mstyle displaystyle=\"false\" scriptlevel=\"0\">" + LIM_N_X + "</mstyle>",
            "\\textstyle\\lim_n x");
    }

    @Test
    void scriptStyleIsCarried() {
        // RED on the hold.
        assertMathML("<mstyle displaystyle=\"false\" scriptlevel=\"1\">" + LIM_N_X + "</mstyle>",
            "\\scriptstyle\\lim_n x");
    }

    @Test
    void scriptScriptStyleIsCarried() {
        // RED on the hold.
        assertMathML("<mstyle displaystyle=\"false\" scriptlevel=\"2\">" + LIM_N_X + "</mstyle>",
            "\\scriptscriptstyle\\lim_n x");
    }

    @Test
    void displayStyleIsCarried() {
        // RED on the hold.
        assertMathML("<mstyle displaystyle=\"true\" scriptlevel=\"0\">" + LIM_N_X + "</mstyle>",
            "\\displaystyle\\lim_n x");
    }

    @Test
    void aLaterSwitchNestsInsideTheEarlierOne() {
        // RED on the hold. The braced group's ClassOverride is transparent; the text-style
        // switch restyles only what follows it.
        assertMathML("<mstyle displaystyle=\"true\" scriptlevel=\"0\"><mrow><mi>a</mi>"
            + "<mstyle displaystyle=\"false\" scriptlevel=\"0\"><mi>b</mi></mstyle></mrow>"
            + "</mstyle>",
            "{\\displaystyle a \\textstyle b}");
    }

    @Test
    void genfracStyleTwoIsScriptStyle() {
        // RED on the hold: the fraction was full size in MathML, script size in the SVG.
        assertMathML("<mstyle displaystyle=\"false\" scriptlevel=\"1\"><mfrac><mi>a</mi>"
            + "<mi>b</mi></mfrac></mstyle>",
            "\\genfrac{}{}{}{2}{a}{b}");
    }

    @Test
    void anOverlapsStyleArgumentIsCarried() {
        // RED on the hold.
        assertMathML("<mpadded width=\"0\" lspace=\"-0.5width\">"
            + "<mstyle displaystyle=\"false\" scriptlevel=\"1\"><mi>x</mi></mstyle></mpadded>",
            "\\mathclap[\\scriptstyle]{x}");
    }

    @Test
    void displayStyleReachesALargeOperator() {
        // RED on the hold. The sum keeps the dictionary's movable limits, so the mstyle is what
        // stacks them in an inline host, as the SVG does.
        assertMathML("<mstyle displaystyle=\"true\" scriptlevel=\"0\"><mrow><munderover>"
            + "<mo>\u2211</mo><mrow><mi>i</mi><mo>=</mo><mn>1</mn></mrow><mi>n</mi></munderover>"
            + "<mi>i</mi></mrow></mstyle>",
            "\\displaystyle\\sum_{i=1}^n i");
    }

    @Test
    void anLxMathStyleOtherThanDisplayIsCarried() {
        // RED on the hold (R61 2.6, adopted): the SVG seeds its layout with the lx wrapper's
        // math style, and the MathML dropped it. The body is the same tree as the bare formula.
        String bare = body(LatteX.toMathML("\\lim_n x"));
        assertEquals(LIM_N_X, bare);
        for (String[] row : List.of(
                new String[] {"text", "<mstyle displaystyle=\"false\" scriptlevel=\"0\">"},
                new String[] {"script", "<mstyle displaystyle=\"false\" scriptlevel=\"1\">"},
                new String[] {"scriptscript", "<mstyle displaystyle=\"false\" scriptlevel=\"2\">"})) {
            assertMathML(row[1] + bare + "</mstyle>",
                "\\lx[style.mathstyle=" + row[0] + "]{\\lim_n x}");
        }
        // Control, GREEN on the hold as well: display, and an lx wrapper that sets no math
        // style (display is the default), add nothing.
        assertMathML(bare, "\\lx[style.mathstyle=display]{\\lim_n x}");
        assertMathML(bare, "\\lx[style.scale=1.2]{\\lim_n x}");
    }

    @Test
    void noSwitchMeansNoMstyle() {
        // GREEN on the hold as well (control): without a switch nothing is wrapped.
        assertMathML("<mrow><munderover><mo>\u2211</mo><mrow><mi>i</mi><mo>=</mo><mn>1</mn>"
            + "</mrow><mi>n</mi></munderover><mi>i</mi></mrow>",
            "\\sum_{i=1}^n i");
        // genfrac style empty or 0 makes no switch, and an overlap without a style argument
        // makes none either.
        for (String latex : List.of("\\genfrac{}{}{}{}{a}{b}", "\\genfrac{}{}{}{0}{a}{b}",
                "\\mathclap{x}")) {
            String mml = LatteX.toMathML(latex);
            assertFalse(mml.contains("mstyle"), latex + " -> " + mml);
            assertWellFormed(mml);
        }
    }

    @Test
    void colorStillWritesAnMstyleWithoutAStyle() {
        // GREEN on the hold as well (control): the color mstyle is unchanged and carries no
        // style attribute.
        String mml = LatteX.toMathML("\\textcolor{red}{x}");
        assertTrue(mml.contains("<mstyle mathcolor="), mml);
        assertFalse(mml.contains("displaystyle"), mml);
        assertWellFormed(mml);
    }

    /// The whole document, so an extra or missing attribute reds, and a well-formedness parse.
    private static void assertMathML(String expectedBody, String latex) {
        String mml = LatteX.toMathML(latex);
        assertEquals(M + expectedBody + E, mml, latex);
        assertWellFormed(mml);
    }

    /// A document's content, between the math start and end tags.
    private static String body(String mml) {
        assertTrue(mml.startsWith(M) && mml.endsWith(E), mml);
        return mml.substring(M.length(), mml.length() - E.length());
    }

    /// Copied from MathMLTest, whose helper is private.
    private static void assertWellFormed(String xml) {
        assertDoesNotThrow(() -> {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.newDocumentBuilder().parse(
                new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        }, "MathML must be well-formed XML: " + xml);
    }
}
