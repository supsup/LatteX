package com.lattex.parse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link SubstituteExpansion} — the one-variable numeric-substitution
 * pass. Same load-bearing oracle {@link SumExpansionTest} uses: a substitution is
 * STRUCTURALLY IDENTICAL to the parse of the hand-written substituted form (records'
 * {@code equals}), so the pre-rendered payload is byte-identical to typing it out.
 * Plus the fail-INERT battery, which is where this pass differs most from unfold: it
 * has to decide WHICH variable, and refuse when the answer is not unique.
 */
class SubstituteExpansionTest {

    @Test
    void substitutesEveryOccurrence_structurallyIdenticalToHandWritten() {
        Optional<SubstituteExpansion.Result> r = expand("x^2 + 2x + 1", 3);
        assertTrue(r.isPresent(), "x^2 + 2x + 1 with a single variable should substitute");
        assertEquals('x', r.get().variableCodePoint());
        assertEquals(2, r.get().occurrences(), "two x's: the squared one and the 2x");
        // Note the \cdot: 2x is an implicit PRODUCT, so substituting 3 must not produce
        // the digit string 23. See juxtaposedDigitsBecomeAnExplicitProduct below.
        assertEquals(parse("3^2 + 2 \\cdot 3 + 1"), r.get().substituted(),
            "the substituted tree equals the parse of the hand-written form");
    }

    @Test
    void juxtaposedDigitsBecomeAnExplicitProduct() {
        // Implicit multiplication is written by ADJACENCY, but adjacency between DIGITS is
        // positional notation. Without the guard, 2x with x=3 renders "23" -- not a glitch
        // but a different, false number, under a directive that looks like it worked.
        assertEquals(parse("2 \\cdot 3"), expand("2x", 3).get().substituted());
        assertEquals(parse("2 \\cdot 10"), expand("2x", 10).get().substituted());
        // ... and ONLY at a substitution boundary: digits already adjacent in the source
        // are one literal and must stay one.
        assertEquals(parse("12 + 3"), expand("12 + x", 3).get().substituted());
    }

    @Test
    void multiDigitAndNegativeTargetsSpliceAsDigitAtoms() {
        assertEquals(parse("10 + 10"), expand("x + x", 10).get().substituted());
        assertEquals(parse("-12"), expand("x", -12).get().substituted());
    }

    @Test
    void substitutesInsideFractionRadicalSupSubAndFences() {
        assertEquals(parse("\\frac{2}{2}"), expand("\\frac{x}{x}", 2).get().substituted());
        assertEquals(parse("\\sqrt{5}"), expand("\\sqrt{x}", 5).get().substituted());
        assertEquals(parse("(7 + 7)"), expand("(x + x)", 7).get().substituted());
        // t_x holds TWO letters (t and x), so it needs the variable named explicitly.
        assertEquals(parse("t_4"),
            SubstituteExpansion.expand(parse("t_x"), 4, (int) 'x').get().substituted());
    }

    @Test
    void operatorNameLettersAreStructurallyImmune() {
        // The 'i' in \sin is an OperatorName, not an Atom, so it is neither DETECTED as
        // the variable nor REPLACED. \sin(x) therefore has exactly one variable: x.
        Optional<SubstituteExpansion.Result> r = expand("\\sin(x)", 0);
        assertTrue(r.isPresent(), "\\sin(x) has exactly one Atom letter: x");
        assertEquals('x', r.get().variableCodePoint());
        assertEquals(parse("\\sin(0)"), r.get().substituted(),
            "\\sin survives intact — a regex over the raw LaTeX would have corrupted it");
    }

    @Test
    void inertWhenThereIsNoVariable() {
        assertInert("1 + 2", 3);
        assertInert("\\frac{1}{2}", 3);
    }

    @Test
    void inertWhenTheVariableIsAmbiguousAndUnnamed() {
        // Two distinct letters and no fx.substitute-var: refuse rather than pick one.
        assertInert("x + y", 3);
        assertInert("a x^2 + b x + c", 3);
    }

    @Test
    void explicitVariableDisambiguates() {
        Optional<SubstituteExpansion.Result> r =
            SubstituteExpansion.expand(parse("x + y"), 3, (int) 'x');
        assertTrue(r.isPresent(), "an explicit variable resolves the ambiguity");
        assertEquals('x', r.get().variableCodePoint());
        assertEquals(1, r.get().occurrences());
        assertEquals(parse("3 + y"), r.get().substituted(), "only x moves; y is untouched");

        assertEquals(parse("x + 3"),
            SubstituteExpansion.expand(parse("x + y"), 3, (int) 'y').get().substituted());
    }

    @Test
    void inertWhenTheExplicitVariableIsNotInTheBody() {
        // The load-bearing refusal: substituting an absent variable would render a payload
        // IDENTICAL to the source, presenting an author typo as a working effect. A silent
        // no-op is the one outcome worse than an inert directive.
        assertTrue(SubstituteExpansion.expand(parse("x + 1"), 3, (int) 'z').isEmpty(),
            "fx.substitute-var=z on a body with no z must be INERT, not a no-op payload");
    }

    @Test
    void inertOnANodeKindThePassDoesNotTraverse() {
        // A \sum body holds a BigOperator, which AtomSubstitution refuses; the detection
        // walk refuses it identically, so a variable can never hide in an untraversed
        // subtree and come back un-substituted.
        assertInert("\\sum_{i=1}^{3} i", 3);
    }


    @Test
    void aSubstitutedSupSubBaseStillNeedsTheExplicitProduct() {
        // Lattice, lattex/851 (BLOCKING): the juxtaposition guard was ATOM-level, so a
        // compound node whose BASE became digits slipped past it. `2x^2` with x=3 produced a
        // tree byte-identical to the parse of `23^2` -- twenty-three squared, not two times
        // three squared. Silent, meaning-changing, and green under 956 tests because no case
        // put a coefficient in front of a POWERED variable.
        assertEquals(parse("2 \\cdot 3^2"), expand("2x^2", 3).get().substituted(),
            "a coefficient before a powered variable stays a PRODUCT");
        assertNotEquals(parse("23^2"), expand("2x^2", 3).get().substituted(),
            "revert-provable: without boundary facts this equals the parse of 23^2");
    }

