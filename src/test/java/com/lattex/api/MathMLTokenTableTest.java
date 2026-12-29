package com.lattex.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lattex.layout.MathMLToken;
import com.lattex.layout.RenderWorkBudget;
import com.lattex.parse.MathNode;
import com.lattex.parse.MathSyntaxException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;

/// The MathML token element of an ordinary symbol (audit cb3b4518 F9(b), slice A3).
///
/// The rows below are the accepted table r2 (A3-TABLE-r2.md, sha256 42f756f4...): 151 rows, of
/// which 54 change, 20 are kept and 77 are excluded and unchanged. Each row carries its table
/// number, the LaTeX that produces it, its code point (a range for the four digit rows) and
/// its rule. What a rule writes is spelled out in `token`, in this test's own literals, so the
/// expectation does not come from the code under test.
///
/// Before this slice every atom here was `<mo>CH</mo>`; "RED on 15b445a2" below means that
/// tree, traced by reading and not run.
class MathMLTokenTableTest {

    private static final String M = "<math xmlns=\"http://www.w3.org/1998/Math/MathML\">";
    private static final String E = "</math>";

    private enum Rule { MI, MN, ZERO, FENCE2, FENCE1, NOSTRETCH, KEEP }

    private static final Rule MI = Rule.MI;
    private static final Rule MN = Rule.MN;
    private static final Rule ZERO = Rule.ZERO;
    private static final Rule FENCE2 = Rule.FENCE2;
    private static final Rule FENCE1 = Rule.FENCE1;
    private static final Rule NOSTRETCH = Rule.NOSTRETCH;
    private static final Rule KEEP = Rule.KEEP;

    /// One table row. A digit row's LaTeX holds %d for the digit, and its code points run from
    /// `first` (the digit 0) to `last` (the digit 9).
    private record Row(int number, String latex, int first, int last, Rule rule) { }

    /// One input of a row: the LaTeX and the code point it produces.
    private record Case(Row row, String latex, int codePoint) {
        String where() {
            return "row " + row.number() + " [" + latex + "]";
        }
    }

    /// Row 67: the placeholder of an unresolved reference is two question marks in an mrow.
    private static final int REFERENCE_ROW = 67;

    private static final List<Row> CHANGED = List.of(
        // rule mi: 37 rows
        new Row(1, "\\infty", 0x221E, 0x221E, MI),
        new Row(4, "\\wp", 0x2118, 0x2118, MI),
        new Row(8, "\\emptyset", 0x2205, 0x2205, MI),
        new Row(9, "\\varnothing", 0x2205, 0x2205, MI),
        new Row(14, "\\triangle", 0x25B3, 0x25B3, MI),
        new Row(15, "\\triangledown", 0x25BD, 0x25BD, MI),
        new Row(16, "\\square", 0x25A1, 0x25A1, MI),
        new Row(17, "\\Box", 0x25A1, 0x25A1, MI),
        new Row(18, "\\blacksquare", 0x25A0, 0x25A0, MI),
        new Row(19, "\\lozenge", 0x25CA, 0x25CA, MI),
        new Row(20, "\\blacklozenge", 0x29EB, 0x29EB, MI),
        new Row(21, "\\bigstar", 0x2605, 0x2605, MI),
        new Row(22, "\\diamondsuit", 0x2662, 0x2662, MI),
        new Row(23, "\\heartsuit", 0x2661, 0x2661, MI),
        new Row(24, "\\spadesuit", 0x2660, 0x2660, MI),
        new Row(25, "\\clubsuit", 0x2663, 0x2663, MI),
        new Row(26, "\\flat", 0x266D, 0x266D, MI),
        new Row(27, "\\natural", 0x266E, 0x266E, MI),
        new Row(28, "\\sharp", 0x266F, 0x266F, MI),
        new Row(31, "\\top", 0x22A4, 0x22A4, MI),
        new Row(32, "\\bot", 0x22A5, 0x22A5, MI),
        new Row(36, "\\mho", 0x2127, 0x2127, MI),
        new Row(37, "\\Game", 0x2141, 0x2141, MI),
        new Row(38, "\\circledR", 0x00AE, 0x00AE, MI),
        new Row(39, "\\circledS", 0x24C8, 0x24C8, MI),
        new Row(40, "\\checkmark", 0x2713, 0x2713, MI),
        new Row(41, "\\maltese", 0x2720, 0x2720, MI),
        new Row(42, "\\vdots", 0x22EE, 0x22EE, MI),
        new Row(43, "\\ddots", 0x22F1, 0x22F1, MI),
        new Row(44, "\\#", 0x0023, 0x0023, MI),
        new Row(48, "\\$", 0x0024, 0x0024, MI),
        new Row(54, "#", 0x0023, 0x0023, MI),
        new Row(55, "$", 0x0024, 0x0024, MI),
        new Row(72, "\\mathit{\\nabla}", 0x1D6FB, 0x1D6FB, MI),
        new Row(73, "\\mathit{\\partial}", 0x1D715, 0x1D715, MI),
        new Row(74, "\\boldsymbol{\\nabla}", 0x1D6C1, 0x1D6C1, MI),
        new Row(75, "\\boldsymbol{\\partial}", 0x1D6DB, 0x1D6DB, MI),
        // rule mn: 4 rows
        new Row(68, "\\mathbb{%d}", 0x1D7D8, 0x1D7E1, MN),
        new Row(69, "\\mathbf{%d}", 0x1D7CE, 0x1D7D7, MN),
        new Row(70, "\\mathsf{%d}", 0x1D7E2, 0x1D7EB, MN),
        new Row(71, "\\mathtt{%d}", 0x1D7F6, 0x1D7FF, MN),
        // rule zero: 8 rows
        new Row(2, "\\partial", 0x2202, 0x2202, ZERO),
        new Row(33, "\\surd", 0x221A, 0x221A, ZERO),
        new Row(45, "\\%", 0x0025, 0x0025, ZERO),
        new Row(56, "%", 0x0025, 0x0025, ZERO),
        new Row(59, ".", 0x002E, 0x002E, ZERO),
        new Row(62, "?", 0x003F, 0x003F, ZERO),
        new Row(63, "@", 0x0040, 0x0040, ZERO),
        new Row(67, "\\ref{k}", 0x003F, 0x003F, ZERO),
        // rule fence2: 2 rows
        new Row(49, "\\|", 0x2016, 0x2016, FENCE2),
        new Row(50, "\\Vert", 0x2016, 0x2016, FENCE2),
        // rule fence1: 2 rows
        new Row(51, "\\vert", 0x007C, 0x007C, FENCE1),
        new Row(65, "|", 0x007C, 0x007C, FENCE1),
        // rule nostretch: 1 row
        new Row(47, "\\_", 0x005F, 0x005F, NOSTRETCH));

