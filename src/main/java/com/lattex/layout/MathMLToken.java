package com.lattex.layout;

import com.lattex.parse.MathNode;

/**
 * The MathML token element of an {@link MathNode.Atom}: the one predicate the serializer's
 * token choice, its limit-script classification and the work budget's leaf price all read
 * (audit cb3b4518 F9(b), slice A3). Each constant is its own start and end tag, so the price
 * is the markup, and choosing one allocates nothing: the budget runs before any output exists.
 * Public only so the API implementation can call into this unexported package, as
 * {@link RenderWorkBudget} is.
 *
 * <p>The atom's class is the first gate. Only an ordinary atom is looked up by code point; one
 * the parser made an opening, a closing, a relation or an operator keeps the token of its
 * class whatever its code point (U+22A5 is an identifier as {@code \bot} and an operator as
 * {@code \perp}).
 *
 * <p>An ordinary atom that is neither an ASCII digit nor a letter was always an {@code <mo>}.
 * A renderer spaces and stretches an {@code <mo>} by the operator dictionary of MathML Core,
 * which is wrong for an ordinary symbol, so the code points of the accepted table (plan
 * cb3b4518, table r2) are written as follows, and every other code point as before:
 * <ul>
 *   <li>{@link #MI}: not in the dictionary, where the default is 5/18 em on each side; an
 *       identifier has TeX's zero spacing with the same glyph;</li>
 *   <li>{@link #MN}: a digit of the four mathematical digit alphabets a font command
 *       produces;</li>
 *   <li>{@link #MO_ZERO}: in the dictionary with a nonzero space in some form;</li>
 *   <li>{@link #MO_NOSTRETCH}: in the dictionary with zero space but stretchy (the double
 *       bar as a fence, the low line under or over a wider sibling);</li>
 *   <li>{@link #MO_ZERO_NOSTRETCH}: the single bar, which is both.</li>
 * </ul>
 * The table is a finite census, not a rule about Unicode categories: the lists below are
 * explicit, and a code point outside them (U+0661 ARABIC-INDIC DIGIT ONE, U+1D7EC
 * MATHEMATICAL SANS-SERIF BOLD DIGIT ZERO) is still a plain {@code <mo>}.
 */
public enum MathMLToken {
    /** {@code <mn>}: a number. */
    MN("<mn>", "</mn>"),
    /** {@code <mi>}: an identifier in the renderer's default form. */
    MI("<mi>", "</mi>"),
    /** {@code <mi mathvariant="normal">}: a letter the layout draws upright. */
    MI_NORMAL("<mi mathvariant=\"normal\">", "</mi>"),
    /** {@code <mo>}: an operator with its dictionary properties. */
    MO("<mo>", "</mo>"),
    /** {@code <mo fence="true">}: an opening or closing atom. */
    MO_FENCE("<mo fence=\"true\">", "</mo>"),
    /** An operator element with no space on either side (table rule "zero"). */
    MO_ZERO("<mo lspace=\"0\" rspace=\"0\">", "</mo>"),
    /** An operator element that does not stretch (table rules "fence2" and "nostretch"). */
    MO_NOSTRETCH("<mo stretchy=\"false\">", "</mo>"),
    /** An operator element with no space that does not stretch (table rule "fence1"). */
    MO_ZERO_NOSTRETCH("<mo lspace=\"0\" rspace=\"0\" stretchy=\"false\">", "</mo>");

    private final String open;
    private final String close;

    MathMLToken(String open, String close) {
        this.open = open;
        this.close = close;
    }

    /** The start tag, with its attributes. */
    public String open() {
        return open;
    }

    /** The end tag. */
    public String close() {
        return close;
    }

    /** The exact length of the start and end tags together: the markup beside the text. */
    public int tagLength() {
        return open.length() + close.length();
    }

    /** Whether the element is an {@code <mo>}, which a renderer treats as an operator. */
    public boolean isOperator() {
        return switch (this) {
            case MN, MI, MI_NORMAL -> false;
            case MO, MO_FENCE, MO_ZERO, MO_NOSTRETCH, MO_ZERO_NOSTRETCH -> true;
        };
    }

    /** Whether the start tag already carries a {@code stretchy} attribute. */
    public boolean hasStretchy() {
        return this == MO_NOSTRETCH || this == MO_ZERO_NOSTRETCH;
    }

    /** The token element the serializer writes for this atom. */
    public static MathMLToken of(MathNode.Atom atom) {
        return switch (atom.mathClass()) {
            case ORD -> ordinary(atom);
            case OPEN, CLOSE -> MO_FENCE;
            case OP, BIN, REL, PUNCT, INNER -> MO;
        };
    }

    private static MathMLToken ordinary(MathNode.Atom atom) {
        // The serializer writes '-' as the minus sign U+2212; classify the emitted character.
        int cp = atom.codePoint() == '-' ? 0x2212 : atom.codePoint();
        if (cp >= '0' && cp <= '9') {
            return MN;
        }
        if (Character.isLetter(cp)) {
            boolean uprightGreek = cp >= 0x0391 && cp <= 0x03A9;
            boolean romanLatin = atom.upright() && cp < 0x80;
            return uprightGreek || romanLatin ? MI_NORMAL : MI;
        }
        // Table rows 68 to 71: bold, double-struck, sans-serif and monospace digits. The
        // sans-serif bold digits U+1D7EC to U+1D7F5 between them are not rows of the table.
        if ((cp >= 0x1D7CE && cp <= 0x1D7D7) || (cp >= 0x1D7D8 && cp <= 0x1D7E1)
                || (cp >= 0x1D7E2 && cp <= 0x1D7EB) || (cp >= 0x1D7F6 && cp <= 0x1D7FF)) {
            return MN;
        }
        return switch (cp) {
            // Rule mi: the 33 code points of the table's 37 rows.
            case 0x0023, 0x0024, 0x00AE, 0x2118, 0x2127, 0x2141, 0x2205, 0x221E, 0x22A4,
                 0x22A5, 0x22EE, 0x22F1, 0x24C8, 0x25A0, 0x25A1, 0x25B3, 0x25BD, 0x25CA,
                 0x2605, 0x2660, 0x2661, 0x2662, 0x2663, 0x266D, 0x266E, 0x266F, 0x2713,
                 0x2720, 0x29EB, 0x1D6C1, 0x1D6DB, 0x1D6FB, 0x1D715 -> MI;
            // Rule zero: percent, full stop, question mark, at sign, partial, square root.
            case 0x0025, 0x002E, 0x003F, 0x0040, 0x2202, 0x221A -> MO_ZERO;
            // Rule fence2 (the double bar) and rule nostretch (the low line).
            case 0x2016, 0x005F -> MO_NOSTRETCH;
            // Rule fence1: the single bar.
            case 0x007C -> MO_ZERO_NOSTRETCH;
            // Every other code point, the colon U+003A included: as before.
            default -> MO;
        };
    }
}
