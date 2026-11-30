package com.lattex.parse;

import com.lattex.parse.MathNode.Accent;
import com.lattex.parse.MathNode.ColumnAlign;
import com.lattex.parse.MathNode.Fenced;
import com.lattex.parse.MathNode.MathClass;
import com.lattex.parse.MathNode.MatrixKind;
import com.lattex.parse.MathNode.TextStyle;
import java.util.List;
import java.util.Map;

/**
 * The parser's static, read-only data tables: the LaTeX-command &rarr; code-point
 * symbol table, the big-operator / named-operator / accent / negation / spacing /
 * font-variant / text-command tables, and the supported grid environments. These
 * are pure data carriers moved out of {@link MathParser} verbatim (clean-room:
 * code points from the Unicode standard, atom classes and operator/limit
 * behaviour from Knuth's TeXbook). {@link CommandRegistry} incorporates every
 * command-keyed table entry into the typed command authority; {@code MathParser}
 * only reads a table after that descriptor selects the corresponding handler.
 */
final class Symbols {

    private Symbols() {
    }

    // ------------------------------------------------------------------
    // Symbol table: LaTeX command -> code point + atom class.
    // Clean-room: code points from the Unicode standard; classes from the
    // TeXbook's atom-class assignments (Ch.18 / Appendix G tables).
    // ------------------------------------------------------------------
    record Sym(int codePoint, MathClass mathClass) {
    }

    static final Map<String, Sym> SYMBOLS = buildSymbols();

    /**
     * Code point &rarr; atom class, derived from the command symbol table so a
     * LITERAL pasted Unicode operator gets the same class — and therefore the same
     * inter-atom spacing — as its {@code \command} form. Without this, {@code a ≤ b}
     * (a pasted U+2264) classified as {@code default -> ORD} and rendered with no
     * relation spacing, while {@code a \leq b} was correct. ASCII code points are
     * excluded (the parser's own {@code classify} switch owns them); the first
     * mapping wins on a shared code point. Clean-room: the class travels with the
     * code point from the TeXbook assignment already encoded in {@link #SYMBOLS}.
     */
    static final Map<Integer, MathClass> CLASS_BY_CODEPOINT;

    /**
     * Command spellings that re-class a glyph whose BARE form already owns that code
     * point, so they must not decide the class of the PASTED glyph. amsmath's
     * {@code \lVert}/{@code \rVert} are the opening/closing spellings of U+2016, whose
     * bare form ({@code \|}, {@code \Vert}, a pasted ‖) is Ord; latexsym's
     * {@code \lhd}/{@code \rhd}/{@code \\unlhd}/{@code \\unrhd} are binary-operator
     * spellings of U+22B2..U+22B5, whose Unicode meaning (and {@code \vartriangleleft}
     * and co) is a relation. Without this exclusion the "first mapping wins" rule below
     * would pick between the two by {@code Map.copyOf}'s per-JVM iteration order, so a
     * pasted ‖ could space differently from one run to the next. (Plan edbda088.)
     *
     * <p>Declared before the static initializer that reads it, deliberately: static
     * fields initialize in source order.
     */
    private static final java.util.Set<String> CLASS_TAGGED_SPELLINGS = java.util.Set.of(
        "lVert", "rVert", "lhd", "rhd", "unlhd", "unrhd");

    /**
     * The class of a PASTED character whose remaining spellings disagree (plan a9dde3b4,
     * lattex project). Before this, the class was whichever spelling {@code Map.copyOf}'s
     * per-JVM iteration order met first, so 'a ⊥ b' gave two different SVGs from one jar
     * (Fixpoint 35720, Lattice 35723). The choices are Unicode's own math class for the
     * character, MathClass-15.txt (revision 15, 2017-06-01), read at the source:
     * {@code 22A5;R}, {@code 25B3;B}, {@code 25BD;B}. Each named command keeps its own class
     * ({@code \bot} Ord, {@code \perp} Rel; {@code \triangle} and {@code \triangledown} Ord,
     * {@code \bigtriangleup} and {@code \bigtriangledown} Bin): this decides the paste only.
     *
     * <p>THE RULE (Fixpoint ruling, stafficy/35753): a pasted character takes the class of the
     * command that names it. Unicode's MathClass file is only the tie-breaker for the code
     * points that several commands name with different classes, where the two-output bug
     * lived. A code point with one command keeps that command's class even where Unicode's
     * file differs: the small black triangles U+25B8/U+25C2 are relations, as amssymb's
     * commands are, though MathClass-15 says B.
     */
    static final Map<Integer, MathClass> RAW_CLASS_CHOICE = Map.of(
        0x22A5, MathClass.REL,   // ⊥ UP TACK: MathClass-15 R (\perp's class)
        0x25B3, MathClass.BIN,   // △ WHITE UP-POINTING TRIANGLE: B (\bigtriangleup's)
        0x25BD, MathClass.BIN);  // ▽ WHITE DOWN-POINTING TRIANGLE: B (\bigtriangledown's)

    static {
        CLASS_BY_CODEPOINT = buildClassByCodepoint(SYMBOLS, CLASS_TAGGED_SPELLINGS, RAW_CLASS_CHOICE);
    }

    /**
     * The class of each pasted non-ASCII character, independent of the table's iteration
     * order: a code point all of whose remaining spellings agree takes that class; one whose
     * spellings disagree takes its entry in {@code choice}, and with no entry the table does
     * not build (an {@link IllegalStateException} at class initialisation, which every test
     * meets), so a future conflicting pair cannot be decided by iteration order again. A
     * choice for a code point whose spellings agree is refused too, so no entry goes stale.
     * Package-private for SymbolsRawClassTest.
     */
    static Map<Integer, MathClass> buildClassByCodepoint(Map<String, Sym> symbols, java.util.Set<String> tagged,
            Map<Integer, MathClass> choice) {
        Map<Integer, java.util.EnumSet<MathClass>> classes = new java.util.TreeMap<>();
        for (Map.Entry<String, Sym> e : symbols.entrySet()) {
            Sym s = e.getValue();
            if (s.codePoint() > 0x7F // non-ASCII only; ASCII is the classify() switch's job
                    && !tagged.contains(e.getKey())) {
                classes.computeIfAbsent(s.codePoint(), k -> java.util.EnumSet.noneOf(MathClass.class)).add(s.mathClass());
            }
        }
        // every choice must answer a real conflict: a choice whose spellings now agree, or whose
        // last remaining spelling was removed, is stale (Lattice review of 132bd1e)
        for (int cp : choice.keySet()) {
            java.util.EnumSet<MathClass> c = classes.get(cp);
            if (c == null || c.size() < 2) {
                throw new IllegalStateException(String.format(
                    "raw-class choice for U+%04X, which has %s: remove the stale entry", cp,
                    c == null ? "no remaining spelling" : "spellings that all agree (" + c + ")"));
            }
        }
        Map<Integer, MathClass> m = new java.util.HashMap<>();
        for (Map.Entry<Integer, java.util.EnumSet<MathClass>> e : classes.entrySet()) {
            int cp = e.getKey();
            if (e.getValue().size() == 1) {
                m.put(cp, e.getValue().iterator().next());
            } else {
                MathClass chosen = choice.get(cp);
                if (chosen == null) {
                    throw new IllegalStateException(String.format(
                        "U+%04X has spellings of classes %s and no raw-class choice: add one, from a source", cp, e.getValue()));
                }
                m.put(cp, chosen);
            }
        }
        return Map.copyOf(m);
    }

    /** The atom class for a literal code point, or {@code ORD} when unmapped. */
    static MathClass classForCodePoint(int cp) {
        return CLASS_BY_CODEPOINT.getOrDefault(cp, MathClass.ORD);
    }

    // Large operators, handled specially (they take limits).
    static final Map<String, Sym> BIG_OPERATORS = Map.ofEntries(
        Map.entry("sum", new Sym(0x2211, MathClass.OP)),      // ∑
        Map.entry("int", new Sym(0x222B, MathClass.OP)),      // ∫
        Map.entry("prod", new Sym(0x220F, MathClass.OP)),     // ∏
        Map.entry("coprod", new Sym(0x2210, MathClass.OP)),   // ∐
        Map.entry("oint", new Sym(0x222E, MathClass.OP)),     // ∮
        // Multi-integrals render as precomposed integral glyphs (STIX Two Math
        // provides them at these code points; verified present).
        Map.entry("iint", new Sym(0x222C, MathClass.OP)),     // ∬
        Map.entry("iiint", new Sym(0x222D, MathClass.OP)),    // ∭
        Map.entry("oiint", new Sym(0x222F, MathClass.OP)),    // ∯ surface integral
        Map.entry("oiiint", new Sym(0x2230, MathClass.OP)),   // ∰ volume integral
        Map.entry("idotsint", new Sym(0x2A0C, MathClass.OP)), // ⨌
        // esint's integrals with a Unicode code point (each checked against its Unicode
        // name and present in STIX Two Math): the averaged integral \fint (U+2A0F INTEGRAL
        // AVERAGE WITH SLASH), \sqint (U+2A16 QUATERNION INTEGRAL OPERATOR, the integral
        // with a square, unicode-math's \sqint), and the oriented contour integrals
        // (U+2232 CLOCKWISE CONTOUR INTEGRAL, which unicode-math names \varointclockwise,
        // not \ointclockwise; U+2233 ANTICLOCKWISE CONTOUR INTEGRAL, unicode-math's
        // \ointctrclockwise). The esint names map to those glyphs. Plan 636d214f.
        Map.entry("fint", new Sym(0x2A0F, MathClass.OP)),     // ⨏
        Map.entry("sqint", new Sym(0x2A16, MathClass.OP)),    // ⨖
        Map.entry("ointclockwise", new Sym(0x2232, MathClass.OP)),    // ∲
        Map.entry("ointctrclockwise", new Sym(0x2233, MathClass.OP)), // ∳
        Map.entry("bigcup", new Sym(0x22C3, MathClass.OP)),   // ⋃
        Map.entry("bigcap", new Sym(0x22C2, MathClass.OP)),   // ⋂
        Map.entry("bigsqcup", new Sym(0x2A06, MathClass.OP)), // ⨆
        Map.entry("bigvee", new Sym(0x22C1, MathClass.OP)),   // ⋁
        Map.entry("bigwedge", new Sym(0x22C0, MathClass.OP)), // ⋀
        Map.entry("bigodot", new Sym(0x2A00, MathClass.OP)),  // ⨀
        Map.entry("bigotimes", new Sym(0x2A02, MathClass.OP)), // ⨂
        Map.entry("bigoplus", new Sym(0x2A01, MathClass.OP)), // ⨁
        Map.entry("biguplus", new Sym(0x2A04, MathClass.OP))); // ⨄

