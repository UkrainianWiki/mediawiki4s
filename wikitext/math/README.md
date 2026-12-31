# mediawiki4s-wikitext-math

[How to depend on it](../../README.md#install).

## Formulas as MathML

`mediawiki4s-wikitext-math` writes a formula in TeX as the MathML that MediaWiki 1.47 writes for `<math>`, which browsers draw by themselves. It asks no wiki and uses no library, so it can be used alone; [`mediawiki4s-wikitext-html`](../html/README.md) uses it for the formulas of a page.

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.math.{Formula, FormulaError}

Formula.mathMl("E = mc^2") match
  case Right(html)                              => println(html) // <math class="…
  case Left(FormulaError.UnknownFunction(name)) => println(s"no $name in formulas")
  case Left(error)                              => println(error)

val onItsOwnLine = Formula.Options(layout = Formula.Layout.Block, id = Some("energy"))
println(Formula.mathMl("\\frac{a}{b}", onItsOwnLine))
```

Only the commands that MediaWiki knows are taken: anything else, and TeX that its grammar has no rule for, gives a `FormulaError` and never an exception. All text is escaped, so the result can be put into a page whatever the formula is. `OverLimit` names the limit that a formula goes beyond: `length`, 100,000 characters, with the style that `layout` puts around the formula (`{\displaystyle …}`); `depth`, 64 parts within each other, where `\frac{a}{b}` in an argument is two; `steps`, a million parts read, those read again too; and `output`, a million characters of MathML. Within them a thread needs 512 KB of stack at most. **Chemistry** (`\ce{H2O}`) and units (`\pu{1.2 kg*m/s^2}`) are taken with `isChemistry = true`, as MediaWiki takes them in `<math chem>` alone; a `<chem>` is a `\ce{…}` around its text. `FormulaError.Chemistry` is for the few for which MediaWiki itself shows no page (`\ce{A_ж}`). The rest is in [the list of decisions](DECISIONS.md).
