package com.lattex.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/// A limit form as the base of an accent or a stack (slice A2 F1; needs-fix 1795). Slice A2
/// writes a limit-taking name with scripts as munder/mover/munderover around
/// `<mo movablelimits="true">`. Under an overline, a hat, a brace or an annotation that makes
/// the outer element's base an embellished operator with the movablelimits property, and
/// outside display style both MathML specs then lay the outer element out as msub/msup
/// (MathML Core 3.4.2.1; MathML 3 3.4.4.1, 3.4.5.1, 3.4.6.1): the bar moves to a script
/// position. The fix writes such a base as `<mrow>BASE<mi/></mrow>` (design R67 option (b),
/// decided by Confluence).
///
/// A string test cannot observe that layout rule, so the cases also run a SPEC ORACLE,
/// movableCount: a DOM walk written from the spec text (R67 Q1), not from LatteX's
/// mayEmbellish or mayMoveLimits. It counts the munder, mover and munderover elements whose
/// base is an embellished operator with the movablelimits property. With the fix it equals the
/// number of genuine limit operators in the input. The exact strings pin the chosen design;
/// the oracle pins the spec property, so a space-like sibling in place of `<mi/>` (an empty
/// mrow, an mspace, an mtext) dies by the oracle and not only by a string. The oracle has its
/// own test on hand-written markup.
///
/// "RED on 472a4ceb" means that commit's Accent arm and stackMathML, which wrote the base with
/// no wrapper. Every expected string and count here is TRACED from source, not run. The
/// large operators that take movablelimits from the operator dictionary (the sum) are out of
/// scope (plan 199402bc); aDictionarySumIsNotYetCovered pins that case as it is.
class MathMLLimitFormBaseTest {

    private static final String M = "<math xmlns=\"http://www.w3.org/1998/Math/MathML\">";
    private static final String E = "</math>";
    /// The limit form of \lim_n as slice A2 writes it.
    private static final String LIM_N =
        "<munder><mo movablelimits=\"true\">lim</mo><mi>n</mi></munder>";
    /// The overline's rule glyph, U+203E OVERLINE.
    private static final String BAR = "<mo>\u203E</mo>";
    /// The hat's glyph, U+0302 COMBINING CIRCUMFLEX ACCENT.
    private static final String HAT = "<mo>\u0302</mo>";

    // ------------------------------------------------------------------
    // RED on 472a4ceb, GREEN after: the base is shielded
    // ------------------------------------------------------------------

    @Test
    void anOverlinedLimitIsShielded() {
        // RED on 472a4ceb: <mover accent="true">LIM_N BAR</mover>, oracle 2 (the bar moves).
        String mml = assertMathML("<mover accent=\"true\"><mrow>" + LIM_N + "<mi/></mrow>" + BAR
            + "</mover>", "\\overline{\\lim_n}");
        assertEquals(1, movableCount(mml), mml);
    }

    @Test
    void anEmptyGroupBesideTheLimitDoesNotHideIt() {
        // RED on 472a4ceb, oracle 2. {} is an empty list, written <mrow></mrow>: an mrow with no
        // children is space-like (vacuously), so the row is still an embellished operator.
        String mml = assertMathML("<mover accent=\"true\"><mrow><mrow><mrow></mrow>" + LIM_N
            + "</mrow><mi/></mrow>" + BAR + "</mover>", "\\overline{{}\\lim_n}");
        assertEquals(1, movableCount(mml), mml);
    }

    @Test
    void aThinSpaceBesideTheLimitDoesNotHideIt() {
        // RED on 472a4ceb, oracle 2: an mspace is space-like. A thin space is 0.167em.
        String mml = assertMathML("<mover accent=\"true\"><mrow><mrow>" + LIM_N
            + "<mspace width=\"0.167em\"/></mrow><mi/></mrow>" + BAR + "</mover>",
            "\\overline{\\lim_n\\,}");
        assertEquals(1, movableCount(mml), mml);
    }

