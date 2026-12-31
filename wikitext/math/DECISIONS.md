# Decisions and known gaps of `mediawiki4s-wikitext-math`

What the module does where MediaWiki leaves a choice, where it does otherwise than the extension
[Math](https://www.mediawiki.org/wiki/Extension:Math) of MediaWiki 1.47, and what it does not have. A new decision or gap goes here. How it is checked against
MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser).

## What is written

- **The MathML is that of 1.47**, its faults included: `\left` with a sign that it does not know shows the right one on both sides, `\hskip` with something that is no
  length has `width=""`, a colour called `0` is none. A page then looks as it does on a wiki.
- **The class of `<math>`** is that of the wiki's mode: `Mode.MathJax`, as on Wikimedia's wikis, or `Mode.Native`, as MediaWiki comes, with one class more.
- `Formula.tex` gives the TeX with each argument in braces, which the attribute `forcemathmode="source"` shows.
- **Chemistry is translated into TeX, as the extension does it** with its port of [mhchemParser](https://github.com/mhchem/mhchemParser), and that TeX is read as a formula. Its faults are kept too:
  - It reads bytes, not letters. A letter that is not ASCII after `_` makes its program end in an error, and the wiki shows no page: this is `FormulaError.Chemistry`.
  - The arrows `→`, `⟶` and `⇌` are found, but have no TeX, as their names are written wrong there.
  - Fahrenheit is Celsius, but for below a slash.
- **What it cannot translate, and a translation that is no TeX for the grammar,** is read as TeX as it is written, so `\ce{→}` is a syntax error and `\ce{\foo}` names `\foo`.
- **Compared with articles:** [the note](../../docs/research/2026-12-31-wikitext-math.md).

## What is refused

- **Limits.** `OverLimit` is a formula beyond one of four limits (`FormulaLimits`). MediaWiki has none of its own: PHP's memory and time end it. Beside each is the most that one of 505,272
  different formulas of Ukrainian and German articles has:
  - `length`: 100,000 characters, with the style around the formula (5,063 without it), and as many for the TeX that chemistry becomes (953). In a unit a fraction stands four times in the TeX of the one around it, so `a//b//…` reaches it with seven of them;
  - `depth`: 64 parts within each other (24). A thread with 512 KB of stack is enough for that: the worst shapes take 384 KB;
  - `steps`: a million parts read, those read again too;
  - `output`: a million characters of MathML (62,442), counted while they are written. A colour stands on every part in it, so 96,000 characters of TeX could give billions.
  - Chemistry within a formula counts with it: its depth goes on from where it stands, and its steps are those of the formula, one for each step of a machine and for 16 characters that it looks through.
- **The formulas of a page** may take five million steps together (`StepsOfPage`), since a short unit can be long to read and give little MathML. The 2,078 formulas of the German article with the most take 30,400. What comes after them is `OverLimit(steps)`. This bounds the work, but is no fixed time: five million steps took 1.7 to 33 seconds of processor time by the kind of formula, on a busy computer.
- **Errors** are those of MediaWiki: the first unknown command by its name, else `Syntax`. `Other` has the few texts that it does not translate.
- **Commands of `\intent`** are refused as MediaWiki refuses them, whose setting for them is off.

## What is not there

- **The style sheet** `ext.math.styles`, which MediaWiki loads with a formula: who shows the MathML elsewhere needs its [two](https://github.com/wikimedia/mediawiki-extensions-Math/blob/f2a0a12962950c1e1978239006b6690fbb8da1e7/modules/ext.math.css)
  [files](https://github.com/wikimedia/mediawiki-extensions-Math/blob/f2a0a12962950c1e1978239006b6690fbb8da1e7/modules/ext.math.less). Without it `\cancel` and its kin have no stroke, matrices no lines between their cells and no columns to the
  left or right, `smallmatrix` is as large as a matrix, and a long formula does not scroll on a narrow screen. `action=parse` of [`mediawiki4s-wikitext-api`](../api/DECISIONS.md) names it in `modulestyles`, and the scripts of formulas in `modules`.
- **The category of old chemistry**, as `\ce H` without braces: MediaWiki has a name for it, but 1.47.1 puts no page into it.
- **Links of signs to Wikidata** (`qid`) are made by [`wikitext-html`](../html/DECISIONS.md#formulas-math) from the finished formula.
- The grammar takes some commands that the extension itself has no function for. They are its `merror`, "Not implemented", here too.
