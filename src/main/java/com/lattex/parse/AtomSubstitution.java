package com.lattex.parse;

import com.lattex.parse.MathNode.Atom;
import com.lattex.parse.MathNode.Boxed;
import com.lattex.parse.MathNode.Colored;
import com.lattex.parse.MathNode.Fenced;
import com.lattex.parse.MathNode.Fraction;
import com.lattex.parse.MathNode.MathClass;
import com.lattex.parse.MathNode.MathList;
import com.lattex.parse.MathNode.Phantom;
import com.lattex.parse.MathNode.Radical;
import com.lattex.parse.MathNode.SupSub;
import java.util.ArrayList;
import java.util.List;

/**
 * The tree transform shared by the <strong>numeric-substitution family</strong>: replace
 * every {@link Atom} whose code point is a given variable with the decimal digits of an
 * integer, deep-copying the surrounding structure. {@link SumExpansion} uses it once per
 * term of an unfolded {@code \sum}; {@link SubstituteExpansion} uses it once, for the whole
 * body.
 *
 * <p><strong>Why this is ONE class and not two copies.</strong> The safety property lives
 * in the {@code default -> throw} arm below: a node kind this traversal does not know is
 * refused, so the caller degrades INERT rather than silently mis-rendering it. That
 * property is only as good as its coverage, and coverage that exists twice drifts — which
 * is precisely how {@code tryRenderMath} came to gate the glyphmap on {@code THREAD} while
 * {@code renderStyledHtml} gated it on {@code THREAD || CANCEL} (plan a01996f4). One
 * producer, so a new {@link MathNode} kind is handled for both consumers or neither.
 *
 * <p><strong>Why a TREE transform, not string substitution.</strong> Matching is by atom
 * code point on the parsed tree, so the {@code i} inside {@code \sin}/{@code \lim} can
 * never be touched — those are {@link MathNode.OperatorName} nodes whose letters are not
 * {@link Atom}s. A naive regex over the raw LaTeX would corrupt {@code \sin}; this cannot.
 */
final class AtomSubstitution {

    /** {@code \cdot} (U+22C5), the explicit product inserted at a juxtaposition boundary. */
    private static final int CDOT_CODEPOINT = 0x22C5;

    /**
     * The width in mu from which the space between two items is taken to separate them. That
     * is {@code \;}: {@code a=1\;x>0} is two formulas, and the tree cannot tell it from a
     * product. {@code \,} and {@code \:} are narrower and sit inside one product.
     */
    private static final double SEPARATING_SPACE_MU = 5.0;

    private AtomSubstitution() { }

    /** Signals that a subtree holds a node kind this pass does not traverse. */
    static final class UnsupportedNode extends RuntimeException {
        UnsupportedNode() {
            super(null, null, false, false);
        }
    }

    /**
     * Deep-copy a sequence of sibling nodes into {@code out}, substituting the variable.
     * A matched atom SPLICES (so {@code 10} contributes two sibling atoms rather than a
     * nested list).
     *
     * <p><strong>The juxtaposition guard.</strong> Implicit multiplication is written by
     * ADJACENCY in maths — {@code 2x} is a product — but adjacency between two DIGITS is
     * positional notation, so a naive splice turns {@code 2x} with {@code x=3} into
     * {@code 23}: not a rendering glitch but a different, false number. Whenever a
     * substituted digit run would land against a digit on either side, an explicit
     * {@code \cdot} is inserted so the product stays a product.
     *
     * <p>The guard fires ONLY at a substitution boundary, never between two digits that
     * were already adjacent in the source — {@code 12} must stay twelve, not become
     * {@code 1 \cdot 2}. That is why the splice flag is tracked here, on the sibling walk,
     * rather than inferred afterwards from the shape of the result.
     *
     * @throws UnsupportedNode on any node kind not traversed (caller degrades inert)
     */
    static void replaceList(List<MathNode> out, List<MathNode> items, int varCodePoint,
                            int value) {
        boolean previousTrailsSubstitutedDigit = false;
        for (MathNode item : items) {
            if (item instanceof Atom a && a.codePoint() == varCodePoint) {
                // A digit neighbour would CONCATENATE; a negative value after any operand
                // would re-read as SUBTRACTION: `ax` with x=-3 would be the parse of `a-3`, and
                // `\sqrt{2}x` the parse of `\sqrt{2}-3`. The second condition is the wider one: a
                // radical draws a boundary a digit cannot cross, but no boundary stops a minus.
                if (endsWithDigit(out) || (value < 0 && endsWithMultiplicand(out))) {
                    out.add(new Atom(CDOT_CODEPOINT, MathClass.BIN));
                }
                out.addAll(digitAtoms(value));      // splice: 10 -> [Atom(1), Atom(0)]
                previousTrailsSubstitutedDigit = true;
                continue;
            }
            if (item instanceof Atom a) {
                if (previousTrailsSubstitutedDigit && isDigit(a)) {
                    out.add(new Atom(CDOT_CODEPOINT, MathClass.BIN));
                }
                out.add(a);                         // records are immutable - share
                previousTrailsSubstitutedDigit = false;
                continue;
            }
            // A COMPOUND node. Its substitution can put a digit at its own leading or
            // trailing edge (`x^2` with x=3 leads with `3`), and that edge juxtaposes with
            // a sibling exactly as a bare atom would — which is the hole Lattice found at
            // lattex/851: `2x^2` produced a tree byte-identical to the parse of `23^2`.
            Replacement r = replaceNode(item, varCodePoint, value);
            if ((previousTrailsSubstitutedDigit && r.leadsWithDigit())
                    || (r.leadsWithSubstitutedDigit() && endsWithDigit(out))
                    || (r.leadsWithSubstitutedMinus() && endsWithMultiplicand(out))) {
                out.add(new Atom(CDOT_CODEPOINT, MathClass.BIN));
            }
            out.add(r.node());
            previousTrailsSubstitutedDigit = r.trailsWithSubstitutedDigit();
        }
    }