    // Explicit spacing commands -> width in math units (18mu = 1em). Widths are
    // clean-room from Knuth's TeXbook (Ch.18 / Appendix G): \, = 3mu, \: = 4mu,
    // \; = 5mu, and the negatives mirror them; \quad = 18mu (1em), \qquad = 36mu;
    // \enspace = 0.5em = 9mu; the control space \(space) and ~ (tie) are an
    // interword space, approximated here as 6mu.
    static final Map<String, Double> SPACES = Map.ofEntries(
        Map.entry(",", 3.0),             // thin space   \,
        Map.entry("thinspace", 3.0),     // \thinspace == \,
        Map.entry(":", 4.0),             // medium space \:
        Map.entry(">", 4.0),             // \> == \:
        Map.entry("medspace", 4.0),      // \medspace == \:
        Map.entry(";", 5.0),             // thick space  \;
        Map.entry("thickspace", 5.0),    // \thickspace == \;
        Map.entry("!", -3.0),            // negative thin \!
        Map.entry("negthinspace", -3.0), // \negthinspace == \!
        Map.entry("negmedspace", -4.0),  // negative medium
        Map.entry("negthickspace", -5.0),// negative thick
        Map.entry(" ", 6.0),             // control space \(space)
        Map.entry("quad", 18.0),         // 1em
        Map.entry("qquad", 36.0),        // 2em
        Map.entry("enspace", 9.0),       // 0.5em
        // \joinrel: plain TeX's \mathrel{\mkern-3mu}, the negative kern that glues two
        // relation pieces into one arrow (\relbar\joinrel\rightarrow). Its Rel class only
        // matters next to another relation, where TeX inserts no glue anyway, so the kern
        // is the whole observable effect. See also \lhook (HOOK_PREFIX). Plan edbda088.
        Map.entry("joinrel", -3.0));

    /**
     * A named operator's roman rendering text plus whether it takes limits
     * (over/under in display style) rather than beside-set scripts.
     */
    record OpSpec(String display, boolean takesLimits) {
    }

    /**
     * The predefined named operators (TeXbook Ch.18 "log-like functions" +
     * the limit-taking operators). Rendered in upright roman; the {@code display}
     * text is the letters to typeset — a single space marks the word break in the
     * compound forms ({@code \liminf}, {@code \limsup}, {@code \injlim},
     * {@code \projlim}), which TeX sets with a thin space. Clean-room: the name
     * set and limit behaviour are from Knuth's TeXbook (operators are roman;
     * {@code \lim} and friends take limits), not from any renderer's source.
     */
    static final Map<String, OpSpec> NAMED_OPS = buildNamedOps();

    static Map<String, OpSpec> buildNamedOps() {
        Map<String, OpSpec> m = new java.util.HashMap<>();
        // Non-limit "log-like" functions: scripts always sit beside. The last five are here
        // because plain TeX defines them with \nolimits, exactly like \sin and \log
        // (plain.tex: \def\dim{\mathop{\rm dim}\nolimits}, and the same for \arg \deg \hom
        // \ker). They sat in the limit-taking list below until audit cb3b4518 F4 (table
        // half); there, display-style \dim_K V stacked K under "dim" in the SVG, and any
        // MathML emitter that honours this flag would stack it too.
        for (String f : List.of("sin", "cos", "tan", "cot", "sec", "csc",
                "sinh", "cosh", "tanh", "coth", "arcsin", "arccos", "arctan",
                "log", "ln", "lg", "exp",
                "arg", "deg", "dim", "hom", "ker")) {
            m.put(f, new OpSpec(f, false));
        }
        // Limit-taking operators: scripts become over/under limits in display. plain TeX
        // defines each without \nolimits (\det, \gcd and \Pr included).
        for (String f : List.of("lim", "max", "min", "sup", "inf", "det", "gcd")) {
            m.put(f, new OpSpec(f, true));
        }
        m.put("Pr", new OpSpec("Pr", true));
        m.put("liminf", new OpSpec("lim inf", true));
        m.put("limsup", new OpSpec("lim sup", true));
        m.put("injlim", new OpSpec("inj lim", true));
        m.put("projlim", new OpSpec("proj lim", true));
        return Map.copyOf(m);
    }

    /**
     * amsmath's decorated limits ({@code amsopn}): the roman word "lim" with a mark
     * under or over it, set as an Op atom that takes limits in display style exactly
     * as {@code \lim} does. {@code \varprojlim} and {@code \varinjlim} carry an
     * extensible arrow UNDER "lim" (left for the projective/inverse limit, right for the
     * inductive/direct one); {@code \varliminf}/{@code \varlimsup} carry a rule under /
     * over it. The arrows are the Unicode combining arrows BELOW, U+20EE/U+20EF, which
     * bundled STIX Two Math carries with horizontal MATH constructions, so they stretch
     * to the word's width on the existing stretchy-accent path rather than being faked.
     *
     * @param accentCodePoint the mark's code point, or {@link Accent#RULE} for a rule
     * @param under           whether the mark sits under "lim"
     * @param accentCommand   the accent's name for the a11y description
     */
    record VarLimitSpec(int accentCodePoint, boolean under, String accentCommand) {
    }

    static final Map<String, VarLimitSpec> VAR_LIMITS = Map.of(
        "varprojlim", new VarLimitSpec(0x20EE, true, "underleftarrow"),
        "varinjlim", new VarLimitSpec(0x20EF, true, "underrightarrow"),
        "varliminf", new VarLimitSpec(Accent.RULE, true, "underline"),
        "varlimsup", new VarLimitSpec(Accent.RULE, false, "overline"));

    /**
     * Accent commands -> the accent glyph and how it is applied. Code points are
     * from the Unicode standard (combining diacritics / combining arrows above,
     * which STIX Two Math provides as standalone accent glyphs and, for the wide
     * forms, with OpenType MATH horizontal constructions). {@code \overline} /
     * {@code \\underline} map to {@link Accent#RULE} — they are drawn as a rule,
     * not a glyph.
     */
    record AccentSpec(int codePoint, boolean stretchy, boolean under) {
    }

    static final Map<String, AccentSpec> ACCENTS = Map.ofEntries(
        // Narrow accents (natural size).
        Map.entry("hat", new AccentSpec(0x0302, false, false)),      // ◌̂ circumflex
        Map.entry("bar", new AccentSpec(0x0304, false, false)),      // ◌̄ macron
        Map.entry("vec", new AccentSpec(0x20D7, false, false)),      // ◌⃗ right arrow above
        Map.entry("dot", new AccentSpec(0x0307, false, false)),      // ◌̇ dot above
        Map.entry("ddot", new AccentSpec(0x0308, false, false)),     // ◌̈ diaeresis
        Map.entry("tilde", new AccentSpec(0x0303, false, false)),    // ◌̃ tilde
        Map.entry("check", new AccentSpec(0x030C, false, false)),    // ◌̌ caron
        Map.entry("breve", new AccentSpec(0x0306, false, false)),    // ◌̆ breve
        Map.entry("acute", new AccentSpec(0x0301, false, false)),    // ◌́ acute
        Map.entry("grave", new AccentSpec(0x0300, false, false)),    // ◌̀ grave
        Map.entry("mathring", new AccentSpec(0x030A, false, false)), // ◌̊ ring above
        // Wide / stretchy accents (sized to the base width).
        Map.entry("widehat", new AccentSpec(0x0302, true, false)),
        Map.entry("widetilde", new AccentSpec(0x0303, true, false)),
        Map.entry("overrightarrow", new AccentSpec(0x20D7, true, false)),
        Map.entry("overleftarrow", new AccentSpec(0x20D6, true, false)),   // ◌⃖ left arrow above
        Map.entry("overleftrightarrow", new AccentSpec(0x20E1, true, false)), // ◌⃡
        // The arrows BELOW (amsmath's \\underleftarrow & co; \\varprojlim/\\varinjlim are
        // \\underleftarrow/\\underrightarrow of "lim"). U+20EE/U+20EF carry their own
        // horizontal MATH constructions in STIX Two Math; U+034D (left right arrow below)
        // has none there, so the layout stretches it on U+20E1's (plan b3f198f2).
        Map.entry("underleftarrow", new AccentSpec(0x20EE, true, true)),      // ◌⃮
        Map.entry("underrightarrow", new AccentSpec(0x20EF, true, true)),     // ◌⃯
        Map.entry("underleftrightarrow", new AccentSpec(0x034D, true, true)), // ◌͍
        // Stretchy over/under-parenthesis accents (sized to the base). STIX Two
        // Math carries both U+23DC and its under-glyph mirror U+23DD with matching
        // horizontal MATH constructions (variants + assembly), so \\underparen rides
        // the same wide-accent machinery as \overparen — glyphAccentBox positions it
        // below the base via Accent.under() (see MathNode.Accent).
        Map.entry("overparen", new AccentSpec(0x23DC, true, false)),   // top parenthesis U+23DC
        Map.entry("underparen", new AccentSpec(0x23DD, true, true)),   // bottom parenthesis U+23DD
        // Line decorations (drawn as a rule, in-alphabet).
        Map.entry("overline", new AccentSpec(Accent.RULE, false, false)),
        Map.entry("underline", new AccentSpec(Accent.RULE, false, true)));

