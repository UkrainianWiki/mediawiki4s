package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** What MediaWiki 1.47 with the extension `cldr`, which every wiki of Wikimedia has, knows of each
  * language: a table that `scripts/wikitext-truth.sh save-languages` writes.
  */
private[wikitext] object LanguageTable:

  /** @param isOwn
    *   whether MediaWiki itself lists it, and not `cldr` alone
    * @param hasTexts
    *   whether there are texts of the interface in it
    * @param isKnown
    *   whether its code is known to be one
    * @param hasNames
    *   whether `cldr` has names of languages in it
    * @param now
    *   the code that took its place
    * @param bcp47
    *   its code by the standard, where the rule for all gives another
    * @param fallbacks
    *   the languages whose texts stand in for its own, without English at the end
    * @param name
    *   its name in itself, where MediaWiki has one
    */
  final case class Entry(
      code: String,
      isOwn: Boolean,
      hasTexts: Boolean,
      isKnown: Boolean,
      isRtl: Boolean,
      hasNames: Boolean,
      now: Option[String],
      bcp47: Option[String],
      fallbacks: Vector[String],
      name: Option[String]
  )

  lazy val all: Vector[Entry] =
    val text = Using.resource(LuaModules.getClass.getResourceAsStream("languages/languages.tsv")):
      in => String(in.readAllBytes, UTF_8)
    text.linesIterator.drop(1).map(read).toVector

  private def read(line: String): Entry = line.split("\t", -1).toVector match
    case Vector(code, is, now, bcp47, fallbacks, name) =>
      val facts = is.split(',').toSet
      Entry(
        code,
        isOwn = facts("own"),
        hasTexts = facts("texts"),
        isKnown = facts("known"),
        isRtl = facts("rtl"),
        hasNames = facts("names"),
        now = Option(now).filter(_.nonEmpty),
        bcp47 = Option(bcp47).filter(_.nonEmpty),
        fallbacks = fallbacks.split(',').toVector.filter(_.nonEmpty),
        name = Option(name).filter(_.nonEmpty)
      )
    case _ => sys.error(line)

  private lazy val byCode: Map[String, Entry] = all.map(entry => entry.code -> entry).toMap

  /** The codes of MediaWiki by those of the standard that no rule gives. A code that has another in
    * its place is none.
    */
  private lazy val byStandard: Map[String, String] =
    all
      .filter(_.now.isEmpty)
      .flatMap(entry => entry.bcp47.map(_.toLowerCase(Locale.ROOT) -> entry.code))
      .toMap

  def of(code: String): Option[Entry] = byCode.get(code)

  /** The code that MediaWiki has now for `code`, its own or one of the standard. */
  def codeOf(code: String): String =
    val small = code.toLowerCase(Locale.ROOT)
    val own = byStandard.getOrElse(small, small)
    of(own).flatMap(_.now).getOrElse(own)

  /** `code` by the standard BCP 47 (`LanguageCode::bcp47`). */
  def standard(code: String): String =
    val small = code.toLowerCase(Locale.ROOT)
    of(small)
      .flatMap(_.bcp47)
      .getOrElse:
        val parts = small.split("-", -1).toVector
        parts.zipWithIndex
          .map: (part, n) =>
            if n == 0 || parts(n - 1) == "x" then part
            else
              part.length match
                case CountryLength => part.toUpperCase(Locale.ROOT)
                case ScriptLength  => part.capitalize
                case _             => part
          .mkString("-")

  /** `UA` in `uk-UA`, `Latn` in `uk-Latn`. */
  private val CountryLength = 2
  private val ScriptLength = 4

  /** Whether a language may be called so (`isValidBuiltInCode`). */
  def isBuiltIn(code: String): Boolean = BuiltIn.matches(code)

  private val BuiltIn = "[a-z0-9-]{2,128}".r

  /** Whether `code` may stand for a language, known or not (`isValidCode`). */
  def isValid(code: String): Boolean =
    code.getBytes(UTF_8).length <= MostBytes &&
      !code.exists(char => Refused.indexOf(char) >= 0 || char < ' ' || char == '\u007f') &&
      !Escape.findFirstIn(code).isDefined

  private val MostBytes = 128
  private val Refused = ":/\\&<>'\"#[]{}|\ufffd"
  private val Escape = "%[0-9A-Fa-f]{2}".r

  /** The languages whose texts stand in for those of `code`; English is the last unless `isStrict`.
    */
  def fallbacks(code: String, isStrict: Boolean): Vector[String] =
    if code == English || !isBuiltIn(code) then Vector.empty
    else
      val own = of(code).fold(Vector.empty)(_.fallbacks)
      if isStrict || own.contains(English) then own else own :+ English

  val English: String = "en"
