package com.lattex.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/// MathML for the scripts of a named operator (audit cb3b4518 F4: the emitter half, and the
/// table half that takes limits away from \arg \deg \dim \hom \ker). A limit-taking name's
/// scripts are limits: under/over, with the operator marked movablelimits="true". A name
/// without limits keeps msub/msup.
///
/// The serializer carries no math style, so these assert the one form it emits for every
/// style. The movablelimits attribute is what makes a renderer stack the limits in display
/// style and set them beside (as msub/msup) in inline and script style; a string test cannot
/// observe that choice, only the marker. Nothing here pins the token of a name without limits
/// (mo or mi): that is audit F9, held out of this slice.
class MathMLOperatorLimitsTest {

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
}