    @Test
    void aSourceDigitBaseIsNotABoundaryJustBecauseTheExponentWasSubstituted() {
        // Lattice, lattex/861 finding 1 (BLOCKING): the first fix derived the boundary fact
        // from "did ANY descendant change", so substituting only the EXPONENT falsely marked
        // the SOURCE base digit as substituted. `23^x` with x=2 became `2 \cdot 3^2` -- two
        // times three squared, where the author wrote twenty-three raised to x. The 851 fix
        // and this defect are the same mistake pointing opposite ways: one missed a real
        // boundary, this one invented a boundary that was never there.
        assertEquals(parse("23^2"), expand("23^x", 2).get().substituted(),
            "a literal 23 stays twenty-three when only the exponent is substituted");
        assertNotEquals(parse("2 \\cdot 3^2"), expand("23^x", 2).get().substituted(),
            "revert-provable: deriving the fact from any-descendant-changed splits the 23");
    }

    @Test
    void aNegativeSubstitutionUnderAPowerIsGroupedNotLeftBare() {
        // Lattice, lattex/861 finding 2 (BLOCKING): a negative replacement does not LEAD with
        // a digit, so the seam guard stayed silent and `2x^2` with x=-3 rendered `2-3^2` --
        // read as two MINUS three squared. Two separate meaning changes in one payload: the
        // missing product, and `-3^2` being -(3^2) under ordinary precedence when the
        // substitution means (-3)^2. Grouping fixes both at once, which is why it is the
        // remedy rather than only inserting a dot.
        // The oracle is the \left...\right form, NOT parse("2(-3)^2"), and that difference is
        // the finding rather than a convenience. Plain parens parse to bare OPEN/CLOSE atoms
        // with the exponent hanging off the CLOSING PAREN atom; \left...\right parses to a
        // Fenced node with the exponent on the whole group. The two render alike, but only the
        // second says STRUCTURALLY that the square applies to (-3) — which is the exact
        // semantics this fix exists to preserve, so pinning the weaker shape would pin a
        // picture of the answer. The substituted tree is byte-identical to the \left form, so
        // this is still the suite's structural-identity oracle, aimed at the parse that means
        // what we mean.
        assertEquals(parse("2\\left(-3\\right)^2"), expand("2x^2", -3).get().substituted(),
            "a negative base under a power is fenced, so the square applies to (-3)");
        assertNotEquals(parse("2-3^2"), expand("2x^2", -3).get().substituted(),
            "revert-provable: ungrouped, this reads as a subtraction");
    }

    @Test
    void aNegativeSubstitutionWithNoPowerNeedsNoGrouping() {
        // The CONTROL for the test above, and the reason the grouping is scoped to a SupSub
        // base rather than applied to every negative: with no exponent there is no precedence
        // to protect, so parenthesising would be noise. Narrow the remedy to the case that
        // needs it or the fix becomes its own defect.
        assertEquals(parse("2 \\cdot -3"), expand("2x", -3).get().substituted(),
            "no power, no precedence hazard: the product guard alone is enough");
    }

    @Test
    void aNegativeSubstitutionUnderASUBSCRIPTStillNeedsTheProductMarker() {
        // Lattice, lattex/863 (BLOCKING). `2x_2` with x=-3 rendered `2-3_2` — a SUBTRACTION
        // where a product was meant.
        //
        // The bug lived in my own comment as much as my code. I wrote that "a subscript
        // carries no precedence hazard", and scoped the remedy to `sup != null` on the
        // strength of it. That sentence is TRUE and IRRELEVANT: there is no precedence
        // hazard INSIDE the SupSub — `-3_2` really is negative-three-sub-two — but the
        // hazard is the juxtaposition OUTSIDE it, where the coefficient `2` now abuts a
        // leading minus. Reasoning about the subtree, I never looked at the seam.
        //
        // Note what the control above could not catch: `2x` and `2x_2` differ only in
        // whether the substituted atom is bare or wears a subscript, and only the bare form
        // was tested. A control that stops one structural step short of the defect passes
        // for the same reason the defect survives.
        // The remedy is a FENCE rather than an inserted product, and the reason is the
        // second hazard: `-3_2` and `(-3)_2` are not the same value. A subscript on a
        // numeral commonly denotes a RADIX, so `-3_2` binds the subscript to the 3 and
        // negates the result, while the substitution means the whole -3 carries it. They
        // render identically. A `\cdot` would fix the subtraction reading and leave that
        // one standing — I tried exactly that first, and the tree it produced disagreed
        // with the parse of its own rendering, which is what surfaced the radix reading.
        assertEquals(parse("2\\left(-3\\right)_2"), expand("2x_2", -3).get().substituted(),
            "a newly negative SUBSCRIPTED base is fenced: product preserved, radix unambiguous");
        assertNotEquals(parse("2-3_2"), expand("2x_2", -3).get().substituted(),
            "revert-provable: ungrouped, `2-3_2` reads as a subtraction");
    }

    @Test
    void aPositiveSubstitutionUnderASubscriptKeepsItsDigitSeamGuard() {
        // The POSITIVE CONTROL for the test above, and it is the one that proves the new
        // arm is about the MINUS rather than about subscripts in general: the digit-leading
        // seam was already handled here and must stay handled.
        assertEquals(parse("2 \\cdot 3_2"), expand("2x_2", 3).get().substituted(),
            "a digit-leading subscripted base was already a product and stays one");
    }

    @Test
    void boundaryFactsTravelOnlyWhereGroupingIsInvisible() {
        // The fix carries boundary facts out of the transform rather than wrapping every
        // nested node in \cdot. Fences, fractions and radicals already DRAW a boundary, so a
        // digit inside them cannot be misread as positional notation with an outside sibling
        // -- inserting a dot there would be noise. A SupSub base has no such boundary: 3^2
        // sits on the baseline exactly where a digit would.
        assertEquals(parse("2(3)"), expand("2(x)", 3).get().substituted(),
            "parenthesised: visible grouping, no dot added");
        assertEquals(parse("2\\frac{3}{4}"), expand("2\\frac{x}{4}", 3).get().substituted(),
            "fraction: visible grouping, no dot added");
        assertEquals(parse("2\\sqrt{3}"), expand("2\\sqrt{x}", 3).get().substituted(),
            "radical: visible grouping, no dot added");
    }