    private static final List<Row> KEPT = List.of(
        new Row(3, "\\nabla", 0x2207, 0x2207, KEEP),
        new Row(5, "\\forall", 0x2200, 0x2200, KEEP),
        new Row(6, "\\exists", 0x2203, 0x2203, KEEP),
        new Row(7, "\\nexists", 0x2204, 0x2204, KEEP),
        new Row(10, "\\complement", 0x2201, 0x2201, KEEP),
        new Row(11, "\\angle", 0x2220, 0x2220, KEEP),
        new Row(12, "\\measuredangle", 0x2221, 0x2221, KEEP),
        new Row(13, "\\sphericalangle", 0x2222, 0x2222, KEEP),
        new Row(29, "\\neg", 0x00AC, 0x00AC, KEEP),
        new Row(30, "\\lnot", 0x00AC, 0x00AC, KEEP),
        new Row(34, "\\backslash", 0x005C, 0x005C, KEEP),
        new Row(35, "\\prime", 0x2032, 0x2032, KEEP),
        new Row(46, "\\&", 0x0026, 0x0026, KEEP),
        new Row(52, "!", 0x0021, 0x0021, KEEP),
        new Row(53, "\"", 0x0022, 0x0022, KEEP),
        new Row(57, "&", 0x0026, 0x0026, KEEP),
        new Row(58, "'", 0x0027, 0x0027, KEEP),
        new Row(60, "/", 0x002F, 0x002F, KEEP),
        new Row(64, "`", 0x0060, 0x0060, KEEP),
        new Row(66, "x'", 0x2032, 0x2032, KEEP));

    /// The code points of the 77 excluded rows (X-class 29, X-paste 48), in table order.
    private static final int[] EXCLUDED = {
        0x003A, 0x2211, 0x222B, 0x220F, 0x2210, 0x222E, 0x222C, 0x222D, 0x222F, 0x2230, 0x2A0C,
        0x2A0F, 0x2A16, 0x2232, 0x2233, 0x22C3, 0x22C2, 0x2A06, 0x22C1, 0x22C0, 0x2A00, 0x2A02,
        0x2A01, 0x2A04, 0x2212, 0x00B2, 0x00B3, 0x00B9, 0x2070, 0x2074, 0x2075, 0x2076, 0x2077,
        0x2078, 0x2079, 0x207A, 0x207B, 0x207C, 0x207D, 0x207E, 0x2080, 0x2081, 0x2082, 0x2083,
        0x2084, 0x2085, 0x2086, 0x2087, 0x2088, 0x2089, 0x208A, 0x208B, 0x208C, 0x208D, 0x208E,
        0x0300, 0x0301, 0x0302, 0x0303, 0x0304, 0x0306, 0x0307, 0x0308, 0x030A, 0x030C, 0x034D,
        0x20D6, 0x20D7, 0x20E1, 0x20EE, 0x20EF, 0x23DC, 0x23DD, 0x2266, 0x2267, 0x2AC5, 0x2AC6};

