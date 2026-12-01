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

/// MathML for the scripts of a named operator (audit cb3b4518 F4: the emitter half, and the
/// table half that takes limits away from \arg \deg \dim \hom \ker). A limit-taking name's
/// scripts are limits: under/over, with the operator marked movablelimits="true". A name
/// without limits keeps msub/msup.
///
/// The serializer does not choose between stacked and beside, so these assert the one form it
/// emits whatever the style; an explicit style is carried as an mstyle around the formula
/// (MathMLStyleSwitchTest). The movablelimits attribute is what makes a renderer stack the
/// limits in display style and set them beside (as msub/msup) in inline and script style; a
/// string test cannot observe that choice, only the marker. Nothing here pins the token of a
/// name without limits (mo or mi): that is audit F9, held out of this slice.
///
/// Slice A2 (needs-fix 1795) adds the operator-valued scripts: a lone operator script is
/// guarded against stretching and against becoming an accent, any other operator script falls
/// back to msub/msup/msubsup, and a one-code-point name is not stretchy. "RED on the hold"
/// below means d781fff6, whose emitter this branch's base re-applied; it is traced, not run.
class MathMLOperatorLimitsTest {

    private static final String M = "<math xmlns=\"http://www.w3.org/1998/Math/MathML\">";
    private static final String E = "</math>";

    @Test
    void aLowerLimitIsAnUnderscript() {
        // RED on 7e88a0f9: <msub><mo>lim</mo><mi>n</mi></msub>.
        String lim = LatteX.toMathML("\\lim_n x");
        assertTrue(lim.contains("<munder><mo movablelimits=\"true\">lim</mo><mi>n</mi></munder>"),
            lim);
        assertFalse(lim.contains("<msub>"), lim);
        String max = LatteX.toMathML("\\max_i y");
        assertTrue(max.contains("<munder><mo movablelimits=\"true\">max</mo><mi>i</mi></munder>"),
            max);
    }

    @Test
    void bothLimitsAreAnUnderoverscriptInSubThenSupOrder() {
        // RED on 7e88a0f9: <msubsup>. munderover takes base, under, over, as msubsup takes
        // base, sub, sup; the source order of _ and ^ does not matter.
        String expected = "<munderover><mo movablelimits=\"true\">sup</mo><mi>a</mi><mi>b</mi>"
            + "</munderover>";
        String subFirst = LatteX.toMathML("\\sup_a^b y");
        assertTrue(subFirst.contains(expected), subFirst);
        String supFirst = LatteX.toMathML("\\sup^b_a y");
        assertTrue(supFirst.contains(expected), supFirst);
    }

    @Test
    void anUpperLimitAloneIsAnOverscript() {
        // RED on 7e88a0f9: <msup><mo>max</mo><mi>k</mi></msup>.
        String mml = LatteX.toMathML("\\max^k y");
        assertTrue(mml.contains("<mover><mo movablelimits=\"true\">max</mo><mi>k</mi></mover>"),
            mml);
    }

    @Test
    void starredAndCompoundNamesTakeLimitsToo() {
        // RED on 7e88a0f9: both were msub.
        String argmax = LatteX.toMathML("\\operatorname*{argmax}_x f");
        assertTrue(argmax.contains(
            "<munder><mo movablelimits=\"true\">argmax</mo><mi>x</mi></munder>"), argmax);
        String liminf = LatteX.toMathML("\\liminf_n x");
        assertTrue(liminf.contains(
            "<munder><mo movablelimits=\"true\">lim inf</mo><mi>n</mi></munder>"), liminf);
    }

    @Test
    void limitsInsideAScriptKeepTheMovableMarker() {
        // A limit operator inside a superscript is never in display style; the SVG sets its
        // limits beside there. The MathML is the same under/over form, and the marker is what
        // lets the renderer move them beside. RED on 7e88a0f9: an msub inside the msup.
        String mml = LatteX.toMathML("y^{\\lim_n x}");
        assertTrue(mml.contains("<munder><mo movablelimits=\"true\">lim</mo><mi>n</mi></munder>"),
            mml);
    }

    @Test
    void aLimitNameWithoutScriptsHasNoMarker() {
        // GREEN on 7e88a0f9 as well: nothing to stack, so a plain <mo>.
        String mml = LatteX.toMathML("\\lim x");
        assertTrue(mml.contains("<mo>lim</mo>"), mml);
        assertFalse(mml.contains("movablelimits"), mml);
    }

    @Test
    void scriptsOnANameWithoutLimitsStayBeside() {
        // GREEN on 7e88a0f9 as well: a guard that F4 moves only limit-taking names. Checked
        // without naming the token element, so this test does not pin the held F9 question.
        String sinSquared = LatteX.toMathML("\\sin^2 x");
        assertTrue(sinSquared.contains("<msup>") && sinSquared.contains(">sin</"), sinSquared);
        String logBase = LatteX.toMathML("\\log_2 x");
        assertTrue(logBase.contains("<msub>") && logBase.contains(">log</"), logBase);
        String userName = LatteX.toMathML("\\operatorname{foo}_y x");
        assertTrue(userName.contains("<msub>") && userName.contains(">foo</"), userName);
        for (String mml : List.of(sinSquared, logBase, userName)) {
            assertFalse(mml.contains("<munder") || mml.contains("<mover"), mml);
            assertFalse(mml.contains("movablelimits"), mml);
        }
    }

