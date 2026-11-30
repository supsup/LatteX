package com.lattex.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/// MathML for a named operator (audit cb3b4518 F9, the operator-name part). A function name
/// that takes no limits is an identifier, `<mi>sin</mi>`, not `<mo>sin</mo>`; a limit-taking
/// name stays an operator. The expected names are typed here rather than read from the
/// Symbols table, so a table edit cannot move the oracle along with it.
class MathMLOperatorNameTest {

    @Test
    void aFunctionNameWithoutLimitsIsAnIdentifier() {
        // RED on 7e88a0f9: every one of these emitted <mo>NAME</mo>.
        for (String name : List.of("sin", "cos", "tan", "cot", "sec", "csc", "sinh", "cosh",
                "tanh", "coth", "arcsin", "arccos", "arctan", "log", "ln", "lg", "exp")) {
            String mml = LatteX.toMathML("\\" + name + " x");
            assertTrue(mml.contains("<mi>" + name + "</mi>"), name + ": " + mml);
            assertFalse(mml.contains("<mo>" + name + "</mo>"), name + ": " + mml);
        }
    }

    @Test
    void aUserOperatorNameWithoutLimitsIsAnIdentifier() {
        // \operatorname{...} without the star takes no limits. RED on 7e88a0f9: <mo>rank</mo>.
        String mml = LatteX.toMathML("\\operatorname{rank} A");
        assertTrue(mml.contains("<mi>rank</mi>"), mml);
        assertFalse(mml.contains("<mo>rank</mo>"), mml);
    }

    @Test
    void aOneLetterOperatorNameStaysUpright() {
        // A one-character <mi> is italic by default, and the SVG draws an operator name
        // upright, so the identifier says mathvariant="normal". RED on 7e88a0f9: <mo>d</mo>.
        String mml = LatteX.toMathML("\\operatorname{d} x");
        assertTrue(mml.contains("<mi mathvariant=\"normal\">d</mi>"), mml);
        assertFalse(mml.contains("<mi>d</mi>"), mml);
        assertFalse(mml.contains("<mo>d</mo>"), mml);
    }

    @Test
    void aLimitTakingNameStaysAnOperator() {
        // GREEN on 7e88a0f9 as well: a guard that F9 moves only the names without limits.
        // deg, dim, ker, hom and arg are left out on purpose: whether they take limits is the
        // open table half of F4, and this test must not pin either answer to it.
        for (String name : List.of("lim", "max", "min", "sup", "inf", "det", "gcd", "Pr")) {
            String mml = LatteX.toMathML("\\" + name + " x");
            assertTrue(mml.contains("<mo>" + name + "</mo>"), name + ": " + mml);
            assertFalse(mml.contains("<mi>" + name + "</mi>"), name + ": " + mml);
        }
        String star = LatteX.toMathML("\\operatorname*{argmax} f");
        assertTrue(star.contains("<mo>argmax</mo>"), star);
    }

    @Test
    void scriptsOnANameWithoutLimitsStayBeside() {
        // A name without limits keeps msub/msup in every style. RED on 7e88a0f9 by the token
        // alone (<msup><mo>sin</mo>...); the script elements themselves are unchanged.
        String sinSquared = LatteX.toMathML("\\sin^2 x");
        assertTrue(sinSquared.contains("<msup><mi>sin</mi><mn>2</mn></msup>"), sinSquared);
        String logBase = LatteX.toMathML("\\log_2 x");
        assertTrue(logBase.contains("<msub><mi>log</mi><mn>2</mn></msub>"), logBase);
        String userName = LatteX.toMathML("\\operatorname{foo}_y x");
        assertTrue(userName.contains("<msub><mi>foo</mi><mi>y</mi></msub>"), userName);
        for (String mml : List.of(sinSquared, logBase, userName)) {
            assertFalse(mml.contains("<munder") || mml.contains("<mover"), mml);
            assertFalse(mml.contains("movablelimits"), mml);
        }
    }
}
