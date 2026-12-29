package ua.org.wikimedia.mediawiki4s.wikitext.html.cite

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.ReferenceTexts.*

/** Writes the wikitext of footnotes: their numbers in the page, their lists and what is wrong with
  * them. `page` has the wiki's own messages.
  */
final private[html] class ReferenceTexts(page: TagPage, site: ExpansionSite, ownDigits: Boolean):

  private val protocols = Protocols(site.syntax.words.protocols)
  private val numerals = Numerals.of(site.general.lang, ownDigits)

  /** `value` as an attribute in wikitext has it (`Sanitizer::safeEncodeAttribute`). */
  def encoded(value: String): String = protocols.withCodes(InWikitext.in(value))

  /** The number of `one` where the page refers to it, a link to its place in the list. */
  def mark(one: Reference): String = page.message(
    "cite_reference_link",
    encoded(backlink(one, one.uses)),
    encoded(Anchors.id(note(one))),
    encoded(label(one))
  )

  private def label(one: Reference): String =
    val number = one.number.getOrElse(0)
    val own = if one.group.isEmpty then None else groupLabels(one.group).lift(number - 1)
    val written = numerals.written(number.toString)
    own.getOrElse(if one.group.isEmpty then written else s"${one.group} $written")

  private val labels = mutable.HashMap.empty[String, Vector[String]]

  /** What the wiki numbers the footnotes of `group` with, nothing for numbers. */
  private def groupLabels(group: String): Vector[String] =
    labels.getOrElseUpdate(group, page.own(CiteMessages.ofGroup(group)).fold(Vector.empty)(listed))

  /** The labels of the places that refer to one footnote. */
  private lazy val backlinkLabels: Vector[String] = listed(
    page.message("cite_references_link_many_format_backlink_labels")
  )

  /** The list of `all` without the tag around it. */
  def list(all: Vector[Reference]): TagText =
    val items = all.flatMap(one => item(one).parts :+ TagText.Part("\n", None))
    TagText(TagText.Part("\n", None) +: items)

  private def item(one: Reference): TagText =
    val text = textOf(one)
    if one.follow.isDefined then TagText("<p>") ++ text ++ TagText("</p>")
    else
      val direction =
        HtmlAttributes.written(one.dir.map(dir => Attribute("class", s"mw-cite-dir-$dir")).toVector)
      if one.uses < 1 then
        val arrow = Escaping.html(page.message("cite_reference_backlink_symbol"))
        TagText(s"<li$direction><span class=\"mw-cite-backlink\">$arrow</span> ") ++ text ++
          TagText("</li>")
      else
        val message =
          if one.uses == 1 then
            page.message(
              "cite_references_link_one",
              encoded(note(one)),
              encoded(Anchors.id(backlink(one, 1))),
              Place,
              direction
            )
          else
            page.message(
              "cite_references_link_many",
              encoded(note(one)),
              backlinks(one),
              Place,
              direction
            )
        // A message may leave the text out, or have it twice.
        val around = message.split(Place, -1).toVector.map(TagText(_))
        around.tail.foldLeft(around.head)(_ ++ text ++ _)

  private def backlinks(one: Reference): String =
    val links = Vector.tabulate(one.uses): n =>
      val number = one.number.fold("")(number => numerals.written(number.toString))
      def numeric(index: Int) =
        s"$number${numerals.decimal}${numerals.written(padded(index, one.uses))}"
      page.message(
        "cite_references_link_many_format",
        encoded(Anchors.id(backlink(one, n + 1))),
        numeric(n),
        backlinkLabels.lift(n).getOrElse(numeric(n + 1))
      )
    links.init.mkString(page.message("cite_references_link_many_sep")) +
      page.message("cite_references_link_many_and") + links.last

  private def textOf(one: Reference): TagText =
    val direction = if one.dir.contains("auto") then " dir=\"auto\"" else ""
    val lacking =
      Option.when(one.text.isEmpty):
        CiteError.warning("references_no_text", one.name.getOrElse(""))
    val text = one.text.getOrElse(TagText.Empty)
    val whole = one.warned(lacking).warning match
      case Some(error) =>
        val (before, after) = around
        text ++ TagText(s" $before${wikitext(error)}$after")
      case None => text.trimmed
    TagText(s"<span class=\"reference-text\"$direction>") ++ whole ++ TagText("</span>\n")

  /** The text of `error` without the tag around it. */
  def wikitext(error: CiteError): String =
    val own = page.message(error.key, error.values*)
    if isDisabled(page.message(ErrorMessage)) then own else page.message(ErrorMessage, own)

  /** The tag around the text of an error. */
  val around: (String, String) =
    val language = site.general.lang
    val direction = if RightToLeft(language.takeWhile(_ != '-')) then "rtl" else "ltr"
    val attributes = Vector(
      Attribute("class", "error mw-ext-cite-error"),
      Attribute("lang", language),
      Attribute("dir", direction)
    )
    (s"<span${HtmlAttributes.written(attributes)}>", "</span>")

private[html] object ReferenceTexts:

  private val ErrorMessage = "cite_error"

  /** Stands for the text of a footnote in its message, whose values never have it. */
  private val Place = "\u0000"

  /** The languages that are written from right to left. */
  private val RightToLeft = Set(
    "aeb",
    "ar",
    "arc",
    "arq",
    "ary",
    "arz",
    "azb",
    "bcc",
    "bgn",
    "bqi",
    "ckb",
    "dv",
    "fa",
    "glk",
    "he",
    "khw",
    "ks",
    "lki",
    "lrc",
    "luz",
    "mzn",
    "nqo",
    "pnb",
    "ps",
    "sd",
    "sdh",
    "skr",
    "ug",
    "ur",
    "yi"
  )

  /** The place in the page that refers to `one` for the time `use`. */
  private def backlink(one: Reference, use: Int): String =
    one.name match
      case Some(name)      => s"cite_ref-${joined(s"${name}_${one.id}")}-${use - 1}"
      case None if use > 1 => s"cite_ref-${one.id}-${use - 1}"
      case None            => s"cite_ref-${one.id}"

  /** The place of `one` in its list. */
  private def note(one: Reference): String =
    s"cite_note-${one.name.fold("")(name => s"${joined(name)}-")}${one.id}"

  /** A link reads several blanks as one `_`. */
  private def joined(name: String): String = Blanks.replaceAllIn(name, "_")

  /** `\s` and `_` in PHP. */
  private val Blanks = "[_\\s\\x{85}\\p{Z}]+".r

  private def listed(labels: String): Vector[String] =
    if isDisabled(labels) then Vector.empty else labels.split("\\s+", -1).toVector

  private def isDisabled(message: String): Boolean = message.isEmpty || message == "-"

  /** `index` with as many digits as `of` has. */
  private def padded(index: Int, of: Int): String =
    val digits = index.toString
    "0" * (of.toString.length - digits.length) + digits

  private val InWikitext = Escaping.Replacements(
    Place -> "",
    "&" -> "&amp;",
    "<" -> "&lt;",
    ">" -> "&gt;",
    "\"" -> "&quot;",
    "'" -> "&#039;",
    "\n" -> "&#10;",
    "\r" -> "&#13;",
    "\t" -> "&#9;",
    "{" -> "&#123;",
    "}" -> "&#125;",
    "[" -> "&#91;",
    "]" -> "&#93;",
    "ISBN" -> "&#73;SBN",
    "RFC" -> "&#82;FC",
    "PMID" -> "&#80;MID",
    "|" -> "&#124;",
    "_" -> "&#95;",
    "\uff3f" -> "&#xFF3F;"
  )
