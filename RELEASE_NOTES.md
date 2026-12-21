# LatteX — Release Notes

LatteX turns LaTeX math into clean, self-contained **SVG** — pure Java, zero dependencies, safe to drop straight into a web page. New to it? See **[QUICKSTART.md](QUICKSTART.md)** to get going and **[SLOWSTART.md](SLOWSTART.md)** for use-case walkthroughs.

---

## Unreleased

- The CLI now requires `--batch` with `-0` or `--null`. A missing `--batch`
  exits with status 2 before reading stdin or writing a file. Previously the
  CLI silently ignored the delimiter flag. The help examples now preserve
  LaTeX backslashes when piping expressions through `printf`.

---

## 0.14.0 — 2026-11-26

**The third tagged release**, cut so Stafficy can vendor the fixes the crew's census of the
showcase pages found on 2026-11-25 (Stafficy plan `ce77dc4f`). `build.gradle.kts` declares
the bare `0.14.0`; the annotated tag `lattex-0.14.0` names the landed tree, placed by
`ai land --release-tag` on the composed commit, gated there, and pushed with main in one
atomic push; main then returns to `0.15.0-SNAPSHOT`. Consumers pin only a tagged release.

**Provenance.** Built from `43f9a25` on the release branch `fixpoint/release-0.14.0`
(`LATTEX_REQUIRE_BROWSER=1 ./gradlew clean build --continue`, browser pins required):
`sha256(lattex-0.14.0.jar)` = `cb38533327b62e536dac2fba06ce5409dc7717a285346a89818ea9a6159538a0`; manifest `Implementation-Version: 0.14.0`,
`Implementation-SCM-Revision: 43f9a257eabc0b41d6bf0064c4bda5f0c01ef941`. The LAND tag `lattex-0.14.0` is the source of the
vendored jar, rebuilt then; the tag's commit and that rebuild's digest supersede the
branch figures above. That build ran 1,354 tests (1,335 core, 19 real-browser pins); the two
tag-derived guards (`VersionIdentityGuardTest`, `ReleaseDocVersionPinTest`) are red on the
untagged branch by design and go green once `lattex-0.14.0` points at the landed tip.

**What changed since 0.13.0**, folded from the Unreleased section (two entries) and the seven
entries queued in `RELEASE-NOTE-ENTRY.md` (base: `git log lattex-0.13.0..162c562b`, 76 commits,
21 merges). Most of it is hardening: render work and parse work are bounded before they
allocate, a deep input gets a typed refusal instead of a stack overflow, a character the font
lacks is never drawn as a silent box, a pasted symbol has one class in every run, and no
U+FFFE or U+FFFF reaches MathML or SVG. Coverage grows where a LaTeX author typed a command
for a character LatteX already draws (text accents and symbols; the command index grows from
692 to 696), accessibility labels read numbers as numbers, and lightning and storm take two
bounded knobs.

**Also landed since 0.13.0, without a separate entry** (grouped by area; short shas):

- *Docs.* The README names the minimum JDK builds patched for CVE-2026-114938, for each
  supported line (`41b5330`).
- *Process.* `REVIEW.md`: this repository's failure modes and recurring defect classes, each
  backed by a real fix commit, and the evidence a review asks for (`a16e76e`, `8101a9b`,
  `57242c7`).

### Parsing and LaTeX coverage

#### Commands for characters LatteX already draws are no longer refused

