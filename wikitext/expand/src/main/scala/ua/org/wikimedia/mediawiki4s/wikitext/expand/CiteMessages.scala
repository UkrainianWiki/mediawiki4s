package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The messages of MediaWiki's extension Cite 1.47 in English, wikitext all of them. */
private[wikitext] object CiteMessages:

  val English: Map[String, String] = Map(
    "cite_error" ->
      "Cite error: $1",
    "cite_error_ref_invalid_dir" ->
      "Invalid <code>dir=\"$1\"</code>, must be \"ltr\", \"rtl\" or \"auto\".",
    "cite_error_ref_conflicting_dir" ->
      "One of the <code>&lt;ref></code> tags with the name \"$1\" does have a conflicting dir attribute.",
    "cite_error_ref_numeric_key" ->
      "Invalid <code>&lt;ref></code> tag; name cannot be a simple integer. Use a descriptive title.",
    "cite_error_ref_no_key" ->
      "The opening <code>&lt;ref></code> tag is malformed or has a bad name.",
    "cite_error_ref_too_many_keys" ->
      "Invalid parameter \"$1\" in <code>&lt;ref></code> tag. The supported parameters are: $2.",
    "cite_error_ref_parameter_suggestion" ->
      "Invalid parameter \"$1\" in <code>&lt;ref></code> tag. Did you mean \"$2\"?",
    "cite_error_ref_follow_conflicts" ->
      "A <code>&lt;ref follow=\"…\"></code> tag that is the continuation of a previous one cannot be named individually or have details.",
    "cite_error_ref_no_input" ->
      "Invalid <code>&lt;ref></code> tag; refs with no name must have content.",
    "cite_error_references_duplicate_key" ->
      "Invalid <code>&lt;ref></code> tag; name \"$1\" defined multiple times with different content.",
    "cite_error_references_invalid_parameters" ->
      "Invalid parameter \"$1\" in <code>&lt;references></code> tag. The supported parameters are: $2.",
    "cite_error_references_no_text" ->
      "Invalid <code>&lt;ref></code> tag; no text was provided for refs named \"$1\".",
    "cite_error_included_ref" ->
      "Closing <code>&lt;/ref></code> missing for <code>&lt;ref></code> tag.",
    "cite_error_included_references" ->
      "Closing tag missing for <code>&lt;references></code>.",
    "cite_error_group_refs_without_references" ->
      "<code>&lt;ref></code> tags exist for a group named \"$1\", but no corresponding <code>&lt;references group=\"$1\"/></code> tag was found.",
    "cite_error_references_group_mismatch" ->
      "<code>&lt;ref></code> tag in <code>&lt;references></code> has conflicting group attribute \"$1\".",
    "cite_error_references_missing_key" ->
      "<code>&lt;ref></code> tag with name \"$1\" defined in <code>&lt;references></code> is not used in prior text.",
    "cite_error_references_no_key" ->
      "<code>&lt;ref></code> tag defined in <code>&lt;references></code> has no name attribute.",
    "cite_error_empty_references_define" ->
      "<code>&lt;ref></code> tag with name \"$1\" defined in <code>&lt;references></code> group \"$2\" has no content.",
    "cite_reference_backlink_symbol" ->
      "↑",
    "cite_reference_link" ->
      "<sup id=\"$1\" class=\"reference\">[[#$2|<span class=\"cite-bracket\">&#91;</span>$3<span class=\"cite-bracket\">&#93;</span>]]</sup>",
    "cite_references_link_one" ->
      "<li id=\"$1\"$4><span class=\"mw-cite-backlink\">[[#$2|↑]]</span> $3</li>",
    "cite_references_link_many" ->
      "<li id=\"$1\"$4><span class=\"mw-cite-backlink\">↑ $2</span> $3</li>",
    "cite_references_link_many_format" ->
      "<sup>[[#$1|$2]]</sup>",
    "cite_references_link_many_format_backlink_labels" -> labels.mkString(" "),
    "cite_references_link_many_sep" ->
      "&#32;",
    "cite_references_link_many_and" ->
      "&#32;"
  )

  /** `a` to `z`, then `aa` to `zz`. */
  private def labels: Vector[String] =
    val letters = ('a' to 'z').map(_.toString).toVector
    letters ++ letters.flatMap(one => letters.map(one + _))

  /** The labels that wikis give to groups of references, by the names of the groups. */
  val GroupLabels: Vector[String] =
    Vector("lower-alpha", "upper-alpha", "decimal", "lower-roman", "upper-roman", "lower-greek")
      .map(ofGroup)

  /** The messages that references are written with. */
  def Keys: Vector[String] = English.keys.toVector ++ GroupLabels

  /** The message with the labels of `group`. */
  def ofGroup(group: String): String = s"cite_link_label_group-$group"
