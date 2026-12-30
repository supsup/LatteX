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


### confluence/negative-after-a-compound-operand

- **`substitute` keeps the product before a negative value** (plan 9feedb16). With `x=-3`,
  `\sqrt{2}x`, `\frac{1}{2}x`, `\left(a\right)x`, `\boxed{a}x` and `a^2x` were shown as
  `\sqrt{2}-3` and so on: a subtraction, where the formula multiplies. They now show
  `\sqrt{2} \cdot -3`, as `ax` already did, also when a part is coloured, after a closing
  `\bigr)`, and across `\,`, `\:` or an empty group (`a\,x`, `a{}x`). Scripted letters are
  read as factors like the plain ones: `d^2x` and `f^{-1}x` get the dot that `dx` and `fx`
  already had, and so does `|a|^2x`. `1/x` and
  `G\backslash x` lose a wrong dot: `1/-3`. Positive values and `unfold` are unchanged.
- Limits. A plain bar or a colon directly before the variable still gets a dot, as before
  (`|x|`, `f:x`; not `\left|x\right|`, `\lvert x\rvert` or `f\colon x`). Where the formula
  does not show whether a product is meant, no dot is added, as before: after upright text
  (`\mathrm{e}x`, `\text{2}x`), a plain `\big|a\big|`, `\mathrlap{a}`, an empty base with a
  script (`a{}^2x`), a bar with only a subscript (`|a|_2x`), and a script on a sign such as
  `\nabla^2x`; nor inside a group that starts with a space (`a{\,x}`). Only `\,` and `\:`
  are looked through: a space from `\;` on, or two narrow ones, can separate two formulas
  (`a=1\;x>0`), so `\sqrt{2}\;x` still shows `\sqrt{2}\;-3`.
