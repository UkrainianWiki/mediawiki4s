package ua.org.wikimedia.mediawiki4s.wikitext.math

/** Why a formula has no MathML. */
enum FormulaError:
  case Syntax

  /** `name` is a command, as `\foo`, or the start of an environment, as `\begin{foo}`. */
  case UnknownFunction(name: String)

  /** `details` are those of MediaWiki, as "mhchem package required." */
  case Other(details: String)

  /** The formula goes beyond the limit called `limit`: `length`, `depth`, `steps` or `output`.
    * MediaWiki may show it.
    */
  case OverLimit(limit: String)

  /** The formula has chemistry (`\ce`, `\pu`) that MediaWiki has no answer for: its program ends in
    * an error, as for `\ce{A_ж}`, and does not show the page.
    */
  case Chemistry