    @Test
    void theNamesPlainTexDefinesWithNolimitsKeepScriptsBeside() {
        // RED on 2a07ef4d: \dim_K V emitted <munder><mo movablelimits="true">dim</mo>, a
        // regression from 7e88a0f9's <msub>. plain TeX defines \arg \deg \dim \hom \ker with
        // \nolimits (F4, table half).
        for (String latex : List.of("\\arg_z w", "\\deg_x p", "\\dim_K V", "\\hom_R M",
                "\\ker_\\phi", "\\dim^2 V")) {
            String mml = LatteX.toMathML(latex);
            assertTrue(mml.contains("<msub>") || mml.contains("<msup>"), latex + " -> " + mml);
            assertFalse(mml.contains("<munder") || mml.contains("<mover"), latex + " -> " + mml);
            assertFalse(mml.contains("movablelimits"), latex + " -> " + mml);
        }
        // Guard the other direction: a name plain TeX gives limits still takes them.
        String det = LatteX.toMathML("\\det_A B");
        assertTrue(det.contains("<munder><mo movablelimits=\"true\">det</mo>"), det);
    }

    // ------------------------------------------------------------------
    // Slice A2, needs-fix 1795 P2a: operator-valued limit scripts
    // ------------------------------------------------------------------

    @Test
    void anArrowLowerLimitNeitherStretchesNorBecomesAnAccent() {
        // RED on the hold: <munder><mo movablelimits="true">longname</mo><mo>U+2192</mo></munder>,
        // where the arrow stretches to the width of "longname" (Core 3.4.2.2) and MathML 3
        // defaults it to an accent (3.4.4.2).
        assertMathML("<munder accentunder=\"false\"><mo movablelimits=\"true\">longname</mo>"
            + "<mo stretchy=\"false\">\u2192</mo></munder>",
            "\\operatorname*{longname}_\\rightarrow");
    }

    @Test
    void anArrowUpperLimitNeitherStretchesNorBecomesAnAccent() {
        // RED on the hold: <mover> with no accent and a bare <mo>.
        assertMathML("<mover accent=\"false\"><mo movablelimits=\"true\">longname</mo>"
            + "<mo stretchy=\"false\">\u2192</mo></mover>",
            "\\operatorname*{longname}^\\rightarrow");
    }

    @Test
    void aPrimeIsALoneOperatorLimit() {
        // RED on the hold. A math-mode ' is TeX's ^{\prime}: an ORD atom U+2032, which
        // atomMathML writes as <mo>, so it is guarded like an arrow. The release note's
        // \lim' example rests on this test.
        assertMathML("<mover accent=\"false\"><mo movablelimits=\"true\">lim</mo>"
            + "<mo stretchy=\"false\">\u2032</mo></mover>",
            "\\lim'");
    }

    @Test
    void arrowLimitsOnBothSidesAreEachGuarded() {
        // RED on the hold. munderover writes accent before accentunder.
        assertMathML("<munderover accent=\"false\" accentunder=\"false\">"
            + "<mo movablelimits=\"true\">longname</mo><mo stretchy=\"false\">\u2190</mo>"
            + "<mo stretchy=\"false\">\u2192</mo></munderover>",
            "\\operatorname*{longname}_\\leftarrow^\\rightarrow");
    }

    @Test
    void inAMixedPairOnlyTheOperatorScriptIsGuarded() {
        // RED on the hold. The upper limit is an operator, the lower one a letter: accent and
        // stretchy follow the upper script only.
        assertMathML("<mrow><munderover accent=\"false\"><mo movablelimits=\"true\">lim</mo>"
            + "<mi>n</mi><mo stretchy=\"false\">\u2192</mo></munderover><mi>x</mi></mrow>",
            "\\lim_n^\\to x");
    }

    @Test
    void theDirectLimitArrowIsGuarded() {
        // RED on the hold. Direct-limit notation, the realistic case of an arrow limit.
        assertMathML("<mrow><munder accentunder=\"false\"><mo movablelimits=\"true\">lim</mo>"
            + "<mo stretchy=\"false\">\u27F6</mo></munder><msub><mi>A</mi><mi>i</mi></msub>"
            + "</mrow>",
            "\\lim_{\\longrightarrow} A_i");
    }

    @Test
    void anExtensibleArrowLimitFallsBackToTheSubscriptForm() {
        // RED on the hold: munder around the mover. The arrow must still stretch over its own
        // label, so it is not guarded in place; the whole SupSub is the pre-F4 msub.
        assertMathML("<mrow><msub><mo>lim</mo><mover><mo>&#x2192;</mo><mi>n</mi></mover></msub>"
            + "<mi>x</mi></mrow>",
            "\\lim_{\\xrightarrow{n}} x");
    }