    // The \not prefix: base code point -> precomposed negated code point (Unicode).
    // Where Unicode precomposes the negation (and STIX Two Math draws it) \not emits that
    // single code point; any other target is OVERSTRUCK with the U+0338 slash glyph
    // (MathNode.Negated, plan fc988bc4), which needs nothing outside the SVG alphabet.
    static final Map<Integer, Integer> NEGATION = Map.ofEntries(
        Map.entry(0x003D, 0x2260), // =  -> ≠
        Map.entry(0x003C, 0x226E), // <  -> ≮
        Map.entry(0x003E, 0x226F), // >  -> ≯
        Map.entry(0x2264, 0x2270), // ≤  -> ≰
        Map.entry(0x2265, 0x2271), // ≥  -> ≱
        Map.entry(0x2208, 0x2209), // ∈  -> ∉
        Map.entry(0x220B, 0x220C), // ∋  -> ∌
        Map.entry(0x2261, 0x2262), // ≡  -> ≢
        Map.entry(0x223C, 0x2241), // ∼  -> ≁
        Map.entry(0x2245, 0x2247), // ≅  -> ≇
        Map.entry(0x2248, 0x2249), // ≈  -> ≉
        Map.entry(0x2282, 0x2284), // ⊂  -> ⊄
        Map.entry(0x2283, 0x2285), // ⊃  -> ⊅
        Map.entry(0x2286, 0x2288), // ⊆  -> ⊈
        Map.entry(0x2287, 0x2289), // ⊇  -> ⊉
        Map.entry(0x227A, 0x2280), // ≺  -> ⊀
        Map.entry(0x227B, 0x2281), // ≻  -> ⊁
        Map.entry(0x2223, 0x2224), // ∣  -> ∤
        Map.entry(0x2225, 0x2226), // ∥  -> ∦
        Map.entry(0x2192, 0x219B), // →  -> ↛
        Map.entry(0x2190, 0x219A), // ←  -> ↚
        Map.entry(0x2194, 0x21AE), // ↔  -> ↮
        Map.entry(0x21D2, 0x21CF), // ⇒  -> ⇏
        Map.entry(0x21D0, 0x21CD), // ⇐  -> ⇍
        Map.entry(0x21D4, 0x21CE), // ⇔ -> ⇎
        // Plan fc988bc4: the remaining relations whose negation Unicode precomposes.
        Map.entry(0x2243, 0x2244), // ≃  -> ≄
        Map.entry(0x224D, 0x226D), // ≍  -> ≭
        Map.entry(0x2272, 0x2274), // ≲  -> ≴
        Map.entry(0x2273, 0x2275), // ≳  -> ≵
        Map.entry(0x2276, 0x2278), // ≶  -> ≸
        Map.entry(0x2277, 0x2279), // ≷  -> ≹
        Map.entry(0x227C, 0x22E0), // ≼  -> ⋠
        Map.entry(0x227D, 0x22E1), // ≽  -> ⋡
        Map.entry(0x2291, 0x22E2), // ⊑  -> ⋢
        Map.entry(0x2292, 0x22E3), // ⊒  -> ⋣
        Map.entry(0x22A2, 0x22AC), // ⊢  -> ⊬
        Map.entry(0x22A8, 0x22AD), // ⊨  -> ⊭
        Map.entry(0x22A9, 0x22AE), // ⊩  -> ⊮
        Map.entry(0x22AB, 0x22AF), // ⊫  -> ⊯
        Map.entry(0x22B2, 0x22EA), // ⊲  -> ⋪
        Map.entry(0x22B3, 0x22EB), // ⊳  -> ⋫
        Map.entry(0x22B4, 0x22EC), // ⊴  -> ⋬
        Map.entry(0x22B5, 0x22ED)); // ⊵ -> ⋭

    /**
     * amssymb negated relations that Unicode does NOT precompose: name -> the base
     * relation the parser overstrikes with a negation slash ({@link MathNode.Negated}),
     * exactly as {@code \not\leqslant} does. Plan fc988bc4.
     */
    static final Map<String, Integer> OVERSTRUCK_NEGATIONS = Map.of(
        "nleqslant", 0x2A7D,   // ⩽ struck
        "ngeqslant", 0x2A7E,   // ⩾ struck
        "nleqq", 0x2266,       // ≦ struck
        "ngeqq", 0x2267,       // ≧ struck
        "nsubseteqq", 0x2AC5,  // ⫅ struck
        "nsupseteqq", 0x2AC6); // ⫆ struck

    /**
     * Font-variant alphabet commands -> the {@link MathVariant.Style} they apply.
     * {@code \mathX{content}} rewrites the enclosed atoms to the variant's
     * Mathematical-Alphanumeric-Symbols code points (see {@link MathVariant}); it
     * adds no MathNode kind. {@code \mathcal} and {@code \mathscr} share the single
     * bundled STIX script alphabet; {@code \boldsymbol}/{@code \bm} additionally
     * bold Greek (which {@code \mathbf} leaves upright, matching LaTeX).
     */
    /**
     * Atom-class wrapper commands -> the {@link MathClass} they force on their
     * argument: TeX's noad-class-override primitives (TeXbook Ch.17). Same
     * {@code \mathX{content}} surface shape as {@link #FONT_VARIANTS}, but the
     * argument is NOT rewritten — it lays out unchanged and only the class the
     * enclosing row spaces it as changes (see {@link MathNode.ClassOverride}).
     * This table is the sole source for both the {@link CommandRegistry}
     * descriptors and the parser's forced-class lookup, so a name can never be
     * accepted in one place and unknown in the other.
     */
    static final Map<String, MathClass> ATOM_CLASS_WRAPPERS = Map.of(
        "mathopen", MathClass.OPEN,
        "mathclose", MathClass.CLOSE,
        "mathord", MathClass.ORD,
        "mathbin", MathClass.BIN,
        "mathrel", MathClass.REL,
        "mathpunct", MathClass.PUNCT);

    static final Map<String, MathVariant.Style> FONT_VARIANTS = Map.ofEntries(
        Map.entry("mathbb", MathVariant.Style.BLACKBOARD),
        // \mathds (dsfont package) is a plain alias for \mathbb, widely used for
        // the indicator function \mathds{1}. dsfont ships its own double-struck
        // glyphs, but the semantics — and, against the bundled STIX alphabet, the
        // glyphs — are identical, so \mathds{1} resolves to 𝟙 exactly like
        // \mathbb{1}. An alias is one FONT_VARIANTS row and nothing else: the
        // FONT_VARIANT handler in CommandRegistry owns the ONE_ARGUMENT grammar
        // and RENDERING output for every name in this table, so the alias cannot
        // acquire a contract that disagrees with the routine that parses it.
        Map.entry("mathds", MathVariant.Style.BLACKBOARD),
        Map.entry("mathcal", MathVariant.Style.SCRIPT),
        Map.entry("mathscr", MathVariant.Style.SCRIPT),
        Map.entry("mathfrak", MathVariant.Style.FRAKTUR),
        Map.entry("mathbf", MathVariant.Style.BOLD),
        Map.entry("mathsf", MathVariant.Style.SANS),
        Map.entry("mathit", MathVariant.Style.ITALIC),
        Map.entry("mathtt", MathVariant.Style.MONO),
        Map.entry("boldsymbol", MathVariant.Style.BOLDSYMBOL),
        Map.entry("bm", MathVariant.Style.BOLDSYMBOL));