    @Test
    void aSupSubWithNoScriptsStillTrailsIntoAFollowingDigit() {
        // The trailing edge only concatenates when nothing is raised after it. With a sup
        // present the last glyph is lifted off the baseline and cannot run into a digit.
        assertEquals(parse("3 \\cdot 2"), expand("x2", 3).get().substituted(),
            "substituted digit followed by a source digit still needs the product");
    }

    @Test
    void aNegativeSubstitutionAfterANONDIGITOperandStillNeedsTheProduct() {
        // Lattice, lattex/883 finding 1 (BLOCKING). The seam guard fired on endsWithDigit()
        // alone, so a negative value was guarded after `2` and unguarded after everything
        // else: `ax` with x=-3 produced atoms structurally identical to the parse of `a-3`.
        // The source adjacency means multiplication; the payload showed subtraction.
        //
        // The existing `2x` control could not expose this precisely BECAUSE its neighbour is
        // a digit — it takes the endsWithDigit branch and inserts the product for the wrong
        // reason. A control whose subject reaches the right answer down the wrong path is
        // worse than no control: it reports the guard working when the guard is not involved.
        assertEquals(parse("a \\cdot -3"), sub("ax", -3, 'x'),
            "a negative after a VARIABLE is still a product, not a subtraction");
        assertEquals(parse("(a) \\cdot -3"), sub("(a)x", -3, 'x'),
            "...and after a fenced operand");
        assertNotEquals(parse("a-3"), sub("ax", -3, 'x'),
            "revert-provable: unguarded this equals the parse of `a-3`");
    }

    @Test
    void theProductIsNOTInsertedAfterAnOperatorOrAtTheStart() {
        // THE OVER-APPLICATION CONTROL, and the reason the guard tests the math CLASS of the
        // left neighbour rather than merely "is something there". After a BIN or REL the minus
        // is a SIGN, not a seam, and `1 + \cdot -3` is not mathematics. Widening a remedy past
        // its hazard is how the previous fix in this file became the next bug.
        assertEquals(parse("1+-3"), sub("1+x", -3, 'x'), "after `+` the minus is a sign");
        assertEquals(parse("-3"), sub("x", -3, 'x'), "at the start there is no seam at all");
    }

    @Test
    void colourIsPaintAndDoesNotHideASeam() {
        // Lattice, lattex/883 finding 2 (BLOCKING). Colored sat with Fenced/Fraction/Radical
        // in the "draws its own boundary" arm. It draws no boundary — \textcolor{red}{2} puts
        // a 2 on the baseline exactly where any 2 would be — so the 851 digit-string defect
        // reappeared behind a colour, and a coloured negative base earned neither seam nor
        // fence.
        assertEquals(parse("\\textcolor{red}{2} \\cdot 3"), sub("\\textcolor{red}{2}x", 3, 'x'),
            "a coloured digit is still a digit at the seam");
        assertNotEquals(parse("\\textcolor{red}{2}3"), sub("\\textcolor{red}{2}x", 3, 'x'),
            "revert-provable: untreated this is the digit string 23, wearing a colour");
        assertEquals(parse("2 \\cdot \\textcolor{red}{3}^2"), sub("2\\textcolor{red}{x}^2", 3, 'x'),
            "a coloured substituted base exports its digit seam");
    }

    @Test
    void aColouredNegativeBaseUnderAPowerIsFencedLikeAnUncolouredOne() {
        // The wrapper half of the 861/863 fence. Same expression, same value, one \textcolor
        // apart — and before this fix the coloured form silently produced `2-3^2` while the
        // bare form produced `2(-3)^2`. THE PAIR IS THE POINT: neither assertion alone shows
        // that colour was the variable, which is what Lattice asked the control to prove.
        assertEquals(sub("2x^2", -3, 'x'), stripColour(sub("2\\textcolor{red}{x}^2", -3, 'x')),
            "with the colour removed, the coloured result is the uncoloured result");
        assertNotEquals(parse("2-3^2"), sub("2\\textcolor{red}{x}^2", -3, 'x'),
            "revert-provable: untreated the coloured form is a subtraction");
    }

    @Test
    void aChangeAWAYFromTheEdgeIsNotAnEdgeBoundary() {
        // Lattice, lattex/887 finding 1 (BLOCKING). Provenance was derived from `substituted`
        // — "did ANY descendant change" — which is a different question from "did the EDGE
        // glyph change". Substituting x=4 in 2\textcolor{red}{3+x} leaves the leading glyph as
        // the SOURCE digit 3, yet the coarse test reported a substituted leading digit and
        // inserted a product before the wrapper.
        //
        // THIS IS THE 861 DEFECT, REPRODUCED BY ME. The SupSub arm was corrected for exactly
        // this ("a boundary invented where none exists changes meaning as surely as a boundary
        // missed") and I copied the neighbouring MathList arm's older shape into the new
        // Colored one. The fix is now uniform across all three wrappers rather than per-arm.
        assertEquals(parse("2\\textcolor{red}{3+4}"), sub("2\\textcolor{red}{3+x}", 4, 'x'),
            "a change away from the leading edge invents no boundary");
        assertEquals(parse("2\\textcolor{red}{3+4}"), sub("2\\textcolor{red}{3+x}", 4, 'x'),
            "...and the leading 3 stays a source digit, so no product is inserted");
        assertNotEquals(parse("2 \\cdot \\textcolor{red}{3+4}"), sub("2\\textcolor{red}{3+x}", 4, 'x'),
            "revert-provable: subtree-wide provenance inserts a spurious product here");
    }

    @Test
    void aTransparentWrapperEndingInANOPERATORIsNotAMultiplicand() {
        // Lattice, lattex/887 finding 2 (BLOCKING). endsWithMultiplicand tested for a bare
        // Atom, so every Colored/MathList tail counted as an operand — and those wrappers are
        // transparent, so they can end in an operator. \textcolor{red}{+} followed by a
        // substituted -3 produced `+ \cdot -3`.
        //
        // MY OWN ASYMMETRY: I had just made Colored see-through for the LEADING edge (does it
        // start with a digit or a minus) and left it opaque for the TRAILING math class.
        // Transparency is a property of the wrapper, not of the direction you look through it.
        assertEquals(parse("\\textcolor{red}{+}-3"), sub("\\textcolor{red}{+}x", -3, 'x'),
            "a coloured operator is still an operator: the minus is a sign, not a seam");
        assertNotEquals(parse("\\textcolor{red}{+} \\cdot -3"), sub("\\textcolor{red}{+}x", -3, 'x'),
            "revert-provable: an opaque tail test yields the nonsensical `+ \\cdot -3`");
    }

