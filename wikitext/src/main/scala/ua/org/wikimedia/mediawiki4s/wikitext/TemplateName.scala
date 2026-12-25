package ua.org.wikimedia.mediawiki4s.wikitext

/** The names of templates, compared as a wiki compares them. */
object TemplateName:

  /** One form for all the ways to write a template's name: without comments and `Template:`, a run
    * of blanks and `_` as one space, the first letter a capital. A wiki's own word for the
    * namespace (`Шаблон:`) stays, since only the wiki knows it.
    */
  def canonical(name: String): String =
    val oneLine = Blanks.replaceAllIn(Comment.replaceAllIn(name, ""), " ").trim
    Prefix.replaceFirstIn(oneLine, "").capitalize

  private val Comment = """(?s)<!--.*?(?:-->|\z)""".r
  private val Blanks = """[\s_]+""".r
  private val Prefix = """(?i)^:? ?template ?: ?""".r