    /**
     * A transformed node plus the BOUNDARY FACTS a sibling needs to decide whether an
     * explicit product is required at the seam.
     *
     * <p>Carrying the facts out of the transform beats wrapping every nested node in
     * {@code \cdot} (Lattice's ruling on lattex/851): fences, fractions and radicals
     * already draw a visible grouping boundary, so a product there is unambiguous to a
     * reader and an inserted dot would be noise. What is NOT visibly grouped is a
     * {@link SupSub} base — {@code 3^2} sits on the baseline exactly where a digit would —
     * so that is the edge whose facts must travel.
     *
     * @param node the transformed node
     * @param leadsWithSubstitutedDigit its first rendered glyph is a digit THIS pass
     *     substituted (so a preceding digit would concatenate)
     * @param trailsWithSubstitutedDigit its last BASELINE glyph is a digit this pass
     *     substituted (so a following digit would concatenate)
     * @param leadsWithDigit its first rendered glyph is a digit from any source — used when
     *     the PRECEDING sibling was substituted, where the collision is symmetric
     * @param leadsWithSubstitutedMinus its first rendered glyph is a MINUS this pass
     *     substituted. Needed for a compound that draws no grouping and carries no script —
     *     a {@link Colored} wrapper — where neither the fence nor the digit seam applies but
     *     the subtraction re-reading still does
     */
    private record Replacement(MathNode node, boolean leadsWithSubstitutedDigit,
                               boolean trailsWithSubstitutedDigit, boolean leadsWithDigit,
                               boolean leadsWithSubstitutedMinus) { }

    /** Transform a compound node and report its substitution boundary facts. */
    private static Replacement replaceNode(MathNode node, int varCodePoint, int value) {
        MathNode replaced = replace(node, varCodePoint, value);
        boolean substituted = !replaced.equals(node);
        return switch (replaced) {
            // The base renders on the baseline, first. A sup/sub is RAISED/LOWERED, so it
            // cannot concatenate with a following baseline digit — only a bare base can.
            //
            // The fact must come from the BASE's own substitution, not from `substituted`
            // (Lattice, lattex/861 finding 1). `substituted` is true when ANY descendant
            // changed, so substituting only the EXPONENT of `23^x` marked the SOURCE digit 3
            // as a substituted boundary and split a literal twenty-three into `2 \cdot 3^2`.
            // A boundary invented where none exists changes meaning exactly as surely as a
            // boundary missed — the 851 defect and this one are the same error, mirrored.
            case SupSub s -> {
                boolean baseSubstituted = node instanceof SupSub original
                    && !s.base().equals(original.base());
                yield new Replacement(replaced,
                    baseSubstituted && leadingEdgeChanged(node, replaced) && leadsWithDigit(s.base()),
                    baseSubstituted && trailingEdgeChanged(node, replaced)
                        && s.sup() == null && s.sub() == null && trailsWithDigit(s.base()),
                    leadsWithDigit(s.base()),
                    baseSubstituted && leadingEdgeChanged(node, replaced) && leadsWithMinus(s.base()));
            }
            case MathList ml -> {
                MathNode first = ml.items().isEmpty() ? null : ml.items().get(0);
                MathNode last = ml.items().isEmpty() ? null : ml.items().get(ml.items().size() - 1);
                yield new Replacement(replaced,
                    leadingEdgeChanged(node, replaced) && first != null && leadsWithDigit(first),
                    trailingEdgeChanged(node, replaced) && last != null && trailsWithDigit(last),
                    first != null && leadsWithDigit(first),
                    leadingEdgeChanged(node, replaced) && first != null && leadsWithMinus(first));
            }
            // COLOUR IS PAINT, NOT GROUPING, so a Colored wrapper reports the facts of its
            // body rather than the silence of a boundary-drawing node (Lattice, lattex/883).
            // It sat in the default arm below and produced `\textcolor{red}{2}` immediately
            // followed by a substituted `3` — the digit string 23.
            case Colored c -> {
                boolean bodySubstituted = node instanceof Colored original
                    && !c.body().equals(original.body());
                yield new Replacement(replaced,
                    bodySubstituted && leadingEdgeChanged(node, replaced) && leadsWithDigit(c.body()),
                    bodySubstituted && trailingEdgeChanged(node, replaced) && trailsWithDigit(c.body()),
                    leadsWithDigit(c.body()),
                    bodySubstituted && leadingEdgeChanged(node, replaced) && leadsWithMinus(c.body()));
            }
            // Fenced/Fraction/Radical/Boxed/Phantom and the pass-through leaves all draw their
            // own visible boundary; a digit inside them cannot be misread as positional
            // notation with a sibling outside them, and a minus inside one is unambiguous.
            default -> new Replacement(replaced, false, false, false, false);
        };
    }