    // ------------------------------------------------------------------
    // The table itself
    // ------------------------------------------------------------------

    @Test
    void theListHoldsEveryChangedRowOfTheTable() {
        // A row dropped from CHANGED would leave its token untested; the counts are the
        // table's own (mi 37, mn 4 rows of ten digits, zero 8, fence2 2, fence1 2, nostretch 1).
        assertEquals(54, CHANGED.size());
        assertEquals(37, count(MI));
        assertEquals(4, count(MN));
        assertEquals(8, count(ZERO));
        assertEquals(2, count(FENCE2));
        assertEquals(2, count(FENCE1));
        assertEquals(1, count(NOSTRETCH));
        assertEquals(54, CHANGED.stream().map(Row::number).distinct().count(), "row numbers");
        assertEquals(20, KEPT.size());
        assertEquals(77, EXCLUDED.length);
        assertEquals(151, CHANGED.size() + KEPT.size() + EXCLUDED.length);
        // 82 code points change: 33 identifiers, 40 digits, 6 zero-spaced, the two bars and the
        // low line. Fifty rows give one input each and the four digit rows ten each.
        Set<Integer> codePoints = new TreeSet<>();
        for (Case c : cases(CHANGED)) {
            codePoints.add(c.codePoint());
        }
        assertEquals(82, codePoints.size());
        assertEquals(90, cases(CHANGED).size());
        // No code point is in two lists.
        for (Row kept : KEPT) {
            assertFalse(codePoints.contains(kept.first()), "kept row " + kept.number());
        }
        for (int excluded : EXCLUDED) {
            assertFalse(codePoints.contains(excluded),
                "excluded U+" + Integer.toHexString(excluded));
        }
    }

    // ------------------------------------------------------------------
    // Every changed row, alone and in a row
    // ------------------------------------------------------------------

    @Test
    void everyChangedRowIsWrittenWithItsTokenWhenItStandsAlone() {
        // RED on 15b445a2 for each of the 90 inputs: <mo>CH</mo>.
        for (Case c : cases(CHANGED)) {
            assertMathML(body(c), c.latex(), c.where());
        }
    }

    @Test
    void everyChangedRowIsWrittenWithItsTokenInsideARow() {
        // RED on 15b445a2 for each input. The neighbours are untouched.
        for (Case c : cases(CHANGED)) {
            assertMathML("<mrow><mi>x</mi>" + body(c) + "<mi>y</mi></mrow>",
                "x" + c.latex() + " y", c.where());
        }
    }

    // ------------------------------------------------------------------
    // Limits of an operator name: the classification reads the same predicate
    // ------------------------------------------------------------------

    @Test
    void everyChangedRowAsALimitOfAnOperatorNameIsClassifiedByItsToken() {
        // An identifier or a number is a plain script: no guard, as for \lim_n. RED on
        // 15b445a2: <munder accentunder="false">..<mo stretchy="false">CH</mo></munder>.
        // An operator element is still a lone operator script: the wrapper says
        // accentunder="false" and the token says stretchy="false" exactly once, whether the
        // limit writer adds it (rule zero) or the token already carries it (the bars and the
        // low line). RED on 15b445a2 for the rows whose token has lspace and rspace. GREEN there
        // for the double bar (rows 49 and 50) and the low line (row 47): the limit writer gave
        // them the same stretchy="false" already, so under a name their markup did not change.
        String name = "<mo movablelimits=\"true\">lim</mo>";
        for (Case c : cases(CHANGED)) {
            String latex = "\\lim_{" + c.latex() + "}";
            Rule rule = c.row().rule();
            String expected;
            if (c.row().number() == REFERENCE_ROW) {
                // Two tokens in an mrow are not an embellished operator: a plain script.
                expected = "<munder>" + name + body(c) + "</munder>";
            } else if (rule == MI || rule == MN) {
                expected = "<munder>" + name + token(rule, c.codePoint()) + "</munder>";
            } else {
                expected = "<munder accentunder=\"false\">" + name
                    + limitToken(rule, c.codePoint()) + "</munder>";
            }
            String mml = assertMathML(expected, latex, c.where());
            assertTrue(occurrences(mml, "stretchy=") <= 1, c.where() + " -> " + mml);
        }
    }