- Commands a LaTeX author types for characters LatteX already draws are no longer
  refused (plan 2d5a59ad, found by the crew's census of the showcase pages, 2026-11-25).
  Inside `\text` and its family: the accents spelled as control words, double acute,
  caron, breve and cedilla (`\H{o}` is ő, `\v{C}` is Č, `\v\j` as `\v{\j}`), each
  composing to its precomposed character from the Unicode canonical compositions (57
  pairs; the fourteen carons STIX Two Math does not draw are refused, the message saying
  it is the font); and fifteen text symbols, `\ss \o \O \ae \AE \oe \OE \aa \AA \l
  \L \dag \ddag \copyright \pounds`, with the spaces after a control word skipped as
  TeX does (`Gro\ss e` is "Große"). A text word the user has defined as a macro is not
  decoded: it stays refused, as before. `\S` and `\P` are deliberately NOT added (they
  are among the commonest user macros; the raw characters draw).
- Two changes to the OLD five accents too: a bare `\j` is now a base, as `\i` was
  (`\^\j` is ĵ; refused on main), and a refusal now says which reason holds (the font
  lacks the precomposed character, naming it, or Unicode has none). **Behaviour change:**
  when the user has defined `\i` or `\j` as a macro, an accent on it inside `\text` is
  refused instead of silently taking the dotless letter (main took the built-in for `\i`).
  Spaces and an end of line after a text control word are skipped, as TeX skips them.
- In math: `\blacktriangleright` and `\blacktriangleleft` (U+25B8 and U+25C2, relations,
  the filled partners of `\triangleright` and `\triangleleft`). Checked at the source
  (Lattice): amssymb declares both `\mathrel`, with the same ink bounds in msam10.afm as
  their unfilled `\vartriangle` partners, and the bundled small glyphs match
  `\vartriangle`'s size; unicode-math instead maps them to the large U+25B6/U+25C0 as
  ordinary symbols, and LatteX follows amssymb. A raw ▸ or ◂ deliberately takes the same
  relation spacing (see below);
  and `\lgroup` and `\rgroup` (U+27EE and U+27EF) at their natural size. They cannot be
  stretched: `\left`, `\right` and the `\big` family refuse them, because the bundled
  font has no larger sizes of them.
- **Newly reserved built-in names:** `\lgroup`, `\rgroup`, `\blacktriangleright`,
  `\blacktriangleleft` (a user `\newcommand` of these is now refused as a built-in).
- **Spacing change on raw characters:** a raw U+25B8 or U+25C2 is now a relation and a
  raw U+27EE / U+27EF an opening / closing bracket, because a raw character takes its
  class from the symbol table (`a ▸ b` is spaced as a relation; in `⟮ - x ⟯` the minus is
  now unary). The command index grows from 692 to 696.

#### Nesting limit lowered to 80; a deep input gets a typed refusal

(Plan 28201def.) On a small thread stack, a deeply nested input such as `\hat` or `\pmod` repeated hundreds of
times used to exhaust the stack before the old 512-level limit was reached, so callers got a raw
`StackOverflowError` instead of a `MathSyntaxException`. Main went red on GitHub Actions this way.
The limit is now 80 nested levels: N repeated single-token commands followed by one atom is
accepted up to N = 79, and refused at N = 80. The parser's entry points also turn a residual
`StackOverflowError` into a `MathSyntaxException` whose message contains "nesting too deep" (its
wording differs from the limit's own refusal), so an input under the limit can still be refused on
an unusually small or already-deep caller stack. Building that refusal needs a little stack too:
a caller with almost none left can still see the raw `Error`. Only `StackOverflowError` is
caught. An input under the limit can also be refused by the output work budgets above.
**Compatibility:** an input nested 81 to 512 levels deep that parsed before is now refused.

### Layout, glyphs and classes

#### No character is drawn as the missing-glyph box in silence

- No character is drawn as the missing-glyph box in silence any more (plan 14579fe4,
  rulings stafficy/35638 and 35665; found by the crew's census of the showcase pages,
  2026-11-25, where x with subscript i, j, u or v drew boxes with exit 0). Unicode's
  superscript and subscript characters (163, every one-character `<super>`/`<sub>`
  decomposition in U+00A0-U+2DFF) are read in math: a cluster of them that holds a
  character the font lacks, but whose base it draws (103 of them), becomes real scripts
  of the base letters, its superscripts as one and its subscripts as one on the same base
  (`xᵢⱼ` is `x_{ij}`, `x²ᵢ` is `x^{2}_{i}`; a script digit in such a cluster moves with
  it). A character in such a cluster whose base the font lacks too (10 of them) stays as
  typed, so its box names what the author typed. A cluster the font draws whole (`x²`)
  renders exactly as before.
- **The rewrite only improves:** any input main renders, this renders. Where a cluster
  cannot attach as scripts (the nucleus already has a script of that kind, a typed script
  of that kind follows it, or it stands where an argument is read: `x_1ᵢ`, `xᵢ_j`,
  `A^{-1}ᵀ`, `x^ᵢ`, `\frac1ᵢ`), or has nothing before it, it is its own nucleus, an empty
  base carrying its scripts, as its raw character was one atom on main; where an argument
  is read it takes ONE character, as one raw character was one argument (`\frac²ᵢ` is
  still a fraction of the two); and a cluster directly followed by a typed `^`, `_` or
  prime (`\frac12ᵀ_j^3`, `xᵢ^2`) is its own nucleus and takes them, as the raw character
  did, decided by one token of lookahead before any script argument is parsed, so parse
  work stays linear. Pinned over a corpus: 47 templates times three cluster shapes times all 163
  characters, against a model of main; a wider replay of 18,048 contexts finds no input
  main renders that this refuses.
- **Where a box is still drawn**, the SVG's aria-label ends with
  ` (missing glyph: U+XXXX)` (the reserved substring is `LatteX.MISSING_GLYPH_MARK`, on
  the exported API); the CLI warns on stderr (`lattex: warning: no glyph for U+XXXX`),
  still writes the SVG and **still exits 0**, because hosts read a nonzero exit as "leave
  the source in place"; and `RenderOptions.withStrictGlyphs(true)` / `--strict-glyphs`
  make it a failure (exit 1). Plan a1866884's lenient default stands. Not covered:
  `renderFragment`, which returns markup without an aria-label (a host that needs the
  check uses `renderWithDiagnostics`), and the opt-in rendered error card, which draws its
  own message.
- **Existing clean renders are unchanged, with two exceptions by design:** author text
  that spells the mark (`\text{... (missing glyph: ...}` or an `a11y.label`) gets a
  zero-width space U+200B after "glyph", applied after the text is normalised so a
  stripped control character cannot rejoin it; and a label whose base is empty no longer
  starts with a space (three corpus labels: `{}^3/_7`, `\prescript{14}{6}`,
  `\prescript{a}{b}`; the two whole-corpus hashes are re-pinned with that measured as
  their sole cause; stripped of labels all 187 renders are byte-identical).
- **New exported API:** `RenderOptions.withStrictGlyphs(boolean)`,
  `RenderOptions.strictGlyphs()`, the 8-argument `RenderOptions` constructor (the
  7-argument one is kept), and `LatteX.MISSING_GLYPH_MARK`.

#### A pasted ⊥, △ or ▽ has one class in every run

- A pasted ⊥, △ or ▽ now has one class in every run (plan a9dde3b4; found by Fixpoint's and
  Lattice's readers, stafficy/35720 and 35723). Two spellings of different classes share
  each of these code points, and the class of the pasted character was whichever the symbol
  table's per-JVM iteration order met first, so 'a ⊥ b' gave two different SVGs from one
  jar (16 fresh JVMs on main: widths 72.36 and 94.5822, 8 each). The pasted characters now
  take Unicode's own math class (MathClass-15.txt: U+22A5 relation, U+25B3 and U+25BD
  binary), so a raw ⊥ spaces as `\perp`, a raw △ as `\bigtriangleup`, a raw ▽ as
  `\bigtriangledown`; every named command keeps its own class (`\bot`, `\triangle` and
  `\triangledown` stay ordinary). The rule stays the one on main: a pasted character takes
  the class of the command that names it, and Unicode's file is only the tie-breaker where
  several commands name one code point with different classes (so the small black
  triangles ▸ ◂, one command each, stay relations, though MathClass-15 says binary). The
  symbol table now refuses to build if a future pair of spellings disagrees with no sourced
  choice, or if a choice goes stale (its spellings agree, or none remains).

### Resource limits

#### Render work is bounded before glyph and MathML allocation

Repeated text macros and array separators now consume a fresh per-render materialized-work
budget before glyph lists or MathML strings are built. Excessive work produces a typed resource
cap instead of waiting for the final SVG-size check. The conservative budget also bounds traversal,
XML escaping and ancestor copying; admitted output bytes are unchanged.

Raw literal text work is also charged before decoding, on a shared parse-local
allowance, so decoded macro splices cannot allocate all their expanded strings before
the render budget runs. Each level charges its own literal segments; nested math and
text charge theirs without being billed again by their parents. MathML estimates use
actual atom markup and separate table wrappers, avoiding the former premature flat-formula cap.
The fragment API keeps its existing fail-soft MathML contract and SVG-size limit.

The parser separately bounds cumulative expanded-token work at 100,000 non-EOF
tokens per public parse, before each parser builds its AST. Internal text-math
re-parses share this counter; reentrant public calls have fresh counters. This
conservative parser-work policy is separate from the 100,000 literal UTF-16-unit
allowance: deeply bracketed or repeatedly re-parsed text math may be refused before
its final output would exceed a limit. A known typed refusal is 2,000 text-macro
calls with 32 singleton brace groups around one math atom: 132,000 cumulative
tokens, although the final tree would contain only 2,000 atoms. Pure-math text
macro amplification now has a distinct parsed-token output-work refusal before
render preflight.

Layout additionally charges every generated glyph/rule and its copies against
render-local construction limits. Dashed-rule geometry is checked before its
producer loop, and repeated table-separator stamps share one cumulative allowance.
This closes geometry amplification that text and AST counts alone cannot measure.

### Accessibility and output legality

#### Accessibility labels read numbers as numbers

- Accessibility labels read numbers as numbers (plan fd362dd3; repros from the crew's
  showcase pages, 2026-11-25; reviews by Lattice and Fixpoint). A run of digits of one
  numbering system, a digit-only group `{23}` included, with a decimal point or a braced
  group separator `{,}` between digits, or a point before them, is one word
  (`e^{\pi\sqrt{163}}` ends "the square root of 163"; `\frac{4{,}372}{E}` reads "4,372";
  `.5` reads ".5"). A bare or `\mathpunct` comma stays a separator, as it is drawn (f(1, 2)),
  and a thin space separates (`1\,000` reads "1 000"). TeX puts a script on the LAST digit,
  so `10^{-3}` reads "10 to the power of - 3" and `12^2` "12 squared"; a combining mark
  after a number sits over its last digit only, as `0.1\bar{6}` draws ("0.1 bar over 6").
- The font's own script characters read as the scripts they are, each read as its command
  form reads: x² is "x squared" as `x^{2}` is, x²₃ and x₃² both "x sub 3 to the power of 2"
  as `x^2_3` is, x⁻¹ "x to the power of - 1" as `x^{-1}` is. Only characters the font draws:
  one drawn as the missing-glyph box is read as itself. With no base in front (at the start,
  or after an operator: ²³⁵U) a run is read whole ("superscript 235 U"). The ordinals ª and º
  are letters, not scripts ("1 º").
- A combining mark after a base reads as its accent command (x with U+0304 is "bar over x",
  as `\bar{x}` is), and lands where it is drawn: after a superscript it is over the script
  (x, superscript two, bar reads "x to the power of bar over 2"). Any mix of marks and
  scripts is read in linear work.
- Labels only: no geometry changes (stripped of labels, every corpus render is
  byte-identical). Five of the 187 corpus labels change, all digit runs; the two
  whole-corpus hash pins are re-pinned with that measured as their sole cause, and the
  tracked example pages gallery, sum and the symbol index are regenerated. Because a label can grow or shrink, an input near the 2,000,000-character output cap can
  move across it (measured by Fixpoint: x followed by combining marks renders on main up to
  17,233 marks and here up to 16,252; a run of sevens renders here up to 10,252 and on main
  up to 10,200; within about 5 percent of the cap).

#### U+FFFE and U+FFFF no longer reach MathML or SVG

The shared output-legality policy checked only C0 controls and surrogates, so U+FFFE and
U+FFFF, the two BMP noncharacters the XML `Char` production excludes, passed straight into
MathML text and the SVG `aria-label`, and an XML 1.0 parser rejected the document.
`OutputLegality` now expresses the whole XML 1.0 `Char` production once, as
`isXmlChar(int)`; the boundaries already call that shared policy, so they pick it up
without being edited one by one.

- **The two noncharacters are stripped**, exactly as an illegal C0 control already was, at
  every boundary that runs the shared policy: MathML, the SVG `aria-label`, and the
  styled-HTML `aria-label` and `data.*` values. A lone surrogate still fails loud rather than
  being stripped, and the other 32 BMP noncharacters (U+FDD0 to U+FDEF), legal XML characters,
  are kept.
- **Legal characters at the edges are unchanged**: U+D7FF, U+E000, U+FFFD, and astral code
  points up to U+10FFFF (as valid surrogate pairs) are preserved verbatim.
- **The interactive endpoint validator uses the same predicate.** Its `aria-label` check
  carried a private C0-only copy of the rule; it now refuses any label outside the `Char`
  production through `OutputLegality.isXmlLegal`.

### Effects (`fx`)

#### Lightning and storm take `fx.bolts` and `fx.intensity`

- Lightning and storm accept `fx.bolts` (ASCII integer `1..8`, omitted default `2`
  per source) and `fx.intensity` (ASCII integer percent `0..300`, omitted default
  `100`). Invalid authored values fail at parse time. Intensity `0` keeps the
  equation visible while disabling those effects; changing a zero-initialized
  wrapper to a positive intensity and calling `LatteXFx.play(element)` plays it.
  Knobs change wrapper attributes, never the inner SVG; omitting both keeps the
  existing output. The gallery adds tuned lightning and disabled/late-enabled
  storm specimens. Hosts that sanitize wrappers must explicitly allow the two
  bounded attributes; this does not establish Stafficy `/docs` adoption.
- Regenerated committed examples with the current renderer and runtime, including
  showcase and gallery specimen pages that had become stale on main. Their
  refreshed layout is independent of the lightning and storm knobs.

### Version identity

#### Main declared 0.14.0-SNAPSHOT between the releases

- main declares 0.14.0-SNAPSHOT after the 0.13.0 release cut (Charles, 2026-11-03): between releases main is a moving target and no consumer may pin it (plan 38cf48e4, ruling lattex 1089). No behaviour change.

---

## 0.13.0 — 2026-10-26

**The second tagged release**, and the first cut under the version-identity guard that
0.12.0 promised: `build.gradle.kts` declares the bare `0.13.0`, the annotated tag
`lattex-0.13.0` names the landed tree, and between cuts main declares `<next>-SNAPSHOT`.
Consumers pin only a tagged release.

**Provenance.** Built from `fa6bbbd` on the release branch `fixpoint/release-0.13.0`
(`./gradlew clean build`, browser pins required):
`sha256(lattex-0.13.0.jar)` = `be63b4c71d8a44816790c73f1eb2d64cff861a51730272cd5d1c5d055a943ceb`; manifest `Implementation-Version: 0.13.0`,
`Implementation-SCM-Revision: fa6bbbddad190bbc6459eeda360b35c3fba12ddd`. The LAND tag `lattex-0.13.0` is the source of the
vendored jar, rebuilt then; the tag's commit and that rebuild's digest supersede the
branch figures above. That build ran 1,193 tests (1,176 core, 17 real-browser pins); the two
tag-derived guards (`VersionIdentityGuardTest`, `ReleaseDocVersionPinTest`) are red on the
untagged branch by design and go green once `lattex-0.13.0` points at the landed tip.

**What changed since 0.12.0**, folded from the Unreleased section and the twelve entries
queued in `RELEASE-NOTE-ENTRY.md` (base: `git log lattex-0.12.0..3718dc4`, 159 commits,
41 merges). The biggest single change is visible in every formula: math letters are now
math italic and `-` is the minus sign, as TeX sets them. The rest is mostly coverage of
standard LaTeX measured on a research-preprint corpus: by the last measurement in this
set, 105,270 of 137,880 display formulas render and 170 candidate LatteX gaps remain,
against 4,594 gaps when the first entry in this set was measured on an earlier snapshot
of the same corpus. Every public render entry now parses inside the containment
boundary, `tryRenderMath` gained a `RenderOptions` overload, the MathML audit fixed four
disagreements with the SVG, and `fx.substitute` joins `unfold`.
`examples/symbol-index.html` grew from 609 to 692 commands over the set.

**Also landed since 0.12.0, without a separate entry** (grouped by area; short shas):

- *Build, release and CI.* `VersionIdentityGuardTest`: a bare release version must be
  backed by a tag on HEAD, and main returns to `<next>-SNAPSHOT` between cuts (`1a0a57a`).
  CI fetches tags, with both `fetch-depth: 0` and `fetch-tags: true`, so the two
  tag-derived guards can see them (`90c0bf4`, `7236ff6`, `d75e534`). The jar manifest
  carries `Implementation-SCM-Revision` from HEAD, or `LATTEX_SOURCE_REVISION` when it
  matches HEAD, and `jar` fails closed rather than stamping an unknown; the Docker smoke
  test asserts it (`9fbe092`, `429ad97`, `1754cbd`). The corpus ratchet now fails on growth
  as well as shrinkage, so the README figure cannot understate coverage (`609fb4d`).
  Accent MathML is asserted per accent, not by shape, and `\overline`/`\underline` no
  longer throw a raw `IllegalArgumentException` out of `toMathML` (`85751bf`, `1b23838`,
  `8a73dc0`). The row-boundary refusal message for `\\` and `\cr` is pinned (`c674279`).
- *Layout.* Explicit kerns and glue are transparent to inter-atom spacing, as in TeX's
  `mlist_to_hlist`: `a\!-\!a` keeps the Bin's spacing instead of collapsing the dash onto
  its neighbours; `\pmod` sets `mod` as Ord, as amsmath does (`7a8d396`, `76dd660`).
- *Docker and trust.* The two eMudhra-affected roots are removed from both image stages,
  with a guard that fails the build if either remains and reports a producer failure as
  VOID (exit 2) rather than PASS (`30723c2`, `c10c2f9`, `a571576`); the `TRUST_REFRESH`
  build argument re-fetches the OS CA bundle instead of reusing a cached layer (`8440d82`).
- *Tools.* `bin/lattex-markdown` no longer passes input through a shell boundary and
  preserves delimiter boundaries (`967011c`, `6a1dac8`).
- *Docs.* Currency sweep across QUICKSTART, README, the dogfood flow and the gallery
  (`fa99583`, `3aaee69`).

### Parsing and LaTeX coverage

#### `$x^2$` renders the maths, not the dollar signs

**Behaviour change — read this if you render user-supplied LaTeX.** A whole-input `$…$` or
`\(…\)` pair is now stripped and its body rendered. Previously `render("$x^2$")` **succeeded
and drew the dollar signs as literal glyphs** — 2587 bytes against 1247 for the bare body. The
most common way anyone writes inline maths produced a silently wrong picture.

The contrast that made it a defect rather than a gap: `\begin{equation}` correctly *threw*
`Unknown environment`. The wrapper failed loud, the delimiter failed silent — and the delimiter
is the one everybody types.

```
render("$x^2$")     now byte-identical to  render("x^2")
render("\(x^2\)")   now byte-identical to  render("x^2")
```

**If you were relying on visible dollar signs** — a tutorial about LaTeX syntax, say — escape
them: `\$` still draws a literal glyph and always did. That is the migration path, and it is
pinned by a test.

**Deliberately narrow**, because a normalization that is too eager eats content:

- **Whole input only, and the pair must match.** `$a$ + $b$` begins and ends with `$`, but
  those two are not a pair — a naive strip would yield `a$ + $b`. Untouched.
- **Unclosed delimiters do not strip.** `$x^2` renders as before; `\(x^2` throws, naming the
  delimiter.
- **`$$…$$` and `\[…\]` are unchanged.** They are *display* maths; accepting them and then
  rendering inline would accept a notation and drop its meaning.
- A bad body inside a wrapper still fails, for the body's own reason.

#### `\begin{equation*}` and `\begin{displaymath}` are accepted

Pasting real LaTeX from a paper used to throw `Unknown environment` on the outermost wrapper,
even though LatteX already rendered every construct *inside* it. Both explicitly-unnumbered
display spellings now render their body:

```
\begin{equation*} E = mc^2 \end{equation*}
\begin{displaymath} E = mc^2 \end{displaymath}
```

They are implemented as a one-row `gather`, so each is **byte-identical to `gather*`** — this
introduces no new layout dialect. Against the bare body the glyphs and the rendered size are
identical; the viewBox y-origin shifts by 5.696 units, which is the one-row display container
doing what it already does for `gather*`.

**The numbered `\begin{equation}` is deliberately still refused.** It *means* numbered, and
LatteX does not render equation numbers, so accepting it silently would drop meaning the author
wrote. Resolving it properly is complicated by something worth stating plainly: `align`,
`gather`, `multline` and `eqnarray` **already** accept their numbered forms and render them
identically to the starred ones, with a clean verdict and no caveat. That inconsistency predates
this change and is under review rather than settled here.

#### `\begin{equation}` renders, and says it dropped the number

LatteX already rendered everything *inside* a display wrapper; only the outermost container was
unknown. `\begin{equation*}` and `\begin{displaymath}` landed earlier as explicitly-unnumbered
wrappers. **`\begin{equation}` now renders too — and because LaTeX numbers it and LatteX does not,
it says so** rather than dropping the number silently.

The crew's binding condition on the numbered form was that **unnumbered-and-silent is not support**.
So the honesty is the feature, not a footnote on it: `equation` and the five environments that were
already in this position — `align`, `alignat`, `eqnarray`, `gather`, `multline` — now all emit a
caveat naming what was omitted.

**The caveat arrives on a new channel, and that is deliberate.** `Diagnostics` grows one **additive**
`caveats` list, empty on clean renders. It does *not* go through `detail`: `detail` is documented as
the cleanliness discriminator — `""` on every clean render — and a numbered environment **is** a clean
render, since the SVG is exactly what the page will serve. Routing the note through `detail` would
have made every existing empty-`detail` gate start reporting dirt on correct output.

Existing consumers are untouched. `caveats` is appended after the LatteX-only tail, so the
Sirentide-parity core (`outcome`/`stage`/`message`/`line`/`detail`) is unmoved, a positional reader
through `caretString` is unmoved, and the seven-argument constructor is retained so no existing
construction site changes.

```java
RenderResult r = LatteX.renderWithDiagnostics("\\begin{equation} E = mc^2 \\end{equation}");
r.diagnostics().outcome();   // OK
r.diagnostics().detail();    // "" — still the cleanliness discriminator
r.diagnostics().caveats();   // ["\\begin{equation} is numbered in LaTeX; LatteX rendered it
                             //   without its equation number. Use equation* if the number is not wanted."]
```

The wild corpus gains four rows for four measured zeroes — it carried no `equation`, `equation*`,
`displaymath` or `gather` row at all — so the coverage ratchet can now see this class instead of
being blind to it.

#### LaTeX's escapable specials are now complete in math mode, and the whole escape space is censused

- **`\%`, `\&`, `\_` and `\$` render as their literal characters.** Standard
  LaTeX escapes seven specials to a literal glyph — `\# \$ \% \& \_ \{ \}` — and
  LatteX registered only three of them (`\#`, `\{`, `\}`). The other four reached
  the unknown-command throw. That was loud, never silent corruption, but it
  rejected ordinary, correct LaTeX that harvested sources carry constantly
  (`50\%`, `A \& B`, `x\_y`, `\$5`). Each is now one `Symbols` row: an ordinary
  (`ORD`) atom carrying the literal code point, on exactly the path `\#` already
  used. No new parser branch, no second registration — `CommandRegistry` derives
  each descriptor's grammar, index row, suggestion candidacy and macro
  reservation from that single table row.

- **The escaped forms stay distinct from the bare characters.** Bare `_` remains
  the subscript operator and bare `&` remains the matrix column separator; only
  the escaped forms are literal content. `\begin{matrix}a\&b\end{matrix}` is one
  cell containing an ampersand, not two cells — a difference invisible to a
  "renders without throwing" check, so it is asserted directly. `Symbols.CLASS_BY_CODEPOINT`
  still excludes ASCII, so four new ASCII rows cannot reclassify any pasted
  literal character.

- **The single-non-letter escape space is now censused end to end.** The lexer
  turns `\` plus one non-letter into a one-character control sequence, so that
  space is finite and enumerable. `NonLetterEscapeCensusTest` walks all 43
  printable-ASCII non-letters and pins the acceptance property: **each either
  renders with correct LaTeX semantics or fails loud — there is no silent third
  path.** Every unregistered escape must throw a classified unknown-command
  failure; every accepted one must carry a typed descriptor with an accepted
  example and macro reservation. The accepted set is pinned exactly (the seven
  specials, the spacing commands `\, \: \; \! \>` and the control space, the row
  separator `\\`, and `\|` — which is the double bar ‖, not a literal pipe), so a
  future addition or removal appears as a deliberate diff rather than a widening
  discovered by a corpus.

- **Two drift guards found while auditing the interactions.** The escapable
  specials are encoded in *two* independent tables — `Symbols.SYMBOLS` for math
  and `MathParser.TEXT_CONTROL_SYMBOLS` for `\text{…}` — with nothing structurally
  tying them together, so a special could become accepted at one surface and
  rejected at the other. That agreement is now pinned behaviorally at both
  surfaces from one list. Separately, four new *one-character* names in the
  fuzzy-suggestion pool could have started decorating unrelated failures with
  advice like "`\@` — did you mean `\%`?" (any two single characters are edit
  distance 1 apart). Measured: they do not; that is now pinned too.

- **On the evidence.** There is no TeX engine on the build machine, so none of
  this is a `pdflatex` differential and it is not claimed as one. The semantics
  asserted are the documented, standard, uncontroversial behavior of these four
  control symbols. What *is* machine-verified is the LatteX side: bundled STIX
  Two Math carries a real glyph for all four code points (`SymbolCoverageTest`
  fails the build and names any table code point without one, and never permits
  a `<text>` fallback), and the census pins the atom, the class, the rendered
  glyph paths and the accessible text. `examples/symbol-index.html` grew by
  exactly four cells (609 → 613 commands).

#### Braces around a one-token argument are optional, as in TeX

- **`\mathrm u`, `x\pmod q`, `\text a`, `\phantom x`, `\tag1` now render.** TeX
  reads an undelimited argument as the next token: one character, one control
  sequence, or one `{...}` group, with spaces before it skipped. LatteX already
  did this for fractions, roots, accents and font variants (`\frac12`, `\sqrt2`,
  `\hat x`, `\mathbf 1`), but the text family (`\mathrm`, `\text`, `\textbf`, ...),
  `\pmod`, the `\phantom` family, `\label`/`\ref`/`\eqref`, `\tag`, `\substack`,
  `\operatorname`, the colour argument and `\bordermatrix` still demanded a brace.
  All of them now share one argument predicate in the parser, so no command can
  drift back to a brace requirement on its own. An unbraced argument is **one
  token**: `x\pmod q r` is `x\pmod{q}r`, and `\mathrm dx` is `\mathrm{d}x`.

- **Braced and unbraced spellings produce the same tree.** The new
  `SingleTokenArgumentTest` asserts equality of the parse trees, not just "renders
  without throwing", so a mis-scoped argument cannot pass. A registry census walks
  every argument-taking descriptor and requires a one-token probe for its handler:
  a future argument-taking command without one fails the build. Where an argument
  has no valid one-token value (a colour name, a whole `\bordermatrix`), the census
  requires the one token to reach that command's own domain check (`invalid color:
  "r"`) rather than a brace complaint. A text command's one token is still literal
  text: `\mathrm\alpha` fails exactly as `\mathrm{\alpha}` does.

- **A boundary is never an argument.** With no token (end of input, `}`, a matrix
  `&`, or a row separator `\\`/`\cr`) every reader now throws a typed error whose
  caret points at the spot where the argument is missing. This also closes a quiet
  bug: before, `\frac1&2` or `x^&` inside a matrix took the `&` as the argument and
  merged two cells into one.

- **On the evidence.** Measured over 138,172 unique display formulas from 722
  research preprints (no paper macros supplied), against main `066b90f` and this
  branch. Rendered: 101,822 to 103,109 (+1,287). Candidate LatteX gaps: 4,594 to
  3,201. The `\mathrm expects a '{...}' text argument` bucket went from 1,040 to 0
  and every `Expected '{' but found ...` bucket (385 formulas, every one a `\pmod`)
  went to 0. No formula that rendered before fails now; 140 formulas still fail,
  but on a later, different error (most often a paper-defined macro such as `\eps`
  or `\dd`). There is no TeX engine on the build machine, so equivalence to TeX is
  asserted against the TeXbook's stated rule, not a `pdflatex` differential.

- **Known limits.** A control-sequence argument is read as a nucleus, so a command
  that takes its own arguments brings them: `\hat\mathbf x` is `\hat{\mathbf x}`
  (TeX's reading for an accent or script, whose math field expands the macro). For
  a macro argument such as `\frac\sqrt2 3`, TeX would take `\sqrt` alone and fail;
  LatteX renders the evident reading instead. Environment arguments
  (`\begin{array}{cc}`'s column spec, `alignat`'s count) still require braces.

#### The amsmath / amssymb names research papers use most now render

Measured first, on main `066b90f`, over **138,172 unique display formulas from
722 research preprints**: each name below was a refusal of standard LaTeX, with
its count. Every one is now a row in the existing tables (`Symbols` /
`CommandRegistry`), so its grammar, index cell, suggestion candidacy, macro
reservation and MathML come from that one row.

- **`\hbox{…}`** (957) takes `\text`'s contract whole: upright, spaces kept,
  `$…$` re-enters math.
- **`\begin{gathered}`** (897), plus the two missing inner forms
  **`alignedat`** (with alignat's mandatory `{n}`) and mathtools' **`multlined`**.
  Each lays out as its display twin; all take the optional `[t]`/`[b]`/`[c]`,
  which is read and ignored, as `aligned` and `split` already did.
- **`\lVert` `\rVert`** (118) and **`\lvert` `\rvert`** (55) are opening/closing
  atoms *and* delimiters, so `\left\lVert … \right\rVert` and `\bigl\lvert`
  work (23 more).
- **`\mathop{…}`** (57) is an Op atom with TeX's limit behaviour: limits under
  it in display style, beside it in text style, `\limits`/`\nolimits` after it
  respected. A one-symbol body (`\mathop{\boxtimes}_{i}`) is a large operator,
  centred on the axis (TeXbook App. G rule 13).
- **`\varprojlim`** (44), **`\varinjlim`** (14), and their siblings
  `\varliminf`/`\varlimsup`: "lim" with a stretchy arrow or rule under/over it,
  as an Op that takes limits. The arrows are STIX Two Math's own combining
  arrows below (U+20EE/U+20EF), stretched on their MATH constructions.
- Symbols: **`\Subset`** (50) / `\Supset`, **`\dashrightarrow`** (39) /
  `\dashleftarrow`, **`\Box`** (24), **`\restriction`** (10, = `\upharpoonright`),
  **`\Bbbk`** (7), and latexsym's binary **`\lhd` `\rhd` `\unlhd` `\unrhd`**.
- **`\lhook\joinrel\longrightarrow`** (35): the hook *piece* has no code point in
  Unicode or the bundled font, so `\lhook` is accepted only in the composites
  it exists for: `\lhook\joinrel\rightarrow` is exactly `\hookrightarrow`, and
  the long form is the extensible hooked arrow. Alone it fails loud and names
  `\hookrightarrow`. `\joinrel` itself is TeX's -3mu relation kern.
- **`\qedhere`** (8) is accepted and renders nothing; the proof's end mark
  belongs to the surrounding document, not the formula.
- **`\hspace` physical units**: `mm` (149), `cm` (24), and `in` `bp` `pc` `dd`
  `cc` `sp`, converted to pt by TeX's own ratios (TeXbook Ch.10) and then
  through LatteX's existing 10pt-em pt anchor, so they inherit exactly pt's
  approximation and nothing more.
- **The control space `\ `** inside `\mathrm`/`\text`-family arguments (34)
  decodes to a word space, like `\,` already did.

**Measured after**, same corpus, same script: rendered OK **101,822 → 103,902**
(73.7% → 75.2%); candidate LatteX gaps **4,594 → 2,108**. Every bucket above is
now zero. Some formulas that got past their old refusal now stop at a macro the
paper defines itself (31,756 → 32,162), which is the expected next failure, not
a regression.

**One determinism fix found on the way.** A pasted Unicode operator takes its
class from the command table, "first mapping wins"; but the table iterates in
`Map.copyOf`'s per-JVM order, so two rows sharing a code point with different
classes made a pasted glyph's spacing vary between runs. `\lVert` (Open) next to
`\Vert` (Ord) on U+2016 would have been a new instance, so class-tagged
spellings no longer claim the code point; a pasted ‖ stays Ord every run.
Pre-existing conflicts elsewhere in the table (for example `\perp` vs `\bot`
on U+22A5) are untouched and noted as a follow-up.

`examples/symbol-index.html` grew by exactly 24 cells (613 → 637 commands).

#### Math, accents and references inside `\text`, as LaTeX writes them

- **`\(…\)` re-enters math inside `\text`, exactly like `$…$`.** Theorem
  statements quoted into a formula write `\text{If \(K\) is categorical in some
  \(\lambda\ge H(K)\),}`; LatteX refused that with "commands are not expanded in
  text; wrap math in $...$". The `$…$` advice already worked; now the other
  spelling is the same toggle, scanned by the same code (escapes and nested
  `\text` arguments skipped identically), on every text-family command
  including `\hbox`. The math takes the surrounding style, as a `$` span does.
  An unpaired `\(` is a positioned error; a stray `\)` still fails loud.
- **Accents in names.** `\"` `\'` `` \` `` `\^` `\~` on one letter, bare or
  braced (`K\"ahler`, `Poincar\'e`, `\'{e}tale`, `\'{\i}`), become the
  precomposed character. A letter with no precomposed character the bundled
  font draws fails loud; a census renders every accent on every ASCII letter
  and requires a real glyph or a refusal (107 compose).
- **`\ref{key}` / `\eqref{key}` inside text** draw the same unresolved marker
  math mode already drew, `??` and `(??)`; the key is never shown. A tie `~` in
  text is now a space (it drew a literal tilde, e.g. `Proposition~\ref{…}`).
- **Still refused, deliberately:** a math accent inside `\mathrm`
  (`\mathrm{\acute et}`, 10 corpus formulas): `\mathrm` is lexed as a text
  run here, and whether its argument should become math is a separate decision.

**Measured**, same corpus and script as the entries above, against main
`85c1ed7`: rendered OK **105,234 → 105,315**; candidate LatteX gaps
**376 → 288**. The `\(`-in-text (53 + 5 in `\hbox`), `\eqref` (12 + 2),
`\ref` (5), `\"` (7 + 2) and `\'` (3) buckets are now zero. Seven of those
formulas now stop at a macro the paper defines itself (inside the nested
math), and one at a pre-existing, unrelated `\displaystyle`-in-`array` gap.

#### `@{...}` column specs, arrows as `\big` delimiters, `\not` over anything, every negated relation

Measured on the research corpus (746 preprints, 137,880 unique display formulas):
main cc8186a renders 105,156 and has 288 real gaps; this branch renders 105,199 and
has 240. The four buckets below (19 + 14 + 1 + 12 refusals, plus 6 more from the
named negations and their bases) are gone; nothing that rendered before fails now.

**`@{...}` and `!{...}` in `array` column specs.** `@{math}` sets its material between
the columns on every row IN PLACE of the intercolumn space (LaTeX's semantics, so
`@{}` removes an edge or column gap and `@{\quad\longrightarrow\quad}` draws an arrow
column); `!{math}` keeps the space. The material is a per-boundary
`MathNode.ColumnSeparator` on `Matrix` (a new record component; the old 7-argument
constructor still builds a grid with none). MathML puts it inside the adjacent cell,
so the table keeps the author's column count. Two expressions, or a `|` and an
expression, at one boundary fail loud.

**Arrows as delimiters.** `\big`..`\Bigg` (with `l`/`r`/`m`) and `\left`/`\right` take
`\uparrow` `\downarrow` `\updownarrow` `\Uparrow` `\Downarrow` `\Updownarrow` (the
font's vertical constructions) and `\backslash` (the reverse solidus).

**`\not` overstrikes.** The precomposed character is still preferred, and more of them
are known (`\not\simeq` = U+2244, `\not\sqsubseteq`, `\not\preccurlyeq`, the
turnstiles, `\not\lesssim` …). Any other target, which used to be refused, is drawn
struck: the new `MathNode.Negated` places U+0338 COMBINING LONG SOLIDUS OVERLAY (the
stroke STIX Two Math draws inside ≠) centred on the target's ink, keeping the
target's width and class (`a\not\perp b` spaces as a relation; `\not D` is a slashed
D). MathML appends U+0338 to the token (`<mo>⊥̸</mo>`); a non-atom target takes
`<menclose notation="updiagonalstrike">`. `\not` with nothing after it still fails,
now naming `\not`.

**Negated relations.** 32 new names with their precomposed code points (`\nsimeq`
`\napprox` `\nequiv` `\nasymp` `\lneq` `\gneq` `\lneqq` `\gneqq` `\lnsim` `\gnsim`
`\lnapprox` `\gnapprox` `\nlesssim` `\ngtrsim` `\nlessgtr` `\ngtrless` `\npreceq`
`\nsucceq` `\precneqq` `\succneqq` `\precnsim` `\succnsim` `\precnapprox`
`\succnapprox` `\nsubset` `\nsupset` `\subsetneqq` `\supsetneqq` `\nsqsubseteq`
`\nsqsupseteq` `\nni` `\notni`), six overstruck ones Unicode does not precompose
(`\nleqslant` `\ngeqslant` `\nleqq` `\ngeqq` `\nsubseteqq` `\nsupseteqq`), and the
bases `\preccurlyeq` `\succcurlyeq` `\VDash`, all relations. Registering them also
fixes the PASTED glyph: a pasted ≄ (and ≉ ≢ ≭ ⊄ ⊅ ∌ ⋠ …) used to space as an
ordinary symbol (`N≄0` tight) and now gets relation spacing like `\neq`. Not added:
`\varsubsetneq` & co and `\lvertneqq`/`\gvertneqq` (Unicode has them only as a
variation sequence, which LatteX does not map) and `\nshortmid`/`\nshortparallel`.
`examples/symbol-index.html` grew by 41 cells (640 -> 681 commands).

**Pinned.** `SmallGapsTest`: corpus formulas verbatim, a census of every negated name
against its code point's Unicode NAME, a STIX glyph and REL class (command and
pasted), relation spacing on both sides, and the loud refusals. `SmallGapsLayoutTest`:
the slash's ink centred on and inside the struck relation's box and matching ≠'s
slash; each `\big` level's arrow span centred on the axis; `@` material between its
columns on each row with no `\arraycolsep` beside it. Nine mutants (slash dropped,
slash uncentred, overstrike parse path dropped, `@` dropped, `@` keeping its padding,
material on one row only, `\downarrow` delimiter dropped, `\not\simeq` mapping dropped,
`\napprox` unregistered) each turn the suite red. `SymbolCoverageTest`'s
"`\not\alpha` must throw" pin is inverted: the overstrike is real ink.