    // COLORED IS TRANSPARENT TO EVERY EDGE QUESTION BELOW (Lattice, lattex/883 finding 2).
    // It sat in the `default -> false` arm alongside Fenced/Fraction/Radical, and the grouping
    // those draw is exactly what it does NOT draw: `\textcolor{red}{2}` paints a 2 and puts it
    // on the baseline where any other 2 would be. Treating paint as grouping meant
    // `\textcolor{red}{2}x` with x=3 rendered the digit string `23`, and a coloured negative
    // base neither exported a seam nor earned its fence. Colour changes paint, not adjacency.

    /** Whether the node's first rendered glyph is a minus sign — the negative-value shape. */
    private static boolean leadsWithMinus(MathNode n) {
        return switch (n) {
            case Atom a -> a.codePoint() == '-';
            case SupSub s -> leadsWithMinus(s.base());
            case Colored c -> leadsWithMinus(c.body());
            case MathList ml -> !ml.items().isEmpty() && leadsWithMinus(ml.items().get(0));
            default -> false;
        };
    }

    private static boolean leadsWithDigit(MathNode n) {
        return switch (n) {
            case Atom a -> isDigit(a);
            case SupSub s -> leadsWithDigit(s.base());
            case Colored c -> leadsWithDigit(c.body());
            case MathList ml -> !ml.items().isEmpty() && leadsWithDigit(ml.items().get(0));
            default -> false;
        };
    }

    private static boolean trailsWithDigit(MathNode n) {
        return switch (n) {
            case Atom a -> isDigit(a);
            case SupSub s -> s.sup() == null && s.sub() == null && trailsWithDigit(s.base());
            case Colored c -> trailsWithDigit(c.body());
            case MathList ml -> !ml.items().isEmpty()
                && trailsWithDigit(ml.items().get(ml.items().size() - 1));
            default -> false;
        };
    }

    /**
     * The first leaf {@link Atom} on the node's rendered edge, or {@code null} if it has none.
     *
     * <p>EDGE, not subtree (Lattice, lattex/887 finding 1). Provenance was derived from
     * "did any descendant change", which is a different question: substituting {@code x=4} in
     * {@code 2\textcolor{red}{3+x}} changes the body while the leading glyph stays the SOURCE
     * digit {@code 3}, and the coarse test inserted a product before it. That is the same
     * mistake the {@code SupSub} arm was corrected for at lattex/861 — a boundary INVENTED
     * where none exists — and I reproduced it by copying the neighbouring arm's shape into the
     * new {@code Colored} one. Comparing the edge atom before and after answers the question
     * actually being asked, and does so uniformly for all three wrappers.
     */
    private static Atom leadingAtom(MathNode n) {
        return switch (n) {
            case Atom a -> a;
            case SupSub s -> leadingAtom(s.base());
            case Colored c -> leadingAtom(c.body());
            case MathList ml -> ml.items().isEmpty() ? null : leadingAtom(ml.items().get(0));
            default -> null;
        };
    }

    /**
     * The last leaf {@link Atom} on the node's BASELINE edge, or {@code null}.
     *
     * <p>A {@link SupSub} carrying a script contributes nothing here: the script is raised or
     * lowered, so the node's last rendered glyph is not on the baseline and cannot collide with
     * a following one.
     *
     * <p>{@code null} means "no atom to collide with", NOT "no operand": a radical and a fraction
     * give {@code null} too. Whether a factor would multiply what stands here is
     * {@link #rightEdge}'s question.
     */
    private static Atom trailingAtom(MathNode n) {
        return switch (n) {
            case Atom a -> a;
            case SupSub s -> s.sup() == null && s.sub() == null ? trailingAtom(s.base()) : null;
            case Colored c -> trailingAtom(c.body());
            case MathList ml -> ml.items().isEmpty() ? null
                : trailingAtom(ml.items().get(ml.items().size() - 1));
            default -> null;
        };
    }