    @Test
    void theLowLineUnderLimsupCarriesOneStretchyAttribute() {
        // The case the plan names. The token says stretchy="false" itself, and the limit
        // writer must not add a second one, which would not be well-formed XML. RED without
        // the hasStretchy test in limitScriptMathML: the attribute twice.
        String lower = assertMathML("<munder accentunder=\"false\">"
            + "<mo movablelimits=\"true\">lim sup</mo><mo stretchy=\"false\">_</mo></munder>",
            "\\limsup_{\\_}", "lower");
        assertEquals(1, occurrences(lower, "stretchy="), lower);
        String upper = assertMathML("<mover accent=\"false\">"
            + "<mo movablelimits=\"true\">lim sup</mo><mo stretchy=\"false\">_</mo></mover>",
            "\\limsup^{\\_}", "upper");
        assertEquals(1, occurrences(upper, "stretchy="), upper);
        // Both sides, the low line and the single bar: one attribute on each token.
        String both = assertMathML("<munderover accent=\"false\" accentunder=\"false\">"
            + "<mo movablelimits=\"true\">lim sup</mo><mo stretchy=\"false\">_</mo>"
            + "<mo lspace=\"0\" rspace=\"0\" stretchy=\"false\">|</mo></munderover>",
            "\\limsup_{\\_}^{|}", "both");
        assertEquals(2, occurrences(both, "stretchy="), both);
    }

    @Test
    void theEverydayLimitToInfinityHasAnIdentifier() {
        // RED on 15b445a2: <mo>U+221E</mo> at the end of the row.
        assertMathML("<mrow><munder><mo movablelimits=\"true\">lim</mo>"
            + "<mrow><mi>n</mi><mo>\u2192</mo><mi>\u221E</mi></mrow></munder><mi>x</mi></mrow>",
            "\\lim_{n\\to\\infty} x", "n to infinity");
        assertMathML("<munderover><mo movablelimits=\"true\">lim</mo><mi>n</mi><mi>\u221E</mi>"
            + "</munderover>",
            "\\lim_n^\\infty", "both plain");
    }

    @Test
    void aWrappedIdentifierLimitIsNoLongerTakenForAnOperator() {
        // mayEmbellish reads the predicate too. An identifier beside a space, or carrying a
        // script, is not an embellished operator, so the limit form is kept. RED on 15b445a2,
        // and RED if mayEmbellish kept its own test: the msub fallback.
        assertMathML("<mrow><munder><mo movablelimits=\"true\">lim</mo><mrow><mi>\u221E</mi>"
            + "<mspace width=\"0.167em\"/></mrow></munder><mi>x</mi></mrow>",
            "\\lim_{\\infty\\,} x", "identifier beside a space");
        assertMathML("<mrow><munder><mo movablelimits=\"true\">lim</mo><msub><mi>\u221E</mi>"
            + "<mn>1</mn></msub></munder><mi>x</mi></mrow>",
            "\\lim_{\\infty_1} x", "scripted identifier");
        // CONTROL: a zero-spaced symbol is still an operator element, so beside a space it
        // still takes the fallback, and nothing is inserted into its token.
        assertMathML("<mrow><msub><mo>lim</mo><mrow><mo lspace=\"0\" rspace=\"0\">\u2202</mo>"
            + "<mspace width=\"0.167em\"/></mrow></msub><mi>x</mi></mrow>",
            "\\lim_{\\partial\\,} x", "operator beside a space");
        // A MIXED PAIR (review of slice A3): the upper limit is a relation whose element this
        // slice does not touch, and the form around it changes all the same, because the lower
        // one is no longer an embellished operator. RED on 15b445a2: msubsup.
        assertMathML("<munderover accent=\"false\"><mo movablelimits=\"true\">lim</mo><msub>"
            + "<mi>\u221E</mi><mn>1</mn></msub><mo stretchy=\"false\">\u22A5</mo></munderover>",
            "\\lim_{\\infty_1}^{\\perp}", "scripted identifier below, relation above");
        // Its control: a zero-spaced symbol with a script stays an operator, so the pair keeps
        // the fallback, and the relation above gets no guard there.
        assertMathML("<msubsup><mo>lim</mo><msub><mo lspace=\"0\" rspace=\"0\">\u2202</mo>"
            + "<mn>1</mn></msub><mo>\u22A5</mo></msubsup>",
            "\\lim_{\\partial_1}^{\\perp}", "scripted operator below, relation above");
    }

    // ------------------------------------------------------------------
    // Limits of a big operator: written through the plain serializer
    // ------------------------------------------------------------------

