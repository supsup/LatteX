# RELEASE-NOTE-ENTRY.md

Entries queued for the next `RELEASE_NOTES.md` fold; newest last; folded on
release. Each landed branch appends its entry here instead of editing
`RELEASE_NOTES.md` in place, so the fold into the **Unreleased** section is a
single release-time act rather than a per-branch merge hazard. The entries
below are kept verbatim as their branches wrote them.

---

### fixpoint/version-0.15.0-snapshot

- main declares 0.15.0-SNAPSHOT after the 0.14.0 release cut (standing ruling lattex 1089, plan 38cf48e4): between releases main is a moving target and no consumer may pin it (plan d31271ae). No behaviour change.


### confluence/lattex-mathml-a1

- MathML text keeps its edge spaces and marks its font (audit cb3b4518 F8). A leading or
  trailing space of a text run (`x\text{ if }y`) sat at the edge of its `<mtext>`, where
  MathML trims it, so the MathML read "xify"; each such space is now written as U+00A0
  NO-BREAK SPACE. Interior spaces are unchanged. `\textbf`, `\textit` and `\texttt` now
  put `mathvariant="bold"`, `"italic"` and `"monospace"` on their `<mtext>`; roman text
  (`\text`, `\textrm`, `\textnormal`, `\mathrm`, `\hbox`) adds no attribute. The font
  marking is MathML 3 markup and its rendering depends on the renderer: MathML 3
  renderers such as MathJax apply it, while MathML Core defines `mathvariant` only for
  cancelling the automatic italic of `<mi>`, so a Core renderer (native browser MathML)
  may show such text in the regular font. Two limits:
  only U+0020 is mapped, so a tab or line break at the edge of a text run is still
  trimmed; and `\mathrm{ d}` now shows its edge space in MathML, as the SVG already did
  (TeX's math-mode `\mathrm` drops it; keeping it is an existing LatteX choice).
- `\arg`, `\deg`, `\dim`, `\hom` and `\ker` no longer take limits, matching plain TeX,
  which defines each with `\nolimits` (audit cb3b4518 F4, table half). In display-style
  SVG, `\dim_K V` now sets K beside "dim" instead of stacking it under; the symbol
  index's five cells for these names change accordingly. MathML is unchanged for them
  (`<msub>`/`<msup>`, as before). SVG output is otherwise unchanged. The MathML half of
  F4 (limits as `<munder>`/`<mover>` for names that take them) is held for its own
  slice, which must also carry `\displaystyle`/`\textstyle` into MathML.
- The MathML output work budget prices the new `mathvariant` attribute exactly, so a
  styled text run is no longer under-counted. Rendering is unchanged.


### confluence/lattex-mathml-a2

- MathML for a named operator that takes limits, with scripts (`\lim`, `\max`, `\min`,
  `\sup`, `\inf`, `\det`, `\gcd`, `\Pr`, `\liminf`, `\limsup`, `\injlim`, `\projlim` and
  `\operatorname*{...}`), is now `<munder>`, `<mover>` or `<munderover>` with the
  operator written `<mo movablelimits="true">`, instead of `<msub>`, `<msup>` or
  `<msubsup>` (audit cb3b4518 F4, MathML half). A MathML renderer then stacks the limits
  in display style and sets them beside in inline and script style. As with `\sum`, the
  `<math>` root carries no `display="block"`, so a host that wants display-style stacking
  sets it. Two guards keep the new form from changing how an operator is drawn. First, a
  limit that is a single operator (`\lim_{\longrightarrow}`, `\lim'`) is written
  `<mo stretchy="false">`, and its `<munder>`, `<mover>` or `<munderover>` gets
  `accentunder="false"` or `accent="false"` for that limit, so it neither stretches to the
  width of the name nor is drawn as a full-size accent; a limit that is any other operator
  construction (`\lim_{\xrightarrow{n}}`, `\lim_{\to_1}`, `\lim_{\big\downarrow}`) keeps
  the `<msub>`, `<msup>` or `<msubsup>` form it had before. Second, a name of a single
  character (`\operatorname*{x}`) is written with `stretchy="false"`, so it does not
  stretch over its limits. Ordinary limits (`\lim_{x\to 0}`, `\max_i`) get no new
  attribute. A limit form that is itself the base of an accent or a stack
  (`\overline{\lim_n}`, `\hat{\sup_k}`, `\underset{X}{\lim_n}`, `\underbrace{\lim_n}_{X}`)
  is written inside `<mrow>...<mi/></mrow>`, so that outside display style a renderer
  keeps the mark over or under it instead of moving it to a script position; the accepted
  cost is that the operator's own spacing now sits under the mark, so in display style a
  bar overhangs the stacked limit by that spacing on each side where it used to fit. A
  large operator as such a base (`\overline{\sum_n}`) is not covered yet: its mark still
  moves outside display style (plan 199402bc). Also not yet covered:
  `\varliminf`, `\varlimsup`, `\varinjlim`, `\varprojlim` and
  `\mathop{...}` with scripts still emit `<msub>`/`<msup>`. Names that take no limits
  (`\sin`, `\log`, `\operatorname{...}`) keep `<msub>`/`<msup>` and their `<mo>` token.
- An explicit math style now reaches MathML (audit cb3b4518 F4; needs-fix 1795).
  `\displaystyle`, `\textstyle`, `\scriptstyle` and `\scriptscriptstyle` are written as
  `<mstyle displaystyle=".." scriptlevel="n">` around what they restyle (true and 0, false
  and 0, false and 1, false and 2: the MathML Core pairs), and so are `\genfrac` with style
  2 or 3 and the style argument of `\mathllap`, `\mathrlap` and `\mathclap`; before, MathML
  dropped them. So `\textstyle\lim_n x` sets n beside "lim" in a display host, as the SVG
  does, and a formula wrapped in `{\displaystyle ...}`, the form Wikipedia and MathJax
  export, now asks for display style even in an inline host, as the SVG already draws it.
  `\lx[style.mathstyle=text]`, `script` and `scriptscript` write the same `<mstyle>` around
  the formula; `display`, which is also the default, adds nothing. Not yet carried into
  MathML: the fixed fraction styles (`\dfrac`, `\tfrac`, `\cfrac`, `\dbinom`, `\tbinom`,
  `\genfrac` style 0 or 1), the script style of `smallmatrix` and `\substack`, and the
  display style of `align`-family cells.
- The MathML output work budget prices the new markup exactly: a style switch is charged
  its `<mstyle>` tags (53 characters for `\displaystyle`, 54 for the others) instead of
  nothing, and an `\lx` wrapper with a non-display math style is charged the same 54. The
  limit forms fit inside the allowance a scripted node already had. SVG output and the SVG
  budget are unchanged.


### confluence/lattex-prime-followups

- **A brace keeps the script on its far side** (plan 50ca222a, item 3). `\underbrace{x}^{a}` and
  `\overbrace{x}_{b}` were accepted, and the script was then missing from the drawing, the
  accessible description and the MathML. It is now drawn above the base of an underbrace, or
  below the base of an overbrace, as TeX sets it, and both texts name it. A brace with no
  script, or with only its usual label, is unchanged.


### confluence/lattex-mathml-a3

- **MathML: ordinary symbols get the right token element** (audit cb3b4518 F9(b), slice A3).
  An ordinary symbol that is not a letter or an ASCII digit was always written `<mo>`, so a
  MathML renderer spaced and stretched it as an operator: `\infty` and `\emptyset` got 5/18 em
  on each side, a decimal point and `\%` got operator spacing, the bars of `|x|` typed bare
  could stretch, and a `\_` under a sum stretched to the width of the other limit. For a fixed,
  reviewed list of 82 characters the MathML is now:
  - `<mi>` for 33 symbols the MathML Core operator dictionary does not know: `\infty`,
    `\emptyset`, `\wp`, `\top`, `\bot`, `\triangle`, `\square`, the card suits, `\flat`,
    `\natural`, `\sharp`, `\mho`, `\vdots`, `\ddots`, `#`, `$` and the rest of that list, and
    the italic and bold `\nabla` and `\partial`;
  - `<mn>` for the digits of `\mathbb`, `\mathbf`, `\mathsf` and `\mathtt` (and `\bf`, `\sf`,
    `\tt`, `\mathds`, `\boldsymbol`, `\bm`);
  - `<mo lspace="0" rspace="0">` for `\partial`, `\surd`, `%`, `.`, `?` and `@`;
  - `<mo stretchy="false">` for `\|`, `\Vert` and `\_`;
  - `<mo lspace="0" rspace="0" stretchy="false">` for `\vert` and a bare `|`.
  Under a limit-taking name, an `<mi>` or `<mn>` limit is now a plain script: `\lim_\infty`
  no longer writes `accentunder="false"` and `stretchy="false"` for it. The same rule reaches
  an expression as a whole: in `\lim_{\infty_1}^{\perp}` the lower limit is no longer taken for
  an operator, so `<munderover>` is written and no longer `<msubsup>`. Like every limit form of a
  named operator it carries `movablelimits="true"`: the limits stand under and over the name
  in display style only, and beside it in text style, as before.
  A symbol inside a forced class (`\mathrel`, `\mathbin`, `\mathord` and so on) gets the element
  of the symbol: the wrapper writes nothing in MathML. So a forced relation can lose spacing
  that the operator element had given it by accident: the `\infty` in `x\mathrel{\infty}y` had
  5/18 em on each side and has none now, and `\partial` had 3/18 em on its left.
  These atoms keep the element they had: letters, ASCII digits, every relation, binary
  operator, fence and large operator (`\perp`, `\lvert`, `\left|`, `\mid`), the colon, seventeen
  symbols the dictionary already gives zero spacing (`\forall`, `\exists`, `\nabla`, `\neg`,
  `\angle`, `\prime`, `!`, `/` and others), and every character outside the list, pasted digits
  of other scripts included. SVG output and the accessible description are unchanged.
- The MathML output work budget prices the new attributes exactly, on the symbol that
  carries them (17, 22 or 39 characters), so a formula made of such symbols is not
  under-counted. One effect near the limit: a double bar or a low line as the only limit of a
  limit-taking name is priced 17 higher although its MathML did not change, so a formula with
  thousands of them is refused a little earlier (5,987 of `\limsup_{\_}` in a row fit, before
  6,308).


### fixpoint/batch-error-control-chars

- **A batch error record can no longer end itself early.** `--batch` separates its output records
  with a NUL. An error message repeats the character after a backslash, so an input holding a
  backslash and a NUL put a NUL inside the message: one input became two records and every later
  record was out of step. Control characters in an error record are now written as `\uXXXX`
  (line feed and tab stay as they are). Rendered SVG records do not change.

### confluence/negative-after-a-compound-operand

- **`substitute` keeps the product before a negative value** (plan 9feedb16). With `x=-3`,
  `\sqrt{2}x` was shown as `\sqrt{2}-3`, a subtraction; it now shows `\sqrt{2} \cdot -3`, as
  `ax` already did. The same holds, coloured or not, after `\sqrt{a+b}`, `\frac{1}{2}`,
  `\frac{a}{b+1}`, `\left(a+b\right)`, `\boxed{a}`, `a^2` and `a_1`: roots, fractions,
  `\left(…\right)` and scripts built from plain letters and digits. Not plain in this
  sense are `d`, `D`, `\delta`, `\Delta`, `\nabla`, `\partial`, `\Sigma`, `\Pi`, letters in
  a bold, calligraphic or double-struck style or under `\rm` (`{\rm sin}^2`), `\hbar`, an
  exponent of several letters and nothing else (`n^{th}`, `e^{at}`), and an exponent that
  begins with a sign or with `\left(` (`f^{-1}`, `f^{\left(n\right)}`), coloured or not,
  also in a root or a parenthesis. Everything else is as before. Known remainder: `\frac{d}{d+1}x` is a
  real product and still loses it, as before.

### lattice/lattex-batch-delimiter

- **The CLI now requires `--batch` with `-0` or `--null`.** Previously it silently
  ignored the delimiter flag outside batch mode. Specifying it for a single
  expression now exits with status 2 before reading stdin or writing a file.
  The `printf` examples in `--help` preserve LaTeX backslashes and show both
  newline and NUL input.

### marlow/lattex-literal-stdin

- The stdin synopsis, guides and `lattex-shot` example now pass LaTeX to a
  fixed `printf` format. This preserves the backslash in `\frac` on shells
  where `echo` would turn `\f` into a form feed.