    static Map<String, Sym> buildSymbols() {
        Map<String, Sym> m = new java.util.HashMap<>();

        // Lowercase Greek.
        m.put("alpha", new Sym(0x03B1, MathClass.ORD));
        m.put("beta", new Sym(0x03B2, MathClass.ORD));
        m.put("gamma", new Sym(0x03B3, MathClass.ORD));
        m.put("delta", new Sym(0x03B4, MathClass.ORD));
        // \epsilon is the lunate form (U+03F5); \varepsilon is U+03B5 (added below).
        m.put("epsilon", new Sym(0x03F5, MathClass.ORD));
        m.put("zeta", new Sym(0x03B6, MathClass.ORD));
        m.put("eta", new Sym(0x03B7, MathClass.ORD));
        m.put("theta", new Sym(0x03B8, MathClass.ORD));
        m.put("iota", new Sym(0x03B9, MathClass.ORD));
        m.put("kappa", new Sym(0x03BA, MathClass.ORD));
        m.put("lambda", new Sym(0x03BB, MathClass.ORD));
        m.put("mu", new Sym(0x03BC, MathClass.ORD));
        m.put("nu", new Sym(0x03BD, MathClass.ORD));
        m.put("xi", new Sym(0x03BE, MathClass.ORD));
        m.put("omicron", new Sym(0x03BF, MathClass.ORD));
        m.put("pi", new Sym(0x03C0, MathClass.ORD));
        m.put("rho", new Sym(0x03C1, MathClass.ORD));
        m.put("sigma", new Sym(0x03C3, MathClass.ORD));
        m.put("tau", new Sym(0x03C4, MathClass.ORD));
        m.put("upsilon", new Sym(0x03C5, MathClass.ORD));
        // \phi is the closed form (U+03D5); \varphi is U+03C6 (added below).
        m.put("phi", new Sym(0x03D5, MathClass.ORD));
        m.put("chi", new Sym(0x03C7, MathClass.ORD));
        m.put("psi", new Sym(0x03C8, MathClass.ORD));
        m.put("omega", new Sym(0x03C9, MathClass.ORD));

        // Uppercase Greek (the LaTeX-provided set).
        m.put("Gamma", new Sym(0x0393, MathClass.ORD));
        m.put("Delta", new Sym(0x0394, MathClass.ORD));
        m.put("Theta", new Sym(0x0398, MathClass.ORD));
        m.put("Lambda", new Sym(0x039B, MathClass.ORD));
        m.put("Xi", new Sym(0x039E, MathClass.ORD));
        m.put("Pi", new Sym(0x03A0, MathClass.ORD));
        m.put("Sigma", new Sym(0x03A3, MathClass.ORD));
        m.put("Upsilon", new Sym(0x03A5, MathClass.ORD));
        m.put("Phi", new Sym(0x03A6, MathClass.ORD));
        m.put("Psi", new Sym(0x03A8, MathClass.ORD));
        m.put("Omega", new Sym(0x03A9, MathClass.ORD));

        // Greek variant letters (\var* forms) + digamma.
        m.put("varepsilon", new Sym(0x03B5, MathClass.ORD)); // ε
        m.put("vartheta", new Sym(0x03D1, MathClass.ORD));   // ϑ
        m.put("varpi", new Sym(0x03D6, MathClass.ORD));      // ϖ
        m.put("varrho", new Sym(0x03F1, MathClass.ORD));     // ϱ
        m.put("varsigma", new Sym(0x03C2, MathClass.ORD));   // ς
        m.put("varphi", new Sym(0x03C6, MathClass.ORD));     // φ
        m.put("varkappa", new Sym(0x03F0, MathClass.ORD));   // ϰ
        m.put("digamma", new Sym(0x03DD, MathClass.ORD));    // ϝ

        // -- Upright Greek: the upgreek package (\\upalpha ... \\upomega) -------
        // ISO 80000-2 writes units, constants and chemical/particle names with
        // UPRIGHT Greek (\\upmu m, an \\upalpha particle, \\uppi mesons), reserving
        // slanted Greek for variables. The upgreek package is how real physics
        // and chemistry sources spell that, so these names show up throughout a
        // wild corpus and must parse rather than fail loud.
        //
        // GLYPH SOURCE — verified against the bundled font, not assumed. STIX
        // Two Math draws the Greek and Coptic block (U+0370..U+03FF) UPRIGHT;
        // the SLANTED Greek it ships lives in Mathematical Italic Greek
        // (U+1D6E2..U+1D71B), a separate run reached via
        // MathVariant.Style.ITALIC. Measured on the font's own outlines, every
        // Mathematical-Italic Greek glyph leans further right than its base-block
        // counterpart, and only the italic run carries MATH italics corrections.
        // So the base block IS the upright alphabet upgreek asks for — at
        // REGULAR weight, which is what upgreek means (it is not a bold switch).
        // UprightGreekTest pins that measurement so a font swap cannot quietly
        // turn these mappings slanted.
        //
        // WRITTEN OUT, NOT DERIVED from the \alpha row above. LatteX currently
        // renders \alpha from the same upright base block, so today \\upalpha and
        // \alpha share a glyph. That coincidence is temporary: giving the plain
        // Greek commands their LaTeX-correct math-italic forms is a separate
        // change, and when it happens upgreek must NOT follow it. Pinning the
        // upright code point here keeps this family upright by construction
        // instead of by accident.
        //
        // The set is upgreek's: the 24 lowercase letters, the 6 \var* symbol
        // forms, and the 11 uppercase letters LaTeX itself provides. There is no
        // \Upalpha/\Upbeta/... because there is no \Alpha/\Beta either — those
        // are typed as Latin A, B. \varkappa and \digamma get no upright command
        // for the same reason: upgreek does not define one.
        m.put("upalpha", new Sym(0x03B1, MathClass.ORD));      // α
        m.put("upbeta", new Sym(0x03B2, MathClass.ORD));       // β
        m.put("upgamma", new Sym(0x03B3, MathClass.ORD));      // γ
        m.put("updelta", new Sym(0x03B4, MathClass.ORD));      // δ
        m.put("upepsilon", new Sym(0x03F5, MathClass.ORD));    // ϵ (lunate, mirrors \epsilon)
        m.put("upzeta", new Sym(0x03B6, MathClass.ORD));       // ζ
        m.put("upeta", new Sym(0x03B7, MathClass.ORD));        // η
        m.put("uptheta", new Sym(0x03B8, MathClass.ORD));      // θ
        m.put("upiota", new Sym(0x03B9, MathClass.ORD));       // ι
        m.put("upkappa", new Sym(0x03BA, MathClass.ORD));      // κ
        m.put("uplambda", new Sym(0x03BB, MathClass.ORD));     // λ
        m.put("upmu", new Sym(0x03BC, MathClass.ORD));         // μ
        m.put("upnu", new Sym(0x03BD, MathClass.ORD));         // ν
        m.put("upxi", new Sym(0x03BE, MathClass.ORD));         // ξ
        m.put("upomicron", new Sym(0x03BF, MathClass.ORD));    // ο (LatteX defines \omicron)
        m.put("uppi", new Sym(0x03C0, MathClass.ORD));         // π
        m.put("uprho", new Sym(0x03C1, MathClass.ORD));        // ρ
        m.put("upsigma", new Sym(0x03C3, MathClass.ORD));      // σ
        m.put("uptau", new Sym(0x03C4, MathClass.ORD));        // τ
        m.put("upupsilon", new Sym(0x03C5, MathClass.ORD));    // υ
        m.put("upphi", new Sym(0x03D5, MathClass.ORD));        // ϕ (closed, mirrors \phi)
        m.put("upchi", new Sym(0x03C7, MathClass.ORD));        // χ
        m.put("uppsi", new Sym(0x03C8, MathClass.ORD));        // ψ
        m.put("upomega", new Sym(0x03C9, MathClass.ORD));      // ω
        m.put("upvarepsilon", new Sym(0x03B5, MathClass.ORD)); // ε
        m.put("upvartheta", new Sym(0x03D1, MathClass.ORD));   // ϑ
        m.put("upvarpi", new Sym(0x03D6, MathClass.ORD));      // ϖ
        m.put("upvarrho", new Sym(0x03F1, MathClass.ORD));     // ϱ
        m.put("upvarsigma", new Sym(0x03C2, MathClass.ORD));   // ς
        m.put("upvarphi", new Sym(0x03C6, MathClass.ORD));     // φ
        m.put("Upgamma", new Sym(0x0393, MathClass.ORD));      // Γ
        m.put("Updelta", new Sym(0x0394, MathClass.ORD));      // Δ
        m.put("Uptheta", new Sym(0x0398, MathClass.ORD));      // Θ
        m.put("Uplambda", new Sym(0x039B, MathClass.ORD));     // Λ
        m.put("Upxi", new Sym(0x039E, MathClass.ORD));         // Ξ
        m.put("Uppi", new Sym(0x03A0, MathClass.ORD));         // Π
        m.put("Upsigma", new Sym(0x03A3, MathClass.ORD));      // Σ
        m.put("Upupsilon", new Sym(0x03A5, MathClass.ORD));    // Υ
        m.put("Upphi", new Sym(0x03A6, MathClass.ORD));        // Φ
        m.put("Uppsi", new Sym(0x03A8, MathClass.ORD));        // Ψ
        m.put("Upomega", new Sym(0x03A9, MathClass.ORD));      // Ω

        // -- Binary operators (MathClass.BIN) --------------------------------
        m.put("pm", new Sym(0x00B1, MathClass.BIN));       // ±
        m.put("mp", new Sym(0x2213, MathClass.BIN));       // ∓
        m.put("times", new Sym(0x00D7, MathClass.BIN));    // ×
        m.put("div", new Sym(0x00F7, MathClass.BIN));      // ÷
        m.put("cdot", new Sym(0x22C5, MathClass.BIN));     // ⋅
        m.put("ast", new Sym(0x2217, MathClass.BIN));      // ∗
        m.put("star", new Sym(0x22C6, MathClass.BIN));     // ⋆
        m.put("circ", new Sym(0x2218, MathClass.BIN));     // ∘
        m.put("bullet", new Sym(0x2219, MathClass.BIN));   // ∙
        m.put("cap", new Sym(0x2229, MathClass.BIN));      // ∩
        m.put("cup", new Sym(0x222A, MathClass.BIN));      // ∪
        m.put("Cap", new Sym(0x22D2, MathClass.BIN));      // ⋒
        m.put("Cup", new Sym(0x22D3, MathClass.BIN));      // ⋓
        m.put("sqcap", new Sym(0x2293, MathClass.BIN));    // ⊓
        m.put("sqcup", new Sym(0x2294, MathClass.BIN));    // ⊔
        m.put("uplus", new Sym(0x228E, MathClass.BIN));    // ⊎
        m.put("wedge", new Sym(0x2227, MathClass.BIN));    // ∧
        m.put("vee", new Sym(0x2228, MathClass.BIN));      // ∨
        m.put("land", new Sym(0x2227, MathClass.BIN));     // ∧ alias
        m.put("lor", new Sym(0x2228, MathClass.BIN));      // ∨ alias
        m.put("setminus", new Sym(0x2216, MathClass.BIN)); // ∖
        m.put("smallsetminus", new Sym(0x2216, MathClass.BIN)); // ∖
        m.put("wr", new Sym(0x2240, MathClass.BIN));       // ≀
        m.put("amalg", new Sym(0x2A3F, MathClass.BIN));    // ⨿
        m.put("oplus", new Sym(0x2295, MathClass.BIN));    // ⊕
        m.put("ominus", new Sym(0x2296, MathClass.BIN));   // ⊖
        m.put("otimes", new Sym(0x2297, MathClass.BIN));   // ⊗
        m.put("oslash", new Sym(0x2298, MathClass.BIN));   // ⊘
        m.put("odot", new Sym(0x2299, MathClass.BIN));     // ⊙
        m.put("circledcirc", new Sym(0x229A, MathClass.BIN));  // ⊚
        m.put("circledast", new Sym(0x229B, MathClass.BIN));   // ⊛
        m.put("circleddash", new Sym(0x229D, MathClass.BIN));  // ⊝
        m.put("boxplus", new Sym(0x229E, MathClass.BIN));  // ⊞
        m.put("boxminus", new Sym(0x229F, MathClass.BIN)); // ⊟
        m.put("boxtimes", new Sym(0x22A0, MathClass.BIN)); // ⊠
        m.put("boxdot", new Sym(0x22A1, MathClass.BIN));   // ⊡
        m.put("dagger", new Sym(0x2020, MathClass.BIN));   // †
        m.put("ddagger", new Sym(0x2021, MathClass.BIN));  // ‡
        m.put("diamond", new Sym(0x22C4, MathClass.BIN));  // ⋄
        m.put("dotplus", new Sym(0x2214, MathClass.BIN));  // ∔
        m.put("bigtriangleup", new Sym(0x25B3, MathClass.BIN));   // △
        m.put("bigtriangledown", new Sym(0x25BD, MathClass.BIN)); // ▽
        m.put("triangleleft", new Sym(0x25C3, MathClass.BIN));    // ◃
        m.put("triangleright", new Sym(0x25B9, MathClass.BIN));   // ▹
        // amssymb's filled partners of the two above, at the same small size (U+25B8 and
        // U+25C2, BLACK RIGHT-/LEFT-POINTING SMALL TRIANGLE), and like amssymb's
        // \vartriangleright they are relations. Checked at the source by Lattice
        // (stafficy/35714): amssymb declares both \mathrel, at MSAM10 slots 0x49/0x4A, and
        // msam10.afm gives them the same 611x579 ink bounds as their unfilled \vartriangle
        // partners; in the bundled font U+25B8/U+25C2 are about 25.5x28.8 ink at 40 units/em,
        // close to \vartriangle's 28.9x26.8 (the large U+25B6/U+25C0 are 42.4x48.0).
        // unicode-math differs on purpose: it maps the commands to the LARGE triangles as
        // ORD. This table follows amssymb's size and spacing. A raw small triangle
        // deliberately gets this REL spacing too. Plan 2d5a59ad (lattex project).
        m.put("blacktriangleright", new Sym(0x25B8, MathClass.REL)); // ▸
        m.put("blacktriangleleft", new Sym(0x25C2, MathClass.REL));  // ◂
        m.put("barwedge", new Sym(0x22BC, MathClass.BIN));     // ⊼
        m.put("veebar", new Sym(0x22BB, MathClass.BIN));       // ⊻
        m.put("doublebarwedge", new Sym(0x2A5E, MathClass.BIN)); // ⩞
        m.put("curlywedge", new Sym(0x22CF, MathClass.BIN));   // ⋏
        m.put("curlyvee", new Sym(0x22CE, MathClass.BIN));     // ⋎
        m.put("intercal", new Sym(0x22BA, MathClass.BIN));     // ⊺
        m.put("divideontimes", new Sym(0x22C7, MathClass.BIN)); // ⋇
        m.put("ltimes", new Sym(0x22C9, MathClass.BIN));       // ⋉
        m.put("rtimes", new Sym(0x22CA, MathClass.BIN));       // ⋊
        m.put("leftthreetimes", new Sym(0x22CB, MathClass.BIN));  // ⋋
        m.put("rightthreetimes", new Sym(0x22CC, MathClass.BIN)); // ⋌
        // latexsym's triangles are BINARY operators (\mathbin in latexsym.sty), unlike
        // amssymb's \vartriangleleft & co, which are relations on the same glyphs. Both
        // are right for their own names; CLASS_TAGGED_SPELLINGS keeps these four from
        // deciding a pasted glyph's class. (Plan edbda088.)
        m.put("lhd", new Sym(0x22B2, MathClass.BIN));          // ⊲
        m.put("rhd", new Sym(0x22B3, MathClass.BIN));          // ⊳
        m.put("unlhd", new Sym(0x22B4, MathClass.BIN));        // ⊴
        m.put("unrhd", new Sym(0x22B5, MathClass.BIN));        // ⊵

        // -- Relations (MathClass.REL) ---------------------------------------
        m.put("leq", new Sym(0x2264, MathClass.REL));    // ≤
        m.put("le", new Sym(0x2264, MathClass.REL));     // alias
        m.put("geq", new Sym(0x2265, MathClass.REL));    // ≥
        m.put("ge", new Sym(0x2265, MathClass.REL));     // alias
        m.put("neq", new Sym(0x2260, MathClass.REL));    // ≠
        m.put("ne", new Sym(0x2260, MathClass.REL));     // alias
        m.put("leqslant", new Sym(0x2A7D, MathClass.REL));  // ⩽
        m.put("geqslant", new Sym(0x2A7E, MathClass.REL));  // ⩾
        m.put("equiv", new Sym(0x2261, MathClass.REL));  // ≡
        m.put("sim", new Sym(0x223C, MathClass.REL));    // ∼
        m.put("simeq", new Sym(0x2243, MathClass.REL));  // ≃
        m.put("cong", new Sym(0x2245, MathClass.REL));   // ≅
        m.put("approx", new Sym(0x2248, MathClass.REL)); // ≈
        m.put("approxeq", new Sym(0x224A, MathClass.REL)); // ≊
        m.put("asymp", new Sym(0x224D, MathClass.REL));  // ≍
        m.put("propto", new Sym(0x221D, MathClass.REL)); // ∝
        m.put("doteq", new Sym(0x2250, MathClass.REL));  // ≐
        m.put("doteqdot", new Sym(0x2251, MathClass.REL)); // ≑
        m.put("fallingdotseq", new Sym(0x2252, MathClass.REL)); // ≒
        m.put("risingdotseq", new Sym(0x2253, MathClass.REL));  // ≓
        m.put("circeq", new Sym(0x2257, MathClass.REL)); // ≗
        m.put("triangleq", new Sym(0x225C, MathClass.REL)); // ≜
        m.put("bumpeq", new Sym(0x224F, MathClass.REL)); // ≏
        m.put("Bumpeq", new Sym(0x224E, MathClass.REL)); // ≎
        m.put("prec", new Sym(0x227A, MathClass.REL));   // ≺
        m.put("succ", new Sym(0x227B, MathClass.REL));   // ≻
        m.put("preceq", new Sym(0x2AAF, MathClass.REL)); // ⪯
        m.put("succeq", new Sym(0x2AB0, MathClass.REL)); // ⪰
        m.put("precsim", new Sym(0x227E, MathClass.REL)); // ≾
        m.put("succsim", new Sym(0x227F, MathClass.REL)); // ≿
        m.put("precapprox", new Sym(0x2AB7, MathClass.REL)); // ⪷
        m.put("succapprox", new Sym(0x2AB8, MathClass.REL)); // ⪸
        m.put("ll", new Sym(0x226A, MathClass.REL));     // ≪
        m.put("gg", new Sym(0x226B, MathClass.REL));     // ≫
        m.put("lll", new Sym(0x22D8, MathClass.REL));    // ⋘
        m.put("ggg", new Sym(0x22D9, MathClass.REL));    // ⋙
        m.put("lessgtr", new Sym(0x2276, MathClass.REL)); // ≶
        m.put("gtrless", new Sym(0x2277, MathClass.REL)); // ≷
        m.put("lesseqgtr", new Sym(0x22DA, MathClass.REL)); // ⋚
        m.put("gtreqless", new Sym(0x22DB, MathClass.REL)); // ⋛
        m.put("lesssim", new Sym(0x2272, MathClass.REL)); // ≲
        m.put("gtrsim", new Sym(0x2273, MathClass.REL));  // ≳
        m.put("lessapprox", new Sym(0x2A85, MathClass.REL)); // ⪅
        m.put("gtrapprox", new Sym(0x2A86, MathClass.REL)); // ⪆
        m.put("lessdot", new Sym(0x22D6, MathClass.REL)); // ⋖
        m.put("gtrdot", new Sym(0x22D7, MathClass.REL));  // ⋗
        m.put("subset", new Sym(0x2282, MathClass.REL)); // ⊂
        m.put("supset", new Sym(0x2283, MathClass.REL)); // ⊃
        m.put("subseteq", new Sym(0x2286, MathClass.REL)); // ⊆
        m.put("supseteq", new Sym(0x2287, MathClass.REL)); // ⊇
        m.put("subsetneq", new Sym(0x228A, MathClass.REL)); // ⊊
        m.put("supsetneq", new Sym(0x228B, MathClass.REL)); // ⊋
        m.put("sqsubset", new Sym(0x228F, MathClass.REL)); // ⊏
        m.put("sqsupset", new Sym(0x2290, MathClass.REL)); // ⊐
        m.put("sqsubseteq", new Sym(0x2291, MathClass.REL)); // ⊑
        m.put("sqsupseteq", new Sym(0x2292, MathClass.REL)); // ⊒
        m.put("Subset", new Sym(0x22D0, MathClass.REL)); // ⋐ (amssymb; "compactly contained")
        m.put("Supset", new Sym(0x22D1, MathClass.REL)); // ⋑
        m.put("in", new Sym(0x2208, MathClass.REL));     // ∈
        m.put("ni", new Sym(0x220B, MathClass.REL));     // ∋
        m.put("owns", new Sym(0x220B, MathClass.REL));   // ∋ alias
        m.put("notin", new Sym(0x2209, MathClass.REL));  // ∉
        m.put("vdash", new Sym(0x22A2, MathClass.REL));  // ⊢
        m.put("dashv", new Sym(0x22A3, MathClass.REL));  // ⊣
        m.put("models", new Sym(0x22A8, MathClass.REL)); // ⊨
        m.put("vDash", new Sym(0x22A8, MathClass.REL));  // ⊨
        m.put("Vdash", new Sym(0x22A9, MathClass.REL));  // ⊩
        // The three bases of a \not precomposed negation that had no command, so their
        // PASTED glyph spaced as an Ord while its negation spaced as a relation (the
        // census in SmallGapsTest pins the parity; plan fc988bc4).
        m.put("VDash", new Sym(0x22AB, MathClass.REL));       // ⊫
        m.put("preccurlyeq", new Sym(0x227C, MathClass.REL)); // ≼
        m.put("succcurlyeq", new Sym(0x227D, MathClass.REL)); // ≽
        m.put("Vvdash", new Sym(0x22AA, MathClass.REL)); // ⊪
        m.put("perp", new Sym(0x22A5, MathClass.REL));   // ⊥
        m.put("parallel", new Sym(0x2225, MathClass.REL)); // ∥
        m.put("mid", new Sym(0x2223, MathClass.REL));    // ∣
        m.put("smile", new Sym(0x2323, MathClass.REL));  // ⌣
        m.put("frown", new Sym(0x2322, MathClass.REL));  // ⌢
        m.put("bowtie", new Sym(0x22C8, MathClass.REL)); // ⋈
        m.put("Join", new Sym(0x22C8, MathClass.REL));   // ⋈ alias
        m.put("multimap", new Sym(0x22B8, MathClass.REL)); // ⊸
        m.put("pitchfork", new Sym(0x22D4, MathClass.REL)); // ⋔
        m.put("between", new Sym(0x226C, MathClass.REL)); // ≬
        m.put("therefore", new Sym(0x2234, MathClass.REL)); // ∴
        m.put("because", new Sym(0x2235, MathClass.REL));   // ∵
        m.put("vartriangleleft", new Sym(0x22B2, MathClass.REL));  // ⊲
        m.put("vartriangleright", new Sym(0x22B3, MathClass.REL)); // ⊳
        m.put("trianglelefteq", new Sym(0x22B4, MathClass.REL));   // ⊴
        m.put("trianglerighteq", new Sym(0x22B5, MathClass.REL));  // ⊵
        m.put("coloneqq", new Sym(0x2254, MathClass.REL)); // ≔

        // -- Negation relations (precomposed) --------------------------------
        m.put("nleq", new Sym(0x2270, MathClass.REL));   // ≰
        m.put("ngeq", new Sym(0x2271, MathClass.REL));   // ≱
        m.put("nless", new Sym(0x226E, MathClass.REL));  // ≮
        m.put("ngtr", new Sym(0x226F, MathClass.REL));   // ≯
        m.put("nsim", new Sym(0x2241, MathClass.REL));   // ≁
        m.put("ncong", new Sym(0x2247, MathClass.REL));  // ≇
        m.put("nmid", new Sym(0x2224, MathClass.REL));   // ∤
        m.put("nparallel", new Sym(0x2226, MathClass.REL)); // ∦
        m.put("nprec", new Sym(0x2280, MathClass.REL));  // ⊀
        m.put("nsucc", new Sym(0x2281, MathClass.REL));  // ⊁
        m.put("nsubseteq", new Sym(0x2288, MathClass.REL)); // ⊈
        m.put("nsupseteq", new Sym(0x2289, MathClass.REL)); // ⊉
        m.put("nvdash", new Sym(0x22AC, MathClass.REL)); // ⊬
        m.put("nvDash", new Sym(0x22AD, MathClass.REL)); // ⊭
        m.put("nVdash", new Sym(0x22AE, MathClass.REL)); // ⊮
        m.put("nVDash", new Sym(0x22AF, MathClass.REL)); // ⊯
        m.put("ntriangleleft", new Sym(0x22EA, MathClass.REL));  // ⋪
        m.put("ntriangleright", new Sym(0x22EB, MathClass.REL)); // ⋫
        m.put("ntrianglelefteq", new Sym(0x22EC, MathClass.REL)); // ⋬
        m.put("ntrianglerighteq", new Sym(0x22ED, MathClass.REL)); // ⋭
        // The rest of amssymb's negated relations (and the unicode-math names for the
        // precomposed negations \not can produce), census-pinned in SmallGapsTest against
        // each code point's Unicode NAME and a real STIX glyph (plan fc988bc4). Registering
        // them here also makes the PASTED glyph a relation (CLASS_BY_CODEPOINT): a pasted
        // U+2244 used to space as an Ord. amssymb's \varsubsetneq & co and
        // \lvertneqq/\gvertneqq are NOT here: Unicode spells them only as a variation
        // sequence (base + U+FE00) and LatteX maps single code points, so they stay unknown
        // rather than be faked with the plain glyph.
        m.put("lneq", new Sym(0x2A87, MathClass.REL));      // ⪇
        m.put("gneq", new Sym(0x2A88, MathClass.REL));      // ⪈
        m.put("lneqq", new Sym(0x2268, MathClass.REL));     // ≨
        m.put("gneqq", new Sym(0x2269, MathClass.REL));     // ≩
        m.put("lnsim", new Sym(0x22E6, MathClass.REL));     // ⋦
        m.put("gnsim", new Sym(0x22E7, MathClass.REL));     // ⋧
        m.put("lnapprox", new Sym(0x2A89, MathClass.REL));  // ⪉
        m.put("gnapprox", new Sym(0x2A8A, MathClass.REL));  // ⪊
        m.put("nlesssim", new Sym(0x2274, MathClass.REL));  // ≴
        m.put("ngtrsim", new Sym(0x2275, MathClass.REL));   // ≵
        m.put("nlessgtr", new Sym(0x2278, MathClass.REL));  // ≸
        m.put("ngtrless", new Sym(0x2279, MathClass.REL));  // ≹
        m.put("npreceq", new Sym(0x22E0, MathClass.REL));   // ⋠
        m.put("nsucceq", new Sym(0x22E1, MathClass.REL));   // ⋡
        m.put("precneqq", new Sym(0x2AB5, MathClass.REL));  // ⪵
        m.put("succneqq", new Sym(0x2AB6, MathClass.REL));  // ⪶
        m.put("precnsim", new Sym(0x22E8, MathClass.REL));  // ⋨
        m.put("succnsim", new Sym(0x22E9, MathClass.REL));  // ⋩
        m.put("precnapprox", new Sym(0x2AB9, MathClass.REL)); // ⪹
        m.put("succnapprox", new Sym(0x2ABA, MathClass.REL)); // ⪺
        m.put("nsimeq", new Sym(0x2244, MathClass.REL));    // ≄
        m.put("napprox", new Sym(0x2249, MathClass.REL));   // ≉
        m.put("nasymp", new Sym(0x226D, MathClass.REL));    // ≭
        m.put("nequiv", new Sym(0x2262, MathClass.REL));    // ≢
        m.put("nsubset", new Sym(0x2284, MathClass.REL));   // ⊄
        m.put("nsupset", new Sym(0x2285, MathClass.REL));   // ⊅
        m.put("subsetneqq", new Sym(0x2ACB, MathClass.REL)); // ⫋
        m.put("supsetneqq", new Sym(0x2ACC, MathClass.REL)); // ⫌
        m.put("nsqsubseteq", new Sym(0x22E2, MathClass.REL)); // ⋢
        m.put("nsqsupseteq", new Sym(0x22E3, MathClass.REL)); // ⋣
        m.put("nni", new Sym(0x220C, MathClass.REL));       // ∌
        m.put("notni", new Sym(0x220C, MathClass.REL));     // ∌ alias

        // -- Arrows (MathClass.REL) ------------------------------------------
        m.put("leftarrow", new Sym(0x2190, MathClass.REL));  // ←
        m.put("gets", new Sym(0x2190, MathClass.REL));       // ← alias
        m.put("rightarrow", new Sym(0x2192, MathClass.REL)); // →
        m.put("to", new Sym(0x2192, MathClass.REL));         // → alias
        m.put("leftrightarrow", new Sym(0x2194, MathClass.REL)); // ↔
        m.put("Leftarrow", new Sym(0x21D0, MathClass.REL));  // ⇐
        m.put("Rightarrow", new Sym(0x21D2, MathClass.REL)); // ⇒
        m.put("Leftrightarrow", new Sym(0x21D4, MathClass.REL)); // ⇔
        m.put("uparrow", new Sym(0x2191, MathClass.REL));    // ↑
        m.put("downarrow", new Sym(0x2193, MathClass.REL));  // ↓
        m.put("updownarrow", new Sym(0x2195, MathClass.REL)); // ↕
        m.put("Uparrow", new Sym(0x21D1, MathClass.REL));    // ⇑
        m.put("Downarrow", new Sym(0x21D3, MathClass.REL));  // ⇓
        m.put("Updownarrow", new Sym(0x21D5, MathClass.REL)); // ⇕
        m.put("mapsto", new Sym(0x21A6, MathClass.REL));     // ↦
        m.put("longmapsto", new Sym(0x27FC, MathClass.REL)); // ⟼
        m.put("hookleftarrow", new Sym(0x21A9, MathClass.REL));  // ↩
        m.put("hookrightarrow", new Sym(0x21AA, MathClass.REL)); // ↪
        m.put("leftharpoonup", new Sym(0x21BC, MathClass.REL));  // ↼
        m.put("leftharpoondown", new Sym(0x21BD, MathClass.REL)); // ↽
        m.put("rightharpoonup", new Sym(0x21C0, MathClass.REL)); // ⇀
        m.put("rightharpoondown", new Sym(0x21C1, MathClass.REL)); // ⇁
        m.put("upharpoonleft", new Sym(0x21BF, MathClass.REL));  // ↿
        m.put("upharpoonright", new Sym(0x21BE, MathClass.REL)); // ↾
        m.put("downharpoonleft", new Sym(0x21C3, MathClass.REL)); // ⇃
        m.put("downharpoonright", new Sym(0x21C2, MathClass.REL)); // ⇂
        m.put("rightleftharpoons", new Sym(0x21CC, MathClass.REL)); // ⇌
        m.put("leftrightharpoons", new Sym(0x21CB, MathClass.REL)); // ⇋
        m.put("longleftarrow", new Sym(0x27F5, MathClass.REL));  // ⟵
        m.put("longrightarrow", new Sym(0x27F6, MathClass.REL)); // ⟶
        m.put("longleftrightarrow", new Sym(0x27F7, MathClass.REL)); // ⟷
        m.put("Longleftarrow", new Sym(0x27F8, MathClass.REL));  // ⟸
        m.put("Longrightarrow", new Sym(0x27F9, MathClass.REL)); // ⟹
        m.put("Longleftrightarrow", new Sym(0x27FA, MathClass.REL)); // ⟺
        // Logic aliases real authors write (wild-corpus GAP tier):
        m.put("implies", new Sym(0x27F9, MathClass.REL)); // ⟹ = \Longrightarrow
        m.put("iff", new Sym(0x27FA, MathClass.REL));     // ⟺ = \Longleftrightarrow
        m.put("nearrow", new Sym(0x2197, MathClass.REL));    // ↗
        m.put("searrow", new Sym(0x2198, MathClass.REL));    // ↘
        m.put("swarrow", new Sym(0x2199, MathClass.REL));    // ↙
        m.put("nwarrow", new Sym(0x2196, MathClass.REL));    // ↖
        m.put("leadsto", new Sym(0x21DD, MathClass.REL));    // ⇝
        m.put("rightsquigarrow", new Sym(0x21DD, MathClass.REL)); // ⇝
        m.put("leftrightsquigarrow", new Sym(0x21AD, MathClass.REL)); // ↭
        m.put("twoheadleftarrow", new Sym(0x219E, MathClass.REL));  // ↞
        m.put("twoheadrightarrow", new Sym(0x21A0, MathClass.REL)); // ↠
        m.put("leftarrowtail", new Sym(0x21A2, MathClass.REL));  // ↢
        m.put("rightarrowtail", new Sym(0x21A3, MathClass.REL)); // ↣
        m.put("looparrowleft", new Sym(0x21AB, MathClass.REL));  // ↫
        m.put("looparrowright", new Sym(0x21AC, MathClass.REL)); // ↬
        m.put("curvearrowleft", new Sym(0x21B6, MathClass.REL)); // ↶
        m.put("curvearrowright", new Sym(0x21B7, MathClass.REL)); // ↷
        m.put("circlearrowleft", new Sym(0x21BA, MathClass.REL));  // ↺
        m.put("circlearrowright", new Sym(0x21BB, MathClass.REL)); // ↻
        m.put("Lsh", new Sym(0x21B0, MathClass.REL));        // ↰
        m.put("Rsh", new Sym(0x21B1, MathClass.REL));        // ↱
        m.put("leftleftarrows", new Sym(0x21C7, MathClass.REL));   // ⇇
        m.put("rightrightarrows", new Sym(0x21C9, MathClass.REL)); // ⇉
        m.put("leftrightarrows", new Sym(0x21C6, MathClass.REL));  // ⇆
        m.put("rightleftarrows", new Sym(0x21C4, MathClass.REL));  // ⇄
        m.put("upuparrows", new Sym(0x21C8, MathClass.REL));       // ⇈
        m.put("downdownarrows", new Sym(0x21CA, MathClass.REL));   // ⇊
        m.put("Lleftarrow", new Sym(0x21DA, MathClass.REL)); // ⇚
        m.put("Rrightarrow", new Sym(0x21DB, MathClass.REL)); // ⇛
        m.put("dashrightarrow", new Sym(0x21E2, MathClass.REL)); // ⇢ (amssymb)
        m.put("dashleftarrow", new Sym(0x21E0, MathClass.REL));  // ⇠ (amssymb)
        // amssymb defines \restriction as \\upharpoonright (a relation), the
        // "restricted to" mark in f\restriction A.
        m.put("restriction", new Sym(0x21BE, MathClass.REL)); // ↾
        // Negated arrows.
        m.put("nleftarrow", new Sym(0x219A, MathClass.REL));  // ↚
        m.put("nrightarrow", new Sym(0x219B, MathClass.REL)); // ↛
        m.put("nleftrightarrow", new Sym(0x21AE, MathClass.REL)); // ↮
        m.put("nLeftarrow", new Sym(0x21CD, MathClass.REL));  // ⇍
        m.put("nRightarrow", new Sym(0x21CF, MathClass.REL)); // ⇏
        m.put("nLeftrightarrow", new Sym(0x21CE, MathClass.REL)); // ⇎

        // -- Ordinary symbols (MathClass.ORD) --------------------------------
        m.put("infty", new Sym(0x221E, MathClass.ORD));   // ∞
        m.put("partial", new Sym(0x2202, MathClass.ORD)); // ∂
        m.put("nabla", new Sym(0x2207, MathClass.ORD));   // ∇
        m.put("hbar", new Sym(0x210F, MathClass.ORD));    // ℏ
        m.put("hslash", new Sym(0x210F, MathClass.ORD));  // ℏ
        m.put("ell", new Sym(0x2113, MathClass.ORD));     // ℓ
        m.put("Re", new Sym(0x211C, MathClass.ORD));      // ℜ
        m.put("Im", new Sym(0x2111, MathClass.ORD));      // ℑ
        m.put("wp", new Sym(0x2118, MathClass.ORD));      // ℘
        m.put("aleph", new Sym(0x2135, MathClass.ORD));   // ℵ
        m.put("beth", new Sym(0x2136, MathClass.ORD));    // ℶ
        m.put("gimel", new Sym(0x2137, MathClass.ORD));   // ℷ
        m.put("daleth", new Sym(0x2138, MathClass.ORD));  // ℸ
        m.put("forall", new Sym(0x2200, MathClass.ORD));  // ∀
        m.put("exists", new Sym(0x2203, MathClass.ORD));  // ∃
        m.put("nexists", new Sym(0x2204, MathClass.ORD)); // ∄
        m.put("emptyset", new Sym(0x2205, MathClass.ORD)); // ∅
        m.put("varnothing", new Sym(0x2205, MathClass.ORD)); // ∅
        m.put("complement", new Sym(0x2201, MathClass.ORD)); // ∁
        m.put("angle", new Sym(0x2220, MathClass.ORD));   // ∠
        m.put("measuredangle", new Sym(0x2221, MathClass.ORD)); // ∡
        m.put("sphericalangle", new Sym(0x2222, MathClass.ORD)); // ∢
        m.put("triangle", new Sym(0x25B3, MathClass.ORD)); // △
        m.put("triangledown", new Sym(0x25BD, MathClass.ORD)); // ▽
        m.put("square", new Sym(0x25A1, MathClass.ORD));  // □
        m.put("Box", new Sym(0x25A1, MathClass.ORD));     // □ (amssymb: \Box = \square; the d'Alembertian)
        m.put("Bbbk", new Sym(0x1D55C, MathClass.ORD));   // 𝕜 (amssymb; = \mathbb{k})
        m.put("blacksquare", new Sym(0x25A0, MathClass.ORD)); // ■
        m.put("lozenge", new Sym(0x25CA, MathClass.ORD)); // ◊
        m.put("blacklozenge", new Sym(0x29EB, MathClass.ORD)); // ⧫
        m.put("bigstar", new Sym(0x2605, MathClass.ORD)); // ★
        m.put("diamondsuit", new Sym(0x2662, MathClass.ORD)); // ♢
        m.put("heartsuit", new Sym(0x2661, MathClass.ORD)); // ♡
        m.put("spadesuit", new Sym(0x2660, MathClass.ORD)); // ♠
        m.put("clubsuit", new Sym(0x2663, MathClass.ORD)); // ♣
        m.put("flat", new Sym(0x266D, MathClass.ORD));    // ♭
        m.put("natural", new Sym(0x266E, MathClass.ORD)); // ♮
        m.put("sharp", new Sym(0x266F, MathClass.ORD));   // ♯
        m.put("neg", new Sym(0x00AC, MathClass.ORD));     // ¬
        m.put("lnot", new Sym(0x00AC, MathClass.ORD));    // ¬
        m.put("top", new Sym(0x22A4, MathClass.ORD));     // ⊤
        m.put("bot", new Sym(0x22A5, MathClass.ORD));     // ⊥
        m.put("surd", new Sym(0x221A, MathClass.ORD));    // √
        // The reverse solidus, as the delimiter form already draws it; U+2216 is \setminus's
        // SET MINUS, and sharing it also left a pasted ∖'s class to Map.copyOf iteration
        // order (Ord here, Bin for \setminus). Audit cb3b4518 F11.
        m.put("backslash", new Sym(0x5C, MathClass.ORD)); // \
        m.put("prime", new Sym(0x2032, MathClass.ORD));   // ′
        m.put("mho", new Sym(0x2127, MathClass.ORD));     // ℧
        m.put("Finv", new Sym(0x2132, MathClass.ORD));    // Ⅎ
        m.put("Game", new Sym(0x2141, MathClass.ORD));    // ⅁
        m.put("eth", new Sym(0x00F0, MathClass.ORD));     // ð
        m.put("circledR", new Sym(0x00AE, MathClass.ORD)); // ®
        m.put("circledS", new Sym(0x24C8, MathClass.ORD)); // Ⓢ
        m.put("checkmark", new Sym(0x2713, MathClass.ORD)); // ✓
        m.put("maltese", new Sym(0x2720, MathClass.ORD)); // ✠
        m.put("imath", new Sym(0x0131, MathClass.ORD));   // ı
        m.put("jmath", new Sym(0x0237, MathClass.ORD));   // ȷ
        // \aa is the letter å (a-with-ring, U+00E5), a single precomposed code
        // point — NOT \mathring{a} (which composes a ring accent over an 'a'). STIX
        // Two Math carries the precomposed glyph (verified: U+00E5 -> "aring"), so
        // it rides the ordinary symbol path (SymbolCoverageTest asserts the glyph).
        m.put("aa", new Sym(0x00E5, MathClass.ORD));       // å

        // -- Dots ------------------------------------------------------------
        m.put("cdots", new Sym(0x22EF, MathClass.INNER)); // ⋯
        m.put("ldots", new Sym(0x2026, MathClass.INNER)); // …
        m.put("dots", new Sym(0x2026, MathClass.INNER));  // … alias
        // amsmath's semantic dots family (wild-corpus GAP tier): binary/rel
        // contexts get centered dots, comma/list contexts baseline dots.
        m.put("dotsb", new Sym(0x22EF, MathClass.INNER)); // ⋯ (between operators)
        m.put("dotsi", new Sym(0x22EF, MathClass.INNER)); // ⋯ (between integrals)
        m.put("dotsc", new Sym(0x2026, MathClass.INNER)); // … (between commas)
        m.put("dotso", new Sym(0x2026, MathClass.INNER)); // … (other)
        m.put("vdots", new Sym(0x22EE, MathClass.ORD));   // ⋮
        m.put("ddots", new Sym(0x22F1, MathClass.ORD));   // ⋱

        // -- Punctuation -----------------------------------------------------
        m.put("colon", new Sym(0x003A, MathClass.PUNCT)); // : (punctuation spacing)

        // \# — cardinality notation (\#E(\mathbb{F}_p)-style group orders), common
        // in harvested number-theory sources. Lexes as a single-character control
        // sequence on the same path as \{ / \| below, so a SYMBOLS entry is all it
        // needs: CommandRegistry derives its SYMBOL descriptor (and therefore its
        // grammar, index row, suggestion candidacy, and macro reservation) from
        // this table. ASCII '#' (U+0023) is an ordinary symbol — not a delimiter,
        // so it stays out of delimiterCodePointFor and cannot follow \left/\right.
        m.put("#", new Sym('#', MathClass.ORD));

        // \% \& \_ \$ — the rest of LaTeX's escapable specials. Standard LaTeX
        // escapes SEVEN characters to their literal glyph: \# \$ \% \& \_ \{ \}.
        // Three of them (\# above, \{ and \} below) already had rows; these four
        // did not, so \% and \& — ordinary, correct LaTeX that harvested sources
        // carry constantly ("50\%", "A \& B") — reached the unknown-command throw.
        // That was LOUD, so never silent corruption, but it rejected valid input.
        //
        // EVIDENCE NOTE, stated plainly: there is no TeX engine on this build
        // machine, so none of this is a pdflatex differential. The semantics
        // asserted are the DOCUMENTED, uncontroversial behavior of these four
        // control symbols — a literal %, &, _, $ glyph, ordinary (mathord) atom
        // class. What IS machine-verified here is the LatteX side: the glyphs
        // exist in bundled STIX Two Math (SymbolCoverageTest fails the build for
        // any table code point without a real glyph, never a <text> fallback),
        // and NonLetterEscapeCensusTest pins the atom, class and rendered output.
        //
        // Ordinary symbols, NOT delimiters: none is in delimiterCodePointFor, so
        // none may follow \left/\right. The escaped forms also stay distinct from
        // the bare characters, which the lexer/parser own separately — bare '_'
        // is the subscript operator and bare '&' is the matrix column separator,
        // while \_ and \& are literal content. CLASS_BY_CODEPOINT excludes ASCII,
        // so these four rows cannot reclassify any pasted literal character.
        m.put("%", new Sym('%', MathClass.ORD));
        m.put("&", new Sym('&', MathClass.ORD));
        m.put("_", new Sym('_', MathClass.ORD));
        m.put("$", new Sym('$', MathClass.ORD));

        // -- Delimiters usable as ordinary symbols (outside \left..\right) ---
        m.put("{", new Sym('{', MathClass.OPEN));
        m.put("}", new Sym('}', MathClass.CLOSE));
        m.put("|", new Sym(0x2016, MathClass.ORD));       // \| is the double bar ‖ (synonym of \Vert)
        m.put("Vert", new Sym(0x2016, MathClass.ORD));    // ‖
        // \vert is the plain bar | as an ORDINARY symbol, the single-bar twin of \Vert:
        // fontmath.ltx declares \vert as \delimiter"26A30C, a delimiter that is ALSO a
        // math character of class 0 (Ord), so h\vert_{Z=1} is h|_{Z=1}. LatteX used to
        // accept it only after \left/\right/\middle/\big. Its delimiter role is unchanged
        // (CommandRegistry.delimiterCodePointFor). Plan 636d214f.
        m.put("vert", new Sym('|', MathClass.ORD));       // |
        // amsmath's paired bars: the SAME glyphs as \vert / \Vert, but class-tagged as an
        // opening and a closing atom (amsmath: \lvert = \mathopen|), which is the whole
        // reason they exist - |x| and \|x\| space as a fence, not as two Ords. They are
        // also delimiters (CommandRegistry.delimiterCodePointFor), so \left\lVert and
        // \bigl\lvert work. lVert/rVert are in CLASS_TAGGED_SPELLINGS. Plan edbda088.
        m.put("lvert", new Sym('|', MathClass.OPEN));     // |
        m.put("rvert", new Sym('|', MathClass.CLOSE));    // |
        m.put("lVert", new Sym(0x2016, MathClass.OPEN));  // ‖
        m.put("rVert", new Sym(0x2016, MathClass.CLOSE)); // ‖
        m.put("langle", new Sym(0x27E8, MathClass.OPEN)); // ⟨
        m.put("rangle", new Sym(0x27E9, MathClass.CLOSE)); // ⟩
        // Plain TeX's \lgroup and \rgroup, the flat-ended group brackets (U+27EE and U+27EF,
        // MATHEMATICAL LEFT/RIGHT FLATTENED PARENTHESIS). Plan 2d5a59ad (lattex project).
        m.put("lgroup", new Sym(0x27EE, MathClass.OPEN)); // ⟮
        m.put("rgroup", new Sym(0x27EF, MathClass.CLOSE)); // ⟯
        // stmaryrd double brackets. STIX Two Math carries the dedicated Unicode
        // glyphs, so these are real opening/closing atoms rather than a kerned
        // "[\![" approximation (2026-07-23 math.PR wild-corpus survey).
        m.put("llbracket", new Sym(0x27E6, MathClass.OPEN)); // ⟦
        m.put("rrbracket", new Sym(0x27E7, MathClass.CLOSE)); // ⟧
        m.put("lfloor", new Sym(0x230A, MathClass.OPEN)); // ⌊
        m.put("rfloor", new Sym(0x230B, MathClass.CLOSE)); // ⌋
        m.put("lceil", new Sym(0x2308, MathClass.OPEN));  // ⌈
        m.put("rceil", new Sym(0x2309, MathClass.CLOSE)); // ⌉
        m.put("ulcorner", new Sym(0x231C, MathClass.OPEN)); // ⌜
        m.put("urcorner", new Sym(0x231D, MathClass.CLOSE)); // ⌝
        m.put("llcorner", new Sym(0x231E, MathClass.OPEN)); // ⌞
        m.put("lrcorner", new Sym(0x231F, MathClass.CLOSE)); // ⌟
        m.put("lbrace", new Sym('{', MathClass.OPEN));
        m.put("rbrace", new Sym('}', MathClass.CLOSE));
        m.put("lbrack", new Sym('[', MathClass.OPEN));
        m.put("rbrack", new Sym(']', MathClass.CLOSE));

        return Map.copyOf(m);
    }