    @Test
    void theLowLineUnderABigOperatorDoesNotStretch() {
        // The deciding case of table r2 (row 47). A big operator's limits are not guarded by
        // the limit writer, so the token itself must say stretchy="false", or the low line
        // stretches to the width of "abcdef". RED on 15b445a2: <mo>_</mo>.
        String mml = assertMathML("<munderover><mo movablelimits=\"false\">\u2211</mo>"
            + "<mo stretchy=\"false\">_</mo><mrow><mi>a</mi><mi>b</mi><mi>c</mi><mi>d</mi>"
            + "<mi>e</mi><mi>f</mi></mrow></munderover>",
            "\\sum\\limits_{\\_}^{abcdef}", "row 47");
        assertEquals(1, occurrences(mml, "stretchy="), mml);
    }

    @Test
    void aBigOperatorLimitOfEachRuleIsWrittenWithItsToken() {
        // RED on 15b445a2 for each: <mo>CH</mo> under the sum.
        assertMathML("<munderover><mo>\u2211</mo><mrow><mi>i</mi><mo>=</mo><mn>0</mn></mrow>"
            + "<mi>\u221E</mi></munderover>",
            "\\sum_{i=0}^\\infty", "mi");
        String sum = "<munder><mo>\u2211</mo>";
        assertMathML(sum + token(MN, 0x1D7D9) + "</munder>", "\\sum_{\\mathbb{1}}", "mn");
        assertMathML(sum + token(ZERO, 0x2202) + "</munder>", "\\sum_{\\partial}", "zero");
        assertMathML(sum + token(FENCE2, 0x2016) + "</munder>", "\\sum_{\\Vert}", "fence2");
        assertMathML(sum + token(FENCE1, 0x007C) + "</munder>", "\\sum_{|}", "fence1");
        assertMathML(sum + token(NOSTRETCH, 0x005F) + "</munder>", "\\sum_{\\_}", "nostretch");
    }

    // ------------------------------------------------------------------
    // The class is the first gate; class wrappers and negation
    // ------------------------------------------------------------------

    @Test
    void anAtomTheParserGaveAnotherClassKeepsTheTokenOfItsClass() {
        // U+22A5 is an identifier as \bot (ORD, row 32) and an operator as \perp (REL).
        assertMathML("<mi>\u22A5</mi>", "\\bot", "\\bot");
        assertMathML("<mo>\u22A5</mo>", "\\perp", "\\perp");
        // U+007C as an opening and a closing atom is a fence, not row 65's token.
        assertMathML("<mrow><mo fence=\"true\">|</mo><mi>x</mi><mo fence=\"true\">|</mo></mrow>",
            "\\lvert x\\rvert", "\\lvert");
        // U+25B3 as a binary operator is not row 14's identifier.
        assertMathML("<mrow><mi>a</mi><mo>\u25B3</mo><mi>b</mi></mrow>",
            "a\\bigtriangleup b", "\\bigtriangleup");
        // \mathop makes a one-symbol body an OP atom: an operator, not row 1's identifier.
        assertMathML("<mo>\u221E</mo>", "\\mathop{\\infty}", "\\mathop");
        // The predicate itself, for every changed code point and every other class: a list of
        // code points alone would return the table's token here.
        for (Case c : cases(CHANGED)) {
            for (MathNode.MathClass mathClass : MathNode.MathClass.values()) {
                MathMLToken got = MathMLToken.of(new MathNode.Atom(c.codePoint(), mathClass));
                if (mathClass == MathNode.MathClass.ORD) {
                    assertFalse(got == MathMLToken.MO, c.where() + " as ORD");
                } else if (mathClass == MathNode.MathClass.OPEN
                        || mathClass == MathNode.MathClass.CLOSE) {
                    assertEquals(MathMLToken.MO_FENCE, got, c.where() + " as " + mathClass);
                } else {
                    assertEquals(MathMLToken.MO, got, c.where() + " as " + mathClass);
                }
            }
        }
    }