    @Test
    void textBesideTheLimitDoesNotHideIt() {
        // RED on 472a4ceb, oracle 2: any mtext is space-like, even with visible text. The edge
        // space of the run is written U+00A0 (audit cb3b4518 F8).
        String mml = assertMathML("<mover accent=\"true\"><mrow><mrow>" + LIM_N
            + "<mtext>\u00A0s.t.</mtext></mrow><mi/></mrow>" + BAR + "</mover>",
            "\\overline{\\lim_n\\text{ s.t.}}");
        assertEquals(1, movableCount(mml), mml);
    }

    @Test
    void anUndersetLimitIsShielded() {
        // RED on 472a4ceb, oracle 2: X would move to subscript position. TeX's \\underset is
        // \mathop{...}\limits, which keeps X under.
        String mml = assertMathML("<munder><mrow>" + LIM_N + "<mi/></mrow><mi>X</mi></munder>",
            "\\underset{X}{\\lim_n}");
        assertEquals(1, movableCount(mml), mml);
    }

    @Test
    void aHattedSupremumIsShielded() {
        // RED on 472a4ceb, oracle 2: a glyph accent takes the same arm as the rule.
        String mml = assertMathML("<mover accent=\"true\"><mrow><munder>"
            + "<mo movablelimits=\"true\">sup</mo><mi>k</mi></munder><mi/></mrow>" + HAT
            + "</mover>", "\\hat{\\sup_k}");
        assertEquals(1, movableCount(mml), mml);
    }

    @Test
    void aLabelledBraceShieldsOnlyItsBase() {
        // RED on 472a4ceb, oracle 3: the brace's munder and the label's munder both had an
        // embellished movable base. One wrapper at the base fixes both: a shielded brace is
        // not an embellished operator, so the label's munder needs nothing.
        String mml = assertMathML("<munder><munder><mrow>" + LIM_N + "<mi/></mrow>"
            + "<mo>&#9183;</mo></munder><mi>X</mi></munder>", "\\underbrace{\\lim_n}_{X}");
        assertEquals(1, movableCount(mml), mml);
        assertEquals(1, count(mml, "<mi/>"), mml);
    }

    @Test
    void nestedOverlinesShieldOnlyTheInnerBase() {
        // RED on 472a4ceb, oracle 3. The outer overline's base is an Accent, which the
        // predicate answers false without recursing: a shielded mover is not an embellished
        // operator. A predicate that recursed through the accent would wrap twice.
        String mml = assertMathML("<mover accent=\"true\"><mover accent=\"true\"><mrow>" + LIM_N
            + "<mi/></mrow>" + BAR + "</mover>" + BAR + "</mover>",
            "\\overline{\\overline{\\lim_n}}");
        assertEquals(1, movableCount(mml), mml);
        assertEquals(1, count(mml, "<mi/>"), mml);
    }

    @Test
    void everyAccentAndStackShapeShieldsItsBase() {
        // RED on 472a4ceb: oracle 2 each, 3 for the labelled overbrace. Covers the accent's
        // munder branch and each stackMathML arm the tests above do not.
        for (String latex : List.of("\\underline{\\lim_n}", "\\overset{X}{\\lim_n}",
                "\\stackrel{X}{\\lim_n}", "\\overbrace{\\lim_n}^{k}", "\\underbrace{\\lim_n}")) {
            String mml = LatteX.toMathML(latex);
            assertWellFormed(mml);
            assertTrue(mml.contains("<mrow>" + LIM_N + "<mi/></mrow>"), latex + " -> " + mml);
            assertEquals(1, count(mml, "<mi/>"), latex + " -> " + mml);
            assertEquals(1, movableCount(mml), latex + " -> " + mml);
        }
    }

    @Test
    void aLimitInsideATransparentWrapperIsShielded() {
        // RED on 472a4ceb, oracle 2 each. The limit form reaches the overline's base through an
        // element that keeps it an embellished operator: an mstyle (color, explicit style), an
        // mrow with no fences, an mfrac's first child, an msup's base (a braced group, a
        // transparent class override, with its own script). Each predicate arm on the way must
        // recurse; the wrapper sits at the overline's base.
        for (String latex : List.of("\\overline{\\textcolor{red}{\\lim_n}}",
                "\\overline{\\displaystyle\\lim_n}", "\\overline{\\left.\\lim_n\\right.}",
                "\\overline{\\frac{\\lim_n}{2}}", "\\overline{{\\lim_n}^2}")) {
            String mml = LatteX.toMathML(latex);
            assertWellFormed(mml);
            assertTrue(mml.endsWith("<mi/></mrow>" + BAR + "</mover>" + E), latex + " -> " + mml);
            assertEquals(1, count(mml, "<mi/>"), latex + " -> " + mml);
            assertEquals(1, movableCount(mml), latex + " -> " + mml);
        }
    }