    /**
     * The text-family commands captured whole at lex time (so their inter-word
     * spaces survive math mode's whitespace stripping): {@code \text} and its
     * shape variants, plus the math-mode upright {@code \mathrm}.
     */
    static final Map<String, TextStyle> TEXT_COMMANDS = Map.of(
        "text", TextStyle.ROMAN,
        "textrm", TextStyle.ROMAN,
        "mathrm", TextStyle.ROMAN,
        // \textnormal takes \text semantics: LaTeX defines it as the document's
        // normal text font inside math, which — absent any document-class bold or
        // italic override, which this renderer does not model — is exactly the
        // upright roman \text/\textrm already produce.
        "textnormal", TextStyle.ROMAN,
        // \hbox{...}: TeX's horizontal box, whose content is set in TEXT mode - the
        // primitive underneath \mbox and \text. Plain-TeX-trained authors write it
        // directly (\quad\hbox{and}\quad), so it takes \text's contract whole: upright
        // roman, spaces significant, $...$ re-enters math. Plan edbda088.
        "hbox", TextStyle.ROMAN,
        "textbf", TextStyle.BOLD,
        "textit", TextStyle.ITALIC,
        "texttt", TextStyle.MONO);

    /** The fixed properties of a supported environment (delimiters + layout kind). */
    record EnvSpec(int leftDelim, int rightDelim, MatrixKind kind, ColumnAlign uniform) {
    }

