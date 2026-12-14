package com.lattex.api;

import com.lattex.layout.RenderWorkBudget;

import java.util.List;

import java.util.ArrayList;

import com.lattex.font.SfntFont;
import com.lattex.layout.Layout;
import com.lattex.layout.LayoutContext;
import com.lattex.layout.LayoutEngine;
import com.lattex.layout.PositionedGlyph;
import com.lattex.parse.MathNode;
import com.lattex.parse.SubstituteExpansion;
import com.lattex.parse.SumExpansion;
import com.lattex.parse.MathNode.Accent;
import com.lattex.parse.MathNode.Atom;
import com.lattex.parse.MathNode.BigOperator;
import com.lattex.parse.MathNode.Fenced;
import com.lattex.parse.MathNode.Fraction;
import com.lattex.parse.MathNode.MathList;
import com.lattex.parse.MathNode.Matrix;
import com.lattex.parse.MathNode.OperatorName;
import com.lattex.parse.MathNode.Phantom;
import com.lattex.parse.MathNode.Radical;
import com.lattex.parse.MathNode.Spacing;
import com.lattex.parse.MathNode.StyledMath;
import com.lattex.parse.MathNode.SupSub;
import com.lattex.parse.MathNode.TextRun;
import com.lattex.parse.Effect;
import com.lattex.parse.EffectSpec;
import com.lattex.parse.MathParser;
import com.lattex.parse.MathSyntaxException;
import com.lattex.parse.Semantics;
import com.lattex.parse.Trigger;
import com.lattex.svg.SvgEmitter;
import java.util.Locale;
import java.util.Map;

/**
 * LatteX — render LaTeX math to SVG.
 *
 * <p>Renders math to self-contained SVG using a bundled OFL math font
 * (STIX Two Math), emitting glyphs as inline filled {@code <path>}s in a
 * minimal, sanitizer-safe element subset. Zero runtime dependencies.
 *
 * <p><strong>A pure typesetter by default.</strong> LatteX lays out the math it is
 * given and computes nothing from it. The one exception is opt-in and doubly gated:
 * an {@code fx.*=unfold} effect can pre-render a bounded {@code \sum} into its explicit
 * terms ({@link com.lattex.parse.SumExpansion}), but ONLY when the host enables
 * {@link RenderOptions#interactiveExpansion()} (default {@code false}) AND the equation
 * opted in with the directive. With the flag off — the default — that pass never runs
 * and the directive degrades inert; a plain render is byte-identical to today.
 *
 * <p><strong>Status:</strong> the full font &rarr; parse &rarr; layout &rarr; SVG
 * pipeline renders fractions, roots, sub/superscripts, big-operator limits,
 * scaled {@code \left..\right} delimiters, accents, named operators,
 * {@code \text} mode, font-variant alphabets, and 250+ symbols/relations/arrows
 * (KaTeX-gap Tier-1 &amp; Tier-2 complete). Output stays within the minimal,
 * sanitizer-safe SVG alphabet by construction.
 */
public final class LatteX {

    /**
     * The reserved substring a caller tests for (plan 14579fe4, lattex project, rulings
     * stafficy/35665 and 35720): a render that drew the font's missing-glyph box ends its
     * aria-label with {@code " (missing glyph: U+XXXX, U+YYYY)"}, naming the characters the
     * author typed, in order of first appearance, each once, at most eight then
     * {@code ", +N more"}. No clean render contains it: author text that spells it (a
     * {@code \text} label, an {@code a11y.label}) has a zero-width space U+200B put after the
     * word "glyph" once the text is normalised, which a screen reader does not voice and
     * which breaks the match. The mark is text of the one aria-label the SVG root already
     * carries, inside the emitter's minimal subset (CONTRIBUTING section 5).
     */
    public static final String MISSING_GLYPH_MARK = "(missing glyph: U+";

    /** Default display font size, in user units (px at 1:1). */
    public static final double DISPLAY_FONT_SIZE = 40.0;

    /**
     * Upper bound for {@link #renderFragment(String, double)}'s {@code fontSizePx}
     * (plan cfd12523). Derived from {@link RenderOptions#MAX_SCALE} applied to
     * {@link #DISPLAY_FONT_SIZE}, so a raw fragment size and a scaled render agree on
     * the largest single formula: {@code 20 × 40 = 800} user units.
     */
    public static final double MAX_FRAGMENT_FONT_SIZE = RenderOptions.MAX_SCALE * DISPLAY_FONT_SIZE;

    // The bundled font is immutable and ~1.5 MB; parse it once, lazily.
    private static final class FontHolder {
        static final SfntFont FONT = SfntFont.loadBundled();
    }

    private LatteX() {
    }

    /**
     * Render a LaTeX math expression to a self-contained SVG document.
     *
     * @param latex the LaTeX math source (without surrounding {@code $} delimiters)
     * @return the SVG document
     */

    /**
     * L6.1 — the never-throw floor (plan lattex-containment-diagnostics): every public
     * render entry runs its post-parse pipeline (layout + emit) inside this boundary.
     * Contract: {@link MathSyntaxException} (including the layout depth guard's) passes
     * through UNTOUCHED — the typed channel consumers already catch; any OTHER
     * {@code RuntimeException} or {@code StackOverflowError} is contained into a
     * {@code MathSyntaxException} carrying the original failure as its cause, so an
     * {@code Error} can never escape onto a live page. {@code OutOfMemoryError} is
     * deliberately NOT caught (catching it lies about JVM state).
     */
    static <T> T containRender(java.util.function.Supplier<T> stage) {
        try {
            return stage.get();
        } catch (MathSyntaxException e) {
            throw e;
        } catch (StackOverflowError e) {
            // A compile-time constant on purpose (plan 28201def): this arm can run on a stack with
            // very little room left, and a run-time string concatenation is linked on first use,
            // which is exactly the kind of one-time work that overflows again there. The text is
            // what the arm below produces for an overflow, whose message is null.
            throw new MathSyntaxException(STACK_OVERFLOW_RENDER_FAILURE, e);
        } catch (RuntimeException e) {
            throw new MathSyntaxException("internal render failure ("
                + e.getClass().getSimpleName()
                + (e.getMessage() == null ? "" : ": " + e.getMessage()) + ")", e);
        }
    }

    private static final String STACK_OVERFLOW_RENDER_FAILURE = "internal render failure (StackOverflowError)";

    /**
     * Diagnostic render (L6.2, plan lattex-containment-diagnostics): the same SVG
     * {@link #render(String)} produces, plus a structured {@link Diagnostics} — and it
     * NEVER throws. This historical overload keeps its exact defaults, including the
     * empty SVG on failure.
     */
    public static RenderResult renderWithDiagnostics(String latex) {
        return renderWithDiagnostics(latex, RenderOptions.defaults());
    }

    /**
     * Diagnostic render with host options. Success is byte-identical to
     * {@link #render(String, RenderOptions)}. On failure, the host-only
     * {@link RenderOptions#renderErrors()} gate may replace the historical empty SVG
     * with a bounded inert error card; the original {@link Diagnostics} is preserved.
     * Throwing {@code render} behavior is unaffected, and source {@code \lx} options
     * cannot set or clear the outer host gate.
     *
     * @param latex the LaTeX math source
     * @param opts host render options; a null value is contained as a diagnostic bug
     * @return the render result, never {@code null}
     */
    public static RenderResult renderWithDiagnostics(String latex, RenderOptions opts) {
        RenderResult result = diagnosticRender(latex, opts);
        if (opts == null || !opts.renderErrors()
                || result.diagnostics().outcome() == Outcome.OK) {
            return result;
        }
        return renderedErrorFailSoft(result.diagnostics(),
            () -> RenderedErrorCard.render(latex, result.diagnostics(), FontHolder.FONT));
    }

    /** How many distinct unmapped code points a diagnostic names before it summarises. */
    private static final int MAX_UNMAPPED_REPORTED = 8;

    /**
     * The distinct author code points this layout drew {@code .notdef} for, in first-appearance
     * order, rendered as {@code U+XXXX} tokens — or {@code ""} when everything resolved.
     *
     * <p>Reads the EMITTED box tree rather than re-walking the parsed source. A second traversal
     * of the AST would be a mirrored predicate that can drift from what layout actually did, and
     * the defect being reported here is precisely "what was emitted disagrees with what was
     * claimed" — so the report must be derived from the emission itself. Only a layout site that
     * asked the font for AUTHOR text and got glyph id 0 marks a glyph, so construction glyphs
     * (delimiter pieces, radical surds, big-op symbols) are excluded by construction rather than
     * by a filter that could fall out of step with them.
     */
    /**
     * One caveat per DISTINCT numbered display environment the source used, in first-appearance
     * order; an empty list when the render carried none.
     *
     * <p>Mirrors {@link #unmappedReport} on purpose: derive the note from what the pipeline already
     * observed rather than re-deriving it from the source. The only difference is WHERE the
     * observation survives — an unmapped glyph is still visible in the layout, whereas an environment
     * name is erased at parse, so that one has to be handed out at the stage that still holds it.
     *
     * <p>It goes in {@code caveats} and NOT in {@code detail}. {@code detail} is documented as the
     * cleanliness discriminator ("" on every clean render), and a numbered environment IS a clean
     * render — the SVG is exactly what the page will serve. Routing this through {@code detail} would
     * make every existing empty-detail gate start reporting dirt on correct output, which is the
     * cross-cutting change the ruling refused.
     *
     * <p>De-duplicated because the caveat is about the OMISSION, not its multiplicity: three aligns
     * in one source drop three numbers for one reason, and a consumer rendering the list should not
     * show it three times.
     */
    private static List<String> numberedEnvironmentCaveats(List<String> numberedEnvironments) {
        if (numberedEnvironments.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String env : new java.util.LinkedHashSet<>(numberedEnvironments)) {
            out.add("\\begin{" + env + "} is numbered in LaTeX; LatteX rendered it without its "
                + "equation number. Use " + env + "* if the number is not wanted.");
        }
        return List.copyOf(out);
    }

    private static String unmappedReport(Layout layout) {
        java.util.LinkedHashSet<Integer> cps = new java.util.LinkedHashSet<>();
        for (PositionedGlyph g : layout.glyphs()) {
            if (g.unmappedCodePoint() != PositionedGlyph.MAPPED) {
                cps.add(g.unmappedCodePoint());
            }
        }
        if (cps.isEmpty()) {
            return "";
        }
        // Bounded like every other author-facing artifact here: a paste of a whole CJK paragraph
        // must not turn a one-line diagnostic into an unbounded string.
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (int cp : cps) {
            if (shown == MAX_UNMAPPED_REPORTED) {
                sb.append(", +").append(cps.size() - shown).append(" more");
                break;
            }
            if (shown > 0) {
                sb.append(", ");
            }
            sb.append(String.format(Locale.ROOT, "U+%04X", cp));
            shown++;
        }
        return sb.toString();
    }

    /**
     * Plan 14579fe4: with the host's strictGlyphs on, a glyph the font lacks fails the render
     * (render, renderStyledHtml and the tryRenderMath seam, which absorbs it as empty);
     * renderWithDiagnostics reports it as UNSUPPORTED_CONSTRUCT. Off, plan a1866884 stands.
     */
    private static void enforceStrictGlyphs(RenderOptions opts, Layout layout) {
        if (opts.strictGlyphs()) {
            String unmapped = unmappedReport(layout);
            if (!unmapped.isEmpty()) {
                throw new MathSyntaxException("the font has no glyph for " + unmapped + " (strictGlyphs)");
            }
        }
    }