    // ---- a negative value after a COMPOUND operand (plan 9feedb16) ----------
    //
    // Each pair is the same formula with -3 and with 3. The negative half fails when the node
    // kind stops being an operand. The positive half has a DIGIT at the inner edge, so it fails
    // when the digit question starts to look inside that kind, and when `value < 0` is lost: a
    // visible boundary keeps two digits apart without a dot.

    @Test
    void aNegativeAfterARadicalKeepsTheProduct() {
        // Red when the Radical arm of isPlain says no.
        assertKind(MathNode.Radical.class, "\\sqrt{2}");
        assertEquals(parse("\\sqrt{2} \\cdot -3"), sub("\\sqrt{2}x", -3, 'x'));
        assertNotEquals(parse("\\sqrt{2}-3"), sub("\\sqrt{2}x", -3, 'x'),
            "revert-provable: unguarded this is a subtraction");
        assertEquals(parse("\\sqrt{2}3"), sub("\\sqrt{2}x", 3, 'x'), "positive: no dot");
    }

    @Test
    void aNegativeAfterAFractionKeepsTheProduct() {
        // Red when the Fraction arm of isPlain says no.
        assertKind(MathNode.Fraction.class, "\\frac{1}{2}");
        assertEquals(parse("\\frac{1}{2} \\cdot -3"), sub("\\frac{1}{2}x", -3, 'x'));
        assertNotEquals(parse("\\frac{1}{2}-3"), sub("\\frac{1}{2}x", -3, 'x'),
            "revert-provable: unguarded this is a subtraction");
        assertEquals(parse("\\frac{1}{2}3"), sub("\\frac{1}{2}x", 3, 'x'), "positive: no dot");
    }

    @Test
    void aNegativeAfterALeftRightFenceKeepsTheProduct() {
        // Red when the Fenced arm of isPlain says no. The kind matters:
        // `(a)` is three atoms, whose `)` was guarded before; only \left..\right is a Fenced.
        assertKind(MathNode.Fenced.class, "\\left(a\\right)");
        assertKind(MathNode.MathList.class, "(a)");
        assertEquals(parse("\\left(a\\right) \\cdot -3"), sub("\\left(a\\right)x", -3, 'x'));
        assertNotEquals(parse("\\left(a\\right)-3"), sub("\\left(a\\right)x", -3, 'x'),
            "revert-provable: unguarded this is a subtraction");
        assertEquals(parse("\\left(2\\right)3"), sub("\\left(2\\right)x", 3, 'x'),
            "positive: no dot");
        assertNoDot("\\left|a\\right|");
        assertNoDot("\\left[a\\right]");
        assertNoDot("\\left\\{a\\right\\}");
        assertNoDot("\\left\\langle a\\right\\rangle");
        assertNoDot("\\left\\lfloor a\\right\\rfloor");
        assertNoDot("\\left\\lceil a\\right\\rceil");
        assertNoDot("\\left\\|a\\right\\|");
    }

    @Test
    void aNegativeAfterABoxKeepsTheProduct() {
        // Red when the Boxed arm of isPlain says no.
        assertKind(MathNode.Boxed.class, "\\boxed{a}");
        assertEquals(parse("\\boxed{a} \\cdot -3"), sub("\\boxed{a}x", -3, 'x'));
        assertNotEquals(parse("\\boxed{a}-3"), sub("\\boxed{a}x", -3, 'x'),
            "revert-provable: unguarded this is a subtraction");
        assertEquals(parse("\\boxed{2}3"), sub("\\boxed{2}x", 3, 'x'), "positive: no dot");
    }

    @Test
    void aNegativeAfterAColouredCompoundKeepsTheProduct() {
        // Red when the Colored arm of isPlain says no.
        MathNode left = parse("\\textcolor{red}{\\sqrt{2}}");
        assertEquals(MathNode.Radical.class,
            assertInstanceOf(MathNode.Colored.class, left).body().getClass());
        assertEquals(parse("\\textcolor{red}{\\sqrt{2}} \\cdot -3"),
            sub("\\textcolor{red}{\\sqrt{2}}x", -3, 'x'));
        assertNotEquals(parse("\\textcolor{red}{\\sqrt{2}}-3"),
            sub("\\textcolor{red}{\\sqrt{2}}x", -3, 'x'),
            "revert-provable: unguarded this is a subtraction");
        assertEquals(parse("\\textcolor{red}{\\sqrt{2}}3"),
            sub("\\textcolor{red}{\\sqrt{2}}x", 3, 'x'), "positive: no dot");
        assertProduct("\\textcolor{red}{a\\sqrt{2}}", -3); // every item of the list is plain
    }

    @Test
    void aNegativeAfterAScriptedBaseKeepsTheProduct() {
        // Red when the SupSub arm of isPlain says no.
        assertKind(MathNode.SupSub.class, "a^2");
        assertEquals(parse("a^2 \\cdot -3"), sub("a^2x", -3, 'x'));
        assertNotEquals(parse("a^2-3"), sub("a^2x", -3, 'x'),
            "revert-provable: unguarded this is a subtraction");
        assertEquals(parse("2^{2}3"), sub("2^2x", 3, 'x'), "positive: no dot");
        assertProduct("2^2", -3);
        assertProduct("a_1^2", -3);
        assertProduct("a_1", -3);
        assertNoDot("(a+b)_2");
        assertNoDot("(a+b)^2");
        assertProduct("\\left(a\\right)^2", -3);
    }

    @Test
    void aCompoundThatLeadsWithASubstitutedMinusAsksTheSameQuestion() {
        // Red when the leadsWithSubstitutedMinus arm of replaceList asks endsWithDigit instead.
        assertEquals(parse("\\sqrt{2} \\cdot \\textcolor{red}{-3}"),
            sub("\\sqrt{2}\\textcolor{red}{x}", -3, 'x'));
        assertEquals(parse("a^2 \\cdot \\textcolor{red}{-3}"),
            sub("a^2\\textcolor{red}{x}", -3, 'x'));
        assertEquals(parse("\\sqrt{2}\\textcolor{red}{3}"),
            sub("\\sqrt{2}\\textcolor{red}{x}", 3, 'x'), "positive: no dot");
        assertEquals(parse("1+\\textcolor{red}{-3}"), sub("1+\\textcolor{red}{x}", -3, 'x'),
            "after an operator the coloured minus is a sign too");
    }