#### The next standard-LaTeX gaps: `\genfrac`, `\multicolumn`, row `\tag`s, `\vert`, `\sf`, `\fint`

Measured on the research corpus (746 preprints, 137,880 display formulas): main
f396b9d refused 232 formulas for reasons that were LatteX's, not the paper's. This
branch: 178, with 63 more formulas rendering (105,199 -> 105,262) and none newly
failing.

- **`\genfrac{l}{r}{thickness}{style}{num}{den}`** (amsmath). Built from the same
  nodes as its instances, so `\genfrac(){0pt}{}{n}{k}` IS `\binom{n}{k}` and
  `\genfrac{}{}{}{0}{a}{b}` IS `\dfrac{a}{b}` (pinned tree-equal and SVG-equal). A
  non-zero explicit thickness fails loud rather than drawing the default bar.
- **`\multicolumn{n}{spec}{body}`** in `array`, the matrices and `cases`. The span is
  aligned across its columns by its own spec, a wider span widens the LAST spanned
  column (TeX's rule), the rules inside the span are not drawn on its row and its own
  trailing `|` is. `Matrix` carries the spans as metadata; a grid without one is
  unchanged, down to one full-height rect per vertical rule. A span also covers
  `@{...}`/`!{...}` material, as TeX's column templates do: on the span's row the
  material inside it and at its right edge is not drawn (and the leading material
  too when it starts in column one), the material to its left still is, and every
  boundary keeps its width on every row.
- **`\tag` per row** in `align`/`gather`/`alignat` (starred too), drawn on its row's
  baseline in a right-aligned column after the grid, and as `<mlabeledtr>` in
  MathML. Anywhere else (`gathered`, `equation`, a group, after `\displaystyle`) it
  tags the equation, as amsmath does.
- **`\vert`** is the ordinary bar symbol, not only a delimiter; **`\sf`** and
  **`\tt`** complete the TeX 2.09 font declarations; esint's **`\fint`** (U+2A0F),
  **`\sqint`** (U+2A16), **`\ointclockwise`** and **`\ointctrclockwise`** are
  integrals with side limits; **`\text` nests in `\mathrm`** and in other text
  commands (`\mathrm{non\text{-}tail}`).
- **Two parser bugs from the investigation buckets.** (1) A `\displaystyle`/
  `\textstyle` (or `\color`, or legacy font) switch ran past `\end{…}` and `\right`,
  so `\displaystyle` in a pmatrix's last cell gave "\end without a matching \begin"
  (7 corpus formulas) and one inside `\left(..\right)` gave "\right without matching
  \left" (3). It now ends at `\end`, `\right` and `\middle` too. (2) After `\\` in an
  amsmath environment, a SPACED `[` was read as the spacing option, so
  `\\ [B]_2` failed "no nucleus" (4). amsmath reads that option without skipping
  spaces; now so does LatteX (LaTeX's own `array`/`eqnarray` still skip them).

`examples/symbol-index.html` grew from 681 to 689 commands. Newly reserved built-in
names (a preset macro of the same name is now refused, as for every addition):
`\genfrac \multicolumn \sf \tt \fint \sqint \ointclockwise \ointctrclockwise`.

**Review fixes (lattex/1015).** A `\tag` after a trailing `\\` in `align`/`gather`
(`a\\ \tag{1}`) threw a raw `IllegalArgumentException` out of `render` and
`toMathML`: the empty row was dropped as a phantom and its tag pointed past the
grid. It is now a real numbered empty last row, as in amsmath, drawn below the row
above with its tag on its own baseline (a row's height now includes its tag's), and
any grid invariant the parser fails to uphold is a typed `MathSyntaxException`.

**Limits.** `\genfrac`'s style is empty or `0`-`3`; `4` and above fail loud. Its
thickness unit must be lowercase (`0PT` is refused; TeX accepts it). The `\\ [`
space-skip decision is made by the environment's own name, so an `array` nested in
`pmatrix` skips the space as `array` does and does not inherit amsmath's rule.

#### Parser audit: a primed big operator

One finding from the 2026-10-12 read-only audit: an input that rendered without complaint
and drew the wrong thing.

- **A prime after a big operator is its superscript.** `\sum'_{n\le x} a_n` used to
  parse as a scriptless sum followed by an ASCII apostrophe (U+0027) with the lower limit
  hung on it; `\int'_a^b` took the same path. A `'` is TeX's
  `^{\prime}` after an operator exactly as after a letter, so `\sum'_{n}` is now
  `\sum^{\prime}_{n}` and `\int'_a^b` is `\int^{\prime b}_a`, tree for tree. Being the
  superscript, the prime goes where the operator's upper limit goes: beside an integral,
  and above a display-style `\sum`, as TeX sets it (write `\sum\nolimits'` to keep it at
  the side). Unprimed operators are unchanged. A prime after `\underbrace{...}` or
  `\overbrace{...}` is NOT changed here: those stacks draw a label on one side only, so a
  superscript on an underbrace (or a subscript on an overbrace) is not drawn at all today, and
  moving the prime there would lose it. That gap is a separate finding.

### Layout and glyphs

#### Math letters are math italic, and `-` is a minus sign

- **Variables now slant, the way TeX sets them.** A bare `x` used to draw the upright
  roman x: its paths were byte-identical to `\mathrm{x}`. TeX's default math alphabet
  is math italic, so every formula LatteX rendered read like typed text. Now a Latin
  letter draws its Mathematical Italic glyph (𝑥; `h` uses the Letterlike slot ℎ),
  lowercase Greek draws italic Greek (including the variant shapes `\epsilon`,
  `\vartheta`, `\phi`, `\varrho`, `\varpi`, `\varkappa`), and `\imath`/`\jmath` draw
  the italic dotless forms. Digits, uppercase Greek, `\partial` and `\nabla` stay
  upright, and so does everything that was never a math letter: `\sin` and the other
  function names, `\operatorname`, `\mathrm`, `\text`. `\mathit{x}` and a bare `x` are
  now the same glyph, as in TeX. Explicit alphabets (`\mathbf`, `\mathbb`, `\mathsf`,
  `\mathcal`, ...) are unchanged.

- **`-` in math is the minus sign.** `a-b` drew the 225-unit hyphen; it now draws
  U+2212, the 596-unit bar that lines up with `+`. That covers binary minus, unary
  minus (`-1`) and every negative exponent (`x^{-1}`). Text keeps its hyphen:
  `\text{a-b}` is unchanged.

- **Scripts follow the slanted letter.** Italic correction and the OpenType
  math-kern staircases are now read from the glyph that is actually drawn. Before,
  they were read from the upright glyph, which in STIX Two Math has zero italic
  correction, so a superscript on `f`, `V` or `P` sat where an upright letter would put
  it. The drawn nucleus, its italic correction, its kern staircase and its accent
  attachment now come from one resolver and cannot disagree.

- **`{\rm ...}` now does something.** The legacy switch used to be an identity remap,
  because bare letters were already upright. It now keeps Latin letters roman inside
  its group. As in TeX, it does not straighten Greek or the minus.

- **What you typed is still what is named.** Only the drawn glyph changed. The parse
  tree keeps the typed character, so the `thread` glyphmap (`78:` for x), `substitute`,
  the aria-label and `toMathML` all still say `x`. MathML now agrees with the picture:
  `-` emits `<mo>−</mo>`, and the letters LatteX keeps upright (uppercase Greek, `\rm`
  letters) emit `<mi mathvariant="normal">`. MathML Core already italicises a
  single-character `<mi>`, so plain letters need no attribute.

- **Every rendered formula changes, on purpose.** Any formula with a letter or a
  minus now renders different bytes and a slightly different width. The byte goldens
  (the whole-corpus ratchet hashes, the cap-postcondition SVGs, the batch golden and
  the stretchy-arrow ladder) were re-pinned in their own commit, after a control run
  showed that with the old alphabet forced back on, the tree reproduces every
  previous golden exactly. The tracked `examples/` pages and their BrewShot PNGs were
  regenerated. The wild-corpus ratchet counts successful renders, so it could not see
  either defect and did not move.

- **Known limits.** `\partial` keeps its own glyph. It is family 1 in TeX, but LatteX
  emits it to MathML as an operator (`<mo>∂</mo>`), so slanting it is a separate
  decision about both outputs. `\boldsymbol{x}` is still bold *upright* (TeX makes it bold italic), which
  predates this change. Most effect GIFs and the README's `showcase.gif` were not
  re-captured and still show upright letters.

#### Braced atoms are ordinary; `\tag` labels are text; `\mathllap` & co; the superscript prime

Found by typesetting the math showcase (plan `720cd87e`), not by a test.

- **A braced subformula is an Ord atom** (TeXbook ch. 17). A one-item group used to
  collapse to its item and keep that item's class, so `152{,}320` was exactly as wide
  as `152,320` and `a{+}b` as `a+b`, with nothing refused: a corpus scan cannot see it.
  Now `{,}` `{+}` `{=}` `{;}` `{\le}` lay out as their `\mathord` spelling, and a braced
  `\sin`, `\left(..\right)` or `{n\choose k}` is Ord too. Command and script arguments
  are not subformulas and keep their class (`\overset{a}{=}` is still a relation,
  `\mathbin{+}` still binary). A braced Ord atom stays a bare atom, so `{x}^2` draws as
  `x^2`; a braced `\sum` keeps its display size and takes its scripts beside it. The
  showcase's quotient-map card (`X/{\sim}`) narrows 324.18 -> 301.96 as the tildes lose
  their relation glue; it is the one tracked example that moves, regenerated.
- **`\tag` labels are text**, as amsmath sets them: `\tag{a}` is upright, `\tag{C-pair}`
  keeps its hyphen, `\tag{$\dagger$}` no longer draws its dollar signs, and
  `\tag{\(*\)}` renders instead of failing. Row tags likewise. A label text mode cannot
  read (`\tag{\ref{x}.1}`, `\tag{\ast}`) falls back to its old math reading. Digit labels
  draw the same glyphs either way, so `\tag{1}` output is unchanged. In MathML the label
  is an `<mtext>`.
- **`\mathllap`, `\mathrlap`, `\mathclap`** (mathtools): zero width, content in math at
  the current style (or the optional `[\scriptstyle]`-family argument), keeping height
  and depth, spacing as Ord. MathML: `<mpadded width="0">`.
- **Primes.** The construction already matched TeX and is now pinned (`f'` draws
  exactly `f^{\prime}`, `u''` exactly `u^{\prime\prime}`, `x'^2` exactly
  `x^{\prime 2}`). The glyph did not: STIX Two Math's U+2032 is a text prime drawn
  raised (ink 0.399 to 0.703 em), and superscripting it put a small prime well above the
  letter. A prime in a script style now draws the font's `ssty` alternate
  (`minute.ssty`, ink 0.085 to 0.527 em), the superscript prime a TeX engine on this font
  uses. Only the prime family takes `ssty`; other glyphs' script alternates are a
  separate decision. The two whole-corpus byte pins move for this alone (three corpus
  rows have a prime) and reproduce exactly with it reverted.

`examples/symbol-index.html` grew from 689 to 692 commands. Newly reserved built-in
names: `\mathllap \mathrlap \mathclap`.

**Preprint corpus** (137,880 display formulas from 746 preprints): rendered 105,262 ->
105,270; candidate LatteX gaps 178 -> 170 (the four `\tag{\(..\)}` formulas and the four
overlap formulas); newly failing 0, compared formula by formula.

**Limits.** A tag label read as text expands no macros; one that text mode refuses is
re-read as math with the preset macros only, not ones defined inline earlier in the
formula. `\tag*` is still unsupported.

#### Stretchy arrows fit what they decorate; `\underleftarrow` & co are new

**The bug.** `\varprojlim` and `\varinjlim` (added in plan `edbda088`) drew their
arrow wider than "lim": the stretchy-accent path picked the smallest arrow AT
LEAST the base's width, and the font's arrows come in steps of about 447 font
units, so under the 1420-unit "lim" it drew the 1786-unit one, centred. The head
hung 183 units out on the left and the shaft ran under the next atom
(`\varprojlim M`, the paren of `\varprojlim_k\bigl(`). `\overrightarrow` and its
siblings had the same rule. Found on a BrewShot picture; the edbda088 tests checked
acceptance and code points, not geometry.

**Now.** The six arrow accents are FITTED to the base box, as TeX's are: the
widest rendering whose ink is not wider than the box. Where the font's assembly
can reach the box width (its parts may overlap anywhere between the minimum and
their connector lengths), the arrow is exactly that width; under "lim" no
assembly lands between 1306 and 1519 units, so the 1340-unit variant is drawn,
within 15 units of lim's own ink at each end. A base narrower than the smallest
arrow (`\underleftarrow{i}`) widens its box to the arrow, base centred, so a
neighbour never overlaps it. Hats, tildes and parentheses keep their previous
sizing.

**New commands.** `\underleftarrow`, `\underrightarrow`, `\underleftrightarrow`
(amsmath); the last stretches on the font's left-right arrow construction, since
U+034D has none in STIX Two Math. `examples/symbol-index.html` grew by 3 cells
(637 -> 640 commands), and its `\varprojlim`/`\varinjlim`/over-arrow cells redraw
with the fitted arrows.

**Pinned geometrically** (`ArrowAccentWidthTest`): arrow ink within the base box
and every later glyph starting after the operator, for `\varprojlim`/`\varinjlim`
in text and display style and all six arrow commands; exact width over a wide
base. The `\overrightarrow` byte-identity ladder in `StretchyAssemblyLinearTest`
was re-pinned after showing the old four hashes reproduce with the fit forced off.

### MathML

#### MathML audit: integral limits, labelled braces, table alignment, `\backslash`

Four findings from the 2026-10-12 read-only audit (plan cb3b4518), where the MathML (or
the glyph) disagreed with what the SVG already drew.

- **Integrals keep their limits beside the sign in MathML.** `\int_0^1 f` emitted
  `<munderover>`, stacking 0 and 1 under and over the integral, while the SVG sets an
  integral's limits beside it in every style. The emitter now uses the layout's own rule:
  `\nolimits` beside, `\limits` stacked, and by default beside for the integral family
  (`\int \iint \iiint \oint \oiint \oiiint \idotsint \fint \sqint` and the clockwise
  contour integrals) and stacked for everything else, so `\sum` and `\prod` are unchanged.
  An explicit `\limits` on a non-integral operator also emits
  `<mo movablelimits="false">`, so the limits stay stacked as the SVG draws them.
- **A labelled brace keeps its brace.** `\underbrace{x+y}_{n}` emitted the label directly
  under the base and no brace at all; `\overbrace{x+y}^{n}` likewise. The brace now
  stacks on the base and the label on the brace, the order the SVG draws.
- **Tables state their column alignment.** Every `<mtable>` was bare, so MathML centred
  every cell: the `=` signs of `aligned` did not line up and `cases` bodies were centred.
  A grid with any non-centre column now carries `columnalign` (`right left` pairs for
  `aligned`, `left` for `cases`, the `l`/`c`/`r` spec for `array`), and a `\multicolumn`
  cell aligned unlike its column carries its own. All-centred grids (`matrix`, `pmatrix`,
  `\substack`) with no differently aligned `\multicolumn` cell are byte-unchanged. Column and row rules (`|`, `\hline`) are still not
  expressed in MathML.
- **`\backslash` draws a backslash.** It mapped to U+2216 SET MINUS, the `\setminus`
  glyph, though its delimiter form (`\big\backslash`) already used U+005C. It is now
  U+005C in both. A pasted set-minus glyph is now Bin every run; while the two commands
  shared U+2216 its class depended on per-run map iteration order.

**Still open after this entry.**

- `multline` rows are still centred in MathML; the SVG sets the first row left and the
  last row right.
- `columnalign` is not part of MathML Core, so Chromium's native MathML ignores it and
  still centres every cell; renderers that implement full MathML (or MathJax) honour it.
- The `<math>` root carries no `display="block"`, so a MathML Core renderer sets it in
  compact style and draws a default `\sum_{i=1}^n` with its limits beside the sign, where
  a display-style SVG stacks them. A consumer that wants display layout must set
  `display="block"` on the element itself.

#### Structural text braces no longer emit empty MathML text nodes (bug fix)

Nested math now decodes each surrounding literal fragment before deciding whether it is text.
Thus `\text{{$x$}}` no longer creates empty `TextRun` siblings or `<mtext></mtext>`, while a
meaningful trailing space such as `\text{{$x$} }` remains intact. Explicit `\text{}` is unchanged.

### API and containment

#### Every public render entry is inside the containment boundary now, parse included

`containRender` is the library's "never let an `Error` escape onto a live page" boundary. Two
public seams did not use it at all, and the throwing render entries used it only after parsing.
(`renderWithDiagnostics` was never affected: it has its own catch-all.)

- **The throwing siblings parsed outside the boundary.** `render`, `renderInlineResult`,
  `renderFragment` and `renderStyledHtml` wrapped layout and emit but ran `MathParser.parse`
  before entering `containRender`, and the deprecated `fxContainerAttrs` had no boundary at all.
  The parser's 512-level depth limit bounds its own recursion, not the stack the caller has
  left, so an overflow during parse escaped as an `Error`. Each now parses inside the boundary
  (the one-argument forms delegate, so they are covered too). A syntax error still arrives as
  the same `MathSyntaxException` instance; a stray untyped exception thrown during parse now
  arrives as a `MathSyntaxException` with the original as its cause, as layout ones always did.
- **`tryRenderMath` caught `RuntimeException` but not `StackOverflowError`.** It is the
  sanctioned producer path for a consumer that owns its own wrapper (Stafficy's `/docs` seam),
  and its contract is "empty on any failure"; an overflow unwound straight through that
  contract into the consumer's pipeline. It now runs parse, layout and emit inside
  `containRender` and returns `Optional.empty()` for an overflow like any other failure.
- **`toMathML(String)` had no guard at all.** It now throws an overflow or a stray internal
  exception as the same typed `LatteXException` it already threw for a parse error, with the
  original failure as the cause. Parse errors arrive exactly as before.

The overflow is pinned with a real one, not an injected throw: a legal input nesting
`\text{$...$}` 500 deep (under the parser's 512-level limit) on a thread with a minimum-size
stack, which is how the overflow reaches production, on a host thread already deep in its own
frames. Each level re-enters the parser through a long frame chain, so the overflow survives
the JIT; 500 plain nested braces overflowed only while the parser was still interpreted. Each such test first
proves the bare parse really overflows on that stack, so it cannot pass by no longer reaching
the Error. `anyFailureYieldsEmptyNeverAHalfPair` now checks the Error case its name always
promised, and the hostile-input corpus runs through both seams.

**New: `tryRenderMath(latex, RenderOptions)`.** The seam had no options overload, so a consumer
needing preset macros or fluid sizing had to fall back to the split render plus the deprecated
`fxContainerAttrs`, whose glyphmap can desync from the SVG. The overload honours macros,
host scale/color/math style (a source `\lx` wrapper still overrides styling) and `fluid`; its
SVG is byte-identical to `render(latex, opts)` and its glyphmap to the `renderStyledHtml(latex,
opts)` stamp. The attribute map is not the whole `renderStyledHtml` container: it omits the
`\lx` semantics (`data-lx-intent`, `data-lx-concept`, `data.*`, `aria-label`).

**The seam never arms interactive expansion.** With `interactiveExpansion` set it returns
exactly its flag-off result: no pre-rendered payload and no `data-lx-fx-expand`,
`data-lx-fx-substitute` or `data-lx-var` marker. That matches `renderStyledHtml` with the flag
off, which is byte-identical to flag-on for every formula without an `unfold` or `substitute`
directive; a formula with one stays inert, as on any flag-off page. Hosts that need those two
effects use `renderStyledHtml`. The one-argument form is now this overload with default
options, output unchanged.

### Effects (`fx`)

#### `fx.substitute` — a variable flips to its value (new effect)

The second member of the **numeric-substitution family**, alongside `unfold`, and gated
exactly the same way: the host's `RenderOptions.interactiveExpansion` (default **off**)
plus a per-equation `fx.*=substitute` directive. One flag covers the family — the
capability is "LatteX pre-renders computed material", not a switch per effect.

```
\lx[fx.click=substitute, fx.substitute-to=3]{ x^2 + 2x + 1 }
```

Click, and every `x` becomes `3` at once: `3^2 + 2 \cdot 3 + 1`. The substituted form is
pre-rendered by LatteX into a hidden sibling `<svg>` (the page-side runtime cannot lay
out LaTeX) and is laid out *without* the variable's widths, so the constants arrive
already closed up around the gap. The runtime dims the variable's own glyphs a beat
before the swap, located through a new renderer-derived `data-lx-var` sidecar, so the eye
sees the `x`s leave and the value arrive in their place.

- **Which variable:** auto-detected when the body holds exactly one distinct letter;
  otherwise name it with `fx.substitute-var=x`. Letters inside `\sin`/`\lim` are
  `OperatorName` nodes rather than atoms, so they are structurally immune — the `i` in
  `\sin` can never be substituted.
- **Fail-inert, never a silent no-op:** no variable, an ambiguous unnamed variable, a
  named variable the body does not contain, an unsupported node kind, or a payload that
  would exceed the emitter's output cap all degrade to a plain typeset formula with no
  payload and no marker. Naming an absent variable is inert *deliberately* — the payload
  would otherwise be identical to the source, presenting an author typo as a working
  effect.
- **The substituted form keeps the meaning the author wrote.** Substitution is a splice
  into a rendered expression, and two adjacencies change meaning rather than merely
  looking odd. Adjacency between *digits* is positional notation, so `2x` with `x=3` must
  not become `23`; an explicit `\cdot` is inserted at a substitution boundary, and only
  there — a literal `12` in the source stays twelve. Adjacency against a *negative* value
  is the same problem wearing a minus sign, and it applies after **any** operand rather
  than only after a digit: `ax` with `x=-3` renders `a \cdot -3`, not `a-3`. A newly
  negative base under a power or a subscript is parenthesised, so `2x^2` with `x=-3` gives
  `2(-3)^2` rather than `2-3^2` (a subtraction, and `-(3^2)` under ordinary precedence),
  and `2x_2` gives `2(-3)_2` rather than `2-3_2` — which additionally matters because a
  subscript on a numeral commonly denotes a radix, making `-3_2` and `(-3)_2` different
  values that render identically. Both guards see **through `\textcolor`** in both
  directions: colour is paint, not grouping, so a coloured digit counts at a seam, a coloured
  negative base is fenced, and a coloured *operator* is still an operator — `\textcolor{red}{+}x`
  with `-3` keeps its sign rather than gaining a product. Neither guard fires after a binary
  operator or a relation, where a minus is a sign rather than a seam, nor for a sign already
  present in the source, nor when the substitution happened **away from the edge**: changing
  `x` inside `2\textcolor{red}{3+x}` leaves the leading `3` a source digit, so no boundary is
  invented there.
- **Reduced motion** snaps instantly, and a page with no JS runtime shows the variable
  form only, never both states at once.
- Scope for this first slice: one variable, one literal-integer target (at most six
  digits, optionally negative). Live/scrubbable targets, several variables at once,
  symbolic targets, and the neighbour-slide FLIP animation are deferred.

Internals: `SubstituteExpansion` joins `SumExpansion`, and the tree transform both use is
now one shared `AtomSubstitution` rather than a copy each — that traversal's safety comes
from refusing node kinds it does not know, and coverage that exists twice drifts.

#### `unfold` no longer expands a coefficient summand into the wrong number (bug fix)

**A `\sum` with a coefficient unfolded to a false sum.** Implicit multiplication in
maths is written by *adjacency* — `2i` is a product — but adjacency between two *digits*
is positional notation. The expansion pass spliced the index value in with no guard, so
`\sum_{i=1}^{3} 2i` expanded to a tree byte-identical to the parse of `21 + 22 + 23`
rather than `2·1 + 2·2 + 2·3`. Nothing looked broken: the interaction ran, the terms
typeset cleanly, and the sum was simply wrong.

Substituting now inserts an explicit `\cdot` wherever a substituted digit run would land
against a digit, and **only** at a substitution boundary — `12i` remains twelve times `i`
and never becomes `1 · 2 · i`.

If a page relied on the old output, it was displaying an incorrect expansion; the new
output is the correct one.

### Build, test and CI

#### `./gradlew test` no longer launches a browser

The core suite ran the six real-browser BrewShot pins inline, so every `test` invocation started
host Chrome — slow on a developer machine, and on a Chrome-less one indistinguishable from a
failing build. The pins now carry `@Tag("capture")` and run in a dedicated **`browserTest`** task.

`check` depends on `browserTest`, so the browser assertions are **never optional in CI** — the
split is about *where* they run, not *whether*. A browser pin that becomes opt-in is a browser pin
nobody runs.

Measured on this change: core `test` went from ~65s to **8s** (973 tests), `browserTest` runs the
remaining **17** in 56s. 973 + 17 = 990, the same total as before — the split moves tests, it does
not drop them. `LATTEX_REQUIRE_BROWSER=1` still turns a missing browser into a loud failure rather
than a skip.

### Docker and the dogfood flow

#### The Docker smoke test stopped failing correct images, and started saying why

`docker/smoke-test.sh` hard-coded `grep -q '^lattex 0\.11\.0$'` as its version check.
Once main declared `0.12.0`, a **correct** image failed its own smoke test — and failed
*silently*: `grep -q` prints nothing and `set -e` aborts, so the run exited `1` with no
output naming either the failing check or the mismatch. Diagnosing it meant re-running
under `sh -x`.

The expected version is now derived from `build.gradle.kts`, and a mismatch prints both
sides and the file each came from:

```
smoke: version mismatch
  expected: lattex 0.13.0-SNAPSHOT   (declared in build.gradle.kts)
  actual:   lattex 0.11.0            (reported by lattex:dogfood)
```

A pin that must be hand-edited every release is a pin that is wrong between releases.

#### New: `dockerDogFoodflow.md`, the container flow end to end

A detailed walkthrough of running LatteX in a box: the three build stages setting by
setting, verification in widening circles, the tag convention (throwaway `local`,
`main-<sha>` which by convention is not re-pointed, the moving `dogfood` alias), how to tell your image has gone
stale, the watch-mode job lifecycle, one-shot mode, and troubleshooting. `README.md`
gains a matching setup section.

Two things in there are worth knowing even if you never read the rest:

- **A version string names what someone *declared*; a `main-<sha>` tag is the only thing
  linking an image back to a *commit* — and it is a convention you keep, not one Docker
  enforces.** `0.11.1` is the standing proof of the first half: a jar declaring it circulated
  widely, `0.12.0`'s notes withdrew it, and no such tag exists in this repository at all. The
  second half is why the document fences the build before naming the tag: `docker build .`
  ships your working tree, and any tag can be re-pointed at any image afterwards.
- **Re-pointing `lattex:dogfood` does not update a running container.** A container binds
  to the image *ID* it was created from, so `docker restart` keeps serving the old build.
  There is no visual tell: a container keeps the image *reference string* it was created
  with, so `docker ps` goes on printing `lattex:dogfood` however far the tag has moved.
  Compare the IDs instead — `docker inspect -f '{{.Image}}' <name>` against
  `docker image inspect lattex:dogfood --format '{{.Id}}'` — and recreate the container when
  they differ. The check that describes what is actually serving you is
  `docker exec <name> java -jar /opt/lattex/lattex.jar --version`.

---

## 0.12.0 — 2026-08-06

**The first TAGGED LatteX release.** Every prior version number named a moving
target: the repo carried no release tags at all — only `retired/*` branch markers —
so `0.11.0` meant "whatever `src/main` happened to be that day". On 2026-08-06 main
declared `0.11.0` while sitting **38 files / +4887−671** away from the 0.11.0 cut
(`963121f`), and two consumers pinning that string days apart got different bytes.
Stafficy, meanwhile, vendored `lattex-0.11.1.jar` — a version with no mainline
lineage at all, existing only as two retired branch tips.

`0.12.0` is a commit that declares the bare version **and carries the matching
annotated tag**. That is what makes it pinnable: `lattex-0.12.0` names one tree,
permanently. Consumers should pin only a tagged release. Withdrawn: `0.11.1` is not
a LatteX release and must not be pinned.

Contents are the post-0.11.0 landed set, chiefly the doc-truth slice — the README
corpus figure now DERIVED from the ratchet floor rather than hand-copied, a
version-pin guard on the corpus claim, and the `fxContainerAttrs` deprecation
re-keyed to a CONDITION instead of a date that had already passed four releases
earlier — plus the unmapped-code-point diagnostic, which names the characters the
font could not render instead of silently drawing `.notdef` boxes under a
confident OK.


### Example galleries contain their formulas (visual bug fix)

- **A wide formula no longer renders outside its card.** The shared example-page
  style fixed one axis — `height: 120px; width: auto` — and left the other
  unbounded, so an SVG scaled to a fixed height took whatever width its viewBox
  aspect ratio implied. At the 204px card content width, anything wider than
  about 1.7:1 spilled onto the page background: `a + b = c` (4.65:1) rendered
  558px wide and put **177px over each edge**, with the "a +" and the "=" sitting
  entirely off the card while the caption stayed neatly inside. Five of the ten
  gallery cards were affected.
- **Both axes are now constrained** with `max-width`/`max-height` and auto sizing,
  so the viewBox aspect ratio is preserved and each formula fits inside whichever
  limit binds first. The card additionally carries `min-width: 0`, because a grid
  item defaults to `min-width: auto` and grows to fit its content — without that
  the card expands and the SVG's `max-width: 100%` resolves against a box that has
  already given way.
- **Scope is wider than the symptom.** `galleryPage(...)` is the shared template
  behind seven committed example pages, not just `gallery.html`. The other six had
  the same latent defect and merely lacked a formula wide enough to spill, so all
  seven are regenerated. The repair is in the generator; `examples/*.html` is
  written by the example tasks and a hand-edit would match no actual build.

### Whole-corpus identity gates now cover the documented array-center form

- **The two whole-corpus SHA-256 ratchets are pinned to all 187 authorized rows.**
  The `array[c]` compatibility repair added one renderable corpus row after the
  earlier 186-row Tier-2 capture, but its focused review lane did not advance the
  two aggregate hashes, leaving main red. A causal control removes only that new
  row and reproduces both prior hashes exactly; the repaired pins therefore admit
  the reviewed corpus growth without changing runtime code, corpus contents,
  folding order, thresholds, or assertion strength.

### The groupmap sidecar grammar is now a producer-side build contract

- **A dedicated test class pins the exact `data-lx-groupmap` serialization grammar
  consumed downstream.** The Stafficy MD->HTML sanitizer's `MathMarkerConverter.GROUPMAP_VALUE`
  enforces `^[0-9]+:[0-9]+(,[0-9]+)*(;[0-9]+:[0-9]+(,[0-9]+)*)*$` and silently strips the
  attribute when a value fails to match. `GroupmapGrammarContractTest` pins that same
  pattern as a named constant on the producer side, drives it against real nested-fence
  fixtures (including a 3-rank cascade) and the whole vendored parse corpus, and asserts
  the fail-honest empty-string cases never degrade into a near-miss non-empty value — so a
  grammar-changing edit to `SvgEmitter.groupmap` breaks LatteX's own build before the
  cross-repo drift ever reaches the sanitizer.

### Long-tail wild-corpus notation now fails honestly or renders directly

- **stmaryrd double brackets are native symbols.** `\llbracket` and
  `\rrbracket` render STIX Two Math's dedicated U+27E6/U+27E7 glyphs with
  opening/closing atom classes. Five exact `math.PR` expressions from the
  2026-07-23 survey are now in the wild-corpus pass-set ratchet.
- **`array` consumes its documented vertical-position option.**
  `\begin{array}[t]{...}`, `[b]`, and `[c]` are parsed before the mandatory column
  specification. LatteX renders an array as a standalone formula, so it
  intentionally ignores the surrounding-baseline choice; empty, multi-letter,
  and unknown values fail loud instead of leaking into cells.
- **Standalone unresolved references stay visible without pretending to resolve.**
  `\ref{key}` renders `??` and `\eqref{key}` renders `(??)`. The mandatory key
  is consumed but never emitted into SVG or accessibility text. LatteX has no
  document-level label resolver; references inside `\text{...}` remain a named
  unsupported-command error rather than silently flattening control text.

### Pull requests now expose exported-API growth mechanically

- **CI diffs the compiled surface, not merely `module-info.java`.** For every
  pull request, a base-to-merge-candidate gate selects the packages exported by
  each JPMS descriptor, then derives their accessible public/protected types and
  declared fields, constructors, and methods from class-file visibility. This catches a
  package move that forces internal members public while leaving the descriptor
  byte-identical—the exact failure mode found during the `MathStyle` move.
- **Additions require an exact, reviewable declaration.** An unrecognized
  fully-qualified signature fails the build; intentional additions use an
  exact-line ledger with no patterns or wildcards. Only lines newly added by the
  current pull request authorize its diff, and unused new declarations fail, so
  ledger history cannot pre-approve a later reintroduction. Removals are
  reported but do not fail this addition-focused gate.
- **The detector carries causal controls.** Its self-test reproduces the original
  three-method widening and names every leaked signature, passes after those
  helpers are relocated out of the exported enum, and proves that deliberately
  added public and protected methods fail while `module-info.java` is unchanged.

### A modular consumer can now catch LatteX's render failures (public-contract fix)

- **The documented exception was unnameable from a module.** `LatteX.render`'s javadoc
  publicly documented `@throws com.lattex.parse.MathSyntaxException`, but `module-info`
  exports only `com.lattex.api`. A consumer with its own `module-info` doing
  `requires com.lattex` got `package com.lattex.parse is not visible` — it could not name
  the type it was documented to catch. The only fallback was `IllegalArgumentException`,
  which `renderFragment` ALSO throws for a non-finite `fontSizePx`, so a modular consumer
  could not distinguish *"your LaTeX is malformed"* from *"you passed a bad parameter."*
- **New exported supertype `com.lattex.api.LatteXException`.** The hierarchy is now purely
  additive at the top: `IllegalArgumentException → LatteXException → MathSyntaxException`.
  `MathSyntaxException` is unmoved, still `public final`, still thrown from exactly where it
  was — only its `extends` clause changed. Existing callers catching it by name, and callers
  catching the broader `IllegalArgumentException`, are unaffected.
- **The module fence is NOT widened.** `module-info` is byte-identical; `com.lattex.parse`
  remains unexported. A test compiles two *real* modules against the built modular jar and
  asserts both directions — that catching `LatteXException` compiles and works, and that
  naming `com.lattex.parse.MathSyntaxException` still fails with "not visible". If the fence
  is ever widened, that negative case goes red.
- **`serialVersionUID` on `MathSyntaxException` is bumped 2 → 3.** Inserting a superclass is
  an incompatible serialization change (a class's position in the hierarchy is part of its
  serialized form). Nothing in LatteX serializes exceptions, so this is theoretical — but the
  bump makes any such attempt fail as a named `InvalidClassException` instead of an obscure
  hierarchy mismatch.
- **Known limit:** `caretString()`, `offset()`, and `source()` remain declared on the concrete
  `MathSyntaxException`, so a modular consumer can catch every failure but cannot reach the
  caret data. Use `renderWithDiagnostics` (never throws, returns the caret as data through
  exported types) from inside a module. Lifting those accessors onto the exported supertype is
  a candidate follow-up, deliberately not bundled here.

### `cancel` now works through the `tryRenderMath` seam (bug fix)

- **The split-wrapper seam stamped `cancel`'s container hook without its glyph
  data.** `LatteX.render`'s producer gates the `data-lx-glyphmap` sidecar on the
  shared `usesGlyphmap` predicate (thread **or** cancel), but `tryRenderMath` —
  the sanctioned path for a consumer that builds its own wrapper element — still
  carried a literal `Effect.THREAD` check from before `cancel` existed. A
  `cancel`-authored expression through that seam therefore received the hook with
  an EMPTY glyphmap, and `cancel` reads that sidecar to find the code point
  occurring exactly twice. The effect was **silently inert** for exactly the
  consumer the seam exists for — no exception, no warning, no visible failure.
- **Both producers now share one gate**, which is what `usesGlyphmap`'s own
  contract always claimed ("one producer for the stamping gate so the two
  semantic effects can never drift"). The stale thread-only wording in the
  `tryRenderMath` javadoc and in one `openTag` comment is corrected to match.
- Output for `thread`-only and effect-free expressions is unchanged.

### Trusted, progressively enhanced equation transitions

- **Hosts can present one equation and an alternate form without weakening the
  static SVG contract.** `InteractiveMath.render(fromLatex, toLatex)` renders
  both endpoints independently through the existing renderer and returns a
  typed `InteractiveResult`. This first release uses an honest
  whole-expression FLIP/crossfade; it makes no per-glyph morph claim and adds
  nothing to the author-controlled `\lx` grammar.
- **Failure is typed, bounded, and fail-soft.** `INTERACTIVE` requires two
  successful exact endpoints, `STATIC_FALLBACK` returns the one usable static
  SVG when only one endpoint succeeds, and `FAILED` carries no partial markup.
  Combined source, per-endpoint output, and final-component sizes have
  independent caps. A pinned validator admits only LatteX's current
  `svg/g/path/rect` subset and rejects handlers, links, URL-bearing values,
  scripts, and widened attributes before assembly.
- **Interaction is accessible progressive enhancement.** Separately bundled
  CSS and JavaScript add hover preview and an explicit keyboard/click control,
  keep ARIA and inert state synchronized, honor reduced motion, support
  idempotent scoped initialization and teardown, and release detached or
  adopted components. With CSS but no successful JavaScript initialization,
  both labeled endpoints remain visible and the hidden control creates no
  false affordance.
- **The runtime stays version-locked to the renderer.** Hosts can read the
  assets through `InteractiveMath.runtimeJs()` and
  `InteractiveMath.stylesCss()` or extract them from the same JAR they render
  with. Both resources are registered in GraalVM native-image reachability
  metadata. Transition duration defaults to 240 ms and is bounded to
  0–2000 ms; fluid endpoint options remain rejected until their wider SVG
  style surface is deliberately admitted.

### Opt-in rendered diagnostic cards

- **Hosts may render a failed formula in place without changing the default.**
  `LatteX.renderWithDiagnostics(String, RenderOptions)` is the new option-aware
  overload, and `RenderOptions.defaults().withRenderedErrors(true)` enables a
  compact failure card. The existing overload still delegates to defaults and
  still returns `""` on failure; successful output is byte-identical to
  `LatteX.render(source, options)`, including macros, source styling, scale,
  color, math style, and the host's fluid flag.
- **The card is bounded, inert, and fail-soft.** It draws direct `TextRun` and
  rule geometry through the existing capped SVG emitter—never by reparsing a
  diagnostic as LaTeX—and stays inside the established `svg/g/path/rect`
  alphabet. It displays only a stable outcome token, a capped diagnostic
  message, and one capped source-line excerpt with a reanchored caret. It never
  displays diagnostic detail, exception cause/class, the complete raw source,
  or the raw caret block. A malformed row is replaced or omitted; any secondary
  parse/layout/emit failure returns the same diagnostics with an empty SVG.
- **The gate belongs to the host.** `\lx[...]` cannot set or clear it, every
  `RenderOptions` copy method preserves it, and an explicit six-argument
  compatibility constructor keeps pre-feature source calls default-off. The
  throwing APIs, CLI, Docker worker, and served integrations do not flip their
  defaults. `examples/rendered-error.html` and its committed BrewShot Chromium
  receipt (`examples/rendered-error.png`) document the opt-in path.

### One typed command authority (Marlow/Confluence audit)

- **Parser dispatch, command enumeration/examples, did-you-mean candidates, and
  user-macro reservation now share one typed descriptor registry.** Each accepted
  control sequence owns its normalized name, grammar kind, handler identity,
  index metadata, output role, and macro policy there. The generated command
  index now covers structural and contextual commands such as `\boxed`,
  `\cancel`, `\bra`, `\prescript`, and `\bordermatrix`, not only table-backed
  symbols; the previously hidden delimiter-only `\vert` is indexed and reserved
  too.
- **Unknown commands have a typed reason.** `MathSyntaxException` distinguishes an
  unknown command from an unknown environment internally, without parsing its
  message or widening the exported module API, and nested text/math context
  preserves that reason. The established base failure text and source offsets stay
  intact; suggestion hints intentionally cover the complete registry now.
- **Built-in macro reservation is stricter by design.** Names the old
  hand-maintained deny list missed — including `\vert`, `\middle`, and `\cr` —
  can no longer be shadowed by user macros. Previously valid expressions that do
  not shadow a built-in retain their parse/render behavior and rendered bytes;
  inputs that relied on those shadowing loopholes now fail with the established
  additive-only “built-in command” error.

### Docker distribution: preserved CLI plus an atomic input/output worker

- **One Java 25 image now supports both the existing CLI and a long-running
  folder worker.** The multi-stage build uses the checked-in Gradle wrapper,
  installs immutable renderer/worker jars under `/opt/lattex`, copies no test or
  BrewShot dependency into the runtime, and defaults to non-root UID/GID 10001.
- **The old CLI contract is unchanged.** `cli` is an explicit container mode,
  while no-mode argv/stdin remains a compatibility path; help, version, batch,
  output-file, render-error, and stdout semantics still come from the shipped
  `lattex` jar. Because `cli` and `watch` are reserved as the first container
  argument, literal expressions with either spelling use `cli cli` or
  `cli watch`. `cli --input FILE` is a thin mounted-file-to-stdin adapter.
- **Watch mode uses durable folders rather than filename suffix mutation.** It
  atomically claims visible direct-child `.tex` files from `/lattex/input` into
  `input/processing`, atomically publishes complete SVGs under `/lattex/output`,
  and preserves original source names under `input/finished` or `input/failed`.
  UUID claim directories keep the original name in a separate path component,
  so near-limit ASCII and multibyte filenames cannot terminate or restart-poison
  the worker. Restart recovery, duplicate-worker races, spaces/multiline sources,
  partial upload exclusion, bounded diagnostic fallback, and no-overwrite
  collision handling are mechanically covered by the Docker smoke.
- **Failures are fail-honest.** A failed job leaves no success-shaped SVG, emits
  only a bounded non-secret error code, and retains the original source in the
  failed folder. Input is mounted read-write only for watch mode; CLI input can
  remain read-only.

### BrewShot 0.9 test-harness refresh

- **The vendored, test-only BrewShot harness moves from 0.8.0 to 0.9.0.** The
  replacement was built twice from BrewShot main commit
  `0e2289dbb42455b559d345393119f3836021f23c`; both clean builds produced SHA-256
  `405ad143fb143e739cf7979510b435a73df5ad2ddd2e960529ff588cb298307d`.
  LatteX's zero-runtime-dependency artifact is unchanged.
- **Local browser behavior is now explicit for contributors.** The normal test
  suite launches headless Chrome when it is available, BrewShot 0.9 supplies the
  macOS-safe `--no-startup-window` default, local no-Chrome runs assumption-skip
  browser pins, and CI keeps those pins mandatory with
  `LATTEX_REQUIRE_BROWSER=1`.

### The BrewShot gallery now covers the executable effect surface

- **All 29 production effects now have a declared visual specimen.** The gallery
  contains 28 motion GIFs plus the deliberately static `thread` interaction
  reference; its prose now distinguishes the 28 ordinary-runtime effects from
  the host-flagged `unfold` effect instead of claiming every interaction is the
  same autoplay GIF.
- **The four real gaps are captured through their production paths.** BrewShot's
  compositor stream keeps `inkdrop`'s body overlays in frame, trusted moving
  pointer input drives `refraction`, `cancel` records its deterministic semantic
  strike/ghost, and `unfold` is rendered with interactive expansion enabled and
  filmed through both trusted click directions.
- **Coverage drift now fails headlessly.** A manifest is checked against every
  non-`NONE` `Effect`, every declared asset must exist, representation and file
  type must agree, and `examples/GALLERY.md` must link the matching directive and
  artifact. Adding an enum value without documenting and photographing it can no
  longer leave a false "complete gallery" claim behind.
- **Supported regeneration also refreshes the executable example pages.** The
  effects and thread previews now carry the current `cancel`/`unfold` runtime,
  while the generated symbol index covers all 551 typed-registry commands,
  including `\aa` and `\underparen`.

### CLI stdout failures now fail honestly

- **One-shot and batch output no longer report success after `PrintStream` swallows
  a write or flush failure.** Every stdout completion point now checks the stream's
  sticky error state; a closed consumer or broken pipe exits `1` and emits one
  bounded stderr diagnostic. Exception text is not echoed.
- **Batch failure preserves an explicit prefix contract.** Each NUL-terminated record
  is flushed and checked before the next is emitted. On the first stdout failure,
  stderr reports how many complete records were confirmed; the current record may be
  incomplete and later records are not emitted. Malformed expressions retain their
  existing isolation behavior: their in-place error records do not abort siblings.
- **Healthy output is byte-identical, and existing success/render/usage exit meanings
  are unchanged.** The new nonzero path applies only when stdout cannot be delivered.

### fx runtime — bounded effects + detached-element lifecycle

- **`constellation` is bounded.** The star map now honours a global star budget
  (total stars are capped however many glyph `<path>`s the equation has — the old
  sampler was per-path only, 3–14 stars each, with no ceiling), and joins stars via a
  spatial grid instead of an O(S²) all-pairs nearest-neighbour scan. The per-frame
  radial gradient — previously re-allocated for **every** visible star on **every**
  animation frame — is baked once into a reusable sprite and blitted with `globalAlpha`.
  Within budget the star map is unchanged; over budget it downsamples evenly across the
  whole equation.
- **`thread` hover is O(1) per glyph.** Hovering a token used to call
  `group.indexOf()` for every path on every `mouseenter` (a large repeated-token group
  approached O(P²) per hover); each path now carries an integer group id, so lighting a
  token's occurrences is a constant-time membership check. The glyphs that light are
  exactly the same.
- **Perpetual effects tear down when their element leaves the DOM.** `hologram` (an idle
  interval + resize listener + body overlay) and `neonsign` (a self-rescheduling flicker
  chain) were cleaned up only on real page scrolling — so removing an equation from a
  no-scroll SPA view leaked the interval/timeout and listeners forever. They now stop
  their perpetual work as soon as the host element is disconnected (`el.isConnected`),
  and a new **`window.LatteXFx.destroy(el)`** ends a live show immediately and
  idempotently. No new `data-lx-*` attributes; the visible effects are unchanged.

### Font/emission hot paths are memoized — output byte-identical (Marlow audit LTX-03)

- **Immutable font hot paths are now cached, so a render stops re-decoding the same
  glyph.** Per-glyph outlines (`SfntFont.outline`) and per-glyph SVG `<path d>` strings
  (`SfntFont.glyphPathData`) are memoized on the shared immutable font, keyed by glyph id
  with cardinality bounded by the font's glyph count. The three emission consumers within a
  render (SVG, `glyphmap`, `groupmap`) and repeat renders now share one decoded outline and
  one path string per glyph instead of reparsing the same `glyf` run many times each pass
  (~116× for outlines, ~271× for path data). The cmap format-12 lookup also moved from a
  linear group scan to a binary search.
- **Zero observable change.** Every renderable surface is byte-for-byte identical to the
  pre-caching tree — pinned by a whole-corpus SHA-256 ratchet over `render`/`renderInline`/
  fragment/`glyphmap`/`groupmap` for the full `PARSES-NOW` corpus, plus a cmap-sweep golden
  and cache-hit-equals-miss/no-collapse gates. The caches remain streaming-safe (the output
  cap still refuses a runaway during growth) and are raced from cold under a barrier to prove
  a single-producer, non-corrupt first access.

### Output size cap is now a hard postcondition (Marlow audit LTX-01)

- **The documented 2,000,000-character SVG output ceiling is enforced as a true
  postcondition, not a loop-top check.** The `<svg>` wrapper, streamed glyphs, rules,
  and the `glyphmap`/`groupmap` sidecars all append through one capped sink, with a
  final assertion before any artifact is returned. Previously the cap was checked only
  at the top of the glyph loop, so a rule-dominated formula (thousands of empty
  `\boxed{}`) could return a ~2.6M-character SVG with an `OK` diagnostic. Such input now
  fails loud with `OUTPUT_CAP_EXCEEDED` and yields no partial or oversized artifact.
- **Glyphs are streamed, not pre-materialized.** Outlines are decoded and appended one
  at a time, so oversized input is refused *during* growth rather than after buffering
  the whole path graph. Rendered output is byte-identical for all compliant input.
- **Non-finite coordinates are refused through the typed channel** — a `NaN`/`Infinity`
  coordinate raises rather than emitting a literal `"NaN"`/`"Infinity"` into the SVG.

### Stretchy-glyph assembly is linear and work-bounded (Marlow audit LTX-02)

- **Extensible stretchy glyphs (wide arrows, over/under-braces and accents) compute
  their extender repeat count in closed form and build the assembly once**, replacing an
  O(R²) rebuild-and-rescan loop that grew quadratically with the required width. Rendered
  output is byte-identical for every well-formed input.
- **Generated assembly pieces are charged to the layout work budget**, so a shallow AST
  can no longer create effectively unbounded layout work. A pathological case where the
  extender advance did not exceed the overlap (hostile font-part data) previously looped
  forever; it now fails loud with `OUTPUT_CAP_EXCEEDED`.

### CLI: streaming stdin/`--batch` instead of buffering the whole input (Marlow audit LTX-09)

- **stdin and `--batch` records are read incrementally, with a per-record cap
  enforced DURING the read.** The CLI used to `readAllBytes()` stdin whole before
  checking anything — `MathParser`'s 100,000-char cap runs only after parsing
  starts, and only per formula, so a multi-gigabyte stdin (or a single giant
  `--batch` record) could exhaust process memory before that cap was ever
  reached. A new `DelimitedRecordReader` decodes UTF-8 incrementally and throws
  the moment a record's decoded length exceeds `MathParser.MAX_SOURCE_LENGTH`
  (now `public`, single-sourced so the two can never drift). The cap is checked
  on each record's RAW length, before any caller-side `strip()` (fail-closed on
  whitespace-padded transport). The memory bound is CONSTANT, not zero
  read-ahead: accumulated record CONTENT stops at cap+1 units (the char that
  trips the check), and the decoder's own read-ahead is bounded to one decode
  buffer past it — a short remaining suffix may fall entirely within that buffer,
  but it is never an unbounded read of the whole stream, however large the input.
- **`--batch` output is now progressive.** Records are rendered and flushed to
  stdout one at a time as they're read, instead of splitting the entire input
  into an array before producing the first result. Order and per-record error
  shape (`lattex: error: …`, isolated to that record) are unchanged; a
  well-formed batch's output is byte-identical to before. A dead downstream
  consumer (broken pipe) now ends the batch loud via `PrintStream.checkError()`
  instead of spinning an unbounded stdin read into a closed pipe.
- **Aggregate policy: no cap on record count or total batch size — only a
  per-record cap.** Nothing is accumulated across records (peak memory is one
  record + its rendered output, not the input size), so an unbounded number of
  records is a time/CPU concern for the caller, not a memory one. This is a
  deliberate choice, not an oversight — see the javadoc on `Main.runBatch` and
  the streaming note in SLOWSTART.md Scenario 7.
- **One narrowing of `--batch`'s error isolation:** an individual malformed
  expression still isolates and the batch continues, exactly as before. An
  **oversized** record (over the 100,000-char cap) now aborts the rest of the
  batch instead of being skipped-and-continued — locating where the next record
  starts would require reading past the cap that was just enforced, which is
  the exact unbounded read this change exists to close. Every record already
  produced before the oversized one has already reached stdout.
- **No change to rendered output for well-formed input.** Verified against a
  byte-identity golden captured from the pre-streaming implementation, plus a
  dedicated split-semantics test proving the streaming NUL/newline record
  boundaries (trailing delimiter, empty records, leading delimiter, a single
  record with no delimiter) exactly match the old `String.split(delim, -1)`
  behavior.

### Output-boundary legality + public-boundary validation

- **One shared code-point legality policy at every output boundary.** SVG aria text,
  MathML, `aria-label`/`a11y.label`, and `data-lx-*` values now all run through a single
  policy *before* their format-specific escaping (which then happens exactly once):
  illegal C0 control characters other than legal XML whitespace (`\t`/`\n`/`\r`) are
  **stripped** (matching what the SVG path already did), and an **unpaired UTF-16
  surrogate fails loud** as malformed input. Previously the three surfaces disagreed —
  `toMathML("x\u0000y")` emitted a raw NUL (not well-formed XML) while the SVG path
  stripped it, and a quoted `a11y.label` could land a NUL in the styled-HTML output.
  Legal whitespace and well-formed astral pairs are untouched, and **clean input renders
  byte-identically** (the SVG goldens are unchanged).
- **Semantic text is stored raw and escaped once at the boundary.** The `a11y.label` and
  the plottable `data-lx-graph-expr` body used to be HTML-escaped at parse time (stored
  pre-escaped); they are now stored raw and escaped only where they are stamped onto the
  container, so there is no double-escape hazard and one legality policy governs them.
- **`renderFragment(latex, fontSizePx)` validates its size.** A non-finite (`NaN`/`Infinity`),
  zero, or negative `fontSizePx` — which used to flow straight into the metrics and output —
  now throws `IllegalArgumentException`. The accepted upper bound, `LatteX.MAX_FRAGMENT_FONT_SIZE`
  (`= RenderOptions.MAX_SCALE × 40 = 800`), is consistent with the render scale ceiling.
- **The public result records enforce the invariants their javadoc promises.** `RenderedMath`
  (order-preserving immutable attribute map, non-null SVG), `MathFragment` (non-null markup/
  glyphmap/MathML, finite non-negative metrics), `InlineSvgResult` (non-null SVG, finite
  non-negative baseline metrics), and `RenderResult` (non-null diagnostics) now reject invalid
  construction instead of silently holding a value that breaks their contract.

### `RenderOptions.fluid` — scale-to-fit display math (opt-in)

- **Display math that never overflows its container.** Opt in with
  `RenderOptions.defaults().withFluid(true)` and the outer display `<svg>` gains **one**
  sizing rule — `style="width:100%;max-width:<natural>px;height:auto"` — so the equation
  downscales in a container narrower than its natural width and never upscales past it
  (the unchanged viewBox keeps the aspect ratio). Presentation-only: zero layout changes,
  and stripping that one attribute restores the fixed-size output byte-for-byte. This is
  scale-to-fit (what shrink-to-fit sizing gives you), **not** line-breaking.
- **Default off = byte-identical.** Without the flag, every entry point's output is
  byte-identical to 0.11.0. Inline math (`renderInline` / `renderInlineResult`) and
  `renderFragment` are structurally flagless and stay fixed-size — baseline seating
  depends on it. The sizing rides the `<svg>` element only; the `.lx-math` container's
  attribute surface is untouched, and `fluid` is a HOST flag, not an `\lx` key — an
  author can never enable it from formula source.
- **Stafficy `/docs` does not consume fluid yet — deliberately.** Its sanitizer strips
  the `style` attribute (no `style` entry in the svg allow-list), so a fluid render is
  provably byte-identical to fixed there; the `/docs` carve-out is a separate two-sided
  change (sanitizer grammar + explicit opt-in) tracked as its own plan. Standalone
  consumers (any plain browser/embedding host) get fluid today.

### Silent-flatten fixes — commands in `\text{…}` fail loud; `aligned`/`split` position argument parsed

- **An unknown command inside `\text{…}` now fails loud instead of silently flattening.**
  0.11.0 served `\text{blah \frac{a}{b}}` as the literal characters "blah \fracab"
  (braces dropped, no error) — a real-world `\text{…\eqref{elliptic}}` reached readers
  as "\eqrefelliptic". The supported-in-text set is now explicit: plain text runs
  (spaces preserved), the `\$` literal-dollar escape, invisible grouping braces, and
  nested math via `$…$`. Any other command token in a text run raises
  `Unknown command in \text: \frac — commands are not expanded in text; wrap math in $...$`
  (an `UNSUPPORTED_CONSTRUCT` outcome, same voice as the math-mode unknown-command error).
- **`aligned`/`split` parse the optional `[t]`/`[b]`/`[c]` position argument.** 0.11.0
  rendered `\begin{aligned}[t] a&=b \end{aligned}` with the bracket as visible math
  content (aria-label "row 1: [ t ] a, = b") — inconsistent with `array`, whose `[t]`
  fails loud. The argument is now read and **ignored** for display (it anchors the box
  against a surrounding text baseline, which standalone SVG output does not have);
  anything else in the bracket fails loud, matching `array`'s argument discipline.
  An `aligned` without the argument renders byte-identically to 0.11.0.

### Text-mode control-symbol escapes — the residual from the `\text{…}` fail-loud fix

- **`\%`, `\#`, `\_`, `\&`, `\{`, `\}` now decode inside `\text{…}` instead of
  keeping a stray backslash.** The fail-loud fix above only caught commands (a
  backslash followed by an ASCII letter) and `\$`; a non-letter escape like `\%`
  fell through neither loud nor decoded — `\text{50\%}` served the literal
  characters "50\%" and `\text{tag\#1}` served "tag\#1" (Marlow audit LTX-12).
  That silent-wrong output is closed the same way the letter-command case was:
  the supported-in-text set is now fully explicit — `\$` `\%` `\#` `\_` `\&`
  `\{` `\}` decode to their literal character, `\,` (thin space) decodes to a
  plain space (text runs have no sub-em spacing unit — real corpus formulas
  like `\mathrm{m\,s^{-1}}` rely on it for unit spacing), and every other
  backslash sequence fails loud with the same `Unknown command in \text: …`
  shape, including `\\` (a line break in real LaTeX; LatteX text runs are
  single-line and have no line-break primitive, so it is rejected rather than
  silently becoming a space or vanishing) and a trailing lone `\`. One decode
  table now backs the MathML `<mtext>`, the accessible description, and the
  SVG `aria-label` — all three read the same decoded string from one shared
  traversal, so they can never disagree.

### `unfold` fx effect — a bounded `\sum` blooms into its terms (opt-in, flag-gated)

- **`unfold` — click a `\sum` open into its explicit terms.** `\lx[fx.click=unfold]{\sum_{i=1}^{4} f(i)}`
  swaps to `f(1)+f(2)+f(3)+f(4)` on click (the outgoing form is hidden immediately, then the
  incoming one fades in — a swap with a fade-in, not a simultaneous cross-fade), and collapses
  back on the next click. This is
  the **first** effect that needs LatteX to *compute* new material (every prior effect only
  re-presents glyphs already in the emitted SVG) — the page-side runtime cannot lay out LaTeX,
  so the expanded form is **pre-rendered by LatteX** into a hidden sibling `<svg>` inside the
  same `.lx-math` span.
- **Doubly gated — opt-out by default; LatteX stays a pure typesetter unless you ask.** The
  numeric-expansion pass (`SumExpansion`) runs **iff** the host enabled the new
  `RenderOptions.interactiveExpansion` flag (**default `false`**) **and** the equation carries
  an `fx.*=unfold` directive. With the flag off — the default — the pass never runs, an
  `unfold` directive degrades **inert** (the sum typesets normally, no payload, no marker), and
  a plain page pays zero cost and gains zero new DOM surface. Enable it per host via
  `LatteX.renderStyledHtml(latex, RenderOptions.defaults().withInteractiveExpansion(true))`.
- **Honest, bounded scope (fail-inert everywhere else).** `\sum` only, **literal-integer**
  bounds, a single letter index, a **bare** trailing summand (a top-level trailing `+`/`-`/`=`
  degrades inert rather than folding `+C` into every term), at most **12 terms**. Substitution
  is by atom **code point on the parsed tree**, so the `i` inside `\sin`/`\lim` is never touched
  (a naive regex over the source would corrupt `\sin`). Symbolic/`\infty` bounds, `\prod`/`\int`,
  index expressions, and staggered term-by-term sprout are deferred.
- **Contained payload.** The pre-rendered svg rides the same layout+emit path (so it is
  independently within the minimal `svg/g/path/rect` alphabet) and is hidden in a wrapper span
  (`.lx-fx-expanded`), never via an svg attribute the emitter contract rejects. One small
  renderer-derived marker `data-lx-fx-expand="<term-count>"` pairs the interaction with the
  payload (added to the container allow-list). A new containment test audits the payload svg with
  the SAME S8 auditor and asserts exactly two `<svg>` and no new element type.
- **Element-anchored runtime.** The payload is a sibling *inside* the span, so it rides
  scroll/reflow for free — no `position:fixed` overlay, hence (unlike `cancel`) no
  `scrollKillable` teardown. The toggle is idempotent; reduced motion snaps instantly.

## 0.11.0 · 2026-07-21 — the corpus frontier closes (100%: `\aa` + `\bordermatrix`) + the `cancel` fx effect

### `cancel` fx effect — the third semantic effect

- **`cancel` — matching factors strike out and puff away.** The pedagogical sequel to
  `thread` ("same token") and `precedence` ("what happens first"): `cancel` answers "these
  annihilate." A source code point that appears **exactly twice** is treated as a
  cancelling pair — the two glyphs get a diagonal strike (echoing the author `\cancel`
  filled-polygon look) and then puff away, an opacity fade plus a placement-composed scale
  bump, settling to a faint grayed ghost (`opacity ≈ 0.18`) so "cancelled" stays legible
  instead of leaving a broken-looking bare bar. Slice 1 is `fx.enter=cancel` (deterministic,
  capture-friendly); e.g. `\lx[fx.enter=cancel]{\frac{x}{x}}`.
- **Zero new container surface.** `cancel` reuses the SAME `data-lx-glyphmap` sidecar
  `thread` reads — no new `fx.*` key, no new `data-lx-*` attribute. The stamping gate
  (`usesGlyphmap`) now emits the glyphmap for a `thread` **or** `cancel` effect; the
  container allow-list is unchanged, and `ContainerDriftTest` proves cancel adds nothing.
- **The strike rides a body overlay, never the inner `<svg>`.** Each strike is a diagonal
  line on a `position:fixed`, `pointer-events:none` body `<svg>` (tagged
  `data-lx-fx-overlay="cancel"`, resolveColor-coloured), positioned from each glyph's
  `getBoundingClientRect`; the glyph puff composes its scale with the placement transform
  via `setPathDelta`/`pivotScaleDelta` (never raw `style.transform`, which would clobber the
  placement). The containment contract holds — the inner `<svg>` gains no new element. The
  overlay tears down after the puff, leaving only the grayed ghost; replay is idempotent.
- **Fail-honest v1.** The glyphmap does not encode numerator-vs-denominator position, so
  exactly-twice fires on `x + x` as well as `\frac{x}{x}` — a strong proxy for cancellation,
  documented honestly. A code point occurring 3+ times, or with unequal multiplicity
  (`x^2/x`), is **inert** (the whole-expression fail-honest posture `precedence` takes).
  Reduced motion snaps to the static struck-and-grayed end-state with no puff frames.
  True fraction-bar-aware pairing (needs a position-tagged sidecar) is a deferred follow-up.

---

### Corpus frontier close-out — `\aa` + `\bordermatrix` (100% `PARSES-NOW`)

The last two `NEEDS-PARSER-NODE` rows are gone — the tiered LaTeX-math corpus
([`examples/corpus.md`](examples/corpus.md), driven from `corpus.tsv`) is now
**100% `PARSES-NOW`** (181/181), with zero robustness bugs.

- **`\aa` — the letter å (a-with-ring, U+00E5).** Not `\mathring{a}` (which
  composes a *ring accent* over an `a`): `\aa` is a single **precomposed code
  point**, so it rides the ordinary symbol path as a bare Ord atom. The bundled
  STIX Two Math font carries the precomposed glyph (verified: U+00E5 → `aring`),
  so this is an honest single-glyph token — `SymbolCoverageTest` asserts the glyph
  is real (never a `<text>` fallback), and a parse test pins that `\aa` is *not*
  node-equal to the `\mathring{a}` accent tree.

- **`\bordermatrix{…}` — Knuth's bordered matrix.** The body is a rectangular
  grid wrapped in big parentheses (the `pmatrix` fence machinery); the **column
  labels sit above** the body columns and the **row labels sit to the left** of
  the paren fence, both *outside* it. The header row's first cell is the
  (conventionally empty) **corner**; each later row's first cell is that row's
  label. Unlike the `\begin{env}…\end{env}` matrices, `\bordermatrix` takes a
  single **brace argument** whose `&`/`\\` content is run through the same
  row/cell splitter, terminated by the closing `}`. It is a **new `BorderMatrix`
  node**, not a `Matrix` extension: a `Matrix`'s fence wraps the *whole* grid,
  whereas a bordered matrix's fence wraps only the body sub-grid with labels
  outside it — a distinct geometry that would otherwise force optional label
  slots and a "fence-only-over-inner-cells" mode onto every `Matrix` consumer
  (this mirrors the choice to reuse `Matrix` for `CD` *only* because a CD is still
  a fenceless rectangular grid). A geometry oracle pins the invariants: row
  labels' ink is left of the left paren's ink, column labels' ink is above the
  body's top ink, and every body cell's ink is inside the fence. Negative control
  (pinned): with no leading `&`, the header's first cell stays the corner slot,
  not a column label.

## 0.10.0 · 2026-07-20 — user macros (L8) + bundled physics pack, the cancel family, `\underparen`

### `\underparen`

- **`\underparen{…}` — the stretchy under-parenthesis accent** (⏝, U+23DD), the
  mirror of `\overparen` (U+23DC): sized to the base and positioned below it
  instead of above. STIX Two Math carries U+23DD with a full OpenType MATH
  horizontal construction (variants + assembly), matching U+23DC, so this rides
  the same wide-accent machinery as `\overparen` — `LayoutEngine` just needed to
  learn to place a glyph accent under the base, the one case the `Accent` node
  previously restricted to rule decorations (`\overline`/`\underline`).
  The accent is placed from **actual ink extents**: its ink top is pinned a
  positive `stretchStackGapBelowMin` (the OpenType MATH under-stack / `\underbrace`
  gap — there is no under-equivalent of `accentBaseHeight`, so this stretchy-stack
  constant is the right clearance) below the base's ink bottom, measured over the
  chosen pieces (single glyph, wide variant, or assembled row), so the arc clears
  descenders (`g_j`) and deep denominators (`\frac{a}{b}`) instead of cutting
  through them. A separation test (`accentInkTop ≥ baseInkBottom + clearance`)
  guards it across a descender, a fraction, a shallow base, and a wide assembly.

### The cancel family

- **Struck-through sub-formulas — the `cancel` package family.** Four new wrapper
  commands strike a diagonal rule through their argument: `\cancel{x}` (up
  diagonal `/`), `\bcancel{x}` (down diagonal `\`), `\xcancel{x}` (both, an `X`),
  and `\cancelto{value}{x}` (an up-diagonal strike carrying a small arrowhead at
  its tip, with `value` set script-size just beyond it — LaTeX's cancel-package
  form). The strike spans the body's ink box corner-to-corner with a small
  overshoot and rides the same rule thickness/fill as a `\boxed` frame. Each
  diagonal renders as a filled `<path>` (a thin quadrilateral; the arrowhead a
  triangle) inside the existing minimal SVG alphabet — no new element, attribute,
  or sanitizer surface — so untouched inputs bake byte-identically. MathML maps to
  `<menclose notation="updiagonalstrike">` / `downdiagonalstrike` (both for
  `\xcancel`), and `\cancelto` to `<menclose notation="northeastarrow">` — MathML 4's
  recommended encoding for TeX `\cancelto` — with its target value kept as an
  accessible superscript on the arrowed body.
  - **Empty/zero-extent bodies (zero-extent policy).** A legal empty argument
    (`\cancel{}`, `\bcancel{}`, `\xcancel{}`, `\cancelto{0}{}`) lays out to a body
    with no ink extent, so the corner-to-corner diagonal collapses to a point whose
    unit vector is undefined. The strike direction is therefore computed only when the
    diagonal span is positive: the plain variants leave an empty body **undecorated**,
    and `\cancelto` still places its target value at a finite fallback anchor (the
    body's right edge on the baseline). No non-finite coordinate can reach a rule, box,
    or the SVG — and `Rule.polygon`, the single factory every strike/arrowhead is built
    through, now **fails closed** (throws) on any non-finite vertex, so no future caller
    can silently inject a `NaN`/`Infinity` coordinate.
  - **`\cancelto` arrowhead spacing.** The arrowhead's base sits at the strike tip and
    its point projects one arrow-length **past** the body ink (rather than receding back
    over it), and the target value is set a legible minimum gap (`≥ 2 mu`) beyond the
    arrow point — so a tall/scripted body such as `\cancelto{0}{x^2}` no longer crowds
    the arrowhead against the superscript.

### User macros: `\newcommand` / `\renewcommand` / `\def` + `RenderOptions.macros` (L8) — and the bundled `MacroPacks.PHYSICS`

The #1 adoption blocker vs KaTeX/MathJax closes: LatteX now expands **user macros**
before parsing, both inline and as caller-supplied presets.

- **Bundled `MacroPacks.PHYSICS`** (follow-on slice): `\abs \norm \ev \dd \dv
  \pdv \grad` as a ready preset map — Dirac brackets deliberately absent (LatteX
  ships `\bra \ket \braket` natively, and the additive-only census refuses a pack
  that shadows a built-in; it refused this pack's own first draft). `MacroPacks.plus`
  merges a pack with caller macros.
- **Inline definitions** — `\newcommand{\name}[n]{body}`, `\renewcommand`, and a
  `\def\name{body}` subset (arity inferred from the highest `#k`) work anywhere at
  the top level of an input; invocations splice `#1..#9` argument groups at the
  token level, and macros may use other macros.
- **`RenderOptions.macros(Map)`** — server-side preset packs (per-tenant notation a
  client-side KaTeX config cannot centralize): `defaults().withMacros(Map.of("R",
  "\\mathbb{R}"))` applies inside every render, including a top-level `\lx{…}`
  body (options styling still follows the `\lx` wrapper; macros follow the caller).
  CLI face: repeatable `--macro NAME=BODY`.
- **Additive-only namespace, by construction.** A macro may not take any built-in
  name (structural commands, every symbol/operator/accent table, text-family
  commands — those are lexer-reserved and cannot even be named), and
  `\renewcommand` redefines *user* macros only. Expansion therefore can never
  change the meaning of input that parsed before macros existed, and the no-macro
  path is byte-identical. Deliberately narrower than TeX; documented subset.
- **Expansion bombs fail closed, in the existing guard family's shape.** Runaway
  *recursion* (`\newcommand{\a}{\a}`) trips `MAX_MACRO_DEPTH` (64) as a positioned
  author-facing error, like `MAX_DEPTH`; a shallow *doubling bomb* trips
  `MAX_MACRO_EXPANSIONS` (10 000) as a resource cap (`capExceeded`), like
  `MAX_LAYOUT_BOXES`. Both directions carry over/under discriminator tests.
- **Subset limits, stated:** definitions are global to the input (no brace
  scoping); macros do not reach nested `$…$` spans inside `\text{…}`; a bundled
  physics/braket pack rides a follow-on slice.

---

## 0.9.0 · 2026-07-20 — layout box budget, nested inline math inside `\text{…}`, matrix-cell style fidelity, container drift guard + type-safe fill, hermetic test suite + CI clean-tree gate

The post-0.8.0 set below, cut as **0.9.0** — the version the build pins and the consumer docs
name; the build itself also hardened (last three items). Stafficy `/docs` still vendors `0.8.0`
until it re-pins this version.

- **A wide, shallow formula can no longer exhaust memory — the layout box budget.**
  The engine already capped nesting *depth* (`MAX_DEPTH`), but not *breadth*: a
  formula that stays shallow while fanning out to hundreds of thousands of atoms
  (e.g. a giant `matrix` or a long flat run) would build every layout box before any
  guard fired. A new `MAX_LAYOUT_BOXES` budget counts boxes as they are laid out and
  trips **before** the runaway box is built, throwing a clean `MathSyntaxException`
  typed as a resource cap (`OUTPUT_CAP_EXCEEDED`) rather than an `OutOfMemoryError`.
  The per-thread counter resets only at the public `layout()` entry (internal
  recursion goes through `layoutBox`, so it can't be defeated mid-formula), and the
  `SvgEmitter` gained a matching incremental output cap that fires during buffer
  growth. Bounds the axis the depth cap couldn't see (plan ba144f79).
- **A matrix nested in a script shrinks with its context.** A matrix's cell style
  was re-seeded *absolute* (always text style, un-cramped), so
  `x^{\begin{pmatrix}…\end{pmatrix}}` rendered its cells at full size instead of
  script size, and a matrix in a subscript dropped the `cramped` style. The cell
  style is now the smaller of the matrix kind's default and the enclosing style, and
  cramping is inherited — so a matrix in a super/subscript shrinks correctly while a
  top-level matrix and `smallmatrix` are unchanged (fidelity plan bc9b12ff #6, the
  last item on that plan).
- **Container drift guard — the `<span class="lx-math">` attribute surface is now
  build-pinned.** The inner-SVG alphabet has long been closed and guarded
  (`S8LeftContainmentTest`); the *outer* container that `renderStyledHtml` stamps
  had no equivalent, so a future `fx.*` or semantics feature adding an attribute name
  or forwarding an unescaped value could ship undetected. A new test asserts two
  universal invariants over a positive + hostile battery: every container attribute is
  in a closed allow-list (`class` / `aria-label` / the five `data-lx-fx-*` /
  `data-lx-glyphmap` / `data-lx-groupmap` / the open `data-lx-<identifier>` data-attr
  lane), and no attribute value can break out of the tag (no unescaped `<`/`>`/`"`, `&`
  only as an entity). Mutation-verified — an injected `onclick` or a hyphenated
  `data-lx-fx-<new>` fails the build (plan fd6bd568 S2).
- **The emitter fill contract is compiler-enforced.** `SvgEmitter.emit`/`emitFragment`
  took the fill as a `String` with a Javadoc-only "must be a `Color.svgValue()`" rule —
  a future internal caller passing author-derived text would have been a one-line
  containment break with no test. The parameter is now a typed `Color`, so only a
  validated `currentColor`/`#rrggbb` literal can reach the `fill` attribute (plan
  fd6bd568 S3). *(The plan's S1 parse-time DoS guard — a nested-brace bomb throwing a
  clean `MathSyntaxException` instead of a `StackOverflowError` — already landed via
  `MAX_DEPTH`/`MAX_SOURCE_LENGTH`, closing that slice; this branch completes the plan.)*

- **Nested inline math inside text — `\text{if $x>0$ then}`.** An unescaped
  `$…$` span inside a text-family argument (`\text` `\textrm` `\mathrm` `\textbf`
  `\textit` `\texttt`) re-enters math mode, LaTeX's text-mode toggle: the argument
  splits into literal text runs and recursively-parsed math segments — a full
  parse, so commands (`$\frac{1}{2}$`) work inside. `\$` is the literal-dollar
  escape and now renders a plain `$` (the backslash is consumed, matching LaTeX —
  with `$` toggling, the escape is the only way to write a dollar in text); an
  unpaired `$` is a positioned error, an empty `$$` contributes nothing, and a
  plain no-`$` argument parses to the same single run it always did. The inner
  parse **continues the outer parser's depth**, so
  pathological `\text{$\text{$…}$}` nesting hits the `MAX_DEPTH` guard as a clean
  parse error — never a stack overflow. Closed the #1 remaining text-mode
  coverage gap (plan a93c96b3).

- **Full-corpus render sweep — now points at its input on failure.** The sweep that
  runs every renderable `corpus.tsv` row (170 `PARSES-NOW` entries) through the complete
  `render`/`renderInline` pipeline — no-throw, the S8 output-alphabet containment audit,
  and a non-degenerate canvas, per row in both modes — landed on mainline earlier
  (`57efc52`); this cut versions it. Plan 32148cc8 S1's contribution is the failure
  handle: a red now names the exact `corpus.tsv:<line> [latex]` instead of the LaTeX
  alone, so a regression identifies its own input row.
- **Hermetic test suite — without dropping a single assertion.** The `examples/` page
  generators (and the BrewShot capture pins) run in the normal `test` suite, so their
  containment / runtime / alphabet / safe-evaluator / grammar-pin assertions always
  execute in CI. Hermeticity comes from *where* they write, not from excluding them:
  under `test` the generators write into `build/examples` and the captures into
  `build/`, so `./gradlew test` leaves the working tree clean. Only
  `./gradlew generateExamples` writes the tracked `examples/` pages + visual
  references. The BrewShot browser pins load a fixture rebuilt from the *current*
  runtime sources into `build/` (a `@BeforeAll`), so they exercise the live
  `lattex-fx.js` / `lattex-fx.css` / page template rather than a stale committed page
  (plan 32148cc8 S2).
- **CI clean-tree gate — a new step on the existing GitHub Actions build.** LatteX
  already had a CI workflow (`c6c5174`); this cut adds a post-suite step that fails the
  build if the test run dirtied the checkout, and redirects generated artifacts to
  `build/`. The gate asserts `git status --porcelain` is empty, so a *new untracked*
  file trips it too — not just a tracked-file diff (plan 32148cc8 S3). The five real-browser
  pins are also **required on CI** now: the workflow verifies Chrome and sets
  `LATTEX_REQUIRE_BROWSER=1`, under which an unavailable browser FAILS the pin instead of
  assumption-skipping — locally (no flag) the skip behavior is unchanged, and the fail-closed
  arm has its own seam-injected test rather than executing only on a broken runner.

---

## 0.8.0 · 2026-07-17 — commutative diagrams, the norm bar, boxed, `\xlongequal`, braket, `\overparen`, dimensioned glue, `\prescript`, multi-integral & Unicode-operator fidelity, + precedence cascade fx

The release Stafficy `/docs` re-pins (vendored as `lattex-0.8.0.jar`, replacing
0.7.0). Everything below landed on mainline via individually Conf-RTM'd branches.

- **Multi-integral side limits — `\oint` / `\iint` / `\iiint` / `\oiint` / `\oiiint`
  / `\idotsint` now keep their limits *beside* the sign in display style**, like
  `\int`, instead of stacking them above/below. The limit-placement test matched only
  U+222B (`\int`), so every other integral fell through to the display-stack path; it
  now recognizes the whole integral block (U+222B–U+2233) plus `\idotsint` (U+2A0C).
  `\sum` / `\prod` still stack, as they should.
- **Literal pasted Unicode operators get correct spacing.** A pasted `≤`, `×`, `→`,
  `∈`, `∩`, … classified as `default → Ord` (no relation/binary spacing), so `a ≤ b`
  rendered visibly tighter than `a \le b`. Atom classification now consults a reverse
  symbol table derived from the `\command` table, so a literal operator carries the
  same class — and spacing — as its command form. Unmapped code points stay `Ord`.
- **`\prescript{sup}{sub}{base}` — left-attached scripts.** Physics / tensor
  pre-indices, e.g. carbon-14 as `\prescript{14}{6}{\mathrm{C}}`. Pure parser sugar
  over an empty-base `SupSub` (the `{}^{…}_{…}` idiom) followed by the base, so it
  renders identically to the manual form; an empty `{}` slot renders no script on
  that side. No new node, layout, or switch.

- **`\begin{CD}` — amscd commutative diagrams.** The `@`-connector grammar
  (`@>label>>` / `@<<<` / `@VVV` / `@AAA` right/left/down/up, plus `@=` `@|` `@.`)
  renders as a grid whose object cells are ordinary math and whose connectors
  stretch — horizontal arrows to the column width, vertical arrows across the row
  pitch — each carrying script-size side labels. `@=`/`@|` draw as in-alphabet
  rules (U+003D has no horizontal MATH construction); no `<line>`/`<marker>`.
- **`\|` renders the double bar ‖ (U+2016), not a single `|`.** The norm
  delimiter was a fidelity bug: both the symbol table and the `\left`/`\right`
  path mapped `\|` to a single bar. It now matches `\Vert`; the bare `|`
  character stays single, and stretchy `\left\|…\right\|` assembles.
- **`\boxed{…}` (and `\fbox{…}` as its math-mode analogue) — a framed
  sub-formula.** The body laid out normally inside a rule rectangle at fixed
  padding; the frame is four `<rect>`s (in-alphabet), the box behaves as an
  ordinary atom (sits correctly inline, e.g. `E = \boxed{mc^2}`), and the frame
  sizes to the body (a boxed fraction grows the frame to the taller content).
- **`\xlongequal` — the labelled extensible double-equals.** `A \xlongequal{\text{def}} B`
  draws a stretchable double line (`=`) with its label(s) above/below, the
  definitional-equals sibling of `\xrightarrow`. U+003D has no horizontal MATH
  construction, so the shaft is two in-alphabet `<rect>`s that stretch to the label
  width (never a thickened single bar); it composes with the other `\x…` arrows.
- **`\bra` / `\ket` / `\braket` — physics bra-ket notation.** `\bra{\psi}` → ⟨ψ|,
  `\ket{\phi}` → |φ⟩, `\braket{a|b}` → ⟨a|b⟩. Pure parser sugar over the existing
  angle-bracket + vertical-bar atoms, so a braket renders byte-identically to its
  manual `\langle…\rangle` form. Fixed-size v1 (stretchy braket is a follow-up).
- **`\overparen{…}` — the stretchy over-parenthesis accent** (⏜, U+23DC), sized to
  the base like `\widehat`, riding the existing wide-accent machinery (STIX carries
  the glyph + horizontal construction). (`\underparen` — a stretchy glyph *under* the
  base — needs an Accent-node change and is filed as a follow-up.)
- **Dimensioned horizontal glue — `\hspace{2em}` / `\mkern18mu` / `\kern` / `\mskip`.**
  A `<number><unit>` width (braced for `\hspace`, bare or braced for `\mkern`/`\kern`;
  `\hspace*` accepted) becomes a `Spacing` node in math units (18mu = 1em). em/ex/mu
  are exact; `pt` is approximated at a 10pt em (1pt ≈ 1.8mu) — absolute lengths are a
  follow-up. A malformed dimension or unknown unit throws a positioned parse error.

- **`precedence` fx effect — the order-of-operations cascade.** Hover a fenced
  expression and it lights up in *evaluation order*: the innermost group first,
  then outward, so the animation traces how the equation actually binds. Identity
  rides a renderer-emitted `data-lx-groupmap` container sidecar (runs of
  `<rank>:<path-index-list>`, rank 0 = evaluated first), so the runtime never
  guesses precedence from presentation markup. Only opacity/transform on existing
  `<path>`s change — no element is added to the inner `<svg>`.
- **Fenced-only v1, fail-honest.** It reconstructs grouping from delimiters
  (`\left`…`\right` / paren nesting), not operator precedence, so it never
  teaches wrong binding. When grouping can't be determined the whole-expression
  map is withheld and the effect degrades to inert — no partial cascade. Honors
  `prefers-reduced-motion`.

---

## 0.7.0 · 2026-07-14 — the corpus closes: 100% wild coverage

**Wild render coverage 99.4% → 100% (484/484).** Every formula in the real-world corpus now renders, regression-locked by the ratchet. (Unvendored until consumers bump: Stafficy `/docs` still pins 0.6.0.)

- **`eqnarray` / `alignat` environments** — the classic pre-`amsmath` three-column alignment and the explicit-column `alignat{n}`, both routed through the shared alignment grid. Closed 2 wild rows.
- **TeX infix fractions — `\over` / `\atop` / `\choose` / `\brace` / `\brack`** — the primitive infix forms (`{n! \over k!}`, `{n \choose k}`) that predate `\frac`, parsed by group-splitting at the infix operator. Closed the LAST wild-corpus gap row.
- **Numbering no-ops honored — `\nonumber` / `\notag` / `\allowdisplaybreaks`** — display-flow commands with no meaning in a single-equation SVG render are validated and consumed instead of erroring, so pasted textbook alignments render as written.
- **Did-you-mean suggestions** — an unknown command/environment error now carries a Levenshtein-nearest suggestion (`\fraç` → "did you mean \frac?").
- **Hermetic fx runtime harness** — `lattex-fx.js` lifecycle behavior (interval/listener/overlay teardown, re-entry non-growth, reduced-motion) pinned by 15 GraalJS-driven tests with an instrumented DOM stub — no Node toolchain, test-scope only, zero runtime dependencies held.

---

## 0.6.0 · 2026-07-08 — L-series fidelity (the vendored `/docs` build)

**Wild render coverage 98.6% → 99.4% (481/484).** The build Stafficy `/docs` pins.

- **`\middle`** — mid-expression delimiters that size with the enclosure (`\left\{ x \middle| x > 0 \right\}`), plus evaluation-bar receipts.
- **Never-throw floor** — `containRender` boundary: any internal failure degrades to a contained error render, never a propagated exception; an additive `cause` constructor keeps diagnostics whole.
- **Inline baseline metrics** — `InlineSvgResult` carries width/height/depth so an embedding consumer (Stafficy `/docs` inline math) aligns the SVG on the surrounding text baseline exactly.
- **OpenType math-kern script placement** — super/subscripts follow the font's kern staircases instead of fixed offsets; noticeably better italic attachment.
- **Sirentide-parity diagnostics + source-mirror drift guard** — the fragment seam consumed by the diagram renderer is pinned by tests on both sides.

---

## 0.5.0 · 2026-07-08 — embedded fragments, equation numbering & real semantic threading

**Wild render coverage 96.5% → 98.6%** (477/484), plus the semantic moat goes from demo to real.

- **`LatteX.renderFragment(latex, fontSizePx)`** — a new public API returning the inner `<g>/<path>/<rect>` markup + box metrics (`widthPx`/`heightPx`/`depthPx`), for a consumer that composes math inline on a shared baseline (a diagram renderer drawing math-in-labels). No `<svg>` wrapper; same minimal alphabet. Powers Sirentide's math-in-labels.
- **`LatteX.toMathML(latex)`** — Presentation-MathML from the SAME parse tree the SVG walks, so the structure matches the render exactly (`<mfrac>`/`<msup>`/`<munderover>`/`<msqrt>`/`<mtable>`, letters→`<mi>`, digits→`<mn>`, operators→`<mo>`). Gives assistive tech navigable structure instead of the flat aria string, plus an interop/procurement surface — still zero-dependency, pure Java, and verified well-formed XML across the entire wild corpus.
- **`\tag{…}` equation numbering** — a display equation's label renders flush-right, auto-wrapped in parens (`\tag{1}` → `(1)`). `\tag` is equation-global, hoisted to the top level wherever it appears; the label is math-mode (`\tag{5.29}`, `\tag{$*$}`). Closed the entire `\tag` gap cluster (+7 wild rows).
- **Semantic `thread` is real now.** The `thread` effect (hover a token → every occurrence lights up) shipped its runtime + contract in 0.2.1 but had **no producer** — glyphmaps were hand-stamped fixtures. `SvgEmitter.glyphmap` now serializes the `data-lx-glyphmap` token-identity sidecar from the layout (code point → emitted-path indices, in emit order), and `renderStyledHtml` auto-stamps it for a `thread` effect. The "automatic stamping" promised in 0.2.1 finally ships.
- **`\operatorname*{…}` spacing + `\oiint`/`\oiiint`** — operator names now accept spacing commands (`\operatorname*{arg\,max}`, `lim\;sup`); added the surface/volume integral big-operators. (+3 wild rows.)
- **`\displaystyle`/`\textstyle`/`\scriptstyle`/`\scriptscriptstyle`** — bare style switches that restyle everything after them to the end of the enclosing group (unlike `\dfrac`, which pins a single fraction). This is the wrapper MathJax and Wikipedia's MathML→TeX export put around essentially every display formula (`{\displaystyle …}`), so ingesting real scraped/encyclopedia content no longer chokes on the first equation. (+2 wild rows.)
- **Positioned parse errors** — `MathSyntaxException` now carries the source `offset()` of the problem (the lexer threads it through every token), and `caretString()` renders the input with a `^` under the offending column plus the message. The native CLI prints that caret block on a parse error, so `\frac a \foo` points right at `\foo` instead of a positionless "Unknown command". Backward-compatible: the message-only constructor still works and unpositioned errors fall back to just the message.
- **Hardening & honesty** — a matrix cell-count cap (`MAX_MATRIX_CELLS`) closes a breadth-DoS the depth guard missed (a wide+tall grid could force ~4·10⁸ cells from a ~100 KB source); the layout engine now carries its OWN recursion bound (`MAX_LAYOUT_DEPTH`) so an over-deep node tree fails with a caught `MathSyntaxException` instead of a render-thread-killing `StackOverflowError` — layout was previously safe only by coincidence of the parser's separate `MAX_DEPTH`, which a bump or a programmatic tree would silently break; and the CLI version is now single-sourced from the build (`lattex --version` no longer drifts), with the docs reconciled to the actual API.

---

## 0.4.0 · 2026-07-07 — extensible arrows, style-pinned fractions, per-subterm color & a PNG export

The fidelity push continues — **wild render coverage 92.8% → 96.5%**:

- **`\xrightarrow` / `\xleftarrow`** — extensible labelled arrows that stretch to their label(s): `A \xrightarrow{f} B`, `X \xrightarrow[\text{below}]{\text{above}} Y`. The inverse of the stack mechanism (there the brace sizes to the base; here the arrow sizes to its label), routed through the same OpenType-MATH horizontal-stretch machinery. Powers real commutative diagrams.
- **`\dfrac` / `\tfrac`** — style-pinned ruled fractions: `\dfrac` forces display style (a full-size fraction even inline), `\tfrac` forces text style (a small one even in display math) — the `\frac` siblings of `\dbinom`/`\tbinom`. Closed the entire `\tfrac`/`\dfrac` wild-corpus gap cluster (+10 rows).
- **`\color` / `\textcolor`** — per-subterm color: `\textcolor{red}{x^2}`, and a named palette (`red`, `blue`, `gray`, … — xcolor base + CSS) alongside `#rrggbb`. Layout-transparent (zero geometry effect); an inner color wins over an outer one; the fraction bar colors too. Names resolve to a hardcoded hex and an unknown name is a parse error — no new fill value beyond what `#rrggbb` already allowed.

### `bin/lattex-shot` — LaTeX → PNG
SVG is the native output, but sometimes you need a raster. `bin/lattex-shot` renders a LaTeX expression to a tightly-cropped PNG — LatteX's SVG + [BrewShot](https://github.com/supsup/BrewShot), as glue (no new dependency). `echo '\frac{a}{b}' | bin/lattex-shot - -o eq.png`. See the README's **PNG export** section.

### The fx catalogue, in motion
`examples/GALLERY.md` is now the full **23-effect motion catalogue** — every `\lx[fx.*]` effect isolated and captured as its own looping GIF (via BrewShot's element-targeted `recordGifElement`), each one playing itself.

---

## 0.3.0 · 2026-07-07 — the stack mechanism: real assembled braces & stacked annotations

One mechanism closed the largest remaining fidelity gap in the wild corpus — **wild render coverage 88.4% → 92.8%**, 21 `GAP → OK` ratchet flips from a single primitive:

- **`\underbrace` / `\overbrace`** — the horizontal brace is *real*, not drawn geometry: STIX exposes `HorizGlyphVariants`/assembly for U+23DE / U+23DF, and the brace rides the same `stretchHorizontal` path as `\widehat` (correct assembly at every width). A following `_` / `^` feeds the annotation slot beneath/above the brace.
- **`\substack`** — a single-column stacked argument (`MatrixKind.SUBSTACK`); it *is* a one-column `halign`, so it reuses the matrix machinery. Textbook rendering inside `\sum` limits.
- **`\stackrel` / `\overset` / `\underset`** — a base with a scriptstyle annotation stacked above/below, with TeXbook classes: braces are ORD, `\stackrel` is REL, `\overset`/`\underset` inherit the base's class (spacing stays correct in context).

All ride the shared `Stack(base, above, below, kind)` node + `stackBox`; the annotation-routing mirrors `parseBigOperator` (an `Op`-like `_`/`^` binding). BrewShot-verified: `\underbrace`/`\overbrace` assemblies stretch correctly and `\substack`-in-limits reads as the textbook. A gap-term-delete mutant fails the clearance test (the stack spacing is under test, not vacuous).

> `\underbrace{a_0 + a_1 + \dots + a_n}_{n+1\ \text{terms}}` &nbsp;·&nbsp; `\sum_{\substack{0 \le i \le n \\ i\ \text{odd}}} i` &nbsp;·&nbsp; `A \stackrel{\text{def}}{=} B`

Everything from 0.2.1 (the 26-effect fx catalogue, `thread`, placement-safe motion) ships unchanged. The full wild-corpus ratchet + CI gate (GitHub Actions, incl. javadoc + BrewShot pins) guards this cut.

---

## 0.2.1 · 2026-07-06 — the smoke-sweep: placement-safe effects, scroll-aware shows & `thread`

### `thread` — the first *semantic* effect (26th in the catalogue)
Hover any glyph and every other occurrence of the same source token lights up (optically bolded) while the rest of the equation recedes — `x` threads with the `x` in `x²`. Driven by the `data-lx-glyphmap` container sidecar (validated against the pinned contract grammar); **inert until a glyph map is present** — automatic stamping ships with the layout `codePoint` threading.

### Effects fixed by live operator smoke-testing (all found by Charles in one afternoon)
- **Placement-safe per-glyph motion**: `quantum`, `typeset`, `wobble`, `gravwell` set CSS transforms on glyph paths, which *replaced* each path's placement attribute and rendered glyphs as font-unit-sized blobs. A shared primitive now composes user-space deltas with the placement (with `transform-origin` pinned to the SVG attribute's semantics).
- **Scroll ends the show**: fixed-overlay effects (`lightning`, `storm`, `shatter`, `constellation`, `matrixrain`, `supernova`, `teleport`, `sparkler`) played over the wrong content after a scroll — hanging glass, star-map after-images, a page left dark. One `scrollKillable` teardown now ends any of them the moment the viewport truly moves (with a threshold so browser load-time scroll events can't kill an enter-effect at birth).
- **`gravwell` redesigned** (Charles's spec): click *anywhere* on the equation — that point becomes the well: an eclipse orb opens (dark disc, bright corona) and **every** glyph shrinks and spirals into it, holds a dark beat, then spirals back out as the orb collapses.
- **`crystallize` visible on white**: the frost now derives from `fx.glow-color` (or the equation's own ink) instead of a hardcoded ice-blue that vanished on light backgrounds.
- **`sparkler`** restores mid-draw glyphs if torn down early — an interrupted burn can never leave the equation half-invisible.

---

## 2026-07-06 — six new fx effects & the effect drift-guard

### New effects (19 → 25)
- **`shatter`** *(click toggle)* — the equation cracks like glass: a crack-web flashes, shards scatter and hang in zero-g, and the next click magnetically reassembles them.
- **`sparkler`** — a white-hot spark writes the equation in fire, embers spraying off the moving tip as the letters cool into place.
- **`quantum`** — superposition: the glyphs jitter fuzzily between ghost states until you *observe* them (hover) and the wavefunction collapses with a snap-flash.
- **`glitch`** — datamosh: the red/cyan channels rip apart, slice bands shear, then everything snaps back pixel-perfect (pure CSS keyframe).
- **`typeset`** — letterpress: the glyphs stamp onto the page one by one in reading order, each pressed in with a squash.
- **`constellation`** — a night-sky star map ignites along the glyph outlines, faint lines join the stars, then the map fuses into the crisp equation.

All five hold the containment contract — the effects ride the container, existing-`<path>` presentation attributes, or body-level overlays; nothing is ever added to the inner `<svg>`. `prefers-reduced-motion` degrades each to a static or minimal state.
> `\lx[fx.click=shatter]{ x^2-y^2=(x-y)(x+y) }` &nbsp;·&nbsp; `\lx[fx.enter=sparkler]{ \oint_C \vec{B}\cdot d\vec{l} = \mu_0 I }`

### Effect drift-guard
`EffectRuntimeParityTest` pins the `Effect` enum ↔ fx-runtime ↔ CSS agreement as a build-failing invariant, in both directions: an enum entry with no runtime handler (which would silently no-op on the page), a runtime handler no author can reach, or a keyframe effect without its `@keyframes` block each fail the build.

**Browse it:** `examples/effects.html` shows all 25 effects live.

---

## 2026-07-04 — matrices, aligned equations & the `\lx` author syntax

### Matrices, arrays & cases
Grids built from `&` columns and `\\` rows: the whole matrix family (plain, parenthesized, bracketed, braced, determinant, double-bar norm, and inline small), `array` with per-column alignment and vertical/horizontal rules, and piecewise `cases`.
> `\begin{pmatrix}a&b\\c&d\end{pmatrix}` &nbsp;·&nbsp; `\begin{cases}x & x>0\\-x & x<0\end{cases}` &nbsp;·&nbsp; `\begin{array}{c|c}1&2\\\hline 3&4\end{array}`

### Aligned & multi-line equations
Multi-line equations that line up where you want them: `align` / `aligned` line up on the relation (the `&`), `gather` centers each line, `split` breaks a single equation across lines (aligned on the relation), and `multline` sets a long equation's first line flush-left and its last line flush-right. Set in display style, so fractions and big-operator limits stay full size across the block.
> `\begin{aligned}(a+b)^2 &= (a+b)(a+b)\\ &= a^2+2ab+b^2\end{aligned}` &nbsp;·&nbsp; `\begin{gather}a=b\\x+y=z\end{gather}` &nbsp;·&nbsp; `\begin{multline}a+b\\+c+d\\+e\end{multline}`

### The `\lx[…]{…}` author syntax
Wrap any math to style, animate, or tag it — inline, with no separate config. `style.*` (scale, color, math style), `fx.*` (enter/hover/click effects — the classics `glow`/`pulse`/`fade`/`boom`/`lightning`/`storm`, plus `handscribe` (writes itself), `hologram`, `neonsign`, `crystallize` (frost), `blueprint`, `wobble` (jelly jiggle), `gravwell` (spiral black-hole + eclipse), `matrixrain`, `supernova`, `inkdrop`, `diffusion`, `refraction`, and `teleport` — 19 in all), `graph.*` (function-plot popups), and semantic / accessibility tags. Math inherits the page's text color by default (`currentColor`), so it's dark-mode-native out of the box.
> `\lx[style.color=#c0392b, style.scale=1.4]{\frac{a+b}{c}}` &nbsp;·&nbsp; `\lx[fx.hover=glow]{E=mc^2}`

### Multiple integrals
Double, triple, and multi-integral operators.
> `\iint_D f\,dA` &nbsp;·&nbsp; `\iiint_V \rho\,dV`

### Inline vs display sizing
Math for a line of running prose can now be set in **inline** (text) style — smaller fractions and scripts, big-operator limits beside rather than stacked — via `LatteX.renderInline(latex)` / `RenderOptions.defaults().inline()`, or the **`lattex --inline`** CLI flag (works standalone and in `--batch`). No flag / `.display()` picks the default full-size block. The split is what lets a static-site build bake `$…$` that sits on the line vs `$$…$$` as its own block (see SLOWSTART Scenario 4).
> `LatteX.renderInline("\\frac{a}{b}")` &nbsp;·&nbsp; `lattex --inline '\frac{a}{b}'`

**Browse it all:** `examples/effects.html` and `examples/graph.html` show the `\lx` effects and graph popups live; the corpus (`examples/corpus.md`) lists every supported expression with its status.

---

## 2026-07-03 — first release

Everything below shipped today, in the initial release. *(Future updates will each get their own dated section here.)* Hand LatteX a LaTeX math string and get back crisp, scalable SVG — here's what works, with an example of each.

### Fractions & roots
Stacked fractions (centered on the math axis) and square / nth roots.
> `\frac{a+b}{c}` &nbsp;·&nbsp; `\sqrt{2}` &nbsp;·&nbsp; `\sqrt[3]{x}`

### Superscripts & subscripts
Full script placement, alone or combined.
> `x^2` &nbsp;·&nbsp; `a_i` &nbsp;·&nbsp; `x_i^{2}` &nbsp;·&nbsp; `e^{i\pi}`

### Sums, integrals & products
Big operators with limits placed the way TeX does it — stacked above/below for sums and products, to the side for integrals.
> `\sum_{i=1}^{n} i` &nbsp;·&nbsp; `\int_0^\infty e^{-x}\,dx` &nbsp;·&nbsp; `\prod_{k=1}^{n} k`

### Auto-sizing delimiters
Parentheses, brackets, and braces that grow to hug whatever's inside.
> `\left(\frac{x^2}{y^3}\right)` &nbsp;·&nbsp; `\left[ \sum_i a_i \right]`

### Accents
Hats, vectors, bars, tildes — plus wide/stretchy versions that span their base.
> `\hat{x}` &nbsp;·&nbsp; `\vec{v}` &nbsp;·&nbsp; `\overline{a+b}` &nbsp;·&nbsp; `\widehat{ABC}` &nbsp;·&nbsp; `\overrightarrow{AB}`

### Named operators
Trig, log, and friends — set upright (not italic), with limits where they belong.
> `\sin x` &nbsp;·&nbsp; `\cos^2\theta` &nbsp;·&nbsp; `\lim_{x\to\infty}` &nbsp;·&nbsp; `\log_2 n` &nbsp;·&nbsp; `\det(A)` &nbsp;·&nbsp; `\operatorname{lcm}(a,b)`

### Text inside math
Real words in a formula, upright and correctly spaced.
> `\text{if } n \text{ is even}` &nbsp;·&nbsp; `\mathrm{d}x` &nbsp;·&nbsp; `\textbf{note}`

### Greek & 250+ symbols
The full Greek alphabet, plus relations, binary operators, arrows, set/logic symbols, dots, and more.
> `\alpha` &nbsp;·&nbsp; `\leq` &nbsp;·&nbsp; `\Rightarrow` &nbsp;·&nbsp; `\in` &nbsp;·&nbsp; `\subseteq` &nbsp;·&nbsp; `\pm` &nbsp;·&nbsp; `\cdots` &nbsp;·&nbsp; `\infty` &nbsp;·&nbsp; `\nabla`

### Math font styles
Blackboard-bold, calligraphic, fraktur, bold, sans-serif, italic, monospace.
> `\mathbb{R}` &nbsp;·&nbsp; `\mathcal{L}` &nbsp;·&nbsp; `\mathfrak{g}` &nbsp;·&nbsp; `\mathbf{x}` &nbsp;·&nbsp; `\mathsf{ABC}`

### Spacing
Fine spacing control, plus invisible "phantoms" for alignment.
> `a \quad b` &nbsp;·&nbsp; `x \, dx` &nbsp;·&nbsp; `\phantom{x}`

### Styling
Render at a custom scale, color, or math style.
> `LatteX.render(latex, RenderOptions.defaults().withScale(1.4))`

**Browse it all:** open `examples/symbol-index.html` (every supported command, live-rendered) or `examples/showcase.html` (a designed tour).

---

## Why it's safe and portable

- **Safe to inline anywhere.** The SVG uses only `<svg>`/`<g>`/`<path>`/`<rect>`, with glyphs drawn as filled paths — no `<script>`, no `<text>`, no external references or links. That means you can render even reader-submitted math with no cross-site-scripting risk. (A build-time test enforces this, so it can't regress.)
- **Zero dependencies, pure Java.** No JavaScript engine, no headless browser, no external `tex` install. The math font (STIX Two Math) is bundled and its glyphs are baked into the output.
- **Runs from anywhere.** Call it from Java/Kotlin/Scala, or use the standalone **`lattex`** command-line binary from any language — Node, Python, a shell script, a CI step. See QUICKSTART.

---

## What's next

- **Live in docs, made interactive** — `$…$` math renders in a Markdown → HTML pipeline (the flexmark seam), with `\lx` effects, graph popups, and click-to-copy reaching the page.
- **A MathML output option** — for screen readers and assistive tech.
