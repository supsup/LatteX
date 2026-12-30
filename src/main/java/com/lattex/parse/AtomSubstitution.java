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
     * The width in mu (one em, {@code \quad}) from which a space separates two formulas
     * instead of sitting inside one product.
     */
    private static final double SEPARATING_SPACE_MU = 18.0;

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
     * <p>It must not be answered from {@link #trailingAtom}, which is {@code null} for every
     * node that draws its own boundary. That boundary keeps two digits apart; it does not stop
     * a minus from reading as a subtraction, so {@code \sqrt{2}x}, {@code \frac{1}{2}x} and
     * {@code a^2x} lost their product (plan 9feedb16).
     *
     * <p>The operator exclusion is what keeps this from becoming its own defect: after a BIN or
     * REL the minus is a SIGN, not a seam, and {@code 1+x} must stay {@code 1+-3} rather than
     * gaining a nonsensical {@code 1+\cdot-3}.
     */
    private static boolean endsWithMultiplicand(List<MathNode> out) {
        return rightEdge(out) == RightEdge.OPERAND;
    }

    /** What a reader sees at the right end of a node, as the left neighbour of a factor. */
    enum RightEdge {
        /** The end of an operand: a factor written after it multiplies it. */
        OPERAND,
        /** An operator, relation, opening delimiter, separator, function name or word. */
        NOT_OPERAND,
        /** Nothing visible, so the node before it is the neighbour. */
        UNSEEN
    }

    /**
     * The right edge of a row: that of its last visible item. A thin space or an empty group
     * between an operand and the variable does not end the product, so {@code a\,x} and
     * {@code a{}x} are asked about {@code a}.
     */
    private static RightEdge rightEdge(List<MathNode> items) {
        for (int i = items.size() - 1; i >= 0; i--) {
            RightEdge edge = rightEdge(items.get(i));
            if (edge != RightEdge.UNSEEN) {
                return edge;
            }
        }
        return RightEdge.UNSEEN;
    }

    /**
     * What a reader sees at the right end of {@code node}.
     *
     * <p>The switch has NO default arm on purpose: a new {@link MathNode} kind does not compile
     * until somebody decides whether it is an operand. The kinds {@link #replace} refuses are
     * decided here as well, although no substitution reaches them today, so that a kind added
     * there later already has its answer.
     *
     * <p>Wrappers that only decorate (colour, frame, accent, brace, strike, overlap, style) are
     * asked about their body, because a coloured or framed {@code +} is still an operator
     * (Lattice, lattex/887 finding 2).
     */
    static RightEdge rightEdge(MathNode node) {
        return switch (node) {
            case Atom a -> atomEdge(a);
            case MathList ml -> rightEdge(ml.items());
            // The script belongs to its base: `a^2` is an operand, `\sin^2` a function name.
            // An empty base (`{}^2`) leaves the question to the node before it.
            case SupSub s -> rightEdge(s.base());
            case Fraction f -> RightEdge.OPERAND;
            case Radical r -> RightEdge.OPERAND;
            case Fenced fe -> fencedEdge(fe);
            case Colored c -> rightEdge(c.body());
            // An empty frame is visible, so it is never UNSEEN.
            case Boxed b -> rightEdge(b.body()) == RightEdge.NOT_OPERAND
                ? RightEdge.NOT_OPERAND : RightEdge.OPERAND;
            case MathNode.Lap l -> rightEdge(l.body());
            // No ink: the reader sees a gap, whatever was measured for it.
            case Phantom p -> RightEdge.UNSEEN;
            case MathNode.Spacing sp -> sp.muWidth() < SEPARATING_SPACE_MU
                ? RightEdge.UNSEEN : RightEdge.NOT_OPERAND;
            case MathNode.MiddleDelim md -> RightEdge.NOT_OPERAND;
            case MathNode.SizedDelim sd -> sizedDelimEdge(sd);
            // `\sin x` applies a function; it is not a product. `\bmod` is this kind too.
            case MathNode.OperatorName on -> RightEdge.NOT_OPERAND;
            case MathNode.TextRun tr -> textEdge(tr);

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

    private static RightEdge atomEdge(Atom a) {
        // A slash is an ORD atom, as in TeX, but it reads as a division: `1/x` is `1/-3`.
        if (a.codePoint() == '/' || a.codePoint() == '\\') {
            return RightEdge.NOT_OPERAND;
        }
        return switch (a.mathClass()) {
            case ORD, CLOSE, INNER -> RightEdge.OPERAND;
            case BIN, REL, OPEN, PUNCT, OP -> RightEdge.NOT_OPERAND;
        };
    }

    /** A closed fence is an operand; {@code \right.} draws nothing, so the body's end shows. */
    private static RightEdge fencedEdge(Fenced fe) {
        if (fe.hasRight()) {
            return RightEdge.OPERAND;
        }
        RightEdge body = rightEdge(fe.body());
        return body == RightEdge.UNSEEN && fe.hasLeft() ? RightEdge.NOT_OPERAND : body;
    }

    /**
     * A {@code \bigr} delimiter closes a group. A plain {@code \big} one has class ORD whatever
     * it draws, so its glyph decides; a plain bar can open or close, and gets no product.
     */
    private static RightEdge sizedDelimEdge(MathNode.SizedDelim sd) {
        if (sd.delimCp() == Fenced.NULL_DELIMITER) {
            return RightEdge.UNSEEN;
        }
        return switch (sd.mathClass()) {
            case CLOSE -> RightEdge.OPERAND;
            case ORD -> switch (sd.delimCp()) {
                // ) ] } and the right angle bracket, floor and ceiling
                case ')', ']', '}', 0x27E9, 0x230B, 0x2309 -> RightEdge.OPERAND;
                default -> RightEdge.NOT_OPERAND;
            };
            case OPEN, REL, BIN, OP, PUNCT, INNER -> RightEdge.NOT_OPERAND;
        };
    }

    /**
     * An upright single letter or a number is a symbol ({@code \mathrm{e}x}); a longer run is a
     * word ({@code \text{if }x}), and a word is not multiplied. A blank run is a space.
     */
    private static RightEdge textEdge(MathNode.TextRun run) {
        String text = run.text();
        if (text.isBlank()) {
            return RightEdge.UNSEEN;
        }
        boolean symbol = text.codePointCount(0, text.length()) == 1
            && Character.isLetter(text.codePointAt(0));
        boolean number = text.chars().allMatch(c -> c >= '0' && c <= '9');
        return symbol || number ? RightEdge.OPERAND : RightEdge.NOT_OPERAND;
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