    @Test
    void aClassWrapperWritesTheTokenOfTheAtomInside() {
        // A class wrapper is spacing only and writes no element (AtomClassWrapperTest); the
        // atom inside is still an ordinary atom, so it takes its row's token. RED on 15b445a2.
        assertMathML(token(MI, 0x221E), "\\mathrel{\\infty}", "mathrel");
        assertMathML(token(MN, 0x1D7D9), "\\mathord{\\mathbb{1}}", "mathord");
        assertMathML("<mrow><mi>x</mi>" + token(ZERO, 0x2202) + "<mi>y</mi></mrow>",
            "x\\mathbin{\\partial}y", "mathbin");
        assertMathML(token(FENCE2, 0x2016), "\\mathrel{\\Vert}", "mathrel");
        assertMathML(token(FENCE1, 0x007C), "\\mathord{\\vert}", "mathord");
        assertMathML(token(NOSTRETCH, 0x005F), "\\mathpunct{\\_}", "mathpunct");
        // As a limit the wrapper is looked through by mayEmbellish: an identifier inside is
        // a plain script, an operator element inside takes the fallback.
        assertMathML("<munder><mo movablelimits=\"true\">lim</mo>" + token(MI, 0x221E)
            + "</munder>", "\\lim_{\\mathrel{\\infty}}", "wrapped identifier limit");
        String fallback = assertMathML("<msub><mo>lim</mo>" + token(NOSTRETCH, 0x005F)
            + "</msub>", "\\lim_{\\mathrel{\\_}}", "wrapped low line limit");
        assertEquals(1, occurrences(fallback, "stretchy="), fallback);
    }

    @Test
    void aNegatedAtomKeepsItsTokenAndItsAttributes() {
        // \not appends U+0338 to the text of the atom's own token. RED on 15b445a2: <mo>.
        assertMathML("<mi>\u221E\u0338</mi>", "\\not\\infty", "mi");
        assertMathML("<mn>" + Character.toString(0x1D7D9) + "\u0338</mn>",
            "\\not\\mathbb{1}", "mn");
        assertMathML("<mo lspace=\"0\" rspace=\"0\">\u2202\u0338</mo>", "\\not\\partial", "zero");
        assertMathML("<mo stretchy=\"false\">\u2016\u0338</mo>", "\\not\\Vert", "fence2");
        assertMathML("<mo lspace=\"0\" rspace=\"0\" stretchy=\"false\">|\u0338</mo>",
            "\\not\\vert", "fence1");
        assertMathML("<mo stretchy=\"false\">_\u0338</mo>", "\\not\\_", "nostretch");
        // As a limit: a negated identifier is a plain script; a negated low line is an
        // operator in a wrapper-like arm, so the fallback, with its one stretchy attribute.
        assertMathML("<munder><mo movablelimits=\"true\">lim</mo><mi>\u221E\u0338</mi></munder>",
            "\\lim_{\\not\\infty}", "negated identifier limit");
        String fallback = assertMathML("<msub><mo>lim</mo><mo stretchy=\"false\">_\u0338</mo>"
            + "</msub>", "\\lim_{\\not\\_}", "negated low line limit");
        assertEquals(1, occurrences(fallback, "stretchy="), fallback);
    }

    // ------------------------------------------------------------------
    // What must not change
    // ------------------------------------------------------------------

    @Test
    void aDigitOutsideTheTableIsWrittenExactlyAsBefore() {
        // The control the plan names: U+0661 ARABIC-INDIC DIGIT ONE is an ordinary atom and no
        // row of the table. GREEN on 15b445a2 as well; RED if the digits were chosen by
        // Character.isDigit or by Unicode category.
        String arabicIndicOne = Character.toString(0x0661);
        assertMathML("<mo>" + arabicIndicOne + "</mo>", arabicIndicOne, "U+0661 alone");
        assertMathML("<mrow><mi>x</mi><mo>" + arabicIndicOne + "</mo><mi>y</mi></mrow>",
            "x" + arabicIndicOne + "y", "U+0661 in a row");
        assertMathML("<munder accentunder=\"false\"><mo movablelimits=\"true\">lim</mo>"
            + "<mo stretchy=\"false\">" + arabicIndicOne + "</mo></munder>",
            "\\lim_{" + arabicIndicOne + "}", "U+0661 as a limit");
        assertEquals(MathMLToken.MO, MathMLToken.of(MathNode.Atom.ord(0x0661)));
        // The ten sans-serif bold digits lie between two digit rows of the table and are not
        // rows: a range from U+1D7CE to U+1D7FF would have taken them.
        for (int cp = 0x1D7EC; cp <= 0x1D7F5; cp++) {
            assertEquals(MathMLToken.MO, MathMLToken.of(MathNode.Atom.ord(cp)),
                "U+" + Integer.toHexString(cp));
        }
        String sansBoldZero = Character.toString(0x1D7EC);
        assertMathML("<mo>" + sansBoldZero + "</mo>", sansBoldZero, "U+1D7EC alone");
        // The neighbours of each digit range, and of the ASCII digits.
        for (int cp : new int[] {0x1D7CD, 0x0660, 0x0669, 0x00B2, 0x2460}) {
            assertEquals(MathMLToken.MO, MathMLToken.of(MathNode.Atom.ord(cp)),
                "U+" + Integer.toHexString(cp));
        }
        // What was right before stays: ASCII digits, letters, the upright letters.
        assertMathML("<mrow><mn>1</mn><mi>x</mi><mi mathvariant=\"normal\">\u0393</mi></mrow>",
            "1x\\Gamma", "digit, letter, upright Greek");
    }

