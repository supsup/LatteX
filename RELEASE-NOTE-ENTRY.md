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
