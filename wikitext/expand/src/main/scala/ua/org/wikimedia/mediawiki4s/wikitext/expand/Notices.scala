package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.regex.Matcher

/** The texts of the errors that an expansion writes into a page, in the wiki's own language when
  * the site has them, else in the English of MediaWiki 1.47.
  */
private[wikitext] final class Notices(messages: Map[String, String]):

  /** Whether the site has the text of `key`, and one that can be filled in here. */
  def isKnown(key: String): Boolean = own(key).isDefined

  /** The wiki's own text of `key`. */
  def own(key: String): Option[String] = messages.get(key).filter(isPlain)

  /** The text of `key` with `$1`, `$2` … filled in. */
  def text(key: String, values: String*): String =
    val written = own(key).getOrElse(Notices.English(key))
    Notices.filled(written, values*)

  /** Not one with a call in it, as `{{PLURAL:$1|…}}`. */
  private def isPlain(text: String): Boolean = !text.contains("{{")

private[wikitext] object Notices:

  private val Place = "\\$([1-9][0-9]*)".r

  /** `text` with `values` in place of `$1`, `$2` … A number that has no value ends before its last
    * digits: with one value `$12` is that and a `2`.
    */
  def filled(text: String, values: String*): String =
    val most = values.size.toString.length
    Place.replaceAllIn(
      text,
      place =>
        val digits = place.group(1)
        val value = (most to 1 by -1).iterator
          .map(digits.take)
          .flatMap(number => values.lift(number.toInt - 1).map(_ + digits.drop(number.length)))
          .nextOption()
        Matcher.quoteReplacement(value.getOrElse(place.matched))
    )

  /** The messages that have a text here. */
  def Keys: Vector[String] = English.keys.toVector

  val English: Map[String, String] = Map(
    "parser-template-loop-warning" -> "Template loop detected: [[:$1]]",
    "parser-template-recursion-depth-warning" -> "Template recursion depth limit exceeded ($1)",
    "duplicate-defaultsort" ->
      ("<strong>Warning:</strong> Default sort key \"$2\" overrides " +
        "earlier default sort key \"$1\"."),
    "duplicate-displaytitle" ->
      ("<strong>Warning:</strong> Display title \"$2\" overrides " +
        "earlier display title \"$1\"."),
    "pfunc_rel2abs_invalid_depth" ->
      "Error: Invalid depth in path: \"$1\" (tried to access a node above the root node).",
    "pfunc_expr_stack_exhausted" -> "Expression error: Stack exhausted.",
    "pfunc_expr_unexpected_number" -> "Expression error: Unexpected number.",
    "pfunc_expr_unrecognised_word" -> "Expression error: Unrecognized word \"$1\".",
    "pfunc_expr_unexpected_operator" -> "Expression error: Unexpected $1 operator.",
    "pfunc_expr_missing_operand" -> "Expression error: Missing operand for $1.",
    "pfunc_expr_unexpected_closing_bracket" -> "Expression error: Unexpected closing bracket.",
    "pfunc_expr_unrecognised_punctuation" ->
      "Expression error: Unrecognized punctuation character \"$1\".",
    "pfunc_expr_unclosed_bracket" -> "Expression error: Unclosed bracket.",
    "pfunc_expr_division_by_zero" -> "Division by zero.",
    "pfunc_expr_invalid_argument" -> "Invalid argument for $1: less than -1 or greater than 1.",
    "pfunc_expr_invalid_argument_ln" -> "Invalid argument for ln: less than or equal to 0.",
    "pfunc_expr_not_a_number" -> "In $1: Result is not a number.",
    "formatnum-nan" -> "Not a Number",
    "pfunc_time_error" -> "Error: Invalid time.",
    "pfunc_time_too_long" -> "Error: Too many #time calls.",
    "pfunc_time_too_big" -> "Error: #time only supports years up to 9999.",
    "pfunc_time_too_small" -> "Error: #time only supports years from 0.",
    "pfunc_timef_bad_format" -> "Error: invalid format for #timef",
    "scribunto-common-nofunction" -> "Script error: You must specify a function to call.",
    "comma-separator" -> ", ",
    "and" -> " and",
    "word-separator" -> " ",
    "ellipsis" -> "...",
    "json-error-depth" -> "The maximum stack depth has been exceeded",
    "json-error-state-mismatch" -> "Invalid or malformed JSON",
    "json-error-ctrl-char" -> "Control character error, possibly incorrectly encoded",
    "json-error-syntax" -> "Syntax error",
    "json-error-utf8" -> "Malformed UTF-8 characters, possibly incorrectly encoded",
    "json-error-utf16" -> "Malformed UTF-16 characters, possibly incorrectly encoded",
    "scribunto-common-nosuchmodule" -> "Script error: No such module \"$2\".",
    "scribunto-common-nosuchfunction" -> "Script error: The function \"$2\" does not exist.",
    "scribunto-common-notafunction" -> "Script error: \"$2\" is not a function.",
    "scribunto-common-timeout" ->
      "The time allocated for running scripts has expired.",
    "scribunto-common-no-details" -> "No details about the code location available.",
    "scribunto-lua-error" -> "Lua error: $2.",
    "scribunto-lua-error-location" -> "Lua error $1: $2.",
    "scribunto-lua-notarrayreturn" ->
      ("Script error: The module returned a $2 value. " +
        "It is supposed to return an export table."),
    "scribunto-line" -> "at line $1",
    "scribunto-module-line" -> "in $1 at line $2",
    "scribunto-doc-page-name" -> "Module:$1/doc",
    "rfcurl" -> "https://datatracker.ietf.org/doc/html/rfc$1",
    "pubmedurl" -> "//www.ncbi.nlm.nih.gov/pubmed/$1?dopt=Abstract",
    "toc" -> "Contents",
    "editsection" -> "edit",
    "editsectionhint" -> "Edit section: $1",
    "red-link-title" -> "$1 (page does not exist)",
    "thumbnail_error" -> "Error creating thumbnail: $1",
    "thumbnail_invalid_params" -> "Invalid thumbnail parameters",
    "unstrip-depth-warning" -> "Unstrip depth limit exceeded ($1)",
    "unstrip-size-warning" -> "Unstrip size limit exceeded ($1)"
  )