    /** Whether this pass changed the node's LEADING edge atom, rather than anything inside it. */
    private static boolean leadingEdgeChanged(MathNode before, MathNode after) {
        Atom b = leadingAtom(before);
        Atom a = leadingAtom(after);
        return a != null && !a.equals(b);
    }

    /** Whether this pass changed the node's TRAILING baseline edge atom. */
    private static boolean trailingEdgeChanged(MathNode before, MathNode after) {
        Atom b = trailingAtom(before);
        Atom a = trailingAtom(after);
        return a != null && !a.equals(b);
    }

    /**
     * Whether {@code out} ends with something a following factor would MULTIPLY — an operand
     * rather than an operator or an empty list.
     *
     * <p>Needed because {@link #endsWithDigit} is too narrow for a negative value (Lattice,
     * lattex/883 finding 1). After a digit a substituted {@code -3} is guarded by the digit
     * question; after any other operand only this one guards it: {@code ax} with {@code x=-3}
     * would be atoms structurally identical to the parse of {@code a-3}, a subtraction, where
     * the source adjacency meant multiplication.
     *
     * <p>Two questions, in this order. A baseline atom at the edge is judged by its class
     * ({@link #isMultiplicand}). Where {@link #trailingAtom} is {@code null} there is no such
     * atom, which does NOT mean there is no operand: the boundary a radical or a fraction
     * draws keeps two digits apart, but it does not stop a minus from reading as a
     * subtraction, so {@code \sqrt{2}x} and {@code a^2x} lost their product (plan 9feedb16).
     * {@link #rightEdge} answers there, and it answers yes only where the tree shows a product.
     */
    private static boolean endsWithMultiplicand(List<MathNode> out) {
        if (out.isEmpty()) {
            return false;
        }
        // THROUGH transparent wrappers (Lattice, lattex/887 finding 2): a coloured `+` is a
        // plus, and `+ \cdot -3` is not mathematics.
        Atom tail = trailingAtom(out.get(out.size() - 1));
        return tail != null ? isMultiplicand(tail) : rightEdge(out, 0) == RightEdge.OPERAND;
    }

    /**
     * Whether an atom directly before the factor is an operand, by its class.
     *
     * <p>The operator exclusion is what keeps this from becoming its own defect: after a BIN or
     * REL the minus is a SIGN, not a seam, and {@code 1+x} must stay {@code 1+-3} rather than
     * gaining a nonsensical {@code 1+\cdot-3}. A slash is an ORD atom, as in TeX, but it reads
     * as a division, so {@code 1/x} is {@code 1/-3}.
     *
     * <p>Every other ORD atom counts, also a plain bar or a colon, which can as well open or
     * separate: {@code |x|} gets a dot after its first bar. That is a known limit.
     */
    private static boolean isMultiplicand(Atom tail) {
        return tail.codePoint() != '/' && tail.codePoint() != '\\'
            && tail.mathClass() != MathClass.BIN && tail.mathClass() != MathClass.REL
            && tail.mathClass() != MathClass.OPEN && tail.mathClass() != MathClass.PUNCT
            && tail.mathClass() != MathClass.OP;
    }

    /** What stands at the right end of a node, as the left neighbour of a factor. */
    enum RightEdge {
        /** The end of an operand: a factor written after it multiplies it. */
        OPERAND,
        /** Anything else, and anything the tree does not show to be an operand. */
        NOT_OPERAND,
        /** Nothing, or a postfix {@code !}: the node before it decides. */
        UNSEEN
    }

    /**
     * The right edge of a row whose last item is not a plain atom.
     *
     * <p>A narrow space or an empty group does not end a product, so {@code a\,x} and
     * {@code a{}x} are asked about {@code a}. The widths of the spaces passed are added up, and
     * from {@link #SEPARATING_SPACE_MU} on they end the look: {@code \,\,} does as {@code \;}.
     *
     * @param gap the width in mu already passed to the right of this row
     */
    private static RightEdge rightEdge(List<MathNode> items, double gap) {
        double passed = gap;
        for (int i = items.size() - 1; i >= 0; i--) {
            MathNode item = items.get(i);
            // Only the row shows whether a closing delimiter closes something: the first
            // bracket of the interval `]\,x,1[` does not.
            RightEdge edge = delimiterSide(item) > 0
                ? (closesGroup(items, i) ? RightEdge.OPERAND : RightEdge.NOT_OPERAND)
                : rightEdge(item, passed);
            if (edge == RightEdge.OPERAND && i > 0 && isQuantifier(items.get(i - 1))) {
                return RightEdge.NOT_OPERAND;       // `\forall a\,x`: a is bound, not a factor
            }
            if (edge != RightEdge.UNSEEN) {
                return edge;
            }
            passed += widthOf(item);
            if (passed >= SEPARATING_SPACE_MU) {
                return RightEdge.NOT_OPERAND;
            }
        }
        return RightEdge.UNSEEN;
    }