    @Test
    void noProductAfterAFunctionName() {
        // Red when OperatorName is an operand in isPlain.
        assertKind(MathNode.OperatorName.class, "\\sin");
        assertEquals(parse("\\sin-3"), sub("\\sin x", -3, 'x'), "an application, not a product");
        assertEquals(parse("\\sin^2-3"), sub("\\sin^2x", -3, 'x'), "...with a script too");
        assertEquals(parse("a\\bmod-3"), sub("a\\bmod x", -3, 'x'), "\\bmod is an operator");
    }

    @Test
    void aDerivativeStaysAsOnMain() {
        // Red when a differential letter, upright text, a function name or a space is plain.
        assertAsOnMain("\\frac{d}{dt}x", "\\frac{d}{dt}-3");
        assertAsOnMain("\\frac{\\partial^2}{\\partial t^2}x", "\\frac{\\partial^2}{\\partial t^2}-3");
        assertAsOnMain("\\frac{\\mathrm{d}}{\\mathrm{d}t}x", "\\frac{\\mathrm{d}}{\\mathrm{d}t}-3");
        assertAsOnMain("\\frac{\\delta}{\\delta\\phi}x", "\\frac{\\delta}{\\delta\\phi}-3");
        assertAsOnMain("\\frac{D}{Dt}x", "\\frac{D}{Dt}-3");
        assertAsOnMain("\\frac{\\mathrm{d}}{\\mathrm{d}x}x", "\\frac{\\mathrm{d}}{\\mathrm{d}-3}-3");
        assertAsOnMain("\\frac{d}{d\\ln x}x", "\\frac{d}{d\\ln-3}-3");
        assertAsOnMain("\\frac{d}{d\\log_{10}x}x", "\\frac{d}{d\\log_{10}-3}-3");
        assertAsOnMain("\\frac{d}{d\\sin^2x}x", "\\frac{d}{d\\sin^2-3}-3");
        assertAsOnMain("\\frac{d}{d\\,x}x", "\\frac{d}{d\\,-3}-3");
        assertAsOnMain("\\frac{d}{dx}x", "\\frac{d}{d \\cdot -3}-3");
        assertNoDot("\\frac{dy}{dt}");
        assertNoDot("\\frac{d}{2}");
        assertNoDot("\\frac{d}{2a}");
        assertNoDot("\\frac{\\mathrm{e}}{\\mathrm{e}+1}");
        assertProduct("\\frac{a}{a+b}", -3);
    }

    @Test
    void aFractionWithADifferentialStaysAsOnMain() {
        // d/(d+1) is a number, but its parts do not show it: in doubt no dot, as on main.
        assertNoDot("\\frac{d}{d+1}");
        assertNoDot("\\frac{d}{d-1}");
        assertNoDot("\\frac{d}{dt+1}");
        assertNoDot("\\frac{d}{d(t)+1}");
        assertNoDot("\\frac{d^2}{d+1}");
        assertNoDot("\\frac{D}{D+a}");
        assertNoDot("\\frac{\\delta}{\\delta-1}");
        assertNoDot("\\frac{d}{d/2}");
        assertNoDot("\\frac{d}{d!}");
        // Here x stands in the denominator too, and the pass puts its dot there.
        assertAsOnMain("\\frac{d}{dx+1}x", "\\frac{d}{d \\cdot -3+1}-3");
        assertNoDot("\\frac{d}{d(t)^2+1}");
        assertAsOnMain("\\frac{d}{d(t+1)}x", "\\frac{d}{d(t+1)}-3");
        assertAsOnMain("\\frac{d}{d\\,t}x", "\\frac{d}{d\\,t}-3");
        assertAsOnMain("\\frac{d}{d(t-a)^2}x", "\\frac{d}{d(t-a)^2}-3");
        assertAsOnMain("\\frac{d}{d|t-a|}x", "\\frac{d}{d|t-a|}-3");
        assertAsOnMain("\\frac{\\partial}{\\partial\\|v-w\\|}x", "\\frac{\\partial}{\\partial\\|v-w\\|}-3");
        assertAsOnMain("\\frac{d}{d\\bigl(t+1\\bigr)}x", "\\frac{d}{d\\bigl(t+1\\bigr)}-3");
        assertAsOnMain("\\frac{d}{d\\left(t+1\\right)}x", "\\frac{d}{d\\left(t+1\\right)}-3");
        assertAsOnMain("\\frac{d}{d|t|}x", "\\frac{d}{d|t|}-3");
        assertAsOnMain("\\frac{d}{dt_1}x", "\\frac{d}{dt_1}-3");
        assertAsOnMain("\\frac{d}{d\\sqrt{t}}x", "\\frac{d}{d\\sqrt{t}}-3");
        assertAsOnMain("\\frac{\\partial^2}{\\partial t^2}x", "\\frac{\\partial^2}{\\partial t^2}-3");
        assertAsOnMain("\\frac{\\partial^2}{\\partial a\\,\\partial b}x", "\\frac{\\partial^2}{\\partial a\\,\\partial b}-3");
    }

    /** Colour, a box, a group, a script or upright text can hide a derivative: no dot in doubt. */
    @Test
    void aDerivativeInAnyDressStaysAsOnMain() {
        for (String left : new String[] {
            // colour inside a derivative
            "\\frac{d}{\\textcolor{red}{dt}}",
            "\\frac{\\textcolor{red}{d}}{\\textcolor{red}{d}t}",
            "\\frac{\\textcolor{red}{d}}{dt}",
            "\\textcolor{red}{\\frac{d}{\\textcolor{blue}{dt}}}",
            // coloured brackets around the plus
            "\\frac{d}{d\\textcolor{red}{(}t+1\\textcolor{red}{)}}",
            // one text run each, or upright on one side only
            "\\frac{\\mathrm{d}}{\\mathrm{dt}}",
            "\\frac{d}{\\mathrm{d}t}",
            "\\frac{\\mathrm{d}}{dt}",
            "\\frac{\\mathrm{d}^2}{\\mathrm{dt}^2}",
            // boxes, groups and brackets
            "\\frac{d}{\\boxed{dt}}",
            "\\frac{\\boxed{d}}{dt}",
            "\\frac{d^2}{(dt)^2}",
            "\\frac{d^2}{\\left(dt\\right)^2}",
            // something before the d
            "\\frac{-d}{dt}",
            "\\frac{\\,d}{dt}",
            "\\frac{i\\partial}{\\partial t}",
            "\\frac{d}{2dt}",
            "\\frac{d}{dt+ds}",
            // an operator inside a fence, a box, a root or a power
            "\\left(\\frac{d}{dt}\\right)",
            "\\left(\\frac{d}{dt}\\right)^2",
            "\\left(\\frac{d}{dt}+1\\right)",
            "\\left(\\nabla\\right)",
            "\\left(\\partial_t+1\\right)",
            "\\left(\\sin\\right)",
            "\\boxed{\\frac{d}{dt}}",
            "\\boxed{\\nabla}",
            "\\boxed{\\Delta}",
            "\\sqrt{\\Delta}",
            "(\\partial_t+1)^2",
            "(\\frac{d}{dt})^2",
        }) {
            assertNoDot(left);
        }
    }

