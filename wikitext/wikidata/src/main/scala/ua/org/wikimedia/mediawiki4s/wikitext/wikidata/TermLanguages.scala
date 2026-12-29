package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Unsupported
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.LanguageTable

/** In which languages Wikidata has labels and descriptions (`WikibaseContentLanguages.php`). */
private[wikidata] object TermLanguages:

  /** For names that are the same in all languages. */
  private val All = "mul"
  private val English = "en"

  /** Whether an entity may have a label in the language `code`. */
  def isKnown(code: String): Boolean =
    code == All || Others(code) || LanguageTable.of(code).exists(_.isOwn)

  /** Whether MediaWiki has another language for `code`, whose new one there may be or which is
    * English in simple words: then no label is found by it, not even one that an entity has under
    * it.
    */
  def isReplaced(code: String): Boolean =
    code == "simple" || LanguageTable.of(code).exists(_.now.isDefined)

  /** The languages in which a wiki in `own` looks for a label, one after another. */
  def chain(own: String): Vector[String] =
    (own +: LanguageTable.fallbacks(own, isStrict = true) :+ All :+ English).distinct

  /** What `find` has for the first language of [[chain]] that has any, with all the languages asked
    * up to it. After a language written in several ways come these, one made of another, which is
    * not here.
    */
  def first[A](own: String)(find: String => Option[A]): (Vector[String], Option[A]) =
    val languages = chain(own)
    val at = languages.indexWhere(find(_).isDefined)
    val asked = if at < 0 then languages else languages.take(at + 1)
    if asked.dropRight(if at < 0 then 0 else 1).exists(isWrittenVariously) then
      throw Unsupported(Kind.NoLanguage(own))
    asked -> languages.lift(at).flatMap(find)

  /** The other ways to write the language `code`: MediaWiki makes a label in `code` of one in
    * these.
    */
  def otherWritings(code: String): Vector[String] =
    val base = baseOf(code)
    if !Various(base) then Vector.empty
    else LanguageTable.all.map(_.code).filter(other => other != code && baseOf(other) == base)

  private def baseOf(code: String): String = code.takeWhile(_ != '-')

  private def isWrittenVariously(code: String): Boolean = Various(baseOf(code))

  /** `LanguageConverter::$languagesWithVariants` without English, whose other way is a joke. */
  private val Various = words("ban crh gan iu ku mni sh shi sr tg tly uz wuu zgh zh")

  /** Those that MediaWiki does not have. */
  private val Others = words(
    "agq bag bas bax bbj bfd bfw bkc bkh bkm bqz byv cak cal cnh dso dua en-us eto etu ewo fkv fmp " +
      "gju-arab gju-deva gya hoc isu kea ker kgg ksf lem lns mcn mcp mua nan-hani nge nla nmg nnh " +
      "nnz nod osa-latn ota pap-aw quc rmf rwr ryu sjd sje sju smj sms srq sva thq tpv tvu vut wes " +
      "wya yas yat yav ybb"
  )

  private def words(text: String): Set[String] = text.split(' ').toSet