    static final int NO_DELIM = Fenced.NULL_DELIMITER;

    /** The supported grid environments and their enclosing delimiters. */
    /**
     * The display environments LaTeX NUMBERS, and whose number LatteX does not render.
     *
     * <p>Each one has an explicitly-unnumbered starred twin in {@link #ENVIRONMENTS} that maps to an
     * IDENTICAL spec — which is exactly why this set has to exist as data rather than being derived
     * downstream: after parse, {@code align} and {@code align*} are indistinguishable, so nothing
     * later can tell which of the two the author wrote.
     *
     * <p>Membership is not a style choice: a name belongs here iff LaTeX numbers it and
     * {@code ENVIRONMENTS} also carries its starred form (plus {@code equation}, whose starred form
     * predates it). A guard test pins that derivation so a seventh numbered environment cannot be
     * added without either joining this set or failing loudly.
     */
    static final java.util.Set<String> NUMBERED_ENVIRONMENTS =
        java.util.Set.of("equation", "align", "alignat", "eqnarray", "gather", "multline");

    static final Map<String, EnvSpec> ENVIRONMENTS = Map.ofEntries(
        Map.entry("matrix", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.MATRIX, ColumnAlign.CENTER)),
        Map.entry("pmatrix", new EnvSpec('(', ')', MatrixKind.MATRIX, ColumnAlign.CENTER)),
        Map.entry("bmatrix", new EnvSpec('[', ']', MatrixKind.MATRIX, ColumnAlign.CENTER)),
        Map.entry("Bmatrix", new EnvSpec('{', '}', MatrixKind.MATRIX, ColumnAlign.CENTER)),
        Map.entry("vmatrix", new EnvSpec('|', '|', MatrixKind.MATRIX, ColumnAlign.CENTER)),
        Map.entry("Vmatrix", new EnvSpec(0x2016, 0x2016, MatrixKind.MATRIX, ColumnAlign.CENTER)),
        Map.entry("smallmatrix", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.SMALL, ColumnAlign.CENTER)),
        Map.entry("array", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ARRAY, ColumnAlign.CENTER)),
        // subarray: amsmath's single-column limit stack, the SAME grid \substack builds
        // (MatrixKind.SUBSTACK — script style, tightened inter-row gaps, no edge padding),
        // reached through a \begin/\end instead of a brace argument. It carries a MANDATORY
        // one-letter {c}/{l} column spec that EnvironmentParser reads into a synthesised
        // declared-column spec (as eqnarray does), so the uniform field below is unused.
        // LaTeXML expands \substack into \begin{subarray}{c}…\end{subarray}, which is why
        // this shape turns up in harvested corpora (a limit stack under \sum).
        Map.entry("subarray", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.SUBSTACK, ColumnAlign.CENTER)),
        Map.entry("cases", new EnvSpec('{', NO_DELIM, MatrixKind.CASES, ColumnAlign.LEFT)),
        // eqnarray: a fixed 3-column right/center/left grid (LHS, relation, RHS). It
        // reuses ARRAY's machinery but takes NO user column spec — EnvironmentParser
        // synthesises the fixed [RIGHT, CENTER, LEFT] aligns, keyed on the env name.
        // The starred form differs only in numbering, which LatteX does not render.
        Map.entry("eqnarray", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ARRAY, ColumnAlign.CENTER)),
        Map.entry("eqnarray*", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ARRAY, ColumnAlign.CENTER)),
        // alignat: like align (alternating right/left column pairs) but with a MANDATORY
        // {n} column-pair count that EnvironmentParser reads-and-discards before the body.
        Map.entry("alignat", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ALIGN, ColumnAlign.RIGHT)),
        Map.entry("alignat*", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ALIGN, ColumnAlign.RIGHT)),
        // Aligned-equation environments. align/aligned use alternating right/left
        // column pairs (the per-column alignment is derived in EnvironmentParser by
        // kind, so the uniform field is unused here); gather is a single centred
        // column. The starred forms differ only in equation numbering, which LatteX
        // does not render — so they map to the same spec, and the UNSTARRED form emits a
        // dropped-the-number note through Diagnostics.caveats (lattex/868). Same spec, not
        // same silence.
        Map.entry("align", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ALIGN, ColumnAlign.RIGHT)),
        Map.entry("align*", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ALIGN, ColumnAlign.RIGHT)),
        Map.entry("aligned", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ALIGN, ColumnAlign.RIGHT)),
        Map.entry("gather", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.GATHER, ColumnAlign.CENTER)),
        Map.entry("gather*", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.GATHER, ColumnAlign.CENTER)),
        // The INNER forms (plan edbda088): amsmath's gathered and alignedat and
        // mathtools' multlined are the box-building twins of gather / alignat / multline,
        // used inside another display. Standalone they lay out exactly as their display
        // twin, so each reuses that kind; like aligned/split they take the optional
        // [t]/[b]/[c] position argument (read and ignored in EnvironmentParser), and
        // alignedat additionally takes alignat's mandatory {n}. None is numbered.
        Map.entry("gathered", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.GATHER, ColumnAlign.CENTER)),
        Map.entry("alignedat", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ALIGN, ColumnAlign.RIGHT)),
        Map.entry("multlined", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.MULTLINE, ColumnAlign.CENTER)),
        // split: a single equation broken over lines, aligned on the relation (the &) —
        // identical layout to aligned, so it reuses the ALIGN kind. Always used inside a
        // host display in LaTeX; LatteX renders it standalone too.
        Map.entry("split", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.ALIGN, ColumnAlign.RIGHT)),
        // multline: one long equation with NO alignment column — first line flush-left, last
        // flush-right, middle centred (applied per-row in layout). The starred form differs
        // only in numbering, which LatteX does not render — the unstarred form says so through
        // Diagnostics.caveats (lattex/868) rather than dropping it silently.
        Map.entry("multline", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.MULTLINE, ColumnAlign.CENTER)),
        Map.entry("multline*", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.MULTLINE, ColumnAlign.CENTER)),
        // equation*/displaymath: a single centred display line — structurally a one-row gather,
        // which is why they reuse GATHER rather than earning a kind (plan 4f1ffc87).
        //
        // WHY THESE TWO AND NOT `equation`. Both are EXPLICITLY UNNUMBERED: neither spelling
        // promises a number, so rendering them carries no omission and needs no caveat. The
        // NUMBERED `equation` is deliberately absent here and still throws Unknown environment,
        // pending a crew ruling (lattex/865): the crew made it binding that a numbered form must
        // state or implement its numbering rather than drop it silently — and the measurement
        // that complicates it is that `align`, `gather`, `multline` and `eqnarray` ALREADY drop
        // it silently today (render of `align` is byte-identical to `align*`). Adding `equation`
        // silently would deepen that; adding it with a caveat while its five siblings stay quiet
        // would be arbitrary. Neither is mine to choose, so this commit closes only the half
        // that is uncontested under every option.
        // `equation`: LaTeX NUMBERS this one. LatteX renders it identically to equation* and says so
        // through Diagnostics.caveats rather than silently (ruling lattex/868 via PROJECT/stafficy
        // 25843): unnumbered-and-SILENT is not support, unnumbered-and-STATED is.
        Map.entry("equation", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.GATHER, ColumnAlign.CENTER)),
        Map.entry("equation*", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.GATHER, ColumnAlign.CENTER)),
        Map.entry("displaymath", new EnvSpec(NO_DELIM, NO_DELIM, MatrixKind.GATHER, ColumnAlign.CENTER)));
}