    @Test
    void theKeptRowsAreWrittenExactlyAsBefore() {
        // GREEN on 15b445a2 as well: the 20 rows the table keeps, each a bare <mo> with its
        // text escaped as before.
        for (Row row : KEPT) {
            String ch = switch (row.first()) {
                case '&' -> "&amp;";
                case '"' -> "&quot;";
                default -> Character.toString(row.first());
            };
            String where = "kept row " + row.number() + " [" + row.latex() + "]";
            if (row.number() == 66) {
                // The apostrophe after a nucleus is a superscript prime.
                assertMathML("<msup><mi>x</mi><mo>" + ch + "</mo></msup>", row.latex(), where);
            } else {
                assertMathML("<mo>" + ch + "</mo>", row.latex(), where);
            }
            assertEquals(MathMLToken.MO, MathMLToken.of(MathNode.Atom.ord(row.first())), where);
        }
    }

    @Test
    void theExcludedRowsAreWrittenExactlyAsBefore() {
        // GREEN on 15b445a2 as well. All 77 excluded code points keep the plain operator
        // element at the predicate, and a sample is serialized: the colon (row 61), a pasted
        // sum and integral, a pasted minus sign, two pasted overstrike bases and a pasted
        // top parenthesis.
        for (int cp : EXCLUDED) {
            assertEquals(MathMLToken.MO, MathMLToken.of(MathNode.Atom.ord(cp)),
                "U+" + Integer.toHexString(cp));
        }
        assertMathML("<mo>:</mo>", ":", "row 61");
        assertMathML("<mrow><mi>a</mi><mo>:</mo><mi>b</mi></mrow>", "a:b", "row 61 in a row");
        for (int cp : new int[] {0x2211, 0x222B, 0x2212, 0x2266, 0x2AC5, 0x23DC}) {
            String ch = Character.toString(cp);
            assertMathML("<mo>" + ch + "</mo>", ch, "pasted U+" + Integer.toHexString(cp));
        }
    }

    // ------------------------------------------------------------------
    // The work budget prices the token it will write
    // ------------------------------------------------------------------

    @Test
    void theBudgetPricesTheAttributesAtTheirExactLength() {
        // An ordinary symbol was priced 9 (<mo></mo>) plus its text. The attributes add 17
        // (stretchy="false"), 22 (lspace="0" rspace="0") or 39 (both), so one atom of one
        // UTF-16 unit costs 27, 32 or 49, and n of them in a row cost 64 (document) + 13
        // (<mrow>) + n times that. The most that fit under 2,000,000:
        //   +17: 74,071 (1,999,994); one more is 2,000,021
        //   +22: 62,497 (1,999,981); one more is 2,000,013
        //   +39: 40,814 (1,999,963); one more is 2,000,012
        // RED on 15b445a2, which priced each atom 10 and admitted every one of these. Copying
        // stays near 6M of 16M and visits under 75k of 100k, so only the markup limit is met.
        assertBoundary(0x005F, 17, 74_071); // nostretch, row 47
        assertBoundary(0x2016, 17, 74_071); // fence2, rows 49 and 50
        assertBoundary(0x0025, 22, 62_497); // zero, rows 45 and 56
        assertBoundary(0x2202, 22, 62_497); // zero, row 2
        assertBoundary(0x007C, 39, 40_814); // fence1, rows 51 and 65
    }

    @Test
    void aLimitWhoseMarkupDidNotChangeCostsItsAttributeAllTheSame() {
        // \limsup_{\_} is written as before this slice: the limit writer always gave its low
        // line stretchy="false". Its price rose by the 17 of that attribute, because the token
        // now carries it and a leaf is priced by its own tags, while the flat 256 of the script
        // node stays. So a row of these is refused a little earlier than before, with the same
        // markup. That is accepted (review of slice A3): the budget may be too careful, never too
        // generous. One costs 256 + 51 (name of 7 characters) + 27 = 334, before it was 317:
        // 5,987 fit now (1,999,735), one more is 2,000,069; before, 6,308 fitted.
        MathNode one = new MathNode.SupSub(new MathNode.OperatorName("lim sup", true),
            null, MathNode.Atom.ord(0x005F));
        RenderWorkBudget.checkMathML(new MathNode.MathList(Collections.nCopies(5_987, one)));
        MathNode over = new MathNode.MathList(Collections.nCopies(5_988, one));
        String message = assertThrows(MathSyntaxException.class,
            () -> RenderWorkBudget.checkMathML(over)).getMessage();
        assertTrue(message.contains("MathML markup"), message);
    }

