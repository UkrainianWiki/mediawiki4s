package ua.org.wikimedia.mediawiki4s.bots.popular.publish

/** What MediaWiki refuses in a page's title, or reads as another title: the rule the list's page,
  * the cards' file names, the licence's template and the categories share.
  */
object Titles:

  /** The characters a title cannot have; a control character cannot be in one either. */
  val Forbidden: String = "#<>[]|{}"

  private val PercentEscape = "%[0-9A-Fa-f]{2}".r

  /** MediaWiki's class `[A-Za-z0-9\x80-\xff]`, read over UTF-8 bytes, takes any character beyond
    * ASCII among an entity's letters.
    */
  private val HtmlEntity = "&(?:[A-Za-z0-9\\u0080-\\uFFFF]+|#[0-9]+|#[xX][0-9A-Fa-f]+);".r

  private val Signature = "~~~"

  /** Why `text` cannot be `what` (`a page's title`, `a file name`): an HTML entity, a character of
    * [[Forbidden]] or of `alsoForbidden`, a control character, a percent escape or `~~~`, the first
    * found in that order; `None` when it can.
    */
  def problem(text: String, what: String, alsoForbidden: String): Option[String] =
    // The entity first: `&#123;` would else be refused for its `#` alone.
    entity(text, what)
      .orElse(forbidden(text, what, Forbidden + alsoForbidden))
      .orElse(sequence(text, what))

  /** Why `text` cannot be `what` by the title's own rule alone. */
  def problem(text: String, what: String): Option[String] = problem(text, what, "")

  private def entity(text: String, what: String): Option[String] =
    HtmlEntity
      .findFirstIn(text)
      .map(found => s"$what cannot have an HTML entity, such as '$found'")

  private def forbidden(text: String, what: String, characters: String): Option[String] =
    text
      .find(c => characters.indexOf(c.toInt) >= 0 || c.isControl)
      .map { c =>
        val shown = if c.isControl then f"U+${c.toInt}%04X" else s"'${c.toString}'"
        s"$what cannot have the character $shown"
      }

  private def sequence(text: String, what: String): Option[String] =
    PercentEscape
      .findFirstIn(text)
      .map(found => s"$what cannot have a percent escape, such as '$found'")
      .orElse(Option.when(text.contains(Signature))(s"$what cannot have '$Signature'"))