    private static RenderResult diagnosticRender(String latex, RenderOptions opts) {
        String stage = "parse";
        try {
            java.util.Objects.requireNonNull(opts, "opts");
            // The sink is created HERE, by the caller that wants the answer, and dies with this
            // render. Only this diagnostic path asks; the other MathParser.parse call sites in this
            // file allocate nothing and behave byte-identically (ruling stafficy/25862).
            List<String> numberedEnvironments = new ArrayList<>();
            MathNode node = MathParser.parse(latex, opts.macros(), numberedEnvironments);
            RenderOptions style = node instanceof StyledMath sm ? sm.style() : opts;
            MathNode body = node instanceof StyledMath sm ? sm.body() : node;
            stage = "layout";
            SfntFont font = FontHolder.FONT;
            LayoutContext ctx = new LayoutContext(font, font.mathConstants(),
                DISPLAY_FONT_SIZE * style.scale(), style.mathStyle(), false);
            Layout layout = LayoutEngine.layout(body, ctx);
            stage = "emit";
            // fluid and renderErrors are host-only. Source \lx may replace visual
            // style, but it cannot alter either host gate.
            String svg = SvgEmitter.emit(
                layout, font, describe(body), style.color(), opts.fluid());
            String unmapped = unmappedReport(layout);
            if (!unmapped.isEmpty() && opts.strictGlyphs()) {
                // Plan 14579fe4: the host opted in to strictness, so the condition plan
                // a1866884 keeps non-fatal by default is a failure here, with no SVG.
                return new RenderResult("", new Diagnostics(Outcome.UNSUPPORTED_CONSTRUCT, "layout",
                    "the font has no glyph for " + unmapped + " (strictGlyphs)",
                    -1, "unmapped-glyph:" + unmapped, -1, ""));
            }
            if (!unmapped.isEmpty()) {
                // Non-fatal by construction: outcome stays OK so the host's renderErrors()
                // gate cannot swap this SVG for an error card. A doc build must not lose a
                // formula over one stray character — but it must not be told everything is
                // fine either. detail is "" on every clean render, so a populated detail is a
                // real discriminator rather than a string convention. Plan a1866884.
                return new RenderResult(svg, new Diagnostics(Outcome.OK, "layout",
                    "Rendered, but the font has no glyph for " + unmapped
                        + " — drawn as a .notdef box, so the visual and the aria-label disagree.",
                    -1, "unmapped-glyph:" + unmapped, -1, "",
                    numberedEnvironmentCaveats(numberedEnvironments)));
            }
            return new RenderResult(svg, new Diagnostics(Outcome.OK, "emit",
                "Rendered successfully.", -1, "", -1, "",
                numberedEnvironmentCaveats(numberedEnvironments)));
        } catch (MathSyntaxException e) {
            // Typed channel: a parse-stage throw is an author-facing syntax error with
            // position; a later-stage typed throw (depth guard, contained internal
            // failure) is classified RENDER_BUG — the pipeline, not the author. A parse-stage
            // throw flagged as an unknown command/environment is UNSUPPORTED_CONSTRUCT, so a
            // typo ("did you mean \frac?") is distinguishable from malformed syntax. A resource-
            // cap trip (output bytes / layout boxes) wins over both — it is OUTPUT_CAP_EXCEEDED
            // regardless of stage, so a hostile blow-up reads as a cap, not a bug or a typo.
            Outcome outcome;
            if (e.isCapExceeded()) {
                outcome = Outcome.OUTPUT_CAP_EXCEEDED;
            } else if ("parse".equals(stage)) {
                outcome = e.isUnsupportedConstruct() ? Outcome.UNSUPPORTED_CONSTRUCT : Outcome.PARSE_ERROR;
            } else {
                outcome = Outcome.RENDER_BUG;
            }
            String caret;
            try { caret = e.caretString(); } catch (RuntimeException ignored) { caret = ""; }
            return new RenderResult("", new Diagnostics(outcome, stage,
                e.getMessage() == null ? "render failed" : e.getMessage(),
                lineOf(latex, e.offset()), causeCrumb(e), e.offset(),
                caret == null ? "" : caret));
        } catch (StackOverflowError | RuntimeException e) {
            // Belt-and-suspenders: parse-stage non-typed failures (the fd6bd568 lane)
            // and anything the L6.1 boundary did not see. Never escapes.
            return new RenderResult("", new Diagnostics(Outcome.RENDER_BUG, stage,
                "internal render failure", -1,
                e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage()),
                -1, ""));
        }
    }

    /**
     * The secondary card stage is independently fail-soft. Package-private so the
     * forced-failure discriminator can inject a throwing renderer without a public
     * test hook. OutOfMemoryError is deliberately not caught, matching containRender.
     */
    static RenderResult renderedErrorFailSoft(Diagnostics diagnostics,
            java.util.function.Supplier<String> renderer) {
        try {
            return new RenderResult(renderer.get(), diagnostics);
        } catch (StackOverflowError | RuntimeException cardFailure) {
            return new RenderResult("", diagnostics);
        }
    }

    /** 1-based line of {@code offset} in {@code source}, or -1 when unknown. */
    private static int lineOf(String source, int offset) {
        if (source == null || offset < 0 || offset > source.length()) { return -1; }
        int line = 1;
        for (int i = 0; i < offset; i++) {
            if (source.charAt(i) == '\n') { line++; }
        }
        return line;
    }

    /** The throwable-crumb for Diagnostics.detail: cause type+message, or "". */
    private static String causeCrumb(Throwable t) {
        Throwable cause = t.getCause();
        if (cause == null) { return ""; }
        return cause.getClass().getSimpleName()
            + (cause.getMessage() == null ? "" : ": " + cause.getMessage());
    }

    public static String render(String latex) {
        return render(latex, RenderOptions.defaults());
    }

    /**
     * Render a LaTeX math expression to a self-contained SVG document, applying
     * the given styling options.
     *
     * <p>The three knobs thread through the pipeline without touching geometry:
     * <ul>
     *   <li>{@link RenderOptions#scale()} folds into the effective font size, so
     *       the whole formula scales proportionally as crisp vector output;</li>
     *   <li>{@link RenderOptions#mathStyle()} seeds the top-level layout style;</li>
     *   <li>{@link RenderOptions#color()} becomes the emitter's {@code fill}
     *       value (a value, never a new element/attribute).</li>
     * </ul>
     *
     * @param latex the LaTeX math source (without surrounding {@code $} delimiters)
     * @param opts  the styling options (never {@code null})
     * @return the SVG document
     * @throws LatteXException if {@code latex} does not parse or the render is
     *         contained — the exported supertype of the concrete
     *         {@code com.lattex.parse.MathSyntaxException} actually thrown, so a
     *         modular consumer can name what it catches
     */
    public static String render(String latex, RenderOptions opts) {
        java.util.Objects.requireNonNull(opts, "opts");
        // L8: preset macros expand before parsing. A top-level \lx wrapper below may
        // override the STYLING options, but macros are not part of the \lx
        // sub-language, so the caller's notation pack applies inside the body too.
        // The parse runs INSIDE the boundary (plan lattex-seam-containment-parity): MAX_DEPTH
        // bounds the parser's recursion, not the caller's remaining stack, so a parse-stage
        // StackOverflowError must be contained like a layout one.
        return containRender(() -> {
            MathNode node = MathParser.parse(latex, opts.macros());

            // A top-level \lx wrapper carries its own validated RenderOptions in the
            // source; that style is what we apply (it overrides `opts`), and we render
            // the wrapped body under a context seeded from it.
            //
            // The wrapper's fx.* (effects) and semantics (intent / concept / a11y.label
            // / data.*) are validated and stored on the node but are DELIBERATELY NOT
            // emitted into the SVG here — they ride the trusted container built by
            // renderStyledHtml, which keeps the emitter's SVG alphabet unchanged.
            RenderOptions style = node instanceof StyledMath sm ? sm.style() : opts;
            MathNode body = node instanceof StyledMath sm ? sm.body() : node;
            SfntFont font = FontHolder.FONT;
            LayoutContext ctx = new LayoutContext(font, font.mathConstants(),
                DISPLAY_FONT_SIZE * style.scale(), style.mathStyle(), false);
            Layout layout = LayoutEngine.layout(body, ctx);
            // fluid is a HOST flag (like interactiveExpansion): it reads from the
            // caller's opts even when a \lx wrapper overrides the styling, and it is
            // NOT part of the \lx sub-language — an author can never turn it on.
            String svg = SvgEmitter.emit(layout, font, describe(body), style.color(), opts.fluid());
            enforceStrictGlyphs(opts, layout);
            return svg;
        });
    }

    /**
     * Render <em>inline</em> math — for a formula embedded in a line of running prose
     * ({@code $…$}). Same as {@link #render(String)} but in text (inline) math style:
     * smaller fractions and scripts, big-operator limits set beside rather than stacked,
     * so the math sits comfortably on a text line instead of pushing it open. Equivalent
     * to {@code render(latex, RenderOptions.defaults().inline())}. The SVG stays inside the
     * same minimal {@code svg/g/path/rect} alphabet.
     *
     * @param latex the LaTeX math source
     * @return a self-contained inline-styled SVG document
     */
    public static String renderInline(String latex) {
        return renderInlineResult(latex).svg();
    }

    /**
     * Inline render WITH baseline metrics (L7, plan lattex-inline-baseline): the
     * same SVG {@link #renderInline(String)} returns — one pipeline, byte-identical
     * by construction — plus the depth/height of the ink relative to the baseline,
     * in em of the formula's own font size. The embedding layer applies
     * {@code vertical-align: -depthEm em} on ITS wrapper so inline math sits ON the
     * prose baseline instead of floating above it (no style attribute is baked into
     * the SVG — sanitizer-safe, and composes with fx enter-transforms).
     */
    public static InlineSvgResult renderInlineResult(String latex) {
        return containRender(() -> renderInlinePair(latex, RenderOptions.defaults().inline(), false).result());
    }

    /**
     * An inline SVG and its original baseline metrics, coupled with wrapper attributes
     * derived from the same parse/layout. Existing InlineSvgResult is unchanged.
     */
    public record RenderedInlineMath(InlineSvgResult result, Map<String, String> containerAttrs) {
        public RenderedInlineMath {
            java.util.Objects.requireNonNull(result, "result");
            containerAttrs = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(
                java.util.Objects.requireNonNull(containerAttrs, "containerAttrs")));
        }
    }

    /**
     * Coupled inline counterpart of tryRenderMath. Plain math uses inline style;
     * an authored style override keeps its existing meaning. Fluid sizing and
     * interactive payloads remain inert. Contained render failure returns empty.
     * The host source gate preserves the input before macros and author styling.
     */
    public static java.util.Optional<RenderedInlineMath> tryRenderInlineMath(String latex, RenderOptions opts) {
        java.util.Objects.requireNonNull(opts, "opts");
        try {
            return java.util.Optional.of(containRender(() -> renderInlinePair(latex, opts.inline(), true)));
        } catch (RuntimeException containedOrTyped) {
            return java.util.Optional.empty();
        }
    }

    private static RenderedInlineMath renderInlinePair(String latex, RenderOptions opts, boolean metadata) {
        String source = copySource(latex, opts);
        // Original inline layout; only the coupled entry requests sidecars.
        MathNode node = MathParser.parse(latex, opts.macros());
        RenderOptions fStyle = node instanceof StyledMath sm ? sm.style() : opts;
        MathNode body = node instanceof StyledMath sm ? sm.body() : node;
        SfntFont font = FontHolder.FONT;
        double fontSize = DISPLAY_FONT_SIZE * fStyle.scale();
        LayoutContext ctx = new LayoutContext(font, font.mathConstants(),
            fontSize, fStyle.mathStyle(), false);
        Layout layout = LayoutEngine.layout(body, ctx);
        String svg = SvgEmitter.emit(layout, font, describe(body), fStyle.color());
        enforceStrictGlyphs(opts, layout);
        double depthEm = Math.max(0.0, layout.maxY()) / fontSize;
        double heightEm = Math.max(0.0, -layout.minY()) / fontSize;
        Map<String, String> attrs = Map.of();
        if (metadata) {
            EffectSpec fx = node instanceof StyledMath sm ? sm.fx() : EffectSpec.none();
            attrs = withCopySource(containerAttrMap(fx,
                usesGlyphmap(fx) ? SvgEmitter.glyphmap(layout, font) : "",
                precedenceGroupmap(fx, layout, font)), source);
        }
        return new RenderedInlineMath(new InlineSvgResult(svg, depthEm, heightEm), attrs);
    }

    /**
     * Render a LaTeX math expression to an embeddable {@link MathFragment} — the
     * INNER markup plus box metrics, for a consumer that composes the math inline
     * on a shared baseline (a diagram renderer drawing math-in-labels).
     *
     * <p>Unlike {@link #render(String)} / {@link #renderInline(String)} — which
     * return a full self-contained {@code <svg>} document — this returns the bare
     * positioned {@code <g>/<path>/<rect>} markup (no {@code <svg>} wrapper, no
     * viewBox, no aria), re-based so the fragment's local origin {@code (0,0)} is
     * the LEFT END OF THE BASELINE: x=0 at the left ink edge, y=0 on the baseline
     * (in SVG y-down space, ink above the baseline has negative y). The consumer
     * drops {@link MathFragment#innerSvg()} inside its own {@code <g transform>} at
     * the target baseline point and advances by {@link MathFragment#widthPx()}.
     *
     * <p>The fragment paints glyphs and rules IDENTICALLY to {@link #render(String)}
     * — both go through the same {@code SvgEmitter} inner-emit path, so there is no
     * forked emit. The default fill is opaque black; a per-subterm {@code \color}/
     * {@code \textcolor} override is preserved on the {@code <path>}/{@code <rect>}.
     * The metrics are the tight ink box at {@code fontSizePx}:
     * {@link MathFragment#widthPx()} is {@code layout.width()},
     * {@link MathFragment#heightPx()} the above-baseline extent, and
     * {@link MathFragment#depthPx()} the below-baseline extent.
     *
     * <p>The fragment also carries the token-identity sidecar
     * {@link MathFragment#glyphmap()} — derived from the SAME layout + font as
     * {@code innerSvg} (one emit-order producer), so a glyphmap index addresses the
     * Nth {@code <path>} of {@code innerSvg}. The indices are emit-order-based and thus
     * RE-BASE-INVARIANT: the {@code -minX} x re-base shifts the paths' positions but not
     * their order, so no index adjustment is applied. See {@link MathFragment#glyphmap()}.
     *
     * @param latex      the LaTeX math source (without surrounding {@code $} delimiters)
     * @param fontSizePx the base font size in user units (px at 1:1); must be finite,
     *                   strictly positive, and at most {@link #MAX_FRAGMENT_FONT_SIZE}
     *                   (plan cfd12523). A non-finite (NaN/Infinity) or non-positive
     *                   size would carry through into the metrics and output as garbage,
     *                   so it is rejected loud.
     * @return the laid-out {@link MathFragment}
     * @throws IllegalArgumentException if {@code fontSizePx} is not a finite value in
     *         {@code (0, MAX_FRAGMENT_FONT_SIZE]}
     * @throws LatteXException if {@code latex} does not parse — same error behavior as
     *         {@link #render(String)}. This is the exported supertype of the concrete
     *         {@code com.lattex.parse.MathSyntaxException} thrown, and it is DISTINCT
     *         from the plain {@code IllegalArgumentException} above: a consumer can
     *         tell a malformed-LaTeX failure from a bad-argument failure
     */
    public static MathFragment renderFragment(String latex, double fontSizePx) {
        if (!Double.isFinite(fontSizePx) || fontSizePx <= 0.0 || fontSizePx > MAX_FRAGMENT_FONT_SIZE) {
            throw new IllegalArgumentException(
                "fontSizePx must be a finite value in (0, " + MAX_FRAGMENT_FONT_SIZE
                    + "]; got: " + fontSizePx);
        }
        return containRender(() -> {
        // Parse inside the boundary too (plan lattex-seam-containment-parity).
        MathNode node = MathParser.parse(latex);
        // A top-level \lx wrapper is transparent here: render the body; the wrapper's
        // container metadata rides the consumer's own wrapper, not the fragment.
        final MathNode fBody = node instanceof StyledMath sm ? sm.body() : node;
        SfntFont font = FontHolder.FONT;
        LayoutContext ctx = new LayoutContext(font, font.mathConstants(), fontSizePx);
        Layout layout = LayoutEngine.layout(fBody, ctx);

        String inner = SvgEmitter.emitFragment(layout, font);
        // Token-identity sidecar from the SAME layout + font that produced `inner`, so a
        // glyphmap index is the Nth <path> of `inner` by construction. emitFragment
        // re-bases x by -minX, but the indices are emit-ORDER-based (index N = Nth path),
        // so the re-base shifts positions, not order — no index adjustment needed.
        String glyphmap = SvgEmitter.glyphmap(layout, font);
        // The baseline is y=0 in layout space; above-baseline ink has negative y
        // (SVG y-down), below-baseline positive. So heightPx (above) is the magnitude
        // of minY and depthPx (below) is maxY — clamped so an all-below/all-above box
        // never yields a negative extent.
        double width = layout.width();
        double height = Math.max(0.0, -layout.minY());
        double depth = Math.max(0.0, layout.maxY());
        // Presentation-MathML of the SAME parsed body the SVG was laid out from — one
        // parse, two serializations, so the visual and assistive surfaces can never
        // drift (plan lattex-mathfragment-mathml; the Sirentide consumer contract).
        // Serializing `body` (post-\lx-unwrap) rather than re-parsing `latex` is
        // deliberate and load-bearing: a re-parse would re-include the wrapper AND
        // reopen the one-source-no-drift property.
        return new MathFragment(inner, width, height, depth, glyphmap, mathmlOrEmpty(fBody));
        });
    }

    /**
     * Per-fragment fail-soft MathML: serializes the already-parsed node, or returns
     * {@code ""} on ANY failure — a MathML problem must never blank or throw through a
     * label whose SVG rendered fine (the math-bridge's Optional.empty degrade contract,
     * consumer requirement #2 of plan lattex-mathfragment-mathml).
     */
    private static String mathmlOrEmpty(MathNode body) {
        try {
            return mathmlDocument(body);
        } catch (RuntimeException | StackOverflowError e) {
            return "";
        }
    }

    /**
     * Render an {@code \lx}-annotated formula to an HTML fragment: the styled inner
     * {@code <svg>} wrapped in a trusted {@code <span class="lx-math">} container
     * that carries the macro's effect and semantic annotations as {@code data-lx-*}
     * (and {@code aria-label}) attributes.
     *
     * <p><strong>Containment contract.</strong> All interactivity/semantics/effect
     * metadata rides the CONTAINER, never the {@code <svg>}. The inner SVG stays
     * within the minimal, affordance-free alphabet exactly as {@link #render(String)}
     * produces it — this method injects nothing into it. Only the visual
     * {@code style.*} knobs (scale/color/mathStyle) reach the SVG, through the same
     * L1 render path (fill value / font size / layout style); they add no new
     * element or attribute.
     *
     * <p>For a plain (non-{@code \lx}) expression the result is the SVG wrapped in a
     * bare {@code <span class="lx-math">} with no data attributes.
     *
     * @param latex the LaTeX math source (optionally the {@code \lx[…]{…}} macro)
     * @return an HTML fragment: {@code <span class="lx-math" …>…<svg>…</svg></span>}
     */
    public static String renderStyledHtml(String latex) {
        return renderStyledHtml(latex, RenderOptions.defaults());
    }

    /**
     * Render an {@code \lx}-annotated formula to an HTML fragment, honoring the HOST's
     * {@link RenderOptions#interactiveExpansion()} gate. Identical to
     * {@link #renderStyledHtml(String)} EXCEPT that when the host has enabled interactive
     * expansion AND the equation opted in with an {@code fx.*=unfold} directive, a bounded
     * {@code \sum} is pre-rendered into a hidden SIBLING {@code <svg>} payload inside the
     * same {@code <span>} — on click the runtime swaps the collapsed sum for the expanded
     * form (hiding the outgoing immediately, then fading the incoming one in; a swap with
     * a fade-in, not a simultaneous cross-fade) — and the container is stamped with the
     * {@code data-lx-fx-expand="<term-count>"} marker.
     *
     * <p><strong>Double gate (opt-out by default).</strong> The expansion pass runs iff
     * {@code opts.interactiveExpansion()} is {@code true} (host flag, default OFF) AND the
     * source carries an {@code fx.*=unfold} effect (author opt-in). With the flag off, an
     * {@code fx.*=unfold} equation degrades INERT — the sum typesets normally, no payload,
     * no marker, byte-identical to a page that never asked for unfold. With the flag on, a
     * plain equation with no unfold directive is byte-identical to today. The visual
     * styling ({@code style.*}) still comes from the equation's own {@code \lx} wrapper;
     * the flag is orthogonal.
     *
     * @param latex the LaTeX math source (optionally the {@code \lx[…]{…}} macro)
     * @param opts  the host render options carrying the {@link RenderOptions#interactiveExpansion()} gate
     * @return an HTML fragment: {@code <span class="lx-math" …>…<svg>…</svg>[payload]</span>}
     */
    public static String renderStyledHtml(String latex, RenderOptions opts) {
        java.util.Objects.requireNonNull(opts, "opts");
        // Honor the host options with the SAME semantics as render(latex, opts): preset
        // macros expand before parsing (RenderOptions' public contract), and when there
        // is no top-level \lx wrapper the host's scale/color/mathStyle apply. A source
        // \lx wrapper still overrides the STYLING (macros are not part of the \lx
        // sub-language, so the notation pack applies inside the body regardless).
        return containRender(() -> {
            // Original authored input, before macros or legality transformations.
            String source = copySource(latex, opts);
            // Parse inside the boundary too (plan lattex-seam-containment-parity).
            MathNode node = MathParser.parse(latex, opts.macros());
            EffectSpec fx = node instanceof StyledMath sm ? sm.fx() : EffectSpec.none();
            Semantics sem = node instanceof StyledMath sm ? sm.sem() : Semantics.none();

            // Lay out once, and reuse the layout for BOTH the SVG and the glyphmap — the
            // sidecar's path indices must line up with this exact emission.
            RenderOptions style = node instanceof StyledMath sm ? sm.style() : opts;
            MathNode body = node instanceof StyledMath sm ? sm.body() : node;
            SfntFont font = FontHolder.FONT;
            LayoutContext ctx = new LayoutContext(font, font.mathConstants(),
                DISPLAY_FONT_SIZE * style.scale(), style.mathStyle(), false);
            Layout layout = LayoutEngine.layout(body, ctx);
            // fluid rides the HOST opts (never the \lx wrapper) and lands on the <svg>
            // element only — the container's attribute surface is untouched.
            String svg = SvgEmitter.emit(layout, font, describe(body), style.color(), opts.fluid());
            enforceStrictGlyphs(opts, layout);

            // The `thread` and `cancel` effects both read data-lx-glyphmap (thread lights
            // every occurrence of a hovered token; cancel strikes+puffs a code point that
            // occurs exactly twice). Stamp the sidecar only when one of them is present — it
            // is inert (and wasted bytes) otherwise. Value is [0-9a-f:,;] only, container-safe.
            String glyphmap = usesGlyphmap(fx)
                ? SvgEmitter.glyphmap(layout, font) : "";
            String groupmap = precedenceGroupmap(fx, layout, font);

            // fx.*=unfold — the DOUBLE-GATED numeric-expansion pass. Runs only when the host
            // enabled the flag AND the author opted in; otherwise this whole block is skipped
            // and the sum typesets inert (no payload, no marker). See RenderOptions#interactiveExpansion.
            String payload = "";
            String expandMarker = "";
            String substituteMarker = "";
            String varmap = "";
            if (opts.interactiveExpansion() && usesUnfold(fx)) {
                // FAIL-INERT BOUNDARY (review lattex-308 blocker 1): the unfold payload is
                // OPTIONAL decoration — arming it must never break an already-valid collapsed
                // formula. If the expanded form cannot be rendered for any bounded reason (e.g.
                // its SVG exceeds SvgEmitter's cap, which the collapsed sum does not hit), we
                // degrade INERT: keep the collapsed `svg` emitted above, and omit payload +
                // marker. Catch RuntimeException (covers MathSyntaxException = the cap throw)
                // but let JVM-fatal Errors (OOM, StackOverflow) propagate unswallowed.
                try {
                    java.util.Optional<SumExpansion.Result> expanded = SumExpansion.expand(body);
                    if (expanded.isPresent()) {
                        MathNode expandedBody = expanded.get().expanded();
                        LayoutContext ectx = new LayoutContext(font, font.mathConstants(),
                            DISPLAY_FONT_SIZE * style.scale(), style.mathStyle(), false);
                        Layout elayout = LayoutEngine.layout(expandedBody, ectx);
                        // The payload rides the SAME LayoutEngine.layout + SvgEmitter.emit path,
                        // so it is independently within the emitter's minimal SVG alphabet. It is
                        // hidden in a wrapper <span> (never an svg attribute S8 would reject), so
                        // the pre-rendered svg stays pristine.
                        // The expanded payload is display math in the same container:
                        // it follows the host's fluid flag so the click-swap keeps the
                        // same responsive sizing as the collapsed form.
                        String esvg = SvgEmitter.emit(elayout, font, describe(expandedBody),
                            style.color(), opts.fluid());
                        payload = "<span class=\"lx-fx-expanded\" hidden>" + esvg + "</span>";
                        expandMarker = Integer.toString(expanded.get().termCount());
                    }
                } catch (RuntimeException degradeInert) {
                    // Optional payload unrenderable → no payload, no marker; the collapsed
                    // formula still typesets. Decoration never breaks the math.
                    payload = "";
                    expandMarker = "";
                }
            }

            // fx.*=substitute — the second member of the numeric-substitution family, on the
            // SAME double gate and the SAME pre-render-into-a-hidden-sibling machinery. The
            // payload is laid out WITHOUT the variable's widths, so the constants arrive
            // already closed up around the gap; the runtime only has to swap.
            if (opts.interactiveExpansion() && usesSubstitute(fx) && payload.isEmpty()) {
                // Same FAIL-INERT boundary as unfold: an optional payload must never break
                // an already-valid collapsed formula. RuntimeException (incl. the emitter
                // cap throw) degrades inert; JVM-fatal Errors still propagate.
                try {
                    java.util.Optional<Integer> target = substituteTarget(fx);
                    if (target.isPresent()) {
                        java.util.Optional<SubstituteExpansion.Result> sub =
                            SubstituteExpansion.expand(body, target.get(),
                                fx.substituteVarCodePoint().orElse(null));
                        if (sub.isPresent()) {
                            MathNode substitutedBody = sub.get().substituted();
                            LayoutContext sctx = new LayoutContext(font, font.mathConstants(),
                                DISPLAY_FONT_SIZE * style.scale(), style.mathStyle(), false);
                            Layout slayout = LayoutEngine.layout(substitutedBody, sctx);
                            String ssvg = SvgEmitter.emit(slayout, font, describe(substitutedBody),
                                style.color(), opts.fluid());
                            // The variable's path indices in the COLLAPSED layout — the
                            // addresses the runtime cross-fades in place. Emitted from the
                            // collapsed `layout`, never the payload's, because that is the
                            // SVG whose paths the sidecar's indices have to address.
                            String vm = SvgEmitter.varmap(layout, font, sub.get().variableCodePoint());
                            // A payload with no addressable variable would swap with no
                            // correspondence to animate; keep the whole thing inert instead
                            // of stamping a marker the runtime cannot honour.
                            if (!vm.isEmpty()) {
                                payload = "<span class=\"lx-fx-substituted\" hidden>"
                                    + ssvg + "</span>";
                                substituteMarker = Integer.toString(target.get());
                                varmap = vm;
                            }
                        }
                    }
                } catch (RuntimeException degradeInert) {
                    payload = "";
                    substituteMarker = "";
                    varmap = "";
                }
            }
            return openTag(fx, sem, glyphmap, groupmap, expandMarker, substituteMarker, varmap, source)
                + svg + payload + "</span>";
        });
    }

    /**
     * Whether {@code fx} carries an {@code unfold} effect on any trigger — the per-equation
     * author opt-in half of the double gate for the numeric-expansion pass. The host-flag
     * half is {@link RenderOptions#interactiveExpansion()}.
     */
    private static boolean usesUnfold(EffectSpec fx) {
        return fx.effects().containsValue(Effect.UNFOLD);
    }

    /**
     * Whether {@code fx} carries a {@code substitute} effect on any trigger — the
     * per-equation author opt-in half of the double gate, the same shape
     * {@link #usesUnfold} has. The host-flag half is the SHARED
     * {@link RenderOptions#interactiveExpansion()}: one capability, "LatteX pre-renders
     * computed material", rather than a flag per effect.
     */
    private static boolean usesSubstitute(EffectSpec fx) {
        return fx.effects().containsValue(Effect.SUBSTITUTE);
    }

    /**
     * The validated {@code fx.substitute-to} target as an int, or empty when the author
     * gave none. The grammar was already enforced in {@link EffectSpec} (at parse time, one
     * validator); this only re-reads it, and still refuses rather than throwing if the
     * value somehow does not parse — a directive missing its target degrades INERT, it does
     * not break the formula.
     */
    private static java.util.Optional<Integer> substituteTarget(EffectSpec fx) {
        return fx.substituteToValue().flatMap(raw -> {
            try {
                return java.util.Optional.of(Integer.valueOf(raw));
            } catch (NumberFormatException notANumber) {
                return java.util.Optional.empty();
            }
        });
    }

    /**
     * Whether {@code fx} needs the {@code data-lx-glyphmap} token-identity sidecar: the
     * {@code thread} effect (hover-to-thread) and the {@code cancel} effect (exactly-twice
     * strike-and-puff) both read it. One producer for the stamping gate so the two semantic
     * effects can never drift on whether the sidecar rides the container.
     */
    private static boolean usesGlyphmap(EffectSpec fx) {
        return fx.effects().containsValue(Effect.THREAD)
            || fx.effects().containsValue(Effect.CANCEL);
    }

    /**
     * The {@code data-lx-groupmap} precedence sidecar for {@code fx}, or {@code ""}. Stamped
     * only when a {@code precedence} effect is present; the emitter is itself
     * whole-expression fail-honest (empty unless there is genuine fence-nesting variation),
     * so an ambiguous/flat expression yields {@code ""} and the effect degrades to static.
     */
    private static String precedenceGroupmap(EffectSpec fx, Layout layout, SfntFont font) {
        return fx.effects().containsValue(Effect.PRECEDENCE)
            ? SvgEmitter.groupmap(layout, font) : "";
    }

    /**
     * Builds the opening {@code <span class="lx-math" data-lx-…>} tag. Every stamped
     * value was validated + reduced at parse time (intent/concept/data.* are
     * {@code [a-z][a-z0-9_]*} identifiers, effects are a closed enum vocabulary,
     * duration matches {@code \d{1,5}ms}); the free-text a11y label and the plottable
     * {@code data-lx-graph-expr} are stored RAW and made legal+safe HERE via
     * {@link #htmlAttrEscape} (the shared output-boundary legality policy + HTML-attr
     * escaping, applied exactly once), so no raw author string reaches the attribute.
     */
    private static String openTag(EffectSpec fx, Semantics sem, String glyphmap, String groupmap,
                                  String expandMarker, String substituteMarker, String varmap, String source) {
        StringBuilder sb = new StringBuilder("<span class=\"lx-math\"");
        sem.intentValue().ifPresent(v -> sb.append(" data-lx-intent=\"").append(v).append('"'));
        sem.conceptValue().ifPresent(v -> sb.append(" data-lx-concept=\"").append(v).append('"'));
        // The fx half rides the SAME stamping source as fxContainerAttrs — one
        // producer, so the two public shapes cannot drift.
        sb.append(fxAttrs(fx));
        // Token-identity sidecar for the `thread` AND `cancel` effects (renderer-derived,
        // [0-9a-f:,;]); the caller decides presence via the shared usesGlyphmap gate.
        if (!glyphmap.isEmpty()) {
            sb.append(" data-lx-glyphmap=\"").append(glyphmap).append('"');
        }
        // Precedence-group sidecar for the `precedence` effect (renderer-derived, [0-9:,;]).
        if (!groupmap.isEmpty()) {
            sb.append(" data-lx-groupmap=\"").append(groupmap).append('"');
        }
        // Unfold term-count marker (renderer-derived, [0-9]+) — stamped only when the
        // double-gated expansion pass produced a payload. Pairs the interaction name
        // (data-lx-fx-*=unfold) with the pre-rendered sibling svg; reserves the future
        // staggered-sprout addressing.
        if (!expandMarker.isEmpty()) {
            sb.append(" data-lx-fx-expand=\"").append(expandMarker).append('"');
        }
        // Substitute target marker (renderer-derived, -?[0-9]+) and the variable's path
        // addresses (renderer-derived, [0-9a-f]+:[0-9,]+). Both are stamped only when the
        // double-gated substitution pass produced a payload, and they are stamped together
        // — the marker without the varmap would name a flip the runtime cannot locate.
        if (!substituteMarker.isEmpty()) {
            sb.append(" data-lx-fx-substitute=\"").append(substituteMarker).append('"');
        }
        if (!varmap.isEmpty()) {
            sb.append(" data-lx-var=\"").append(varmap).append('"');
        }
        // data.* attributes (keys already identifier-validated) — iterated in sorted
        // key order so the generated HTML is deterministic regardless of the source
        // map's iteration order (a HashMap/Map.of view is randomized per JVM run).
        // Values are stored RAW (plan cfd12523): the shared output-boundary legality
        // policy + HTML-attr escaping are applied HERE, exactly once. Identifier
        // values are unchanged by escaping; the free-text graph-expr is made legal+safe.
        for (Map.Entry<String, String> e : new java.util.TreeMap<>(sem.data()).entrySet()) {
            sb.append(" data-lx-").append(e.getKey()).append("=\"")
              .append(htmlAttrEscape(e.getValue())).append('"');
        }
        // a11y label — stored RAW; legality policy + HTML-attr escaping applied here.
        // An author label may not spell the missing-glyph mark (Fixpoint review of 6160f84).
        sem.a11yLabelValue().ifPresent(v -> sb.append(" aria-label=\"")
            .append(com.lattex.parse.OutputLegality.unmark(htmlAttrEscape(v))).append('"'));
        // Canonical URL-safe ASCII only; empty encoding differs from no carrier.
        if (source != null) {
            sb.append(" data-lx-source=\"").append(source).append('"');
        }
        return sb.append('>').toString();
    }

    /**
     * The author's validated {@code \lx[fx.*]} annotations for {@code latex} as a
     * container-attribute string — the <strong>fx-stamp seam</strong> for a consumer
     * that owns its <em>own</em> wrapper (the container contract's pinned Producer API;
     * Stafficy's {@code /docs} math seam is the reference consumer).
     *
     * <p>Returns {@code ""} when the source carries no top-level {@code \lx[fx.*]}
     * annotations, else a <em>leading-space-prefixed</em> run of only the seven
     * {@code data-lx-fx-*} attributes (enter/hover/click/duration/glow-color/bolts/intensity,
     * in that order) — never {@code data-lx-intent}/{@code concept}/{@code data.*}/
     * {@code aria-*}, which ride {@link #renderStyledHtml}'s own container instead.
     * Every value is parse-time validated (effects are the closed {@code Effect}
     * vocabulary, duration matches {@code \d{1,5}ms}, glow-color is
     * {@code currentColor} or a canonical hex literal, bolts/intensity are bounded ASCII
     * decimals), so no raw author string reaches an attribute. Omitted numeric knobs
     * produce no attributes; runtime defaults remain 2 bolts and 100 percent intensity.
     *
     * @param latex the LaTeX math source (optionally the {@code \lx[…]{…}} macro)
     * @return {@code ""} or a leading-space-prefixed {@code data-lx-fx-*} attribute run
     * @throws LatteXException if {@code latex} does not parse (the exported supertype of
     *         the concrete {@code com.lattex.parse.MathSyntaxException} thrown)
     */
    /**
     * @deprecated Parse-only: it structurally cannot carry the layout-derived
     * {@code data-lx-glyphmap} sidecar, which is why the {@code thread} effect stayed inert on
     * any consumer using the split render+attrs seam. Use {@link #tryRenderMath(String)} — the
     * render-coupled record computes SVG and container attributes from the SAME parse+layout,
     * so glyphmap indices can never desync from the emitted paths.
     *
     * <p><strong>Still here, and the reason is a live caller, not an oversight.</strong>
     * This javadoc used to promise removal one minor version after the seam sign-off (lattex
     * room seq 165). The project passed that window four minor releases ago with the method
     * still public. A removal window that passes in silence
     * teaches readers that deprecation notes here are not load-bearing, which costs more than
     * the method does.
     *
     * <p>Verified rather than assumed: Stafficy's {@code /docs} pipeline still routes through it
     * on the split seam — {@code MathMarkerConverter} calls {@code renderer.fxContainerAttrs},
     * and {@code InProcessJarRenderer} implements that by calling this method. Removing it today
     * breaks math rendering downstream, so the original promise was not merely late — it was
     * unkeepable from the moment that consumer existed.
     *
     * <p><strong>The removal trigger is a CONDITION, deliberately not a version.</strong> This
     * goes when no consumer routes through the split render+attrs path — i.e. when Stafficy's
     * converter takes {@link #tryRenderMath(String)} for every math emit and its
     * {@code LatteXRenderer.fxContainerAttrs} seam is retired. Naming a future release instead
     * would re-arm the exact fuse this paragraph exists to defuse: a release number ages by
     * itself and nothing notices when it passes, while a condition is either met or it is not
     * and a reader can check which. {@code DeprecationSunsetTest} pins that a version-anchored
     * removal promise cannot come back — including in prose that only quotes one, which is why
     * the history above is paraphrased rather than quoted.
     */
    @Deprecated
    public static String fxContainerAttrs(String latex) {
        // Deprecated but live (see above), so it gets the same boundary as every sibling.
        return containRender(() -> {
            MathNode node = MathParser.parse(latex);
            EffectSpec fx = node instanceof StyledMath sm ? sm.fx() : EffectSpec.none();
            return fxAttrs(fx);
        });
    }

    /**
     * The render-coupled seam record: the self-contained SVG document plus the container
     * attributes derived from the SAME parse+layout, as a key→value map. The consumer (the
     * Stafficy {@code /docs} markdown converter) stamps each entry onto ITS OWN wrapper
     * element; the key set is pinned by the container-output contract (the seven
     * {@code data-lx-fx-*} plus {@code data-lx-glyphmap}), so nothing re-encodes and the
     * reflective bridge stays name-agnostic. Values are parse-validated (effects: closed
     * vocabulary; duration: {@code \d{1,5}ms}; glow: {@code currentColor|#rrggbb}; glyphmap:
     * {@code [0-9a-f:,;]} only).
     *
     * @param svg            the SVG document, byte-identical to {@link #render(String)}
     * @param containerAttrs immutable attribute map (empty for a plain, effect-free expression)
     */
    public record RenderedMath(String svg, Map<String, String> containerAttrs) {
        /**
         * Enforces the javadoc's promised invariants (plan cfd12523): {@code svg} is
         * non-null and {@code containerAttrs} is a defensively-copied immutable map, so a
         * caller cannot observe {@code null} or mutate the pair's attributes after the fact.
         */
        public RenderedMath {
            java.util.Objects.requireNonNull(svg, "svg");
            // Order-PRESERVING defensive copy: the historical stamp order (enter/hover/
            // click, duration, glow, explicit numeric knobs, glyphmap) is load-bearing — the deprecated string
            // seam is byte-identical to this map joined in iteration order. Map.copyOf
            // would be immutable but randomize iteration, breaking that equivalence, so
            // copy through a LinkedHashMap and wrap unmodifiable.
            containerAttrs = java.util.Collections.unmodifiableMap(
                new java.util.LinkedHashMap<>(java.util.Objects.requireNonNull(containerAttrs, "containerAttrs")));
        }
    }

    /**
     * Render a LaTeX math expression AND its container attributes from one parse+layout —
     * the sanctioned producer path for a consumer that builds its own wrapper element
     * (seam sign-off: lattex room seq 163→165). The {@code data-lx-glyphmap} token-identity
     * sidecar rides the map under the SHARED {@link #usesGlyphmap} gate — present when a
     * {@code thread} OR a {@code cancel} effect is authored, since both semantic effects read
     * it — and indexes the returned SVG's {@code <path>}s in emit order; because both halves
     * come from the same {@link Layout}, the indices cannot desync — the drift a separate
     * attrs call would risk.
     *
     * <p>Failure semantics mirror the consumer-side {@code tryRender}: ANY failure (parse
     * error, layout overflow, emit fault) yields {@link java.util.Optional#empty()} so the
     * caller falls back to the plain source text — fail-inert, never a half-rendered pair.
     * "Any" includes a {@code StackOverflowError}: the whole pipeline, parse included, runs
     * inside {@link #containRender}, the same boundary every sibling render entry uses, so an
     * {@code Error} becomes the typed failure and then the empty result instead of unwinding
     * into the consumer's doc pipeline (plan lattex-seam-containment-parity).
     *
     * @param latex the LaTeX math source (optionally the {@code \lx[…]{…}} macro)
     * @return the render-coupled pair, or empty on any failure
     */
    public static java.util.Optional<RenderedMath> tryRenderMath(String latex) {
        return tryRenderMath(latex, RenderOptions.defaults());
    }

    /**
     * {@link #tryRenderMath(String)} honouring the HOST's {@link RenderOptions}, with the same
     * semantics {@link #renderStyledHtml(String, RenderOptions)} gives them: preset
     * {@link RenderOptions#macros()} expand before parsing (inside an {@code \lx} body too);
     * with no top-level {@code \lx} wrapper the host's scale, color and math style apply, while
     * a wrapper still overrides the styling; {@link RenderOptions#fluid()} is a host flag that
     * reaches the {@code <svg>} either way. The returned SVG is byte-identical to
     * {@link #render(String, RenderOptions)} on the same arguments, and the
     * {@code data-lx-glyphmap} sidecar equals the one {@code renderStyledHtml} stamps. The
     * map is NOT the whole of that container: it carries the {@code data-lx-fx-*} effect
     * attributes and the renderer-derived sidecars, while {@code renderStyledHtml}'s own
     * {@code <span>} additionally stamps the semantics ({@code data-lx-intent},
     * {@code data-lx-concept}, each {@code data.*} entry as {@code data-lx-<key>}, and
     * {@code aria-label}), which this record does not carry.
     * Without this overload a consumer needing macros or fluid sizing had to go back to the
     * split render + deprecated {@link #fxContainerAttrs} path, whose glyphmap can desync.
     *
     * <p><strong>This seam never arms interactive expansion.</strong> With
     * {@link RenderOptions#interactiveExpansion()} set, the result is exactly the flag-off
     * result: no pre-rendered payload, no {@code data-lx-fx-expand} /
     * {@code data-lx-fx-substitute} / {@code data-lx-var} marker. That is what
     * {@code renderStyledHtml} produces with the flag off, and its own contract makes that
     * byte-identical to flag-on for every formula without an {@code unfold} or
     * {@code substitute} directive; a formula WITH one degrades inert, as it does on any
     * flag-off page. The flag's product is a hidden SIBLING {@code <svg>} that
     * {@link RenderedMath} has no slot for, so a host that needs those effects uses
     * {@code renderStyledHtml}. The flag is deliberately not refused: a refusal would throw on
     * every input, and a consumer wrapper that catches {@code RuntimeException} would swallow
     * it and fall back to the split path this overload exists to replace.
     * {@link RenderOptions#renderErrors()} is ignored here exactly as the throwing render API
     * ignores it.
     *
     * <p>Failure semantics are the one-arg form's: ANY failure in parse, layout or emit,
     * including a {@code StackOverflowError}, yields {@link java.util.Optional#empty()}.
     *
     * @param latex the LaTeX math source (optionally the {@code \lx[…]{…}} macro)
     * @param opts  the host render options
     * @return the render-coupled pair, or empty on any render failure
     * @throws NullPointerException if {@code opts} is null
     */
    public static java.util.Optional<RenderedMath> tryRenderMath(String latex, RenderOptions opts) {
        java.util.Objects.requireNonNull(opts, "opts");
        // opts.interactiveExpansion() is intentionally never read: see the javadoc.
        try {
            return java.util.Optional.of(containRender(() -> renderMathPair(latex, opts)));
        } catch (RuntimeException containedOrTyped) {
            // containRender has already turned an Error into a MathSyntaxException, so this
            // one catch sees every failure the contract promises to absorb.
            return java.util.Optional.empty();
        }
    }

    /**
     * The seam's pipeline, unguarded: callers run it inside {@link #containRender}. Parse is
     * inside too, unlike the throwing siblings, because this seam's contract absorbs parse
     * failures as well as layout and emit ones.
     */
    private static RenderedMath renderMathPair(String latex, RenderOptions opts) {
        String source = copySource(latex, opts);
        MathNode seamNode = MathParser.parse(latex, opts.macros());
        EffectSpec fx = seamNode instanceof StyledMath sm ? sm.fx() : EffectSpec.none();
        RenderOptions seamStyle = seamNode instanceof StyledMath sm ? sm.style() : opts;
        MathNode seamBody = seamNode instanceof StyledMath sm ? sm.body() : seamNode;
        SfntFont font = FontHolder.FONT;
        LayoutContext ctx = new LayoutContext(font, font.mathConstants(),
            DISPLAY_FONT_SIZE * seamStyle.scale(), seamStyle.mathStyle(), false);
        Layout layout = LayoutEngine.layout(seamBody, ctx);
        // fluid rides the HOST opts, never the \lx wrapper, exactly as in render(latex, opts).
        String svg = SvgEmitter.emit(layout, font, describe(seamBody), seamStyle.color(), opts.fluid());
        enforceStrictGlyphs(opts, layout); // a strict failure is absorbed like any other: empty
        // SAME gate as renderStyledHtml — usesGlyphmap is the ONE producer for the
        // stamping decision, so the seam and the wrapper path cannot drift on whether
        // the sidecar rides the container. A literal THREAD check here silently left
        // `cancel` inert on the split-wrapper consumer (it reads the sidecar to find
        // the code point occurring exactly twice, and an absent map is not an error).
        String glyphmap = usesGlyphmap(fx)
            ? SvgEmitter.glyphmap(layout, font) : "";
        String groupmap = precedenceGroupmap(fx, layout, font);
        return new RenderedMath(svg, withCopySource(containerAttrMap(fx, glyphmap, groupmap), source));
    }

    private static String copySource(String latex, RenderOptions opts) {
        // Empty has a valid codec representation, but no useful Copy affordance.
        return opts.copySource() && latex != null && !latex.isEmpty()
            ? CopySourcePayload.encode(latex).orElse(null) : null;
    }

    private static Map<String, String> withCopySource(Map<String, String> attrs, String source) {
        if (source == null) {
            return attrs;
        }
        Map<String, String> copied = new java.util.LinkedHashMap<>(attrs);
        copied.put("data-lx-source", source);
        return copied;
    }

    /**
     * THE single container-attribute producer: {@link #fxAttrs} (the string form
     * {@link #openTag} and the deprecated seam join) derives from this map, so the record
     * form and the string form cannot drift. Insertion order is the historical stamp order
     * (enter/hover/click, duration, glow, explicit numeric knobs, glyphmap) so omitted knobs
     * leave the joined string byte-identical to the predecessor.
     */
    private static Map<String, String> containerAttrMap(EffectSpec fx, String glyphmap, String groupmap) {
        Map<String, String> attrs = new java.util.LinkedHashMap<>();
        for (Trigger t : Trigger.values()) {
            fx.effect(t).ifPresent(e ->
                attrs.put("data-lx-fx-" + t.name().toLowerCase(Locale.ROOT), e.token()));
        }
        fx.durationValue().ifPresent(v -> attrs.put("data-lx-fx-duration", v));
        fx.glowColorValue().ifPresent(c -> attrs.put("data-lx-fx-glow-color", c.svgValue()));
        if (fx.bolts() != null) {
            attrs.put("data-lx-fx-bolts", Integer.toString(fx.bolts()));
        }
        if (fx.intensity() != null) {
            attrs.put("data-lx-fx-intensity", Integer.toString(fx.intensity()));
        }
        if (glyphmap != null && !glyphmap.isEmpty()) {
            attrs.put("data-lx-glyphmap", glyphmap);
        }
        if (groupmap != null && !groupmap.isEmpty()) {
            attrs.put("data-lx-groupmap", groupmap);
        }
        return java.util.Collections.unmodifiableMap(attrs);
    }

    /**
     * The shared fx-attribute stamping source consumed by BOTH {@link #openTag} and
     * {@link #fxContainerAttrs} — one producer, so the wrapper form and the seam form
     * cannot drift. Emits only the container contract's seven {@code data-lx-fx-*}
     * attributes, each value validated at parse time.
     */
    private static String fxAttrs(EffectSpec fx) {
        // Derived from containerAttrMap — the ONE producer (record seam + string form share
        // it, so they cannot drift). Values are parse-validated; the glow colour's svgValue()
        // is currentColor or a canonical #rrggbb literal — a safe attribute VALUE.
        // Empty sidecars: fxAttrs stamps only the fx-* attrs, including numeric knobs; openTag
        // stamps the glyphmap/groupmap sidecars separately (and the deprecated seam never
        // carried them).
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : containerAttrMap(fx, "", "").entrySet()) {
            sb.append(' ').append(e.getKey()).append("=\"").append(e.getValue()).append('"');
        }
        return sb.toString();
    }

    /**
     * Reads a row aloud (plan fd362dd3, lattex project; ruling stafficy/35638 for the script
     * characters; reviews 35705, 35715 and 35732). What a listener should hear as one word,
     * where the plain join read glyph by glyph:
     * <ul>
     * <li>a NUMBER: digits of one numbering system (a digit-only group {@code {23}} included),
     *     with a decimal point or a braced {@code {,}} between digits, or a point before them
     *     (163, 0.5, .5, 4,372); a bare or {@code \mathpunct} comma stays a separator, as it is
     *     drawn (f(1, 2)). TeX puts a script on the LAST digit (10^{-3}), so the whole number
     *     carries it; a combining mark after a number sits over its last digit only, as
     *     0.1\bar{6} draws, and reads so ("0.1 bar over 6");</li>
     * <li>a run of the font's own script characters after a base, its superscripts as one
     *     script and its subscripts as another, each read as the command form reads (x² is
     *     "x squared", x⁻¹ "x to the power of - 1"), and only where the font draws them: a
     *     character drawn as the missing-glyph box is read as itself. With no base in front
     *     (at the start, or after an operator: ²³⁵U, x + ²³⁵U) the run is read whole
     *     ("superscript 235"). Ordinal indicators (ª, º) are letters, not scripts;</li>
     * <li>a combining mark after a base, read as its accent command reads (x with U+0304 is
     *     "bar over x", as \bar{x} is), also when the mark itself carries a script.</li>
     * </ul>
     * Linear in the row: a word's accents are joined once. Labels only: no geometry changes.
     */
    private static String describeRow(List<MathNode> items) {
        RowWords row = new RowWords();
        int n = items.size();
        int i = 0;
        while (i < n) {
            MathNode it = items.get(i);
            boolean leadingPoint = isDecimalPoint(it) && i + 1 < n && startsNumber(items.get(i + 1));
            if (digitText(it) != null || leadingPoint) {
                StringBuilder number = new StringBuilder();
                int j = i;
                if (leadingPoint) {
                    number.append('.');
                    j++;
                }
                MathNode first = items.get(j);
                int zero = zeroOfDigits(first instanceof SupSub s0 ? s0.base() : first);
                SupSub scripts = null;
                while (j < n) {
                    MathNode x = items.get(j);
                    String d = digitText(x, zero);
                    if (d != null) {
                        number.append(d);
                        j++;
                    } else if (x instanceof SupSub ss && digitText(ss.base(), zero) != null) {
                        number.append(digitText(ss.base(), zero));
                        scripts = ss;
                        j++;
                        break;
                    } else if (j + 1 < n && isEmptyGroup(x) && number.length() > 0 && continuesNumber(items.get(j + 1), zero)) {
                        j++; // 1{}23 draws as 123
                    } else if (j + 1 < n && (isDecimalPoint(x) || isBracedComma(x)) && continuesNumber(items.get(j + 1), zero)) {
                        number.append(isBracedComma(x) ? ',' : '.');
                        j++;
                    } else {
                        break;
                    }
                }
                String num = number.toString();
                if (scripts != null) {
                    row.add(num, true).script(words(scripts.sup()), words(scripts.sub()));
                } else if (j < n && markFollows(items.get(j)) && num.codePointCount(0, num.length()) > 1) {
                    // the mark sits over the LAST digit only, as 0.1\bar{6} draws; a point or comma
                    // left at the end of the head is its own word, as 0.\bar{3} reads it
                    int last = num.offsetByCodePoints(num.length(), -1);
                    String head = num.substring(0, last);
                    char end = head.charAt(head.length() - 1);
                    if (end == '.' || end == ',') {
                        if (head.length() > 1) {
                            row.add(head.substring(0, head.length() - 1), true);
                        }
                        row.add(String.valueOf(end), false);
                    } else {
                        row.add(head, true);
                    }
                    row.add(num.substring(last), true);
                } else {
                    row.add(num, true);
                }
                i = j;
                continue;
            }
            if (scriptKind(it) != 0) {
                List<MathNode> sup = new ArrayList<>();
                List<MathNode> sub = new ArrayList<>();
                int j = i;
                while (j < n && scriptKind(items.get(j)) != 0) {
                    (scriptKind(items.get(j)) == 2 ? sub : sup).addAll(scriptContent(items.get(j)));
                    j++;
                }
                String supWords = sup.isEmpty() ? null : describeRow(sup);
                String subWords = sub.isEmpty() ? null : describeRow(sub);
                if (row.lastIsBase()) {
                    row.last().script(supWords, subWords);
                } else {
                    row.add(wholeScriptRun(supWords, subWords), true);
                }
                i = j;
                continue;
            }
            String accent = combiningAccent(it);
            if (accent != null && row.lastIsBase()) {
                row.last().mark(accentName(accent));
                i++;
                continue;
            }
            if (it instanceof SupSub ss) {
                String markOnIt = combiningAccent(ss.base());
                int kind = scriptKind(ss.base());
                if ((markOnIt != null || kind != 0) && row.lastIsBase()) {
                    // a mark or a script character that itself carries a TeX script (x, U+0304, ^2):
                    // it lands where it is drawn, then its own scripts follow it
                    Word w = row.last();
                    if (markOnIt != null) {
                        w.mark(accentName(markOnIt));
                    } else {
                        String c = describeRow(scriptContent(ss.base()));
                        w.script(kind == 1 ? c : null, kind == 2 ? c : null);
                    }
                    w.closeSegment();
                    w.script(words(ss.sup()), words(ss.sub()));
                    i++;
                    continue;
                }
                if (markOnIt == null && kind == 0) {
                    // an ordinary scripted nucleus: its scripts stay open, so a mark that follows
                    // lands on the script it is drawn over (x^2 then U+0304), not on the whole word
                    row.add(describe(ss.base()), true).script(words(ss.sup()), words(ss.sub()));
                    i++;
                    continue;
                }
            }
            String part = describe(it);
            if (!part.isEmpty()) {
                row.add(part, isBaseNode(it));
            }
            i++;
        }
        return row.join();
    }

    private static String words(MathNode n) {
        return n == null ? null : describe(n);
    }

    /**
     * The words of a row. Each word is built from parts and rendered ONCE, at the end: accents
     * over the whole word as prefixes, the core, then script segments. Nothing re-copies a
     * growing word, so any mix of marks and scripts is linear (Fixpoint review of 17e5c34, B1).
     */
    private static final class RowWords {
        private final List<Word> words = new ArrayList<>();

        Word add(String text, boolean base) {
            Word w = new Word(text, base);
            words.add(w);
            return w;
        }

        boolean lastIsBase() {
            return !words.isEmpty() && words.get(words.size() - 1).base;
        }

        Word last() {
            return words.get(words.size() - 1);
        }

        String join() {
            StringBuilder sb = new StringBuilder();
            for (Word w : words) {
                int before = sb.length();
                if (before > 0) {
                    sb.append(' ');
                }
                int start = sb.length();
                w.render(sb);
                if (sb.length() == start) {
                    sb.setLength(before);
                }
            }
            return sb.toString();
        }
    }

    /**
     * One word: accents over all of it (outermost first), its core, and its script segments. A
     * mark lands on the OPEN segment when there is one, because that is where it is drawn (x,
     * superscript two, bar: the bar is over the 2), and over the whole word otherwise.
     */
    private static final class Word {
        private final java.util.ArrayDeque<String> prefixes = new java.util.ArrayDeque<>();
        private final String core;
        private final List<Segment> segments = new ArrayList<>();
        private boolean open;
        final boolean base;

        Word(String core, boolean base) {
            this.core = core;
            this.base = base;
        }

        void mark(String name) {
            if (open) {
                segments.get(segments.size() - 1).mark(name);
            } else {
                prefixes.addFirst(name);
            }
        }

        /** A script after this word: it joins the open segment if that lacks its kind (x_1 then
         *  superscript two reads as x_1^2), else it starts a new one. */
        void script(String sup, String sub) {
            if (sup == null && sub == null) {
                return;
            }
            Segment s = open ? segments.get(segments.size() - 1) : null;
            if (s != null && s.accepts(sup, sub)) {
                s.add(sup, sub);
            } else {
                Segment t = new Segment();
                t.add(sup, sub);
                segments.add(t);
            }
            open = true;
        }

        void closeSegment() {
            open = false;
        }

        void render(StringBuilder out) {
            int start = out.length();
            for (String p : prefixes) {
                out.append(p).append(' ');
            }
            out.append(core);
            for (Segment s : segments) {
                if (out.length() > start && out.charAt(out.length() - 1) != ' ') {
                    out.append(' ');
                }
                s.render(out);
            }
        }
    }

    /** A script segment: its superscript and subscript words, and the marks drawn over each. */
    private static final class Segment {
        private String sup;
        private String sub;
        private final List<String> supMarks = new ArrayList<>();
        private final List<String> subMarks = new ArrayList<>();
        private boolean lastWasSub;

        boolean accepts(String sp, String sb) {
            return (sp == null || sup == null) && (sb == null || sub == null);
        }

        void add(String sp, String sb) {
            if (sp != null) {
                sup = sp;
                lastWasSub = false;
            }
            if (sb != null) {
                sub = sb;
                lastWasSub = true;
            }
        }

        void mark(String name) {
            (lastWasSub && sub != null ? subMarks : supMarks).add(name);
        }

        void render(StringBuilder out) {
            if (sub == null) {
                if (supMarks.isEmpty() && sup.equals("2")) {
                    out.append("squared");
                } else {
                    out.append("to the power of ");
                    withMarks(out, sup, supMarks);
                }
            } else if (sup == null) {
                out.append("sub ");
                withMarks(out, sub, subMarks);
            } else {
                out.append("sub ");
                withMarks(out, sub, subMarks);
                out.append(" to the power of ");
                withMarks(out, sup, supMarks);
            }
        }

        /** The words with the marks over their LAST character, as drawn: "23" with a bar is
         *  "2 bar over 3". A number keeps the rest of itself as one word, and a point or comma
         *  left at its end is its own word, as the row reads 0.\bar{3} (Lattice 1752): "0.5"
         *  with a bar is "0 . bar over 5", "4,372" is "4,37 bar over 2". Later marks are outer. */
        private static void withMarks(StringBuilder out, String words, List<String> marks) {
            if (marks.isEmpty()) {
                out.append(words);
                return;
            }
            int sp = words.lastIndexOf(' ');
            String head = words.substring(0, sp + 1);
            String last = words.substring(sp + 1);
            if (isNumberWord(last)) {
                int k = last.offsetByCodePoints(last.length(), -1);
                String rest = last.substring(0, k);
                char end = rest.charAt(rest.length() - 1);
                if (end == '.' || end == ',') {
                    if (rest.length() > 1) {
                        head = head + rest.substring(0, rest.length() - 1) + " ";
                    }
                    head = head + end + " ";
                } else {
                    head = head + rest + " ";
                }
                last = last.substring(k);
            }
            out.append(head);
            for (int m = marks.size() - 1; m >= 0; m--) {
                out.append(marks.get(m)).append(' ');
            }
            out.append(last);
        }
    }

    /** A word the number builder made: more than one character, ending in a digit, of digits
     *  and the points and grouping commas it joins (".5" and "1.5.2" included). */
    private static boolean isNumberWord(String w) {
        int count = w.codePointCount(0, w.length());
        if (count < 2 || !Character.isDigit(w.codePointBefore(w.length()))) {
            return false;
        }
        return w.codePoints().allMatch(c -> Character.isDigit(c) || c == '.' || c == ',');
    }

    /** A script run with no base in front of it, read whole: "superscript 235", "subscript 12". */
    private static String wholeScriptRun(String sup, String sub) {
        if (sub == null) {
            return "superscript " + sup;
        }
        if (sup == null) {
            return "subscript " + sub;
        }
        return "subscript " + sub + " superscript " + sup;
    }

    /** A script character's content as the atoms its command form would hold: x⁻¹ as x^{-1}. */
    private static List<MathNode> scriptContent(MathNode n) {
        String d = java.text.Normalizer.normalize(Character.toString(((Atom) n).codePoint()), java.text.Normalizer.Form.NFKD);
        List<MathNode> atoms = new ArrayList<>();
        // the decomposition of a superscript minus is U+2212; a command form holds the typed '-'
        d.codePoints().forEach(cp -> atoms.add(new Atom(cp == 0x2212 ? '-' : cp, MathNode.MathClass.ORD, false)));
        return atoms;
    }

    /** A decimal point: a bare '.', or one forced ordinary ({@code 1\mathord{.}5} draws as 1.5). */
    private static boolean isDecimalPoint(MathNode n) {
        return isAtomOf(n, '.') || (n instanceof MathNode.ClassOverride co && co.forcedClass() == MathNode.MathClass.ORD
            && isAtomOf(co.body(), '.'));
    }

    private static boolean isEmptyGroup(MathNode n) {
        return n instanceof MathList(var g) && g.isEmpty();
    }

    /** A digit, or a digit carrying a script, that can start a number after a leading point (.5^2). */
    private static boolean startsNumber(MathNode n) {
        return digitText(n) != null || (n instanceof SupSub ss && digitText(ss.base()) != null);
    }

    /** A combining mark, bare or carrying a TeX script (0.16, U+0304, ^2), next in the row. */
    private static boolean markFollows(MathNode n) {
        return combiningAccent(n) != null || (n instanceof SupSub ss && combiningAccent(ss.base()) != null);
    }

    /**
     * Whether a described item is something a following script or mark sits on: not an
     * operator, an opening or a punctuation, by its EFFECTIVE class, so {@code \mathbin{+}}
     * is an operator as a bare + is (Lattice review of f94842f).
     */
    private static boolean isBaseNode(MathNode n) {
        if (n instanceof MathNode.Colored c) {
            return isBaseNode(c.body()); // colour is presentation: a red + is still an operator
        }
        if (n instanceof BigOperator || n instanceof MathNode.SizedDelim || n instanceof MathNode.MiddleDelim) {
            return false; // a \sum or a \big( is not what a following script or mark sits on
        }
        MathNode.MathClass c = n instanceof Atom a ? a.mathClass()
            : n instanceof MathNode.ClassOverride co ? co.forcedClass() : null;
        if (c == null) {
            return true;
        }
        return switch (c) {
            case BIN, REL, OPEN, PUNCT -> false;
            default -> true;
        };
    }

    /** The digits of a digit atom or a digit-only group of the given numbering system, else null. */
    private static String digitText(MathNode n, int zero) {
        if (isDigitAtom(n)) {
            return zeroOf(n) == zero ? Character.toString(((Atom) n).codePoint()) : null;
        }
        if (n instanceof MathList(var group) && !group.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (MathNode g : group) {
                if (!isDigitAtom(g) || zeroOf(g) != zero) {
                    return null;
                }
                sb.appendCodePoint(((Atom) g).codePoint());
            }
            return sb.toString();
        }
        return null;
    }

    /** {@link #digitText(MathNode, int)} in the node's own numbering system. */
    private static String digitText(MathNode n) {
        int zero = zeroOfDigits(n);
        return zero < 0 ? null : digitText(n, zero);
    }

    /** The zero of the numbering system of a digit atom or of a group's first digit, or -1. */
    private static int zeroOfDigits(MathNode n) {
        if (isDigitAtom(n)) {
            return zeroOf(n);
        }
        if (n instanceof MathList(var group) && !group.isEmpty() && isDigitAtom(group.get(0))) {
            return zeroOf(group.get(0));
        }
        return -1;
    }

    /** A decimal digit of any numbering system (ASCII, math bold, full-width, Arabic-Indic, ...). */
    private static boolean isDigitAtom(MathNode n) {
        return n instanceof Atom a && Character.getType(a.codePoint()) == Character.DECIMAL_DIGIT_NUMBER;
    }

    /** The code point of the zero of a digit's numbering system: digits of one system join. */
    private static int zeroOf(MathNode n) {
        int cp = ((Atom) n).codePoint();
        return cp - Character.digit(cp, 10);
    }

    private static boolean continuesNumber(MathNode n, int zero) {
        MathNode d = n instanceof SupSub ss ? ss.base() : n;
        return digitText(d, zero) != null;
    }

    /** How a base with scripts reads: "x squared", "x to the power of n", "x sub i ...". */
    private static String scripted(String b, MathNode sup, MathNode sub) {
        return scriptedWords(b, sup == null ? null : describe(sup), sub == null ? null : describe(sub));
    }

    /** The one reading rule for scripts, given their words; {@code null} means absent. */
    private static String scriptedWords(String b, String sup, String sub) {
        // an empty base ({}_{i}, or a Unicode script with nothing before it) reads 'sub i', not
        // ' sub i' (Fixpoint review of 6160f84, plan 14579fe4)
        String base = b.isEmpty() ? "" : b + " ";
        if (sub == null) {
            return sup.equals("2") ? base + "squared" : base + "to the power of " + sup;
        }
        if (sup == null) {
            return base + "sub " + sub;
        }
        return base + "sub " + sub + " to the power of " + sup;
    }

    private static boolean isAtomOf(MathNode n, int cp) {
        return n instanceof Atom a && a.codePoint() == cp;
    }

    /**
     * {@code {,}}: TeX's group separator, a comma wrapped to an ORDINARY atom. A comma forced
     * to another class ({@code \mathpunct{,}}) is drawn, spaced and read as a separator.
     */
    private static boolean isBracedComma(MathNode n) {
        return n instanceof MathNode.ClassOverride co && co.forcedClass() == MathNode.MathClass.ORD && isAtomOf(co.body(), ',');
    }

    /**
     * 1 for a superscript character, 2 for a subscript one, 0 otherwise: a single atom whose
     * compatibility decomposition is one other character and whose Unicode name marks it as
     * a superscript, a subscript or a modifier letter (the script characters the parser left
     * as the font's own glyphs because the font draws them).
     */
    private static int scriptKind(MathNode n) {
        if (!(n instanceof Atom a)) {
            return 0;
        }
        if (FontHolder.FONT.glyphId(a.codePoint()) == 0) {
            return 0; // drawn as the missing-glyph box: read as itself, never as a script
        }
        String ch = Character.toString(a.codePoint());
        String d = java.text.Normalizer.normalize(ch, java.text.Normalizer.Form.NFKD);
        if (d.equals(ch) || d.codePointCount(0, d.length()) != 1) {
            return 0;
        }
        String name = Character.getName(a.codePoint());
        if (name == null) {
            return 0;
        }
        if (name.contains("SUBSCRIPT")) {
            return 2;
        }
        return name.startsWith("SUPERSCRIPT") || name.startsWith("MODIFIER LETTER SMALL")
            || name.startsWith("MODIFIER LETTER CAPITAL") ? 1 : 0; // ª and º are letters, not scripts
    }

    /** The accent command a combining mark reads as, or null if it is not one we name. */
    private static String combiningAccent(MathNode n) {
        if (!(n instanceof Atom a)) {
            return null;
        }
        return switch (a.codePoint()) {
            case 0x0300 -> "grave";
            case 0x0301 -> "acute";
            case 0x0302 -> "hat";
            case 0x0303 -> "tilde";
            case 0x0304 -> "bar";
            case 0x0305 -> "overline";
            case 0x0306 -> "breve";
            case 0x0307 -> "dot";
            case 0x0308 -> "ddot";
            case 0x030A -> "mathring";
            case 0x030C -> "check";
            case 0x20D7 -> "vec";
            default -> null;
        };
    }

    /** A plain-language accessibility label for a math tree. */
    static String describe(MathNode node) {
        return switch (node) {
            case Atom atom -> scriptKind(atom) != 0 // a lone script character reads whole: superscript 2
                ? wholeScriptRun(scriptKind(atom) == 1 ? describeRow(scriptContent(atom)) : null,
                    scriptKind(atom) == 2 ? describeRow(scriptContent(atom)) : null)
                : Character.toString(atom.codePoint());
            case MathNode.MiddleDelim(var delimCp) -> Character.toString(delimCp);
            case MathList(var items) -> describeRow(items);
            case SupSub(var base, var sup, var sub) -> scripted(describe(base), sup, sub);
            case Fraction f -> f.hasRule()
                ? "the fraction " + describe(f.numerator()) + " over " + describe(f.denominator())
                : describe(f.numerator()) + " choose " + describe(f.denominator());
            case Radical(var radicand, var index) -> index == null
                ? "the square root of " + describe(radicand)
                : "the " + describe(index) + "th root of " + describe(radicand);
            case Spacing _ -> "";
            case MathNode.Colored c -> describe(c.body()); // color is presentation; speak the content
            // A forced atom class only steers inter-atom glue; there is nothing to
            // speak, so the wrapper is transparent (like StyleSwitch).
            case MathNode.ClassOverride co -> describe(co.body());
            case MathNode.Boxed bx -> "boxed " + describe(bx.body());
            case MathNode.Negated n -> "not " + describe(n.body());
            case MathNode.Cancel c -> switch (c.kind()) {
                case CANCELTO -> describe(c.body()) + " cancels to " + describe(c.to());
                default -> "cancel " + describe(c.body());
            };
            case MathNode.Tagged t -> describe(t.body()) + ", tagged " + describe(t.label());
            case Phantom _ -> ""; // invisible: reserves space, reads as nothing
            case MathNode.Lap l -> describe(l.body()); // an overlap is visible: it reads as its content
            case BigOperator(var op, var lower, var upper, _) -> {
                StringBuilder sb = new StringBuilder(operatorName(op.codePoint()));
                if (lower != null) {
                    sb.append(" from ").append(describe(lower));
                }
                if (upper != null) {
                    sb.append(" to ").append(describe(upper));
                }
                sb.append(" of");
                yield sb.toString();
            }
            case Fenced(var leftDelim, var body, var rightDelim) -> {
                String inner = describe(body);
                String open = leftDelim == Fenced.NULL_DELIMITER ? "" : delimiterName(leftDelim) + " ";
                String close = rightDelim == Fenced.NULL_DELIMITER ? "" : " " + delimiterName(rightDelim);
                yield (open + inner + close).strip();
            }
            case MathNode.SizedDelim sd ->
                sd.delimCp() == Fenced.NULL_DELIMITER ? "" : delimiterName(sd.delimCp());
            case Accent(var command, var base, _, _, _) ->
                accentName(command) + " " + describe(base);
            case OperatorName(var name, _) -> name;
            case TextRun(var text, _) -> text;
            case Matrix m -> describeMatrix(m);
            case MathNode.BorderMatrix bm -> describeBorderMatrix(bm);
            case MathNode.Stack st -> {
                String base = describe(st.base());
                yield switch (st.kind()) {
                    case UNDERBRACE -> st.below() == null ? base + " under a brace"
                        : base + " under a brace, labelled " + describe(st.below());
                    case OVERBRACE -> st.above() == null ? base + " under an overbrace"
                        : base + " with an overbrace labelled " + describe(st.above());
                    case STACKREL, OVERSET -> describe(st.above()) + " over " + base;
                    case UNDERSET -> base + " under " + describe(st.below());
                };
            }
            case MathNode.XArrow xa -> {
                String dir = xa.kind().a11yName();
                String above = describe(xa.above());
                // An unlabelled extensible arrow (\xhookrightarrow{}, and the
                // \lhook\joinrel\longrightarrow composite built on it - plan edbda088) is
                // just the arrow: never "labelled" followed by nothing.
                if (xa.below() == null && above.isBlank()) {
                    yield dir + " arrow";
                }
                yield xa.below() == null
                    ? dir + " arrow labelled " + above
                    : dir + " arrow labelled " + describe(xa.above())
                        + " over " + describe(xa.below());
            }
            case MathNode.CdArrow cd -> {
                StringBuilder sb = new StringBuilder(cd.kind().a11yName());
                if (cd.labelA() != null) {
                    sb.append(" labelled ").append(describe(cd.labelA()));
                }
                if (cd.labelB() != null) {
                    sb.append(cd.labelA() == null ? " labelled " : " and ").append(describe(cd.labelB()));
                }
                yield sb.toString();
            }
            case StyledMath sm -> describe(sm.body()); // the wrapper is transparent to a11y
            case MathNode.StyleSwitch sw -> describe(sw.body()); // style is invisible to a11y prose
        };
    }

    // ------------------------------------------------------------------
    // MathML — a Presentation-MathML serialization of the SAME parse tree that
    // describe() walks for the aria label and the renderer walks for SVG. Assistive
    // tech gets navigable structure (not a flat string), plus an interop surface —
    // still zero-dependency, pure Java, from one shared traversal.
    // ------------------------------------------------------------------

    /**
     * Renders {@code latex} to a self-contained Presentation-MathML {@code <math>}
     * element, built from the same parse tree as {@link #render(String)} so the
     * structure matches the SVG. The result is well-formed XML (text content escaped).
     *
     * @param latex a LaTeX math expression
     * @return {@code <math xmlns="http://www.w3.org/1998/Math/MathML">…</math>}
     * @throws LatteXException if {@code latex} does not parse (the exported supertype of
     *         the concrete {@code com.lattex.parse.MathSyntaxException} thrown), or if the
     *         serialization fails internally: parse and traversal run inside
     *         {@link #containRender}, so a {@code StackOverflowError} or stray
     *         {@code RuntimeException} arrives on this same typed channel with the original
     *         failure as its cause, never as an escaping {@code Error} (plan
     *         lattex-seam-containment-parity)
     */
    public static String toMathML(String latex) {
        return containRender(() -> mathmlDocument(MathParser.parse(latex)));
    }

    /**
     * Wraps one serialized node in the {@code <math>} root. The single producer for that
     * wrapper, shared by the public {@link #toMathML(String)} and the fail-soft fragment
     * helper, so the two can never disagree on the root element.
     */
    private static String mathmlDocument(MathNode node) {
        RenderWorkBudget.checkMathML(node);
        return "<math xmlns=\"http://www.w3.org/1998/Math/MathML\">" + toMathML(node) + "</math>";
    }

    /** Serializes one node to Presentation-MathML markup (no {@code <math>} wrapper). */
    private static String toMathML(MathNode node) {
        return switch (node) {
            case Atom atom -> atomMathML(atom);
            // \middle delimiter: a stretchy operator, exactly how MathML models it.
            case MathNode.MiddleDelim(var delimCp) ->
                "<mo stretchy=\"true\">" + xmlEscape(Character.toString(delimCp)) + "</mo>";
            case MathList(var items) -> {
                StringBuilder sb = new StringBuilder("<mrow>");
                for (MathNode item : items) {
                    sb.append(toMathML(item));
                }
                yield sb.append("</mrow>").toString();
            }
            case SupSub(var base, var sup, var sub) -> {
                // A limit-taking operator name (\lim, \max, \operatorname*{argmax}) stacks its
                // scripts as limits in display style and sets them beside otherwise: the SVG
                // tests the same base with ctx.isDisplay() (LayoutEngine's SupSub arm). This
                // serializer does not choose between the two forms: it emits the under/over
                // form and marks the operator movablelimits="true", which tells the renderer to
                // set the limits beside outside display style. The renderer takes the style
                // from the host (the <math> root has no display attribute) or from an explicit
                // switch, which is written as an <mstyle> (the StyleSwitch arm below).
                // A name without limits (\sin) keeps msub/msup below. Audit cb3b4518 F4.
                //
                // An under/over script that is an operator is not drawn as a subscript would
                // be: a stretchy one stretches to the width of the name, and in MathML 3 one
                // the dictionary marks as an accent defaults to an accent (full size, close).
                // limitsMathML guards a lone <mo> script against both, and returns null for
                // any other script that is or may be an embellished operator, so this falls
                // through to the msub/msup/msubsup below, the pre-F4 form (needs-fix 1795).
                if (base instanceof OperatorName on && on.takesLimits()) {
                    String limits = limitsMathML(on, sub, sup);
                    if (limits != null) {
                        yield limits;
                    }
                }
                String b = toMathML(base);
                if (sub != null && sup != null) {
                    yield "<msubsup>" + b + toMathML(sub) + toMathML(sup) + "</msubsup>";
                }
                if (sub != null) {
                    yield "<msub>" + b + toMathML(sub) + "</msub>";
                }
                yield "<msup>" + b + toMathML(sup) + "</msup>";
            }
            case Fraction f -> (f.hasRule()
                    ? "<mfrac>"
                    : "<mfrac linethickness=\"0\">")
                + toMathML(f.numerator()) + toMathML(f.denominator()) + "</mfrac>";
            case Radical(var radicand, var index) -> index == null
                ? "<msqrt>" + toMathML(radicand) + "</msqrt>"
                : "<mroot>" + toMathML(radicand) + toMathML(index) + "</mroot>";
            case Spacing sp -> "<mspace width=\"" + spaceEm(sp) + "em\"/>";
            case MathNode.Colored c ->
                "<mstyle mathcolor=\"" + xmlEscape(c.color().svgValue()) + "\">"
                    + toMathML(c.body()) + "</mstyle>";
            // The forced class steers TeX-style inter-atom spacing in the SVG layout
            // only; MathML spaces from its own operator dictionary and takes no such
            // hint, so this wrapper is transparent here.
            case MathNode.ClassOverride co -> toMathML(co.body());
            case MathNode.Boxed bx ->
                "<menclose notation=\"box\">" + toMathML(bx.body()) + "</menclose>";
            case MathNode.Negated n -> negatedMathML(n);
            case MathNode.Cancel c -> switch (c.kind()) {
                case CANCEL -> "<menclose notation=\"updiagonalstrike\">"
                    + toMathML(c.body()) + "</menclose>";
                case BCANCEL -> "<menclose notation=\"downdiagonalstrike\">"
                    + toMathML(c.body()) + "</menclose>";
                case XCANCEL -> "<menclose notation=\"updiagonalstrike downdiagonalstrike\">"
                    + toMathML(c.body()) + "</menclose>";
                // \cancelto: MathML 4 names notation="northeastarrow" as the recommended
                // encoding for TeX \cancelto (https://www.w3.org/TR/mathml4/#presm_menclose).
                // The target value rides as a superscript on the arrowed body, so the
                // "cancels to <value>" semantics stay accessible to a MathML consumer.
                case CANCELTO -> "<msup><menclose notation=\"northeastarrow\">"
                    + toMathML(c.body()) + "</menclose>" + toMathML(c.to()) + "</msup>";
            };
            case MathNode.Tagged t ->
                "<mrow>" + toMathML(t.body()) + "<mspace width=\"1em\"/><mo>(</mo>"
                    + toMathML(t.label()) + "<mo>)</mo></mrow>";
            case Phantom p -> "<mphantom>" + toMathML(p.content()) + "</mphantom>";
            // A zero-width overlap: MathML's mpadded with width 0, shifted left by the
            // whole (llap) or half (clap) of its content's width, as MathJax writes it.
            case MathNode.Lap l -> "<mpadded width=\"0\"" + switch (l.kind()) {
                case LEFT -> " lspace=\"-1width\"";
                case RIGHT -> "";
                case CENTER -> " lspace=\"-0.5width\"";
            } + ">" + toMathML(l.body()) + "</mpadded>";
            case BigOperator(var op, var lower, var upper, var limits) -> {
                String o = mo(op.codePoint());
                // Scripts go to the SIDE (msub/msup/msubsup) by the SVG layout's own rule:
                // always for \nolimits, never for \limits, and by default for the integral
                // family, which keeps side limits even in display style (audit cb3b4518 F3).
                // Otherwise above/below.
                boolean beside = switch (limits) {
                    case NOLIMITS -> true;
                    case LIMITS -> false;
                    case DEFAULT -> LayoutEngine.isIntegral(op.codePoint());
                };
                // An explicit \limits must stay stacked in a compact-style (non-block) <math>
                // too, where MathML Core moves munderover limits beside an operator the
                // dictionary marks movablelimits (sum, prod, coprod, the big set/logic
                // operators). DEFAULT keeps the dictionary value, TeX's displaylimits; an
                // integral is not movablelimits in the dictionary and needs nothing.
                if (limits == MathNode.LimitsMode.LIMITS
                        && !LayoutEngine.isIntegral(op.codePoint())) {
                    o = "<mo movablelimits=\"false\">"
                        + xmlEscape(Character.toString(op.codePoint())) + "</mo>";
                }
                if (lower != null && upper != null) {
                    yield (beside ? "<msubsup>" : "<munderover>") + o
                        + toMathML(lower) + toMathML(upper) + (beside ? "</msubsup>" : "</munderover>");
                }
                if (lower != null) {
                    yield (beside ? "<msub>" : "<munder>") + o + toMathML(lower)
                        + (beside ? "</msub>" : "</munder>");
                }
                if (upper != null) {
                    yield (beside ? "<msup>" : "<mover>") + o + toMathML(upper)
                        + (beside ? "</msup>" : "</mover>");
                }
                yield o;
            }
            case Fenced(var leftDelim, var body, var rightDelim) -> {
                StringBuilder sb = new StringBuilder("<mrow>");
                if (leftDelim != Fenced.NULL_DELIMITER) {
                    sb.append(fenceMo(leftDelim));
                }
                sb.append(toMathML(body));
                if (rightDelim != Fenced.NULL_DELIMITER) {
                    sb.append(fenceMo(rightDelim));
                }
                yield sb.append("</mrow>").toString();
            }
            case MathNode.SizedDelim sd -> sd.delimCp() == Fenced.NULL_DELIMITER
                ? "<mrow/>"
                : "<mo stretchy=\"false\">" + xmlEscape(Character.toString(sd.delimCp())) + "</mo>";
            case Accent a -> {
                // GUARD THE SENTINEL, exactly as the SizedDelim arm four lines above guards its own
                // (plan bc50471c). accentCodePoint() is Accent.RULE == -1 for a rule decoration, and
                // mo() does Character.toString(cp), which throws
                // IllegalArgumentException("Not a valid Unicode code point: 0xFFFFFFFF") -- a raw
                // RuntimeException escaping the public toMathML surface on \\overline and \\underline.
                // The LAYOUT path already branches on isRule() (LayoutEngine.accentBox), so this was
                // the single place in the codebase where the guard was missing, and describe()
                // already said "line over"/"line under" while mathml() crashed.
                String acc = a.isRule()
                    ? mo(a.under() ? RULE_UNDER_CODE_POINT : RULE_OVER_CODE_POINT)
                    : mo(a.accentCodePoint());
                // A base that may be a limit form is written <mrow>BASE<mi/></mrow>, so a
                // renderer cannot move the accent to a script position (mayMoveLimits; slice
                // A2 F1). One concatenation, so the base's markup is copied once here.
                boolean shield = mayMoveLimits(a.base());
                String open = shield ? LIMIT_SHIELD_OPEN : "";
                String close = shield ? LIMIT_SHIELD_CLOSE : "";
                yield a.under()
                    ? "<munder accentunder=\"true\">" + open + toMathML(a.base()) + close + acc
                        + "</munder>"
                    : "<mover accent=\"true\">" + open + toMathML(a.base()) + close + acc
                        + "</mover>";
            }
            case OperatorName(var name, _) -> "<mo>" + xmlEscape(name) + "</mo>";
            case TextRun(var text, var style) -> textRunMathML(text, style);
            case Matrix m -> matrixMathML(m);
            case MathNode.BorderMatrix bm -> borderMatrixMathML(bm);
            case MathNode.Stack st -> stackMathML(st);
            case MathNode.XArrow xa -> {
                String arrow = "<mo>" + xa.kind().mathmlEntity() + "</mo>";
                yield xa.below() == null
                    ? "<mover>" + arrow + toMathML(xa.above()) + "</mover>"
                    : "<munderover>" + arrow + toMathML(xa.below()) + toMathML(xa.above()) + "</munderover>";
            }
            case MathNode.CdArrow cd -> {
                if (cd.kind() == MathNode.CdArrowKind.EMPTY) {
                    yield "<mspace width=\"1em\"/>";
                }
                String op = "<mo>" + cd.kind().mathmlEntity() + "</mo>";
                if (cd.labelA() == null && cd.labelB() == null) {
                    yield op;
                }
                // labelA over/above, labelB under/below (mirrors the XArrow serialization).
                String over = cd.labelA() == null ? "<none/>" : toMathML(cd.labelA());
                String under = cd.labelB() == null ? "<none/>" : toMathML(cd.labelB());
                yield "<munderover>" + op + under + over + "</munderover>";
            }
            // A top-level \lx wrapper. Its style.mathstyle seeds the SVG's layout style (render
            // reads style.mathStyle()), so a style other than display is written as the same
            // mstyle a switch writes. Display is also the value when the option is unset
            // (LxOptionsParser's default), so it adds nothing and the MathML follows its host,
            // as before. The wrapper's other options are still not carried into MathML.
            case StyledMath sm -> switch (sm.style().mathStyle()) {
                case DISPLAY -> toMathML(sm.body());
                case TEXT -> mstyle(MathNode.StyleLevel.TEXT, toMathML(sm.body()));
                case SCRIPT -> mstyle(MathNode.StyleLevel.SCRIPT, toMathML(sm.body()));
                case SCRIPT_SCRIPT -> mstyle(MathNode.StyleLevel.SCRIPT_SCRIPT, toMathML(sm.body()));
            };
            // \displaystyle and its kin, \genfrac's style 2 or 3, and the style argument of a
            // \mathclap-family overlap: the SVG lays the body out at this style (LayoutEngine's
            // StyleSwitch arm), so the MathML carries it (needs-fix 1795, slice A2).
            case MathNode.StyleSwitch sw -> mstyle(sw.level(), toMathML(sw.body()));
        };
    }

    /**
     * Wraps {@code content} in the {@code <mstyle>} that carries a TeX math style into MathML
     * (audit cb3b4518 F4, slice A2; needs-fix 1795). The pairs are the table in the MathML
     * Core 2.1.6 note: display, text, script and scriptscript style are displaystyle and
     * scriptlevel true and 0, false and 0, false and 1, false and 2. The scriptlevel is
     * absolute (unsigned), as the SVG's is: LayoutContext.atStyle sets the style outright.
     * Both attributes are written at every level: displaystyle="false" makes script style
     * compact in a display host, and scriptlevel="0" keeps a text-style switch inside a
     * script full size. RenderWorkBudget prices these exact literals (mstyleLength), so a
     * change here must change the price too.
     */
    private static String mstyle(MathNode.StyleLevel level, String content) {
        String open = switch (level) {
            case DISPLAY -> "<mstyle displaystyle=\"true\" scriptlevel=\"0\">";
            case TEXT -> "<mstyle displaystyle=\"false\" scriptlevel=\"0\">";
            case SCRIPT -> "<mstyle displaystyle=\"false\" scriptlevel=\"1\">";
            case SCRIPT_SCRIPT -> "<mstyle displaystyle=\"false\" scriptlevel=\"2\">";
        };
        return open + content + "</mstyle>";
    }

    // The three classes of a limit script (audit cb3b4518 F4, slice A2; needs-fix 1795).
    // PLAIN: certainly not an embellished operator; written as it is anywhere else.
    // LONE_MO: one <mo> token (an atom written as mo, or an operator name); guarded in place.
    // OPERATOR: any other element that is, or may be, an embellished operator (a scripted,
    // wrapped or fenced operator, an extensible arrow, a sized or middle delimiter); the whole
    // SupSub falls back to msub/msup/msubsup. Plain ints rather than a nested enum: an enum
    // nested in LatteX would bring its compiler-declared public static values() and
    // valueOf(String), which RenderSeamWiringCensusTest's nested-type check fails on.
    private static final int LIMIT_PLAIN = 0;
    private static final int LIMIT_LONE_MO = 1;
    private static final int LIMIT_OPERATOR = 2;

    /**
     * The under/over form of a limit-taking operator name with scripts, or {@code null} when a
     * script is, or may be, an embellished operator, and the caller writes msub/msup/msubsup
     * instead (audit cb3b4518 F4, slice A2; needs-fix 1795).
     *
     * <p>Both MathML specs stretch an operator that is a direct child of munder, mover or
     * munderover to the width of the other children (Core 3.4.2.2; MathML 3 3.2.5.8.3), and
     * MathML 3 takes the accent property of an operator script as the default of accent or
     * accentunder (3.4.4.2, 3.4.5.2), which draws it full size and close to the base. msub
     * does neither. So a lone {@code <mo>} script gets {@code stretchy="false"}, and the
     * wrapper gets {@code accentunder="false"} (lower) or {@code accent="false"} (upper) for
     * that script only; neither attribute alone stops both. Any other operator script takes
     * the pre-F4 msub/msup/msubsup form: guarding its core operator in place would mean
     * editing other arms' output, and is wrong for an extensible arrow, which must still
     * stretch over its own label.
     *
     * <p>The base is guarded too. A name of one code point ({@code \operatorname*{x}}) may be
     * a stretchy character, and Core gives an inline stretch axis only to an operator whose
     * text is a single character (3.2.4.1), so that {@code <mo>} gets {@code stretchy="false"}.
     * Longer names (lim, argmax) are written as before.
     */
    private static String limitsMathML(OperatorName on, MathNode sub, MathNode sup) {
        int lower = limitClass(sub);
        int upper = limitClass(sup);
        if (!limitFormFits(lower, upper)) {
            return null;
        }
        String name = on.name();
        // Count the name the output CARRIES: xmlEscape runs OutputLegality first, which strips
        // XML-illegal characters (C0 controls, U+FFFE, U+FFFF), so a raw arrow plus a stripped
        // character is one stretchy character in the output (Lattice, lattex 1825). sanitize is
        // idempotent and refuses an unpaired surrogate exactly as xmlEscape would.
        String emitted = com.lattex.parse.OutputLegality.sanitize(name);
        String o = "<mo movablelimits=\"true\""
            + (emitted.codePointCount(0, emitted.length()) == 1 ? " stretchy=\"false\"" : "")
            + ">" + xmlEscape(name) + "</mo>";
        // On munderover, accent comes before accentunder, the order both specs list them in.
        String accent = upper == LIMIT_LONE_MO ? " accent=\"false\"" : "";
        String accentUnder = lower == LIMIT_LONE_MO ? " accentunder=\"false\"" : "";
        if (sub != null && sup != null) {
            return "<munderover" + accent + accentUnder + ">" + o
                + limitScriptMathML(sub, lower) + limitScriptMathML(sup, upper) + "</munderover>";
        }
        if (sub != null) {
            return "<munder" + accentUnder + ">" + o + limitScriptMathML(sub, lower) + "</munder>";
        }
        return "<mover" + accent + ">" + o + limitScriptMathML(sup, upper) + "</mover>";
    }

    /**
     * Whether limitsMathML writes the under/over form for scripts of these classes; otherwise
     * it returns {@code null} and the SupSub arm writes msub/msup/msubsup. The one statement of
     * that choice: mayMoveLimits asks it too, so the two cannot disagree on which SupSub
     * carries {@code movablelimits="true"}.
     */
    private static boolean limitFormFits(int lower, int upper) {
        return lower != LIMIT_OPERATOR && upper != LIMIT_OPERATOR;
    }

    /** The class of an absent or present limit script; an absent one is LIMIT_PLAIN. */
    private static int limitClass(MathNode script) {
        return script == null ? LIMIT_PLAIN : limitScript(script);
    }

    /** The class of one limit script: LIMIT_PLAIN, LIMIT_LONE_MO or LIMIT_OPERATOR. */
    private static int limitScript(MathNode script) {
        // Single source: an atom is a lone mo exactly when atomMathML writes one.
        if (script instanceof Atom atom) {
            return atomMathML(atom).startsWith("<mo") ? LIMIT_LONE_MO : LIMIT_PLAIN;
        }
        if (script instanceof OperatorName) {
            return LIMIT_LONE_MO;
        }
        return mayEmbellish(script) ? LIMIT_OPERATOR : LIMIT_PLAIN;
    }

    /**
     * A limit script's markup; a lone {@code <mo>} gets {@code stretchy="false"} in its start
     * tag. That token is {@code <mo>..</mo>} or {@code <mo fence="true">..</mo>} (atomMathML),
     * or {@code <mo>name</mo>} (an operator name): none carries stretchy already, and no
     * attribute value holds a '&gt;', so the first '&gt;' ends the start tag (one in the text is
     * escaped).
     */
    private static String limitScriptMathML(MathNode script, int kind) {
        String m = toMathML(script);
        if (kind != LIMIT_LONE_MO) {
            return m;
        }
        int gt = m.indexOf('>');
        return m.substring(0, gt) + " stretchy=\"false\"" + m.substring(gt);
    }

    /**
     * Whether a node's MathML may be an embellished operator (MathML Core 3.2.4.1, MathML 3
     * 3.2.5.7.3): an {@code <mo>}; a scripted element or mfrac whose first child is one; or a
     * grouping element (mrow, mstyle, mphantom, and menclose, an unknown element that Core
     * treats as grouping) or mpadded holding one and otherwise only space-like children. An
     * over-approximation: {@code true} may be wrong, {@code false} never is, and a wrong
     * {@code true} only costs the msub fallback. Every node kind is spelled out with no
     * default, so a new kind must choose (the intent of RenderWorkBudget's exhaustive visit).
     */
    private static boolean mayEmbellish(MathNode node) {
        return switch (node) {
            case Atom atom -> atomMathML(atom).startsWith("<mo");
            case OperatorName _, MathNode.MiddleDelim _, BigOperator _, MathNode.XArrow _ -> true;
            case MathNode.SizedDelim sd -> sd.delimCp() != Fenced.NULL_DELIMITER;
            case MathNode.CdArrow cd -> cd.kind() != MathNode.CdArrowKind.EMPTY;
            case TextRun _, Spacing _, Radical _, Matrix _, MathNode.BorderMatrix _,
                 MathNode.Tagged _ -> false;
            // A scripted element, mfrac, or an accent or stack (munder/mover): by its first child.
            case SupSub s -> mayEmbellish(s.base());
            case Fraction f -> mayEmbellish(f.numerator());
            case Accent a -> mayEmbellish(a.base());
            case MathNode.Stack st -> mayEmbellish(st.base());
            // A one-child wrapper (mstyle, mpadded, mphantom, menclose) or no element: its body.
            case MathNode.Colored c -> mayEmbellish(c.body());
            case MathNode.ClassOverride co -> mayEmbellish(co.body());
            case StyledMath sm -> mayEmbellish(sm.body());
            case MathNode.StyleSwitch sw -> mayEmbellish(sw.body());
            case MathNode.Lap l -> mayEmbellish(l.body());
            case Phantom p -> mayEmbellish(p.content());
            case MathNode.Boxed bx -> mayEmbellish(bx.body());
            case MathNode.Cancel c -> mayEmbellish(c.body());
            case MathNode.Negated n -> mayEmbellish(n.body());
            // An mrow with its fences. With none it is the body's; one fence is an operator,
            // embellished only beside a space-like body; with two it never is.
            case Fenced f -> {
                int fences = (f.hasLeft() ? 1 : 0) + (f.hasRight() ? 1 : 0);
                if (fences == 0) {
                    yield mayEmbellish(f.body());
                }
                yield fences == 1 && !surelyNotSpaceLike(f.body());
            }
            case MathList list -> mayEmbellishRow(list.items());
        };
    }

    /**
     * An mrow is an embellished operator when it holds one and otherwise only space-like
     * children. An embellished operator is never space-like, so two children that are surely
     * not space-like rule it out; otherwise it may be one when any child may be.
     */
    private static boolean mayEmbellishRow(List<MathNode> items) {
        if (twoSurelyNotSpaceLike(items)) {
            return false;
        }
        for (MathNode item : items) {
            if (mayEmbellish(item)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether at least two of a row's children are surely not space-like, which rules the row
     * out as an embellished operator (it may hold one such child, and only space-like others).
     * The row rule shared by mayEmbellishRow and mayMoveLimitsRow.
     */
    private static boolean twoSurelyNotSpaceLike(List<MathNode> items) {
        int solid = 0;
        for (MathNode item : items) {
            if (surelyNotSpaceLike(item) && ++solid > 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a node's MathML is certainly not space-like (MathML Core 3.2.5.1, MathML 3
     * 3.2.7.4: an mtext or mspace, or a grouping element or mpadded all of whose children are
     * space-like). An under-approximation: {@code true} is never wrong. Every node kind is
     * spelled out with no default.
     */
    private static boolean surelyNotSpaceLike(MathNode node) {
        return switch (node) {
            case TextRun _, Spacing _ -> false;
            case MathNode.SizedDelim sd -> sd.delimCp() != Fenced.NULL_DELIMITER;
            case MathNode.CdArrow cd -> cd.kind() != MathNode.CdArrowKind.EMPTY;
            case MathList list -> anySurelyNotSpaceLike(list.items());
            case Fenced f -> f.hasLeft() || f.hasRight() || surelyNotSpaceLike(f.body());
            case MathNode.Colored c -> surelyNotSpaceLike(c.body());
            case Phantom p -> surelyNotSpaceLike(p.content());
            case MathNode.Lap l -> surelyNotSpaceLike(l.body());
            case MathNode.ClassOverride co -> surelyNotSpaceLike(co.body());
            case StyledMath sm -> surelyNotSpaceLike(sm.body());
            case MathNode.StyleSwitch sw -> surelyNotSpaceLike(sw.body());
            case MathNode.Boxed bx -> surelyNotSpaceLike(bx.body());
            case MathNode.Negated n -> n.body() instanceof Atom || surelyNotSpaceLike(n.body());
            case MathNode.Cancel c -> c.kind() == MathNode.CancelKind.CANCELTO
                || surelyNotSpaceLike(c.body());
            case Atom _, OperatorName _, MathNode.MiddleDelim _, BigOperator _, MathNode.XArrow _,
                 SupSub _, Fraction _, Radical _, Accent _, MathNode.Stack _, Matrix _,
                 MathNode.BorderMatrix _, MathNode.Tagged _ -> true;
        };
    }

    /** Whether any of a row's children is surely not space-like. */
    private static boolean anySurelyNotSpaceLike(List<MathNode> items) {
        for (MathNode item : items) {
            if (surelyNotSpaceLike(item)) {
                return true;
            }
        }
        return false;
    }

    // The wrapper the Accent arm and stackMathML put around a base that mayMoveLimits.
    // RenderWorkBudget prices its 18 characters inside those arms' allowance.
    private static final String LIMIT_SHIELD_OPEN = "<mrow>";
    private static final String LIMIT_SHIELD_CLOSE = "<mi/></mrow>";

    /**
     * Whether a node's MathML may be an embellished operator whose core is the
     * {@code <mo movablelimits="true">} of a limit form: the under/over form limitsMathML
     * writes for a limit-taking name with scripts, as written or inside wrappers that keep it
     * an embellished operator (slice A2 F1). The single source of the decision to shield an
     * accent's or a stack's base.
     *
     * <p>Why: in compact (non-display) style both specs lay out a munder, mover or munderover
     * whose base is "an embellished operator with the movablelimits property" as msub, msup
     * or msubsup (MathML Core 3.4.2.1; MathML 3 3.4.4.1, 3.4.5.1 and 3.4.6.1, which also
     * ignore accent then), so the bar, accent, brace or annotation over such a base would move
     * to a script position beside it. The Accent arm and stackMathML therefore write such a
     * base as {@code <mrow>BASE<mi/></mrow>}. A grouping element is an embellished operator
     * only when it holds one and otherwise only space-like children (Core 3.2.4.1; MathML 3
     * 3.2.5.7.3), and an {@code <mi>} is neither (Core 3.2.5.1; MathML 3 3.2.7.4), so the
     * wrapper is not one and the rule cannot fire; the limit form inside still stacks or sets
     * its own limits by the host style. An empty {@code <mrow/>}, an {@code <mspace/>} or an
     * {@code <mtext>} sibling would not do: each is space-like. The cost, accepted: the
     * operator's own spacing now sits inside the wrapper, under the bar.
     *
     * <p>Scope: only limitsMathML writes {@code movablelimits="true"}. A core that takes
     * movablelimits from the operator dictionary (the large operators such as the sum) is
     * not covered here (plan 199402bc), so an Atom and a BigOperator are false; an explicit
     * limits mode writes {@code movablelimits="false"} anyway. An over-approximation like
     * mayEmbellish: a wrong {@code true} only costs the wrapper. Every node kind is spelled out
     * with no default, so a new kind must choose.
     *
     * <p>An Accent or a Stack is false: with this decision applied, its own output is never
     * such an operator (a shielded base is not embellished, and an unshielded one has no such
     * core). Not recursing into it also keeps nested accents linear.
     */
    private static boolean mayMoveLimits(MathNode node) {
        return switch (node) {
            // The source: the SupSub arm's limit form, by limitsMathML's own choice. Any other
            // SupSub is msub/msup/msubsup, a scripted element: by its base, whose core it shares.
            case SupSub s -> (s.base() instanceof OperatorName on && on.takesLimits()
                    && limitFormFits(limitClass(s.sub()), limitClass(s.sup())))
                || mayMoveLimits(s.base());
            // mfrac: an embellished operator by its first child.
            case Fraction f -> mayMoveLimits(f.numerator());
            // No movablelimits="true" core: a token (an operator name without scripts writes
            // <mo>name</mo>), a large operator (dictionary movablelimits, out of scope), an arrow
            // or a delimiter, or an element that is never an embellished operator.
            case Atom _, OperatorName _, BigOperator _, MathNode.MiddleDelim _,
                 MathNode.SizedDelim _, MathNode.XArrow _, MathNode.CdArrow _, TextRun _,
                 Spacing _, Radical _, Matrix _, MathNode.BorderMatrix _,
                 MathNode.Tagged _ -> false;
            // Shielded by this same decision (see above).
            case Accent _, MathNode.Stack _ -> false;
            // A one-child wrapper (mstyle, mpadded, mphantom, menclose, the msup of a
            // cancelto) or no element at all: its body.
            case MathNode.Colored c -> mayMoveLimits(c.body());
            case MathNode.ClassOverride co -> mayMoveLimits(co.body());
            case StyledMath sm -> mayMoveLimits(sm.body());
            case MathNode.StyleSwitch sw -> mayMoveLimits(sw.body());
            case MathNode.Lap l -> mayMoveLimits(l.body());
            case Phantom p -> mayMoveLimits(p.content());
            case MathNode.Boxed bx -> mayMoveLimits(bx.body());
            case MathNode.Cancel c -> mayMoveLimits(c.body());
            case MathNode.Negated n -> mayMoveLimits(n.body());
            // An mrow. A fence is an operator beside the body, so with one the row's core is
            // the fence or there is none; with none it is the body's.
            case Fenced f -> !f.hasLeft() && !f.hasRight() && mayMoveLimits(f.body());
            case MathList list -> mayMoveLimitsRow(list.items());
        };
    }

    /**
     * An mrow may be such an operator when it may hold one and otherwise only space-like
     * children: mayEmbellishRow's rule, with mayMoveLimits for the one child.
     */
    private static boolean mayMoveLimitsRow(List<MathNode> items) {
        if (twoSurelyNotSpaceLike(items)) {
            return false;
        }
        for (MathNode item : items) {
            if (mayMoveLimits(item)) {
                return true;
            }
        }
        return false;
    }

    /** An {@code <mo>} for a code point (operator/relation/punctuation). */
    /// The rule decoration's MathML characters. SPACING forms (not combining), so the emitted
    /// {@code <mo>} is plain well-formed text rather than a mark that needs a base to attach to:
    /// U+203E OVERLINE for {@code \\overline}, U+005F LOW LINE for {@code \\underline}. These make
    /// mathml() agree with describe(), which already says "line over" / "line under".
    private static final int RULE_OVER_CODE_POINT = 0x203E;
    private static final int RULE_UNDER_CODE_POINT = 0x005F;

    private static String mo(int codePoint) {
        return "<mo>" + xmlEscape(Character.toString(codePoint)) + "</mo>";
    }

    /** U+00A0 NO-BREAK SPACE: written where an edge space of a text run must survive. */
    private static final String NO_BREAK_SPACE = Character.toString(0x00A0);

    /**
     * The {@code <mtext>} for a text run (audit cb3b4518 F8). MathML trims the whitespace at
     * both edges of a token element, so an edge space the run keeps ({@code x\\text{ if }y})
     * would vanish; each space of the leading and of the trailing run of spaces is written as
     * U+00A0 NO-BREAK SPACE, which is not trimmed. Interior spaces are left alone. The edge
     * test runs on the escaped text, so a character the legality pass strips cannot hide an
     * edge space, and escaping never adds or removes a space. A non-roman {@link
     * MathNode.TextStyle} rides as {@code mathvariant}; roman is the mtext default and adds
     * nothing.
     */
    private static String textRunMathML(String text, MathNode.TextStyle style) {
        String variant = switch (style) {
            case ROMAN -> "";
            case BOLD -> " mathvariant=\"bold\"";
            case ITALIC -> " mathvariant=\"italic\"";
            case MONO -> " mathvariant=\"monospace\"";
        };
        String escaped = xmlEscape(text);
        int start = 0;
        while (start < escaped.length() && escaped.charAt(start) == ' ') {
            start++;
        }
        int end = escaped.length();
        while (end > start && escaped.charAt(end - 1) == ' ') {
            end--;
        }
        return "<mtext" + variant + ">" + NO_BREAK_SPACE.repeat(start)
            + escaped.substring(start, end) + NO_BREAK_SPACE.repeat(escaped.length() - end)
            + "</mtext>";
    }

    /** A stretchy fence {@code <mo>} for a delimiter code point. */
    private static String fenceMo(int codePoint) {
        return "<mo fence=\"true\" stretchy=\"true\">"
            + xmlEscape(Character.toString(codePoint)) + "</mo>";
    }

    /**
     * An atom's element: {@code <mn>} for digits, {@code <mi>} for letters, else {@code <mo>}.
     *
     * <p>It agrees with the glyphs the SVG draws (plan a85ff403). A single-character
     * {@code <mi>} is already italic in MathML Core, which is what layout draws for a Latin
     * or lowercase Greek letter, so those need no attribute; the letters layout keeps
     * UPRIGHT — uppercase Greek, and Latin under the legacy {@code \rm} — say so with
     * {@code mathvariant="normal"}. {@code -} is the minus sign in both outputs.
     */
    private static String atomMathML(Atom atom) {
        int cp = atom.codePoint() == '-' ? 0x2212 : atom.codePoint();
        String ch = xmlEscape(Character.toString(cp));
        return switch (atom.mathClass()) {
            case ORD -> {
                if (cp >= '0' && cp <= '9') {
                    yield "<mn>" + ch + "</mn>";
                }
                if (!Character.isLetter(cp)) {
                    yield "<mo>" + ch + "</mo>";
                }
                boolean uprightGreek = cp >= 0x0391 && cp <= 0x03A9;
                boolean romanLatin = atom.upright() && cp < 0x80;
                yield uprightGreek || romanLatin
                    ? "<mi mathvariant=\"normal\">" + ch + "</mi>"
                    : "<mi>" + ch + "</mi>";
            }
            case OPEN, CLOSE -> "<mo fence=\"true\">" + ch + "</mo>";
            case OP, BIN, REL, PUNCT, INNER -> "<mo>" + ch + "</mo>";
        };
    }

    /**
     * MathML for a {@code \\not} overstrike (plan fc988bc4). MathML Core has no strike
     * element, and Unicode's own spelling of a negation with no precomposed character is
     * the base followed by U+0338 COMBINING LONG SOLIDUS OVERLAY, so an atom body becomes
     * its usual token element with U+0338 appended to the character ({@code <mo>⊥̸</mo>}),
     * which a renderer composes and a screen reader announces as negated. Any other body
     * takes {@code <menclose notation="updiagonalstrike">}, the encoding {@code \\cancel}
     * already uses (MathML 3/4; a Core-only renderer shows the body unstruck).
     */
    private static String negatedMathML(MathNode.Negated n) {
        if (n.body() instanceof Atom atom) {
            String token = atomMathML(atom);
            int close = token.lastIndexOf("</");
            return token.substring(0, close) + "\u0338" + token.substring(close);
        }
        return "<menclose notation=\"updiagonalstrike\">" + toMathML(n.body()) + "</menclose>";
    }

    /**
     * MathML {@code <mtable>} for a grid; cells walk the same tree. When the matrix
     * carries enclosing delimiters ({@code pmatrix}/{@code bmatrix}/{@code vmatrix}/…),
     * the table is wrapped in stretchy {@code <mo>} fences so a screen reader hears the
     * brackets — otherwise every kind would sound like a bare table.
     */
    private static String matrixMathML(Matrix m) {
        int cols = m.columnCount();
        StringBuilder sb = new StringBuilder();
        boolean fenced = m.leftDelim() != Fenced.NULL_DELIMITER
            || m.rightDelim() != Fenced.NULL_DELIMITER;
        if (fenced) {
            sb.append("<mrow>");
            if (m.leftDelim() != Fenced.NULL_DELIMITER) {
                sb.append(fenceMo(m.leftDelim()));
            }
        }
        // Column alignment (audit cb3b4518 F2): the parser computes it (aligned is right/left
        // pairs, cases left, array its l/c/r spec) and the SVG draws it; MathML centres every
        // cell unless told, so a grid with any non-centre column states the full list.
        boolean allCentred = m.columnAligns().stream()
            .allMatch(a -> a == MathNode.ColumnAlign.CENTER);
        if (allCentred) {
            sb.append("<mtable>");
        } else {
            StringBuilder aligns = new StringBuilder();
            for (MathNode.ColumnAlign a : m.columnAligns()) {
                aligns.append(aligns.length() == 0 ? "" : " ").append(columnAlignValue(a));
            }
            sb.append("<mtable columnalign=\"").append(aligns).append("\">");
        }
        for (int r = 0; r < m.rows().size(); r++) {
            var row = m.rows().get(r);
            // Plan 636d214f: a tagged row is MathML's labelled row, label first; a
            // \multicolumn cell is one <mtd columnspan> standing for the cells it covers.
            MathNode tag = m.rowTags().get(r);
            sb.append(tag == null ? "<mtr>" : "<mlabeledtr>");
            if (tag != null) {
                sb.append("<mtd><mrow><mo>(</mo>").append(toMathML(tag))
                  .append("<mo>)</mo></mrow></mtd>");
            }
            for (int c = 0; c < cols; c++) {
                // @{...}/!{...} material has no MathML table primitive; it rides inside
                // the cell it follows (the leading-edge material inside the first cell),
                // so the table keeps the author's column count. A \multicolumn cell is one
                // <mtd columnspan> standing for the cells it covers (plan 636d214f), and it
                // replaces the material its columns' templates carried (separatorShownAt).
                MathNode.CellSpan span = m.spanAt(r, c);
                int last = span == null ? c : c + span.span() - 1;
                MathNode.ColumnSeparator before = c == 0 ? m.separatorShownAt(r, 0) : null;
                MathNode.ColumnSeparator after = m.separatorShownAt(r, last + 1);
                String content = c < row.size() ? toMathML(row.get(c)) : "";
                if (before != null || after != null) {
                    content = "<mrow>" + (before == null ? "" : toMathML(before.material()))
                        + content + (after == null ? "" : toMathML(after.material())) + "</mrow>";
                }
                sb.append("<mtd");
                if (span != null && span.span() > 1) {
                    sb.append(" columnspan=\"").append(span.span()).append('"');
                }
                // A \multicolumn carries its own alignment; state it only where it differs
                // from what the cell inherits from the table (centre when none was stated).
                MathNode.ColumnAlign inherited = allCentred
                    ? MathNode.ColumnAlign.CENTER : m.columnAligns().get(c);
                if (span != null && span.align() != inherited) {
                    sb.append(" columnalign=\"").append(columnAlignValue(span.align())).append('"');
                }
                sb.append('>').append(content).append("</mtd>");
                c = last;
            }
            sb.append(tag == null ? "</mtr>" : "</mlabeledtr>");
        }
        sb.append("</mtable>");
        if (fenced) {
            if (m.rightDelim() != Fenced.NULL_DELIMITER) {
                sb.append(fenceMo(m.rightDelim()));
            }
            sb.append("</mrow>");
        }
        return sb.toString();
    }

    /** The MathML {@code columnalign} keyword for a column alignment. */
    private static String columnAlignValue(MathNode.ColumnAlign a) {
        return switch (a) {
            case LEFT -> "left";
            case CENTER -> "center";
            case RIGHT -> "right";
        };
    }

    /**
     * MathML {@code <mtable>} for a {@code \bordermatrix}: a full labelled table
     * whose FIRST row is (corner, column labels) and whose subsequent rows are
     * (row label, body cells), with the body block wrapped in stretchy paren fences.
     * MathML has no bordered-matrix primitive, so the border is expressed as the
     * outer label row/column of one table — the assistive-tech reading of the layout.
     */
    private static String borderMatrixMathML(MathNode.BorderMatrix bm) {
        int cols = bm.columnCount();
        StringBuilder sb = new StringBuilder("<mtable>");
        // Header row: corner then the column labels.
        sb.append("<mtr><mtd>").append(toMathML(bm.corner())).append("</mtd>");
        for (int c = 0; c < cols; c++) {
            sb.append("<mtd>").append(toMathML(bm.columnLabels().get(c))).append("</mtd>");
        }
        sb.append("</mtr>");
        // Body rows: the row label, then the paren-fenced body cells.
        for (int r = 0; r < bm.rowCount(); r++) {
            sb.append("<mtr><mtd>").append(toMathML(bm.rowLabels().get(r))).append("</mtd>");
            for (int c = 0; c < cols; c++) {
                sb.append("<mtd>");
                if (c == 0) {
                    sb.append(fenceMo('('));
                }
                sb.append(toMathML(bm.body().get(r).get(c)));
                if (c == cols - 1) {
                    sb.append(fenceMo(')'));
                }
                sb.append("</mtd>");
            }
            sb.append("</mtr>");
        }
        return sb.append("</mtable>").toString();
    }

    /** A plain-language label for a {@code \bordermatrix}: the labels, then the body. */
    private static String describeBorderMatrix(MathNode.BorderMatrix bm) {
        int rows = bm.rowCount();
        int cols = bm.columnCount();
        StringBuilder sb = new StringBuilder("bordered matrix of ")
            .append(rows).append(" rows and ").append(cols).append(" columns");
        StringBuilder colls = new StringBuilder();
        for (int c = 0; c < cols; c++) {
            if (c > 0) {
                colls.append(", ");
            }
            colls.append(describe(bm.columnLabels().get(c)));
        }
        if (colls.length() > 0) {
            sb.append("; column labels: ").append(colls);
        }
        for (int r = 0; r < rows; r++) {
            sb.append("; row ").append(describe(bm.rowLabels().get(r))).append(": ");
            for (int c = 0; c < cols; c++) {
                if (c > 0) {
                    sb.append(", ");
                }
                sb.append(describe(bm.body().get(r).get(c)));
            }
        }
        return sb.toString();
    }

    /**
     * MathML for a stacked annotation (under/over-brace, overset/underset). A brace is
     * stacked on the base first and its label, when present, on the brace, the same
     * outward order as {@code LayoutEngine.stackBox} (audit cb3b4518 F5: the brace was
     * emitted only when the label was null, so a labelled brace lost the brace).
     */
    private static String stackMathML(MathNode.Stack st) {
        String base = toMathML(st.base());
        // A base that may be a limit form is written <mrow>BASE<mi/></mrow> (mayMoveLimits;
        // slice A2 F1). Only the base: a shielded brace is not an embellished operator, so its
        // label's munder or mover needs nothing.
        boolean shield = mayMoveLimits(st.base());
        String open = shield ? LIMIT_SHIELD_OPEN : "";
        String close = shield ? LIMIT_SHIELD_CLOSE : "";
        return switch (st.kind()) {
            case UNDERBRACE -> {
                String braced = "<munder>" + open + base + close + "<mo>&#9183;</mo></munder>";
                yield st.below() == null ? braced
                    : "<munder>" + braced + toMathML(st.below()) + "</munder>";
            }
            case OVERBRACE -> {
                String braced = "<mover>" + open + base + close + "<mo>&#9182;</mo></mover>";
                yield st.above() == null ? braced
                    : "<mover>" + braced + toMathML(st.above()) + "</mover>";
            }
            case STACKREL, OVERSET -> "<mover>" + open + base + close + toMathML(st.above())
                + "</mover>";
            case UNDERSET -> "<munder>" + open + base + close + toMathML(st.below())
                + "</munder>";
        };
    }

    /** Explicit-spacing width in em (18mu = 1em). */
    private static double spaceEm(Spacing sp) {
        return Math.round(sp.muWidth() / 18.0 * 1000.0) / 1000.0;
    }

    /**
     * XML-escapes text content / attribute values for MathML output. The shared
     * {@link com.lattex.parse.OutputLegality} policy runs FIRST (plan cfd12523):
     * characters outside the XML 1.0 Char production (C0 controls, U+FFFE, U+FFFF)
     * are stripped and an unpaired surrogate fails loud, so the
     * serialized MathML is legal XML 1.0 — a raw NUL can no longer leak (LTX-06).
     * The four-metachar escaping then happens exactly once, here.
     */
    private static String xmlEscape(String raw) {
        String s = com.lattex.parse.OutputLegality.sanitize(raw);
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    /**
     * HTML-attribute-escapes a container attribute value (aria-label / data-lx-*).
     * The shared {@link com.lattex.parse.OutputLegality} policy runs FIRST (plan
     * cfd12523): characters outside the XML 1.0 Char production (C0 controls,
     * U+FFFE, U+FFFF) are stripped and an unpaired surrogate fails loud, so a
     * semantic value stored RAW is made legal+safe at this single
     * boundary. Escapes the same metachar set the parser used to pre-escape
     * ({@code & < > " '}), so clean values stamp byte-identically to before.
     */
    private static String htmlAttrEscape(String raw) {
        String s = com.lattex.parse.OutputLegality.sanitize(raw);
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    /** A plain-language label for a grid: kind, size, then each row's cells. */
    private static String describeMatrix(Matrix m) {
        int rows = m.rows().size();
        int cols = m.columnCount();
        String kind = switch (m.kind()) {
            case CASES -> "cases";
            case ARRAY -> "array";
            case ALIGN -> "aligned equations";
            case GATHER -> "gathered equations";
            case MULTLINE -> "multi-line equation";
            // Explicit residual (drift-guard): a new MatrixKind must fail to compile here
            // rather than silently describe itself as a plain "matrix".
            case MATRIX, SMALL, SUBSTACK, CD -> "matrix";
        };
        StringBuilder sb = new StringBuilder(kind)
            .append(" of ").append(rows).append(" rows and ").append(cols).append(" columns");
        for (int r = 0; r < rows; r++) {
            sb.append("; row ").append(r + 1).append(": ");
            for (int col = 0; col < cols; col++) {
                if (col > 0) {
                    sb.append(", ");
                }
                sb.append(describe(m.rows().get(r).get(col)));
                MathNode.CellSpan span = m.spanAt(r, col);
                if (span != null && span.span() > 1) {
                    // Plan 636d214f: one spanning cell, spoken once; skip what it covers.
                    sb.append(" spanning ").append(span.span()).append(" columns");
                    col += span.span() - 1;
                }
                // Visible @{...} material between columns is spoken where it sits (unless
                // a \multicolumn on this row replaced it).
                MathNode.ColumnSeparator sep = col + 1 < cols ? m.separatorShownAt(r, col + 1) : null;
                String spoken = sep == null ? "" : describe(sep.material());
                if (!spoken.isEmpty()) {
                    sb.append(' ').append(spoken);
                }
            }
            MathNode tag = m.rowTags().get(r);
            if (tag != null) {
                sb.append(", tagged ").append(describe(tag));
            }
        }
        return sb.toString();
    }

    /** A spoken name for an accent/decoration command. */
    private static String accentName(String command) {
        return switch (command) {
            case "hat", "widehat" -> "hat over";
            case "bar" -> "bar over";
            case "vec", "overrightarrow" -> "vector";
            case "overleftarrow" -> "left arrow over";
            // \varprojlim / \varinjlim: "lim" with an arrow UNDER it (plan edbda088).
            case "underleftarrow" -> "left arrow under";
            case "underrightarrow" -> "right arrow under";
            case "underleftrightarrow" -> "left-right arrow under";
            case "overleftrightarrow" -> "left-right arrow over";
            case "dot" -> "dot over";
            case "ddot" -> "double dot over";
            case "tilde", "widetilde" -> "tilde over";
            case "check" -> "check over";
            case "breve" -> "breve over";
            case "acute" -> "acute over";
            case "grave" -> "grave over";
            case "mathring" -> "ring over";
            case "overline" -> "line over";
            case "underline" -> "line under";
            case "overparen" -> "parenthesis over";
            case "underparen" -> "parenthesis under";
            default -> command + " over";
        };
    }

    /** A spoken name for a large-operator code point. */
    private static String operatorName(int codePoint) {
        return switch (codePoint) {
            case 0x2211 -> "the sum";
            case 0x222B -> "the integral";
            case 0x220F -> "the product";
            default -> Character.toString(codePoint);
        };
    }

    /** A spoken name for a delimiter code point. */
    private static String delimiterName(int codePoint) {
        return switch (codePoint) {
            case '(' -> "open paren";
            case ')' -> "close paren";
            case '[' -> "open bracket";
            case ']' -> "close bracket";
            case '{' -> "open brace";
            case '}' -> "close brace";
            case '|' -> "vertical bar";
            default -> Character.toString(codePoint);
        };
    }

    /**
     * The OPTIONAL LatteX fx runtime — vanilla JS, zero dependencies. It reads {@code data-lx-fx-*}
     * attributes on {@code .lx-math} wrappers and animates the {@code \lx} effects. The math renders
     * from this jar WITHOUT it; include this script (with {@link #fxStylesCss()}) only if you want
     * the effects. Bundled as a jar resource so any consumer gets it from the jar it already depends
     * on — no separately-managed asset.
     *
     * @return the {@code lattex-fx.js} runtime source
     */
    public static String fxRuntimeJs() {
        return FxRuntimeHolder.JS;
    }

    /**
     * The fx runtime JS is an immutable bundled resource; read {@code readAllBytes} once,
     * lazily, mirroring {@link FontHolder} — not on every accessor call (plan 725c1488 /
     * LTX-03). The class-init lazy holder is thread-safe and the String is immutable, so
     * the returned value is byte-identical to the per-call read.
     */
    private static final class FxRuntimeHolder {
        static final String JS = bundledResource("/com/lattex/fx/lattex-fx.js");
    }

    /**
     * The OPTIONAL styles for the fx layer — the effect {@code @keyframes} + a couple of effect
     * classes. Pair with {@link #fxRuntimeJs()}. Optional: the math needs neither.
     *
     * @return the {@code lattex-fx.css} source
     */
    public static String fxStylesCss() {
        return FxStylesHolder.CSS;
    }

    /** The fx styles CSS — same immutable-resource lazy-holder pattern as {@link FxRuntimeHolder}. */
    private static final class FxStylesHolder {
        static final String CSS = bundledResource("/com/lattex/fx/lattex-fx.css");
    }

    private static String bundledResource(String path) {
        try (java.io.InputStream in = LatteX.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("bundled LatteX resource missing: " + path);
            }
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException("failed to read bundled resource " + path, e);
        }
    }
}