    @Test
    void aLimitInsideEveryOtherOneChildWrapperIsShielded() {
        // RED on 472a4ceb (R69 finding 1): the five wrapper arms aLimitInsideATransparentWrapperIsShielded
        // leaves out. Each keeps the limit form an embellished operator (mpadded, mphantom, menclose:
        // Core treats menclose as a grouping element), so each predicate arm must recurse; a mutant
        // answering false for any of them brings F1 back and must go red here.
        for (String latex : List.of("\\overline{\\mathrlap{\\lim_n}}", "\\overline{\\phantom{\\lim_n}}",
                "\\overline{\\boxed{\\lim_n}}", "\\overline{\\cancel{\\lim_n}}",
                "\\overline{\\not{\\lim_n}}")) {
            String mml = LatteX.toMathML(latex);
            assertWellFormed(mml);
            assertTrue(mml.endsWith("<mi/></mrow>" + BAR + "</mover>" + E), latex + " -> " + mml);
            assertEquals(1, count(mml, "<mi/>"), latex + " -> " + mml);
            assertEquals(1, movableCount(mml), latex + " -> " + mml);
        }
    }

    @Test
    void noShieldWhereNoLimitFormCanMove() {
        // GREEN on both (R69 finding 2): bases that are, or may be, embellished operators WITHOUT a
        // movablelimits core, through every arm the predicate has. An over-wrapping mutant (an arm
        // answering mayEmbellish, a dropped fence guard, sup classified by sub) writes an <mi/> here.
        // The oracle cannot see these (an extra wrapper does not change its count), so the absence
        // of the wrapper is asserted directly. The last three reach the ClassOverride, StyleSwitch
        // and Negated arms (\\not\\sqsubset has no precomposed negation, so it stays a Negated node);
        // without them those arms' over-wrapping mutants survived (mutation pass at 2a502634).
        for (String latex : List.of("\\overline{\\lim^{\\to_1}}", "\\overline{\\left(\\lim_n\\right)}",
                "\\overline{{}=}", "\\overline{\\frac{=}{2}}", "\\overline{\\textcolor{red}{=}}",
                "\\overline{\\mathrlap{=}}", "\\overline{\\phantom{=}}", "\\overline{\\boxed{=}}",
                "\\overline{\\cancel{=}}", "\\overline{\\mathrel{=}}", "\\overline{\\displaystyle=}",
                "\\overline{\\not\\sqsubset}")) {
            String mml = LatteX.toMathML(latex);
            assertWellFormed(mml);
            assertEquals(0, count(mml, "<mi/>"), latex + " -> " + mml);
        }
    }

    @Test
    void aShieldedStackUnderAnAccentIsNotShieldedTwice() {
        // RED on 472a4ceb (no shield at all, so no <mi/>), GREEN after. Pins the predicate's Stack
        // arm (R69 finding 2, line 2258): the inner underset shields its own limit form, so the outer
        // overline's base is not embellished and gets no second wrapper. A Stack arm that recursed
        // would write two.
        String latex = "\\overline{\\underset{X}{\\lim_n}}";
        String mml = LatteX.toMathML(latex);
        assertWellFormed(mml);
        assertEquals(1, count(mml, "<mi/>"), latex + " -> " + mml);
        assertEquals(1, movableCount(mml), latex + " -> " + mml);
    }

    // ------------------------------------------------------------------
    // Controls: byte-identical to 472a4ceb, GREEN on both
    // ------------------------------------------------------------------