    /** The space, in mu, an UNSEEN node puts between its neighbours. */
    private static double widthOf(MathNode unseen) {
        return switch (unseen) {
            case MathNode.Spacing sp -> sp.muWidth();
            case Colored c -> widthOf(c.body());
            case MathList ml -> ml.items().stream().mapToDouble(AtomSubstitution::widthOf).sum();
            default -> 0;
        };
    }

    /** What stands at the right end of {@code node} when nothing follows it but the factor. */
    static RightEdge rightEdge(MathNode node) {
        return rightEdge(node, 0);
    }

    /**
     * What stands at the right end of {@code node}.
     *
     * <p>OPERAND makes a dot appear, so a kind answers it only where the tree shows a product.
     * Where a node can be read both ways the answer is NOT_OPERAND, and the formula is shown
     * without a dot.
     *
     * <p>The switch has NO default arm on purpose: a new {@link MathNode} kind does not compile
     * until somebody decides whether it is an operand. The kinds {@link #replace} refuses are
     * decided here as well, although no substitution reaches them today.
     */
    private static RightEdge rightEdge(MathNode node, double gap) {
        return switch (node) {
            case Atom a -> atomEdge(a);
            case MathList ml -> rightEdge(ml.items(), gap);
            case SupSub s -> scriptedEdge(s);
            case Fraction f -> isDerivative(f) ? RightEdge.NOT_OPERAND : RightEdge.OPERAND;
            case Radical r -> RightEdge.OPERAND;
            case Fenced fe -> fencedEdge(fe);
            case Colored c -> rightEdge(c.body(), gap);
            case Boxed b -> valueEdge(b.body());
            // Set over its neighbours, often as a label; it is not a factor in the row.
            case MathNode.Lap l -> RightEdge.NOT_OPERAND;
            // Without width it is a strut. With width it is a gap of unknown size.
            case Phantom p -> p.keepWidth() ? RightEdge.NOT_OPERAND : RightEdge.UNSEEN;
            case MathNode.Spacing sp -> RightEdge.UNSEEN;
            case MathNode.MiddleDelim md -> RightEdge.NOT_OPERAND;
            // The row decides about a closing one (see closesGroup).
            case MathNode.SizedDelim sd -> RightEdge.NOT_OPERAND;
            // `\sin x` applies a function; it is not a product. `\bmod` is this kind too.
            case MathNode.OperatorName on -> RightEdge.NOT_OPERAND;
            // The node does not say whether it was \text or \mathrm, a word or a symbol.
            case MathNode.TextRun tr -> RightEdge.NOT_OPERAND;

            // From here on: kinds `replace` refuses.
            case MathNode.BigOperator bo -> RightEdge.NOT_OPERAND;
            case MathNode.ClassOverride co -> classOverrideEdge(co);
            case MathNode.Cancel ca -> rightEdge(ca.body());
            case MathNode.Negated ne -> rightEdge(ne.body());
            case MathNode.Accent ac -> rightEdge(ac.base());
            case MathNode.StyleSwitch ss -> rightEdge(ss.body());
            case MathNode.StyledMath sm -> rightEdge(sm.body());
            // A tagged equation is a whole display, not a factor.
            case MathNode.Tagged ta -> RightEdge.NOT_OPERAND;
            case MathNode.Matrix ma -> matrixEdge(ma);
            case MathNode.BorderMatrix bm -> RightEdge.OPERAND;
            case MathNode.Stack st -> st.kind() == MathNode.StackKind.STACKREL
                ? RightEdge.NOT_OPERAND : rightEdge(st.base());
            case MathNode.XArrow xa -> RightEdge.NOT_OPERAND;
            case MathNode.CdArrow cd -> RightEdge.NOT_OPERAND;
        };
    }

    /**
     * An atom that is not directly before the factor. Class ORD is not enough here: a bar, a
     * colon, a quantifier, a differential sign and a period have it too, and after a space or
     * inside a box they are separators or prefixes.
     */
    private static RightEdge atomEdge(Atom a) {
        if (a.codePoint() == '!' && a.mathClass() == MathClass.ORD) {
            return RightEdge.UNSEEN;                // postfix: `n!\,x` is asked about n
        }
        return a.mathClass() == MathClass.ORD && isValueSymbol(a.codePoint())
            ? RightEdge.OPERAND : RightEdge.NOT_OPERAND;
    }