    /** A relation, an operator, a mark or a remark inside a frame: no dot in doubt. */
    @Test
    void aBoxOrFenceThatMayHoldAStatementStaysAsOnMain() {
        for (String left : new String[] {
            // a relation anywhere inside the box
            "\\boxed{a=1}",
            "\\boxed{\\textcolor{red}{a=1}}",
            "\\boxed{\\left(a=1\\right)}",
            "\\boxed{a\\in b}",
            // ORD atoms that are no operand
            "1\\boxed{/}",
            "\\boxed{|}",
            "\\boxed{\\backslash}",
            "\\boxed{:}",
            "\\boxed{\\forall}",
            "\\boxed{\\exists}",
            "\\boxed{\\partial}",
            "\\boxed{\\textcolor{red}{/}}",
            "\\boxed{a/}",
            // fences
            "\\left(a=1\\right)",
            "\\left(+\\right)",
            "\\left(\\right)",
            "\\left(a,\\right)",
            "\\left(\\text{if }a\\right)",
            "\\left.a\\right)",
            // scripted rows and words
            "{a=1}^2",
            "(a=1)^2",
            "n^{\\text{th}}",
        }) {
            assertNoDot(left);
        }
    }

    /** A differential, a Laplacian or a real part with a script can apply to what follows. */
    @Test
    void aPrefixLetterWithAScriptStaysAsOnMain() {
        for (String left : new String[] {
            "d^2",
            "D_t",
            "D^2",
            "\\delta^2",
            "\\Delta^2",
            "\\Re_1",
            "\\Im_1",
            "\\Sigma_1^n",
            "\\Sigma_i",
            "\\Pi_1^n",
        }) {
            assertNoDot(left);
        }
    }

    /**
     * Each plain kind once, the SAME left operand with -3 (a dot) and with 3 (none), and the
     * boundary: d/(d+1) is a real product too, but stays without a dot, as on main.
     */
    @Test
    void eachPlainKindWithBothSigns() {
        for (String left : new String[] {
            "\\sqrt{2}",
            "\\frac{1}{2}",
            "\\left(a\\right)",
            "\\left(2\\right)",
            "\\boxed{a}",
            "\\boxed{2}",
            "a^2",
            "2^2",
            "a_1",
            "\\textcolor{red}{\\sqrt{2}}",
            "{a\\sqrt{2}}",
        }) {
            assertDot(left);
        }
        assertNoDot("\\frac{d}{d+1}");
    }

    /** Built from letters, digits, scripts, roots, fractions and parentheses: a factor. */
    @Test
    void whatIsBuiltFromPlainPartsIsAFactor() {
        for (String left : new String[] {
            "\\sqrt{2}",
            "\\sqrt{a+b}",
            "\\frac{1}{2}",
            "\\frac{a}{b+1}",
            "\\left(a\\right)",
            "\\left(a+b\\right)",
            "\\boxed{a}",
            "a^2",
            "a_1",
            "\\boxed{12}",
            "\\sqrt[3]{a}",
            "\\sqrt{a-b}",
            "\\sqrt{a\u2212b}", // a pasted minus sign
            "a_{ij}",
            "a^n",
            "a^{\\textcolor{red}{n}}",
            "a^{2n}",
            "\\sqrt{a\\cdot b}",
            "\\frac{a}{a^{n+1}}",
            "\\left(-a\\right)",
            "\\left(a\\right)^2",
            "\\alpha^2",
            "\\binom{n}{k}",
            "\\sqrt{\\frac{\\textcolor{red}{a}}{2}}",
            "a^{2\\left(n+1\\right)}",
            "\\sqrt{\\rm 2}",
        }) {
            assertDot(left);
            assertDot("\\textcolor{red}{" + left + "}");
        }
    }

    /** One part that is not plain, and the node stays without a dot. Many of these are products. */
    @Test
    void onePartThatIsNotPlainLeavesItAsOnMain() {
        for (String left : new String[] {
            "f^{-1}",
            "a^{n+1}",
            "f'",
            "n^{th}",
            "n^{\\textcolor{red}{th}}",
            "n^{\\textcolor{red}{t}h}",
            "\\left(f^{-1}\\right)",
            "\\sqrt{f^{\\textcolor{red}{-1}}}",
            "1^{st}",
            "e^{at}",
            "\\sqrt[d]{a}",
            "A^{\\mathrm{T}}",
            "a_{i=1}",
            "{a+b}^2",
            "\\boxed{ab}",
            "\\boxed{a+b}",
            "\\boxed{\\textcolor{red}{a}}",
            "\\boxed{\\frac{1}{2}}",
            "\\boxed{d}",
            "\\frac{1}{\\Delta t}",
            "\\frac{\\partial f}{\\partial t}",
            "\\sqrt{2.5}",
            "\\sqrt{a\\,b}",
            "\\sqrt{(a)}",
            "\\sqrt{|a|}",
            "\\frac{a/b}{2}",
            "\\left(a,b\\right)",
            "\\left[a\\right)",
            "\\left(a\\right]",
            "\\left(a+\\right)",
            "\\sqrt{\\sin a}",
            "\\sqrt{\\phantom{a}}",
            "\\genfrac{}{}{0pt}{}{a}{b}",
            "\\mathbf{d}^2",
            "\\hbar^2",
            "{\\rm sin}^2",
            "{\\rm log}_2",
            "A^{\\rm T}",
            "\\boxed{\\rm T}",
            "f^{\\left(-1\\right)}",
            "f^{\\left(n\\right)}",
            "f^{\\textcolor{red}{\\left(n\\right)}}",
        }) {
            assertNoDot(left);
        }
    }

