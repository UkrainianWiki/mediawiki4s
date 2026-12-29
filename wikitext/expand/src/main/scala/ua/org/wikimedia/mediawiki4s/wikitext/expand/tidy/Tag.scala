package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

/** A name of elements, and what the rules of HTML 5 and MediaWiki say of it. */
final private[wikitext] class Tag private (val name: String):

  import Tag.*

  /** No end tag of another element closes it without a word (`HTMLData::SPECIAL`). */
  val isSpecial: Boolean = Special(name)

  /** It is closed when a tag needs it to be. */
  val isImplied: Boolean = Implied(name)

  /** Text loose in it belongs before the table. */
  val isFostering: Boolean = Fostering(name)
  val isOfTable: Boolean = OfTable(name)
  val isFigure: Boolean = name == "figure" || name == "figcaption"

  /** At it the search for an open element ends: for most names, for `<li>`, for parts of tables,
    * and for the item that a new one closes.
    */
  val endsScope: Boolean = EndsScope(name)
  val endsList: Boolean = endsScope || name == "ol" || name == "ul"
  val endsTable: Boolean = name == "table"
  val endsItem: Boolean = isSpecial && !HoldsItems(name)
  val isItem: Boolean = Items(name)

  /** It stands in a paragraph. */
  val isInline: Boolean = Inline(name)

  /** A paragraph's end cuts it in two. */
  val isSplit: Boolean = Split(name)
  val isMetadata: Boolean = Metadata(name)
  val isVoid: Boolean = Void(name)

  /** Loose text in it gets a paragraph. */
  val wantsParagraphs: Boolean = name == "html" || name == "blockquote"

  /** Empty and without attributes, it is marked so. */
  val isMarkedEmpty: Boolean = name == "li" || name == "p" || name == "tr"

private[wikitext] object Tag:

  def apply(name: String): Tag = Known.getOrElse(name, new Tag(name))

  private def names(text: String): Set[String] = text.split("\\s+").toSet

  private val Special = names(
    "address applet area article aside base basefont bgsound blockquote body br button caption " +
      "center col colgroup dd details dir div dl dt embed fieldset figcaption figure footer form " +
      "frame frameset h1 h2 h3 h4 h5 h6 head header hr html iframe img input li link listing " +
      "main marquee menu menuitem meta nav noembed noframes noscript object ol p param plaintext " +
      "pre script section select source style summary table tbody td template textarea tfoot th " +
      "thead title tr track ul wbr xmp"
  )
  private val Implied = names("dd dt li option optgroup p rb rp rt rtc")
  private val Fostering = names("table tbody tfoot thead tr")
  private val OfTable = Fostering ++ names("caption td th")
  private val EndsScope = names("applet caption html table td th marquee object template")
  private val HoldsItems = names("address div p")
  private val Items = names("li dd dt")
  private val Inline = names(
    "a abbr acronym applet audio b basefont bdi bdo big br button cite code data del dfn em font " +
      "i iframe img input ins kbd label legend map mark math object param q rb rbc rp rt rtc " +
      "ruby s samp select small source span strike strong sub sup textarea time track tt u var " +
      "video wbr"
  )
  private val Split = names("a b big code em font i nobr s small strike strong tt u")
  private val Metadata = names("style script link meta")
  private val Void = names(
    "area base basefont bgsound br col embed frame hr img input keygen link menuitem meta param " +
      "source spacer track wbr"
  )

  private val Known =
    (Special ++ Implied ++ Inline ++ Split ++ names("rb rbc strike nobr"))
      .map(name => name -> new Tag(name))
      .toMap