    @Test
    void aTrailingIdentifierAlreadyBreaksEmbellishment() {
        // GREEN on 472a4ceb. The row holds the limit form and <mi>x</mi>, which is neither an
        // embellished operator nor space-like, so the bar never moved (R67 finding 1).
        String mml = assertMathML("<mover accent=\"true\"><mrow>" + LIM_N + "<mi>x</mi></mrow>"
            + BAR + "</mover>", "\\overline{\\lim_n x}");
        assertEquals(1, movableCount(mml), mml);
    }

    @Test
    void aStackedRelationIsNotShielded() {
        // GREEN on 472a4ceb. The base is an embellished operator without movablelimits; a
        // wrapper would move the relation's spacing inside the mover.
        for (String latex : List.of("\\stackrel{!}{=}", "\\overset{!}{=}")) {
            String mml = assertMathML("<mover><mo>=</mo><mo>!</mo></mover>", latex);
            assertEquals(0, movableCount(mml), mml);
        }
    }

    @Test
    void anExplicitLimitsSumIsNotShielded() {
        // GREEN on 472a4ceb. \limits writes movablelimits="false" on the sum.
        String mml = assertMathML("<mover accent=\"true\"><munder>"
            + "<mo movablelimits=\"false\">\u2211</mo><mi>n</mi></munder>" + BAR + "</mover>",
            "\\overline{\\sum\\limits_n}");
        assertEquals(0, movableCount(mml), mml);
    }

    @Test
    void aDictionarySumIsNotYetCovered() {
        // GREEN on 472a4ceb, and unchanged ON PURPOSE: the sum takes movablelimits from the
        // operator dictionary (Core category J), the case plan 199402bc owns. The oracle sees
        // both movable elements; this pin must change when that plan lands.
        String mml = assertMathML("<mover accent=\"true\"><munder><mo>\u2211</mo><mi>n</mi>"
            + "</munder>" + BAR + "</mover>", "\\overline{\\sum_n}");
        assertEquals(2, movableCount(mml), mml);
    }

    @Test
    void aBaseThatIsNoLimitFormIsNotShielded() {
        // GREEN on 472a4ceb. An identifier; a limit-taking name with no scripts (a bare <mo>);
        // and a limit whose script is an operator construction, which limitsMathML writes as
        // msub, so no movablelimits="true" is written (the predicate asks limitsMathML's own
        // choice).
        String hat = assertMathML("<mover accent=\"true\"><mi>x</mi>" + HAT + "</mover>",
            "\\hat{x}");
        assertEquals(0, movableCount(hat), hat);
        String bare = assertMathML("<mover accent=\"true\"><mo>lim</mo>" + BAR + "</mover>",
            "\\overline{\\lim}");
        assertEquals(0, movableCount(bare), bare);
        String fallback = assertMathML("<mover accent=\"true\"><msub><mo>lim</mo><msub>"
            + "<mo>\u2192</mo><mn>1</mn></msub></msub>" + BAR + "</mover>",
            "\\overline{\\lim_{\\to_1}}");
        assertEquals(0, movableCount(fallback), fallback);
    }

    @Test
    void aNameWithoutLimitsIsNotShielded() {
        // GREEN on 472a4ceb. \sin takes no limits, so its scripts are an msub. Checked without
        // naming the name's token element, which is audit F9, held out of this slice.
        String mml = LatteX.toMathML("\\hat{\\sin_n}");
        assertWellFormed(mml);
        assertTrue(mml.startsWith(M + "<mover accent=\"true\"><msub>"), mml);
        assertTrue(mml.endsWith("</msub>" + HAT + "</mover>" + E), mml);
        assertFalse(mml.contains("<mi/>"), mml);
        assertEquals(0, movableCount(mml), mml);
    }

    // ------------------------------------------------------------------
    // The oracle's own test: hand-written markup, no LatteX output
    // ------------------------------------------------------------------