    /**
     * Letters, digits and infinity. Not among them: letters of a script that writes words, not
     * variables; the real and imaginary part signs; and capital Delta, which are prefixes.
     */
    private static boolean isValueSymbol(int cp) {
        return switch (cp) {
            case 0x221E -> true;                    // infinity
            case 0x211C, 0x2111 -> false;           // \Re \Im
            // \Delta, plain and in the five mathematical alphabets
            case 0x0394, 0x1D6AB, 0x1D6E5, 0x1D71F, 0x1D759, 0x1D793 -> false;
            default -> Character.isLetterOrDigit(cp) && switch (Character.UnicodeScript.of(cp)) {
                case LATIN, GREEK, COMMON -> true;  // COMMON: digits and the math alphabets
                default -> false;
            };
        };
    }

    private static boolean isQuantifier(MathNode node) {
        return node instanceof Atom a
            && (a.codePoint() == 0x2200 || a.codePoint() == 0x2203 || a.codePoint() == 0x2204);
    }

    /**
     * A script belongs to its base: {@code a^2} is an operand, {@code \sin^2} a function name.
     * A closing bracket that carries a script ends something, and so does a bar with a
     * superscript ({@code |a|^2}). A bar with only a subscript can also be a condition
     * ({@code A|_{B}x}), and a script on an empty base may belong to what follows
     * ({@code {}^{14}x}); neither is an operand.
     */
    private static RightEdge scriptedEdge(SupSub s) {
        MathNode base = s.base();
        boolean raised = s.sup() != null;
        if (base instanceof Atom a && (a.mathClass() == MathClass.CLOSE
                || (raised && a.mathClass() == MathClass.ORD && isBar(a.codePoint())))) {
            return RightEdge.OPERAND;
        }
        if (base instanceof MathNode.SizedDelim sd && sd.mathClass() != MathClass.OPEN
                && sd.mathClass() != MathClass.REL
                && ((raised && isBar(sd.delimCp())) || isClosingGlyph(sd.delimCp()))) {
            return RightEdge.OPERAND;
        }
        if (raised && base instanceof Fenced fe && !fe.hasLeft() && isBar(fe.rightDelim())) {
            return valueEdge(fe.body());            // an evaluation bar with its limits
        }
        if (base instanceof Atom a && a.codePoint() == '!') {
            return RightEdge.UNSEEN;
        }
        return valueEdge(base);
    }

    /** OPERAND only for a body that ends in an operand and is not itself a relation. */
    private static RightEdge valueEdge(MathNode body) {
        boolean relation = body instanceof MathList ml && ml.items().stream()
            .anyMatch(item -> item instanceof Atom a && a.mathClass() == MathClass.REL);
        return !relation && rightEdge(body) == RightEdge.OPERAND
            ? RightEdge.OPERAND : RightEdge.NOT_OPERAND;
    }

    /**
     * {@code \left..\right} by the glyph on its right. A bracket closes a group. A bar does so
     * only against the same bar on the left: {@code \left.A\right|x} is a condition. A slash,
     * an arrow and an opening bracket close nothing. {@code \right.} draws nothing.
     */
    private static RightEdge fencedEdge(Fenced fe) {
        if (!fe.hasRight()) {
            return valueEdge(fe.body());
        }
        if (isBar(fe.rightDelim())) {
            return fe.leftDelim() == fe.rightDelim() ? RightEdge.OPERAND : RightEdge.NOT_OPERAND;
        }
        return isClosingGlyph(fe.rightDelim())
                && (fe.hasLeft() || rightEdge(fe.body()) == RightEdge.OPERAND)
            ? RightEdge.OPERAND : RightEdge.NOT_OPERAND;
    }

    /** {@code |} and the double bar, the delimiters that look the same on both sides. */
    private static boolean isBar(int cp) {
        return cp == '|' || cp == 0x2016;
    }

    private static boolean isClosingGlyph(int cp) {
        return switch (cp) {
            case ')', ']', '}', 0x27E9, 0x230B, 0x2309 -> true; // and angle, floor, ceiling
            default -> false;
        };
    }

    private static boolean isOpeningGlyph(int cp) {
        return switch (cp) {
            case '(', '[', '{', 0x27E8, 0x230A, 0x2308 -> true; // and angle, floor, ceiling
            default -> false;
        };
    }