    /**
     * THE RULE of plan 9feedb16: what the pass showed correctly before the plan is shown the
     * same after it. Each row is a formula and what base 15b445a22 gives for x=-3. There a dot
     * came only from a baseline atom directly before the variable (trailingAtom non-null), so a
     * row whose last item before x is a space, a fence, a sized delimiter, a text run, a script
     * or an empty group had none. A row goes red when that item is taken for an operand, or is
     * looked past to one.
     */
    @Test
    void whatWasRightBeforeThePlanIsUnchanged() {
        String[][] rows = {
            // separators and prefixes behind a narrow space
            {"\\{x\\;|\\;x>0\\}", "\\{-3\\;|\\;-3>0\\}"},
            {"\\{x\\,:\\,x>0\\}", "\\{-3\\,:\\,-3>0\\}"},
            {"P(A\\,|\\,x)", "P(A\\,|\\,-3)"},
            {"|\\,x\\,|", "|\\,-3\\,|"},
            {"\\|\\,x\\,\\|", "\\|\\,-3\\,\\|"},
            {"\\forall\\,x", "\\forall\\,-3"},
            {"\\exists\\;x", "\\exists\\;-3"},
            {"\\nexists~x", "\\nexists~-3"},
            {"\\forall a\\,x>a", "\\forall a\\,-3>a"},
            {"\\neg\\,x", "\\neg\\,-3"},
            {"\\nabla\\,x", "\\nabla\\,-3"},
            {"\\partial\\,x", "\\partial\\,-3"},
            {"\\Delta\\,x", "\\Delta\\,-3"},
            {"\\Re\\,x", "\\Re\\,-3"},
            {"\\angle\\,x", "\\angle\\,-3"},
            {"\\surd\\,x", "\\surd\\,-3"},
            {"\\#\\,x", "\\#\\,-3"},
            {"a\\,\\%\\,x", "a\\,\\%\\,-3"},
            {"1.\\,x", "1.\\,-3"},
            {"a,\\ldots\\,x", "a,\\ldots\\,-3"},
            {"a=1\\,\u82e5\\,x>0", "a=1\\,\u82e5\\,-3>0"},
            {"1+\\,x", "1+\\,-3"},
            {"a=\\,x", "a=\\,-3"},
            {"a,\\,x", "a,\\,-3"},
            {"\\sin\\,x", "\\sin\\,-3"},
            {"a/\\,x", "a/\\,-3"},
            {"\\,x", "\\,-3"},
            {"(a,b)\\cup]\\,x,1[", "(a,b)\\cup]\\,-3,1["},
            {"(a,b)^2\\cup]\\,x,1[", "(a,b)^2\\cup]\\,-3,1["},
            {"(A\\cap]\\,x,1[)", "(A\\cap]\\,-3,1[)"},
            {"\\forall\\,a\\,x>a", "\\forall\\,a\\,-3>a"},
            {"\\forall a,b\\,x>0", "\\forall a,b\\,-3>0"},
            {"\\forall a>0\\,x>a", "\\forall a>0\\,-3>a"},
            {"\\exists!\\,x", "\\exists!\\,-3"},
            {"a\\to\\,x", "a\\to\\,-3"},
            {"a;\\,x", "a;\\,-3"},
            {"\\mathrm{m}\\,x", "\\mathrm{m}\\,-3"},
            {"d\\,x", "d\\,-3"},
            {"\\delta\\,x", "\\delta\\,-3"},
            // spaces and gaps that can separate two formulas
            {"a=1\\,x>0", "a=1\\,-3>0"},
            {"a\\in(0,1)\\,x>0", "a\\in(0,1)\\,-3>0"},
            {"a=1\\;x>0", "a=1\\;-3>0"},
            {"a\\in(0,1)\\;x>0", "a\\in(0,1)\\;-3>0"},
            {"a=1\\ x>0", "a=1\\ -3>0"},
            {"a=1\\,\\,x>0", "a=1\\,\\,-3>0"},
            {"a=1\\quad x>0", "a=1\\quad-3>0"},
            {"a=1\\;\\;\\;\\;x>0", "a=1\\;\\;\\;\\;-3>0"},
            {"a=1\\enspace\\enspace x>0", "a=1\\enspace\\enspace-3>0"},
            {"a=1\\textcolor{red}{\\quad}x>0", "a=1\\textcolor{red}{\\quad}-3>0"},
            {"a=1\\phantom{MMM}x>0", "a=1\\phantom{MMM}-3>0"},
            // delimiters that close nothing
            {"\\left.a\\right/x", "\\left.a\\right/-3"},
            {"\\left.a\\right\\backslash x", "\\left.a\\right\\backslash-3"},
            {"\\left.a\\right\\uparrow x", "\\left.a\\right\\uparrow-3"},
            {"a\\bigr/x", "a\\bigr/-3"},
            {"a\\big/x", "a\\big/-3"},
            {"a\\bigr\\downarrow x", "a\\bigr\\downarrow-3"},
            {"P(\\left.A\\right|x)", "P(\\left.A\\right|-3)"},
            {"\\left\\{x\\right|x>0", "\\left\\{-3\\right|-3>0"},
            {"P\\bigl(A\\bigr|x\\bigr)", "P\\bigl(A\\bigr|-3\\bigr)"},
            {"P\\bigl(A\\big|x\\bigr)", "P\\bigl(A\\big|-3\\bigr)"},
            {"P\\bigl(A\\bigm|x\\bigr)", "P\\bigl(A\\bigm|-3\\bigr)"},
            {"\\bigl(x\\bigr)", "\\bigl(-3\\bigr)"},
            {"\\big(x\\big)", "\\big(-3\\big)"},
            {"a\\in\\big]x,1\\big[", "a\\in\\big]-3,1\\big["},
            {"(a+b)^2\\in\\big]x,1\\big[", "(a+b)^2\\in\\big]-3,1\\big["},
            {"P\\bigl(\\bigl|A\\bigr|^2\\bigr|x\\bigr)", "P\\bigl(\\bigl|A\\bigr|^2\\bigr|-3\\bigr)"},
            {"\\mu\\big(\\big]x,1\\big[\\big)", "\\mu\\big(\\big]-3,1\\big[\\big)"},
            {"\\left[0,1\\right[x", "\\left[0,1\\right[-3"},
            {"\\left\\langle a\\right|x\\rangle", "\\left\\langle a\\right|-3\\rangle"},
            {"\\left(a\\middle|x\\right)", "\\left(a\\middle|-3\\right)"},
            // words, upright letters and text
            {"a=1\\text{\u82e5}x>0", "a=1\\text{\u82e5}-3>0"},
            {"\\text{for $a$ }x", "\\text{for $a$ }-3"},
            {"a\\text{, }x", "a\\text{, }-3"},
            {"\\text{if }x", "\\text{if }-3"},
            {"\\mathrm{d}x", "\\mathrm{d}-3"},
            // a script that belongs to the variable, or to an operator
            {"a{}^{14}x", "a{}^{14}-3"},
            {"\\prescript{14}{}{x}", "{}^{14}_{}-3"},
            {"\\sin^2x", "\\sin^2-3"},
            // a bar with only a subscript
            {"P(A|_{B}x)", "P(A|_{B}-3)"},
            {"|a|_{2}x", "|a|_{2}-3"},
            {"\\|a\\|_{2}x", "\\|a\\|_{2}-3"},
            {"P\\bigl(A\\bigr|_{B}x\\bigr)", "P\\bigl(A\\bigr|_{B}-3\\bigr)"},
            {"P(\\left.A\\right|_{B}x)", "P(\\left.A\\right|_{B}-3)"},
            {"\\left.\\frac{d}{dt}\\right|_{t=0}x", "\\left.\\frac{d}{dt}\\right|_{t=0}-3"},
            {"\\exists^!x", "\\exists^!-3"},
            {"\\nabla^2x", "\\nabla^2-3"},
            {"\\log_2x", "\\log_2-3"},
            {"\\partial_tx", "\\partial_t-3"},
            // frames and overlaps that are not factors
            {"\\boxed{+}x", "\\boxed{+}-3"},
            {"\\boxed{}x", "\\boxed{}-3"},
            {"\\boxed{a=}x", "\\boxed{a=}-3"},
            {"\\mathrlap{+}x", "\\mathrlap{+}-3"},
            // a plain operator, relation, opening bracket or comma
            {"1+x", "1+-3"}, {"a=x", "a=-3"}, {"(x)", "(-3)"}, {"(a,x)", "(a,-3)"},
            {"\\lvert x\\rvert", "\\lvert-3\\rvert"},
        };
        for (String[] row : rows) {
            assertAsOnMain(row[0], row[1]);
        }
        // The dots that were there: a baseline atom that is an operand by its class.
        for (String left : new String[] {"a", "2", "(a)", "|a|", "n!", "\\partial", "\\cdots",
                "\\textcolor{red}{a}"}) {
            assertProduct(left, -3);
        }
    }