    @Test
    void theOracleCountsWhatTheSpecTextSays() {
        // GREEN on both. Each row is a base under <mover accent="true">..BAR</mover>; the count
        // is read from the definitions R67 Q1 quotes (Core 3.2.4.1, 3.2.5.1, 3.2.4.2, B.1).
        String[][] rows = {
            {LIM_N, "2"},                                                // the defect
            {"<mrow>" + LIM_N + "<mi/></mrow>", "1"},                    // the fix
            {"<mrow>" + LIM_N + "<mrow/></mrow>", "2"},                  // empty mrow: space-like
            {"<mrow>" + LIM_N + "<mtext>s.t.</mtext></mrow>", "2"},      // mtext: space-like
            {"<mrow>" + LIM_N + "<mspace width=\"1em\"/></mrow>", "2"},  // mspace: space-like
            {"<mrow>" + LIM_N + "<mphantom><mi>x</mi></mphantom></mrow>", "1"},
            {"<menclose>" + LIM_N + "</menclose>", "2"},                 // unknown: grouping
            {"<semantics>" + LIM_N + "<annotation>x</annotation></semantics>", "2"},
            {"<mrow><mo rspace=\"0\"></mo>" + LIM_N + "</mrow>", "1"},   // two operators
            {"<mo>\u2211</mo>", "1"},                                   // dictionary, J
            {"<mrow><mo>\u2211</mo><mi/></mrow>", "0"},
            {"<munder><mo movablelimits=\"false\">\u2211</mo><mi>n</mi></munder>", "0"},
            {"<mo>=</mo>", "0"},                                         // not J
        };
        for (String[] row : rows) {
            String xml = M + "<mover accent=\"true\">" + row[0] + BAR + "</mover>" + E;
            assertEquals(Integer.parseInt(row[1]), movableCount(xml), xml);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /// The whole document, so an extra or missing wrapper reds, and a well-formedness parse.
    /// Returns the document.
    private static String assertMathML(String expectedBody, String latex) {
        String mml = LatteX.toMathML(latex);
        assertEquals(M + expectedBody + E, mml, latex);
        assertWellFormed(mml);
        return mml;
    }

    private static void assertWellFormed(String xml) {
        parse(xml);
    }

    private static int count(String hay, String needle) {
        int n = 0;
        for (int i = hay.indexOf(needle); i >= 0; i = hay.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    private static Document parse(String xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            return f.newDocumentBuilder().parse(
                new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new AssertionError("MathML must be well-formed XML: " + xml, e);
        }
    }

    // ------------------------------------------------------------------
    // The spec oracle. Written from the spec text R67 Q1 quotes, NOT from LatteX: it must
    // not call or mirror mayEmbellish, surelyNotSpaceLike or mayMoveLimits.
    // ------------------------------------------------------------------

    /// Core 2.1: "The grouping elements are maction, math, merror, mphantom, mprescripts, mrow,
    /// mstyle, semantics and unknown MathML elements." The Editor's Draft adds a.
    private static final Set<String> GROUPING = Set.of("maction", "math", "merror", "mphantom",
        "mprescripts", "mrow", "mstyle", "semantics", "a");

    /// Core 2.1: "The scripted elements are mmultiscripts, mover, msub, msubsup, msup, munder
    /// and munderover."
    private static final Set<String> SCRIPTED = Set.of("mmultiscripts", "mover", "msub",
        "msubsup", "msup", "munder", "munderover");

    /// The elements MathML Core defines. Any other element (menclose, for one) is unknown, and
    /// so a grouping element.
    private static final Set<String> KNOWN = Set.of("annotation", "annotation-xml", "maction",
        "math", "merror", "mfrac", "mi", "mmultiscripts", "mn", "mo", "mover", "mpadded",
        "mphantom", "mprescripts", "mroot", "mrow", "ms", "mspace", "msqrt", "mstyle", "msub",
        "msubsup", "msup", "mtable", "mtd", "mtext", "mtr", "munder", "munderover", "none",
        "semantics");

    /// The number of munder, mover and munderover elements whose base is an embellished
    /// operator whose core has the movablelimits property: the elements Core 3.4.2.1 lays out
    /// as msub, msup or msubsup in compact style.
    static int movableCount(String xml) {
        NodeList all = parse(xml).getElementsByTagNameNS("*", "*");
        int n = 0;
        for (int i = 0; i < all.getLength(); i++) {
            Element e = (Element) all.item(i);
            String name = e.getLocalName();
            if (name.equals("munder") || name.equals("mover") || name.equals("munderover")) {
                List<Element> kids = inFlow(e);
                if (!kids.isEmpty() && isEmbellished(kids.get(0))
                        && hasMovableLimits(core(kids.get(0)))) {
                    n++;
                }
            }
        }
        return n;
    }

    /// The in-flow element children. The Core UA stylesheet sets semantics and maction
    /// children other than the first to display: none.
    private static List<Element> inFlow(Element e) {
        List<Element> out = new ArrayList<>();
        for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c instanceof Element child) {
                out.add(child);
            }
        }
        String name = e.getLocalName();
        if ((name.equals("semantics") || name.equals("maction")) && out.size() > 1) {
            return out.subList(0, 1);
        }
        return out;
    }

    private static boolean isGroupingOrMpadded(Element e) {
        String name = e.getLocalName();
        return GROUPING.contains(name) || !KNOWN.contains(name) || name.equals("mpadded");
    }

    /// Core 3.2.4.1: "An mo element; a scripted element or an mfrac, whose first in-flow child
    /// exists and is an embellished operator; a grouping element or mpadded, whose in-flow
    /// children consist (in any order) of one embellished operator and zero or more space-like
    /// elements."
    private static boolean isEmbellished(Element e) {
        String name = e.getLocalName();
        if (name.equals("mo")) {
            return true;
        }
        List<Element> kids = inFlow(e);
        if (SCRIPTED.contains(name) || name.equals("mfrac")) {
            return !kids.isEmpty() && isEmbellished(kids.get(0));
        }
        return isGroupingOrMpadded(e) && embellishedChild(kids) != null;
    }

    /// The one embellished operator among in-flow children that are otherwise all space-like,
    /// or null when there is none, more than one, or a child that is neither.
    private static Element embellishedChild(List<Element> kids) {
        Element found = null;
        for (Element k : kids) {
            if (isEmbellished(k)) {
                if (found != null) {
                    return null;
                }
                found = k;
            } else if (!isSpaceLike(k)) {
                return null;
            }
        }
        return found;
    }

    /// Core 3.2.5.1: "an mtext or mspace; or a grouping element or mpadded all of whose
    /// in-flow children are space-like." With no children that holds vacuously.
    private static boolean isSpaceLike(Element e) {
        String name = e.getLocalName();
        if (name.equals("mtext") || name.equals("mspace")) {
            return true;
        }
        if (!isGroupingOrMpadded(e)) {
            return false;
        }
        for (Element k : inFlow(e)) {
            if (!isSpaceLike(k)) {
                return false;
            }
        }
        return true;
    }

    /// The core of an embellished operator: the mo itself, the first child's core for a
    /// scripted element or mfrac, the embellished child's core for a grouping element or
    /// mpadded.
    private static Element core(Element e) {
        String name = e.getLocalName();
        if (name.equals("mo")) {
            return e;
        }
        List<Element> kids = inFlow(e);
        if (SCRIPTED.contains(name) || name.equals("mfrac")) {
            return core(kids.get(0));
        }
        return core(embellishedChild(kids));
    }

    /// Core 3.2.4.2: an explicit movablelimits attribute wins. Otherwise the operator
    /// dictionary decides, where only category J has the property (Core B.1): one character in
    /// U+220F-U+2211, U+22C0-U+22C3, U+2A00-U+2A0A, U+2A1D-U+2A1E, U+2AFC or U+2AFF.
    private static boolean hasMovableLimits(Element mo) {
        if (mo.hasAttribute("movablelimits")) {
            return mo.getAttribute("movablelimits").strip().equalsIgnoreCase("true");
        }
        String text = mo.getTextContent().strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) != 1) {
            return false;
        }
        int cp = text.codePointAt(0);
        return (cp >= 0x220F && cp <= 0x2211) || (cp >= 0x22C0 && cp <= 0x22C3)
            || (cp >= 0x2A00 && cp <= 0x2A0A) || (cp >= 0x2A1D && cp <= 0x2A1E)
            || cp == 0x2AFC || cp == 0x2AFF;
    }
}
