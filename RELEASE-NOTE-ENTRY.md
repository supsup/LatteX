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

- MathML text keeps its edge spaces and its font (audit cb3b4518 F8). A leading or
  trailing space of a text run (`x\text{ if }y`) sat at the edge of its `<mtext>`, where
  MathML trims it, so the MathML read "xify"; each such space is now written as U+00A0
  NO-BREAK SPACE. Interior spaces are unchanged. `\textbf`, `\textit` and `\texttt` now
  put `mathvariant="bold"`, `"italic"` and `"monospace"` on their `<mtext>`; roman text
  (`\text`, `\textrm`, `\textnormal`, `\mathrm`, `\hbox`) adds no attribute. Two limits:
  only U+0020 is mapped, so a tab or line break at the edge of a text run is still
  trimmed; and `\mathrm{ d}` now shows its edge space in MathML, as the SVG already did
  (TeX's math-mode `\mathrm` drops it; keeping it is an existing LatteX choice).
- MathML for a named operator that takes limits, with scripts (`\lim`, `\max`, `\min`,
  `\sup`, `\inf`, `\det`, `\gcd`, `\Pr`, `\liminf`, `\limsup`, `\injlim`, `\projlim` and
  `\operatorname*{...}`), is now `<munder>`, `<mover>` or `<munderover>` with the
  operator written `<mo movablelimits="true">`, instead of `<msub>`, `<msup>` or
  `<msubsup>` (audit cb3b4518 F4). A MathML renderer then stacks the limits in display
  style and sets them beside in inline and script style. As with `\sum`, the `<math>`
  root carries no `display="block"`, so a host that wants display-style stacking sets it,
  and a `\displaystyle` or `\textstyle` inside the formula is not yet carried into
  MathML, so there the SVG and the MathML can differ. Not yet covered: `\varliminf`,
  `\varlimsup`, `\varinjlim`, `\varprojlim` and `\mathop{...}` with scripts still emit
  `<msub>`/`<msup>`. Names that take no limits (`\sin`, `\log`, `\operatorname{...}`)
  keep `<msub>`/`<msup>` and their `<mo>` token.
- `\arg`, `\deg`, `\dim`, `\hom` and `\ker` no longer take limits, matching plain TeX,
  which defines each with `\nolimits` (audit cb3b4518 F4, table half). In MathML their
  scripts stay `<msub>`/`<msup>`; in display-style SVG, `\dim_K V` now sets K beside
  "dim" instead of stacking it under. SVG output is otherwise unchanged.
- The MathML output work budget prices the new `mathvariant` attribute exactly, so a
  styled text run is no longer under-counted. Rendering is unchanged.