    @Test
    void thePriceOfEveryTokenIsTheLengthOfItsTags() {
        // The budget charges MathMLToken.tagLength() plus the escaped text, and the serializer
        // writes MathMLToken.open() and close(): hold the three to this test's own literals,
        // for every changed code point.
        for (Case c : cases(CHANGED)) {
            MathMLToken got = MathMLToken.of(MathNode.Atom.ord(c.codePoint()));
            String ch = Character.toString(c.codePoint());
            String expected = token(c.row().rule(), c.codePoint());
            assertEquals(expected, got.open() + ch + got.close(), c.where());
            assertEquals(expected.length() - ch.length(), got.tagLength(), c.where());
            assertEquals(expected.startsWith("<mo"), got.isOperator(), c.where());
            assertEquals(expected.contains("stretchy="), got.hasStretchy(), c.where());
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /// What a rule writes for a character: the meaning of the table's rule names.
    private static String token(Rule rule, int codePoint) {
        String ch = Character.toString(codePoint);
        return switch (rule) {
            case MI -> "<mi>" + ch + "</mi>";
            case MN -> "<mn>" + ch + "</mn>";
            case ZERO -> "<mo lspace=\"0\" rspace=\"0\">" + ch + "</mo>";
            case FENCE2, NOSTRETCH -> "<mo stretchy=\"false\">" + ch + "</mo>";
            case FENCE1 -> "<mo lspace=\"0\" rspace=\"0\" stretchy=\"false\">" + ch + "</mo>";
            case KEEP -> "<mo>" + ch + "</mo>";
        };
    }

    /// An operator-element row as the lone limit of an operator name: stretchy="false" once.
    private static String limitToken(Rule rule, int codePoint) {
        return rule == ZERO
            ? "<mo lspace=\"0\" rspace=\"0\" stretchy=\"false\">" + Character.toString(codePoint)
                + "</mo>"
            : token(rule, codePoint);
    }

    /// The markup of one input standing alone.
    private static String body(Case c) {
        String token = token(c.row().rule(), c.codePoint());
        return c.row().number() == REFERENCE_ROW ? "<mrow>" + token + token + "</mrow>" : token;
    }

    private static List<Case> cases(List<Row> rows) {
        List<Case> cases = new ArrayList<>();
        for (Row row : rows) {
            if (row.first() == row.last()) {
                cases.add(new Case(row, row.latex(), row.first()));
            } else {
                for (int digit = 0; digit <= row.last() - row.first(); digit++) {
                    cases.add(new Case(row, withDigit(row.latex(), digit),
                        row.first() + digit));
                }
            }
        }
        return cases;
    }

    /// The input of one digit of a digit row. Not String.format: its %d writes the digits of the
    /// machine's locale, and with other digits than ASCII the font command would leave them alone.
    private static String withDigit(String latex, int digit) {
        return latex.replace("%d", Integer.toString(digit));
    }

    private static long count(Rule rule) {
        return CHANGED.stream().filter(row -> row.rule() == rule).count();
    }

    private static void assertBoundary(int codePoint, int attributes, int fits) {
        long each = 9 + attributes + 1;
        // The constants are this test's own arithmetic; hold them to the boundary.
        assertTrue(77L + each * fits <= 2_000_000L && 77L + each * (fits + 1) > 2_000_000L,
            "U+" + Integer.toHexString(codePoint));
        MathNode atom = MathNode.Atom.ord(codePoint);
        RenderWorkBudget.checkMathML(new MathNode.MathList(Collections.nCopies(fits, atom)));
        MathNode over = new MathNode.MathList(Collections.nCopies(fits + 1, atom));
        String message = assertThrows(MathSyntaxException.class,
            () -> RenderWorkBudget.checkMathML(over)).getMessage();
        assertTrue(message.contains("MathML markup"),
            "U+" + Integer.toHexString(codePoint) + ": " + message);
    }

    /// The whole document, so an extra or missing attribute reds, and a well-formedness parse,
    /// so a duplicated attribute reds too. Returns the document.
    private static String assertMathML(String expectedBody, String latex, String where) {
        String mml = LatteX.toMathML(latex);
        assertEquals(M + expectedBody + E, mml, where + " [" + latex + "]");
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

    private static int occurrences(String hay, String needle) {
        int n = 0;
        for (int i = hay.indexOf(needle); i >= 0; i = hay.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }
}
