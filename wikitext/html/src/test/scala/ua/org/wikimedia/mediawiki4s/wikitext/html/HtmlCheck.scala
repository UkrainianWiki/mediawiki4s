package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.annotation.tailrec
import scala.util.matching.Regex

/** Looks for what a page's HTML must not hold. It knows nothing of the module that wrote it: its
  * lists are its own, and it takes nothing but what is written most strictly.
  */
object HtmlCheck:

  private val Elements =
    ("a abbr area b bdi bdo big blockquote br caption center cite code data dd del dfn div dl dt em " +
      "figcaption figure font h1 h2 h3 h4 h5 h6 hr i img ins kbd li link map mark meta ol p pre q rb rp rt rtc ruby s samp " +
      "small span strike strong sub sup table tbody td th time tr tt u ul var wbr").split(' ').toSet

  /** Those of a formula. Its attributes are names, lengths, colours and one address of its kind. */
  private val OfFormulas =
    ("math menclose merror mfrac mi mmultiscripts mn mo mover mpadded mphantom mprescripts mroot mrow mspace " +
      "msqrt mstyle msub msubsup msup mtable mtd mtext mtr munder munderover").split(' ').toSet

  private val InFormulas =
    ("accent accentunder class columnalign depth display displaystyle fence form height id largeop linebreak " +
      "linethickness lspace mathbackground mathcolor mathsize mathvariant maxsize minsize movablelimits " +
      "rspace scriptlevel separator stretchy style symmetric voffset width xmlns").split(' ').toSet

  private val Void = Set("area", "br", "hr", "img", "wbr", "link", "meta")

  private val Attributes =
    ("abbr about align alt axis bgcolor border cellpadding cellspacing char charoff cite class clear " +
      "color colspan compact content coords datatype datetime decoding dir face frame headers height href id " +
      "itemid itemprop itemref itemscope itemtype lang loading name noshade nowrap property rel resource rev " +
      "role rowspan rules scope shape size span src srcset start style summary title type typeof usemap valign value " +
      "width").split(' ').toSet

  /** Those that a browser follows; `cite`, which none does, MediaWiki lets through as it is. */
  private val Addresses = Set("href", "src", "srcset", "resource", "itemid", "itemtype")

  // format: off
  private val Schemes = Set(
    "http",
    "https",
    "ftp",
    "ftps",
    "ssh",
    "sftp",
    "irc",
    "ircs",
    "xmpp",
    "sip",
    "sips",
    "gopher",
    "telnet",
    "nntp",
    "worldwind",
    "mailto",
    "tel",
    "sms",
    "news",
    "svn",
    "git",
    "mms",
    "bitcoin",
    "magnet",
    "urn",
    "geo",
    "matrix",
    "redis"
  )
  // format: on

  /** A value may hold a `>`, as MediaWiki writes the words of an image map: nothing ends by it. */
  private val Tag = "<(/?)([a-z][a-z0-9]*)((?: [a-zA-Z_][\\w:.\\-]*=\"[^\"<]*\")*)( /)?>".r
  private val Attribute = " ([a-zA-Z_][\\w:.\\-]*)=\"([^\"]*)\"".r
  private val Bad = "(?i)expression|url\\s*\\(|javascript|-o-link|@import|image\\s*\\(".r

  /** A style as it may stand in a page, in exactly this form: what is in it may have no `</`. */
  private val Style =
    "<style data-mw-deduplicate=\"TemplateStyles:[^\"<>]*\">((?:[^<]|<(?![/!a-zA-Z]))*+)</style>".r
  private val StyleLink =
    "<link rel=\"mw-deduplicated-inline-style\" href=\"mw-data:TemplateStyles:[\\w%.~;@$!*(),/:+-]*\" />".r

  /** What a style must not hold: other hosts, and what older browsers ran. */
  private val BadStyle =
    "(?i)expression\\s*\\(|javascript:|-o-link|behaviou?r\\s*:|@import|url\\((?!\"(?:https:)?//(?:upload|thumb)\\.wikimedia\\.org/)".r

  /** What stands before a formula that has an item, in exactly this form. */
  private val Prolog = "<\\?xml version=\"1\\.0\"\\?>\n(?=<math )".r

  def faults(html: String): Vector[String] =
    val styles = Style.findAllMatchIn(html).map(_.group(1)).toVector
    val inStyles = styles
      .flatMap(css => BadStyle.findFirstIn(css.replaceAll("\"(?:[^\"\\\\]|\\\\.)*+\"(?!\\))", "")))
      .map(one => s"style $one")
    inStyles ++ faultsBeside(
      Prolog.replaceAllIn(StyleLink.replaceAllIn(Style.replaceAllIn(html, ""), ""), "")
    )

  private def faultsBeside(html: String): Vector[String] =
    val tags = Tag.findAllMatchIn(html).toVector
    val outside = Tag.replaceAllIn(html, "")
    val loose =
      Vector("<", ">", "\u007f", "\u0000").filter(outside.contains).map(one => s"loose $one")
    val inTags = tags.flatMap: tag =>
      val name = tag.group(2)
      val isOfFormula = OfFormulas(name)
      Option.unless(Elements(name) || isOfFormula)(s"<$name>").toVector ++
        Attribute
          .findAllMatchIn(tag.group(3))
          .flatMap: one =>
            if isOfFormula && InFormulas(one.group(1)) then
              Option.when(Bad.findFirstIn(unescaped(decoded(one.group(2)))).isDefined)(one.group(0))
            else attribute(one.group(1), one.group(2))
    loose ++ inTags ++ nesting(
      tags.toList.map(tag =>
        (tag.group(1) == "/", tag.group(2), tag.group(4) != null)
      ), // scalafix:ok DisableSyntax.null
      Nil
    )

  private def attribute(name: String, value: String): Option[String] =
    val isKnown =
      Attributes(name) || name.startsWith("aria-") || name.startsWith("data-")
    val written = decoded(value).filter(_ > ' ').toLowerCase
    // Each of a list, what follows an address in it included.
    val addresses = if name == "srcset" then written.split(',').toVector else Vector(written)
    val isAddress = Addresses(name) && addresses.exists(isForbidden)
    val isStyle = name == "style" && Bad.findFirstIn(unescaped(decoded(value))).isDefined
    Option.when(!isKnown || isAddress || isStyle)(s"$name=\"$value\"")

  private def isForbidden(address: String): Boolean =
    val scheme = address.takeWhile(one => !"/?#".contains(one)).split(":", 2)
    scheme.length == 2 && !Schemes(scheme.head)

  /** The codes with which a browser would read an address or a style. */
  private def decoded(value: String): String =
    val numbers = "&#(x?)([0-9a-fA-F]+);".r.replaceAllIn(
      value,
      code =>
        val number = Integer.parseInt(code.group(2), if code.group(1).isEmpty then 10 else 16)
        Regex.quoteReplacement(Character.toString(number))
    )
    numbers.replace("&colon;", ":").replace("&Tab;", "").replace("&NewLine;", "")

  /** The characters that a style writes by a `\\`, as a browser reads them: `\\75 rl` is `url`. */
  private def unescaped(style: String): String =
    "\\\\(?:([0-9a-fA-F]{1,6})\\s?|(.))".r.replaceAllIn(
      style,
      code =>
        val written = Option(code.group(1)).map(Integer.parseInt(_, 16)) match
          case Some(number) if Character.isValidCodePoint(number) => Character.toString(number)
          case Some(_)                                            => "?"
          case None                                               => code.group(2)
        Regex.quoteReplacement(written)
    )

  @tailrec private def nesting(
      tags: List[(Boolean, String, Boolean)],
      open: List[String]
  ): Vector[String] = tags match
    case Nil                                => open.toVector.map(one => s"open <$one>")
    case (_, name, _) :: rest if Void(name) => nesting(rest, open)
    case (_, name, true) :: _               => Vector(s"<$name />")
    case (false, name, _) :: rest           => nesting(rest, name :: open)
    case (true, name, _) :: rest if open.headOption.contains(name) => nesting(rest, open.tail)
    case (true, name, _) :: _                                      => Vector(s"</$name>")