    @Test
    void aScriptedOperatorLimitFallsBackToTheSubscriptForm() {
        // RED on the hold: an msub whose base is an mo is an embellished operator.
        assertMathML("<mrow><msub><mo>lim</mo><msub><mo>\u2192</mo><mn>1</mn></msub></msub>"
            + "<mi>x</mi></mrow>",
            "\\lim_{\\to_1} x");
    }

    @Test
    void anOperatorBesideASpaceFallsBackToTheSubscriptForm() {
        // RED on the hold: an mrow of one mo and an mspace is an embellished operator.
        // A thin space is 3 mu, written 0.167em.
        assertMathML("<mrow><msub><mo>lim</mo><mrow><mo>\u2192</mo><mspace width=\"0.167em\"/>"
            + "</mrow></msub><mi>x</mi></mrow>",
            "\\lim_{\\to\\,} x");
    }

    @Test
    void aOneCodePointNameIsNotStretchy() {
        // RED on the hold: the base guard. An ASCII witness of the rule; the motivating case is
        // a stretchy character as the whole name (next test).
        assertMathML("<munder><mo movablelimits=\"true\" stretchy=\"false\">x</mo><mi>n</mi>"
            + "</munder>",
            "\\operatorname*{x}_n");
    }

    @Test
    void anArrowAsTheWholeNameIsNotStretchy() {
        // UNVERIFIED (R61 A10, optional): that a raw U+2192 inside the starred operatorname
        // parses as a one-code-point name is traced from the lexer and readOperatorNameArg, not
        // run. RED on the hold: the arrow base would stretch to the width of "abc".
        assertMathML("<munder><mo movablelimits=\"true\" stretchy=\"false\">\u2192</mo>"
            + "<mrow><mi>a</mi><mi>b</mi><mi>c</mi></mrow></munder>",
            "\\operatorname*{\u2192}_{abc}");
    }

    @Test
    void aNameThatSanitationLeavesAsOneArrowIsNotStretchy() {
        // RED on 1ace25b3 (Lattice, lattex 1825): the guard counted the RAW name, two code points
        // here, while the output strips the NUL or U+FFFE and carries one arrow, which could
        // stretch to the width of "abc". The guard now counts the sanitized name.
        for (char stripped : new char[] {(char) 0, (char) 0xFFFE}) {
            String latex = "\\displaystyle\\operatorname*{\u2192" + stripped + "}_{abc}";
            String mml = LatteX.toMathML(latex);
            assertTrue(mml.contains("<munder><mo movablelimits=\"true\" stretchy=\"false\">\u2192</mo>"
                + "<mrow><mi>a</mi><mi>b</mi><mi>c</mi></mrow></munder>"),
                "stripped U+" + Integer.toHexString(stripped) + " -> " + mml);
        }
    }

    @Test
    void aNameThatStaysLongerThanOneCharacterAfterSanitationMayStretchAsBefore() {
        // CONTROL: a stripped character beside TWO letters leaves a two-letter name, which no
        // stretch rule applies to, so no stretchy attribute is written (byte-identical to before).
        String mml = LatteX.toMathML("\\operatorname*{ab" + (char) 0 + "}_n");
        assertTrue(mml.contains("<munder><mo movablelimits=\"true\">ab</mo><mi>n</mi></munder>"), mml);
    }

    @Test
    void aSizedDelimiterLimitFallsBackWithOneStretchyAttribute() {
        // RED on the hold: munder. A sized delimiter already writes stretchy="false"; inserting
        // a second one would be malformed XML, so it takes the fallback and is not touched.
        String mml = LatteX.toMathML("\\lim_{\\big\\downarrow} x");
        assertTrue(mml.contains("<msub><mo>lim</mo><mo stretchy=\"false\">\u2193</mo></msub>"),
            mml);
        assertEquals(1, count(mml, "stretchy="), mml);
        assertWellFormed(mml);
    }

    @Test
    void anArrowInsideAnOrdinaryLimitRowIsNotGuarded() {
        // GREEN on the hold as well (control): x, an arrow and 0 make an mrow that is not an
        // embellished operator, so the guard does not leak into it.
        String mml = assertMathML("<mrow><munder><mo movablelimits=\"true\">lim</mo>"
            + "<mrow><mi>x</mi><mo>\u2192</mo><mn>0</mn></mrow></munder><mi>x</mi></mrow>",
            "\\lim_{x\\to 0} x");
        assertFalse(mml.contains("stretchy"), mml);
        assertFalse(mml.contains("accent"), mml);
    }

    /// The whole document, so an extra or missing attribute reds, and a well-formedness parse,
    /// so a duplicated attribute reds too. Returns the document.
    private static String assertMathML(String expectedBody, String latex) {
        String mml = LatteX.toMathML(latex);
        assertEquals(M + expectedBody + E, mml, latex);
        assertWellFormed(mml);
        return mml;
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

    private static int count(String hay, String needle) {
        int n = 0;
        for (int i = hay.indexOf(needle); i >= 0; i = hay.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }
}