    @Test
    void whatThePlanLeavesAsItWas() {
        // Not right, and not changed: the same text as base 15b445a22. Red when the pass starts
        // to look past a space or an empty group, or takes a sized delimiter, a bar with a
        // script or an upright letter for an operand.
        assertAsOnMain("a\\,x", "a\\,-3");
        assertAsOnMain("\\sqrt{2}\\;x", "\\sqrt{2}\\;-3");
        assertAsOnMain("a{}x", "a{}-3");
        assertAsOnMain("\\bigl(a\\bigr)x", "\\bigl(a\\bigr)-3");
        assertAsOnMain("|a|^2x", "|a|^2-3");
        assertAsOnMain("\\mathrm{e}x", "\\mathrm{e}-3");
        // A slash, a bar and a colon are ORD atoms, so these have a dot too many.
        assertAsOnMain("1/x", "1/ \\cdot -3");
        assertAsOnMain("|x|", "| \\cdot -3|");
        assertAsOnMain("f:x", "f: \\cdot -3");
    }

    // ---- helpers -----------------------------------------------------------

    private static MathNode parse(String latex) {
        return MathParser.parse(latex);
    }

    /** The source really parses to the node kind the test is about. */
    private static void assertKind(Class<? extends MathNode> kind, String latex) {
        assertEquals(kind, parse(latex).getClass(), latex);
    }

    private static Optional<SubstituteExpansion.Result> expand(String latex, int target) {
        return SubstituteExpansion.expand(parse(latex), target, null);
    }

    private static MathNode sub(String latex, int target, char var) {
        return SubstituteExpansion.expand(parse(latex), target, (int) var).get().substituted();
    }

    /** Drop every Colored wrapper so a coloured tree can be compared to its bare twin. */
    private static MathNode stripColour(MathNode n) {
        return switch (n) {
            case MathNode.Colored c -> stripColour(c.body());
            case MathNode.MathList ml -> new MathNode.MathList(
                ml.items().stream().map(SubstituteExpansionTest::stripColour).toList());
            case MathNode.SupSub s -> new MathNode.SupSub(stripColour(s.base()),
                s.sup() == null ? null : stripColour(s.sup()),
                s.sub() == null ? null : stripColour(s.sub()));
            case MathNode.Fenced f -> new MathNode.Fenced(
                f.leftDelim(), stripColour(f.body()), f.rightDelim());
            default -> n;
        };
    }

    /** {@code left} before x is a factor: substituting puts the dot between them. */
    private static void assertProduct(String left, int target) {
        assertEquals(parse(left + " \\cdot " + target), sub(left + " x", target, 'x'), left + " x");
    }

    /** As on main: no dot for -3; and 3 is put in without one, as ever. */
    private static void assertNoDot(String left) {
        assertEquals(parse(left + " -3>0"), sub(left + " x>0", -3, 'x'), left);
        assertEquals(parse(left + " 3>0"), sub(left + " x>0", 3, 'x'), left);
    }

    /** A factor: a dot for -3; and 3 is put in without one, as ever. */
    private static void assertDot(String left) {
        assertProduct(left, -3);
        assertEquals(parse(left + " 3"), sub(left + " x", 3, 'x'), left);
    }

    private static void assertAsOnMain(String latex, String expected) {
        assertEquals(parse(expected), sub(latex, -3, 'x'), latex);
    }

    private static void assertInert(String latex, int target) {
        assertTrue(expand(latex, target).isEmpty(),
            latex + " should degrade INERT (Optional.empty)");
    }
}
