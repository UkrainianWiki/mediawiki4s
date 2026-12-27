package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The texts of the errors that an expansion writes into a page, in the wiki's own language when
  * the site has them, else in the English of MediaWiki 1.47.
  */
private[expand] final class Notices(messages: Map[String, String]):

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

private[expand] object Notices:

  def filled(text: String, values: String*): String =
    Escaping
      .Replacements(values.zipWithIndex.map((value, n) => s"$$${n + 1}" -> value)*)
      .in(text)

  /** The messages that have a text here. */
  def Keys: Vector[String] = English.keys.toVector

  private val English: Map[String, String] = Map(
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
    "unstrip-depth-warning" -> "Unstrip depth limit exceeded ($1)",
    "unstrip-size-warning" -> "Unstrip size limit exceeded ($1)"
  )