    /**
     * 1 for a delimiter that closes, -1 for one that opens, 0 for anything else. The class
     * says it, except for a plain {@code \big}, which has class ORD on both sides: there the
     * glyph does. A sized slash or arrow is 0 whatever its class.
     */
    private static int delimiterSide(MathNode node) {
        if (node instanceof Atom a) {
            return a.mathClass() == MathClass.CLOSE ? 1 : a.mathClass() == MathClass.OPEN ? -1 : 0;
        }
        if (node instanceof MathNode.SizedDelim sd) {
            boolean closing = isClosingGlyph(sd.delimCp());
            boolean opening = isOpeningGlyph(sd.delimCp());
            if (!closing && !opening && !isBar(sd.delimCp())) {
                return 0;
            }
            return switch (sd.mathClass()) {
                case CLOSE -> 1;
                case OPEN -> -1;
                case ORD -> closing ? 1 : opening ? -1 : 0;
                case REL, BIN, OP, PUNCT, INNER -> 0;
            };
        }
        return 0;
    }

    /**
     * Whether the closing delimiter at {@code index} has its opening one in the same row. A bar
     * needs the same bar: {@code P\bigl(A\bigr|x\bigr)} is a condition.
     */
    private static boolean closesGroup(List<MathNode> items, int index) {
        int glyph = delimiterGlyph(items.get(index));
        int depth = 1;
        for (int j = index - 1; j >= 0; j--) {
            if (!isBar(glyph) || delimiterGlyph(items.get(j)) == glyph) {
                depth += delimiterSide(items.get(j));
                if (depth == 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int delimiterGlyph(MathNode node) {
        return switch (node) {
            case Atom a -> a.codePoint();
            case MathNode.SizedDelim sd -> sd.delimCp();
            default -> Fenced.NULL_DELIMITER;
        };
    }

    /**
     * {@code \frac{d}{dt}} and its kin apply to what follows, as {@code \sin} does: a bare
     * differential sign over a denominator that starts with one. {@code \frac{dy}{dt}} is a value.
     */
    private static boolean isDerivative(Fraction f) {
        return isDifferential(f.numerator()) && f.denominator() instanceof MathList ml
            && ml.items().size() > 1 && isDifferential(ml.items().get(0));
    }

    private static boolean isDifferential(MathNode node) {
        return switch (node) {
            case Atom a -> a.codePoint() == 'd' || a.codePoint() == 0x2202;
            case MathNode.TextRun tr -> tr.text().equals("d");
            case SupSub s -> isDifferential(s.base());
            default -> false;
        };
    }

    /**
     * An author's {@code \mathbin{a}} says "read this as an operator". The operand classes only
     * change spacing, so there the body still answers: a braced {@code {+}} is a plus.
     */
    private static RightEdge classOverrideEdge(MathNode.ClassOverride co) {
        RightEdge body = rightEdge(co.body());
        if (body == RightEdge.UNSEEN) {
            return RightEdge.UNSEEN;
        }
        return switch (co.forcedClass()) {
            case ORD, CLOSE, INNER -> body;
            case BIN, REL, OPEN, PUNCT, OP -> RightEdge.NOT_OPERAND;
        };
    }

    /** A matrix is a value; rows of equations, stacked conditions and a diagram are not. */
    private static RightEdge matrixEdge(MathNode.Matrix ma) {
        return switch (ma.kind()) {
            case MATRIX, SMALL, ARRAY, CASES -> RightEdge.OPERAND;
            case SUBSTACK, ALIGN, GATHER, MULTLINE, CD -> RightEdge.NOT_OPERAND;
        };
    }

    /**
     * Deep-copy ONE node into {@code out}, substituting the variable. Prefer
     * {@link #replaceList} when the node has siblings — a lone call cannot see its
     * neighbours, so it cannot apply the juxtaposition guard.
     *
     * @throws UnsupportedNode on any node kind not traversed (caller degrades inert)
     */
    static void replaceInto(List<MathNode> out, MathNode node, int varCodePoint, int value) {
        replaceList(out, List.of(node), varCodePoint, value);
    }

    /**
     * Whether the last thing already emitted ends in a digit ON THE BASELINE.
     *
     * <p>Delegates to {@link #trailsWithDigit} rather than testing for a bare {@link Atom},
     * so a digit inside a transparent wrapper counts (Lattice, lattex/883). The bare-Atom
     * test made {@code \textcolor{red}{2}} invisible as a left neighbour, and
     * {@code \textcolor{red}{2}x} with {@code x=3} rendered the digit string {@code 23} —
     * the original 851 defect, reappearing behind a colour.
     */
    private static boolean endsWithDigit(List<MathNode> out) {
        return !out.isEmpty() && trailsWithDigit(out.get(out.size() - 1));
    }

    private static boolean isDigit(Atom a) {
        return a.codePoint() >= '0' && a.codePoint() <= '9';
    }

    /**
     * Deep-copy a single (non-spliced) node with the variable substituted.
     *
     * @throws UnsupportedNode on any node kind not traversed (caller degrades inert)
     */
    static MathNode replace(MathNode node, int varCodePoint, int value) {
        return switch (node) {
            case Atom a -> a.codePoint() == varCodePoint ? asNode(digitAtoms(value)) : a;
            case MathList ml -> {
                List<MathNode> items = new ArrayList<>();
                replaceList(items, ml.items(), varCodePoint, value);
                yield new MathList(items);
            }
            case SupSub s -> {
                MathNode base = replace(s.base(), varCodePoint, value);
                MathNode sup = s.sup() == null ? null : replace(s.sup(), varCodePoint, value);
                MathNode sub = s.sub() == null ? null : replace(s.sub(), varCodePoint, value);
                // A NEGATIVE value substituted into an EXPONENT's base must be parenthesised
                // (Lattice, lattex/861 finding 2). `2x^2` with x=-3 produced `2-3^2`, which
                // is wrong twice over: it reads as a subtraction, and `-3^2` is -(3^2) under
                // ordinary precedence when the substitution means (-3)^2. Grouping repairs
                // both — the fence ends the subtraction reading AND binds the sign into the
                // base — which is why it is the remedy rather than only inserting a product.
                //
                // A SUBSCRIPT needs the same fence, for a different reason (Lattice,
                // lattex/863). An earlier version of this code scoped the remedy to `sup`
                // alone, on the strength of a comment claiming "a subscript carries no
                // precedence hazard". That claim is true and was the wrong thing to be true:
                // there is no PRECEDENCE hazard inside the node, and there are two other
                // hazards it says nothing about.
                //
                // `2x_2` with x=-3 produced `2-3_2`. First, the seam: the coefficient now
                // abuts a leading minus, so a product reads as a SUBTRACTION. Second, and
                // the reason a fence beats an inserted `\cdot` here — `-3_2` and `(-3)_2`
                // are not the same value. A subscript on a numeral commonly denotes a radix,
                // so `-3_2` binds the subscript to the 3 and negates the result, while the
                // substitution means the whole -3 carries the subscript. The two render
                // identically and differ in value, which is the worst pair of properties a
                // defect can have. The fence closes both readings at once.
                //
                // Still scoped to a sign THIS pass introduced: a minus already in the source
                // was already grouped or already meant what it says, and a remedy applied
                // wider than its hazard becomes the next silent edit.
                if ((sup != null || sub != null) && !base.equals(s.base())
                        && leadsWithMinus(base)) {
                    base = new Fenced('(', base, ')');
                }
                yield new SupSub(base, sup, sub);
            }
            case Fraction f -> new Fraction(
                replace(f.numerator(), varCodePoint, value),
                replace(f.denominator(), varCodePoint, value),
                f.hasRule(), f.fractionStyle());
            case Radical r -> new Radical(
                replace(r.radicand(), varCodePoint, value),
                r.index() == null ? null : replace(r.index(), varCodePoint, value));
            case Fenced fe -> new Fenced(
                fe.leftDelim(), replace(fe.body(), varCodePoint, value), fe.rightDelim());
            case Colored c -> new Colored(replace(c.body(), varCodePoint, value), c.color());
            case Boxed b -> new Boxed(replace(b.body(), varCodePoint, value));
            case Phantom p -> new Phantom(
                replace(p.content(), varCodePoint, value), p.keepWidth(), p.keepVertical());
            case MathNode.Lap l -> new MathNode.Lap(replace(l.body(), varCodePoint, value), l.kind());
            // Leaves that structurally cannot hold a variable atom - pass through as-is.
            case MathNode.Spacing sp -> sp;
            case MathNode.MiddleDelim md -> md;
            case MathNode.SizedDelim sd -> sd;
            case MathNode.OperatorName on -> on;
            case MathNode.TextRun tr -> tr;
            // Any other kind: degrade INERT rather than risk a silent mis-render.
            default -> throw new UnsupportedNode();
        };
    }

    /** A digit run as a single node: one Atom, or a MathList for multi-digit. */
    static MathNode asNode(List<MathNode> digits) {
        return digits.size() == 1 ? digits.get(0) : new MathList(digits);
    }

    /**
     * The decimal digits of an int as atoms, with the SAME {@link MathClass} the parser
     * gives the hand-written literal: {@link MathClass#ORD} digits, and a leading
     * {@code -} as {@link MathClass#BIN}. Matching the parser is not cosmetic — the
     * structural-identity oracle in the tests asserts that a substituted tree equals the
     * parse of the hand-written form, and math class is part of that equality (it drives
     * the spacing the layout engine applies).
     */
    static List<MathNode> digitAtoms(int value) {
        List<MathNode> digits = new ArrayList<>();
        String text = Integer.toString(value);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            digits.add(new Atom(c, c == '-' ? MathClass.BIN : MathClass.ORD));
        }
        return digits;
    }
}
