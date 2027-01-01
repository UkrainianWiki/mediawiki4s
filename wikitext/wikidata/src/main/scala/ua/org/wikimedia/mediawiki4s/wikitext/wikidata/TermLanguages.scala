package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Unsupported
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.LanguageTable

/** In which languages Wikidata has labels and descriptions (`WikibaseContentLanguages.php`). */
private[wikitext] object TermLanguages:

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
  def chain(own: String): Vector[String] = steps(own).map(_.from)

  /** What `find` has for the first language of [[chain]] that has any, with the code of the
    * language that it is given in, and with all the languages asked up to it. One whose letters
    * MediaWiki would change is not here.
    */
  def first[A](own: String)(find: String => Option[A]): (Vector[String], Option[(A, String)]) =
    val languages = steps(own)
    val at = languages.indexWhere(step => find(step.from).isDefined)
    val asked = if at < 0 then languages else languages.take(at + 1)
    val found =
      for
        step <- languages.lift(at)
        text <- find(step.from)
      yield
        if step.isChanged then throw Unsupported(Kind.NoLanguage(own))
        text -> step.as
    asked.map(_.from) -> found

  /** The other ways to write the language `code`, in the order in which MediaWiki makes a label in
    * `code` of one in these.
    */
  def otherWritings(code: String): Vector[String] = writings(code).map(_.from)

  /** Whether MediaWiki gives a label in one of [[otherWritings]] as it is for one in `code`. */
  def keepsLetters(code: String): Boolean = Various.contains(code) && !Changing(code)

  /** A language in which a label is looked for, the one that it is given in, and whether its
    * letters are changed for that.
    */
  final private case class Step(from: String, as: String, isChanged: Boolean)

  private def steps(own: String): Vector[Step] =
    val asked = (own +: LanguageTable.fallbacks(own, isStrict = true)).flatMap: code =>
      Step(code, code, isChanged = false) +: writings(code)
    (asked ++ Vector(All, English).map(code => Step(code, code, isChanged = false)))
      .distinctBy(_.from)
      .filter(step => isKnown(step.as))

  private def writings(code: String): Vector[Step] =
    val all = Various.getOrElse(code.takeWhile(_ != '-'), Vector.empty)
    if !all.contains(code) then Vector.empty
    else all.filter(_ != code).map(Step(_, code, isChanged = !keepsLetters(code)))

  /** The languages that are written in several ways, each with these in the order in which one
    * takes the place of the language itself (`LanguageConverter::$languagesWithVariants` and
    * `getVariantFallbacks`). English is not here, whose other way is a joke.
    */
  private val Various: Map[String, Vector[String]] = Vector(
    "ban ban-bali ban-x-dharma ban-x-palmleaf ban-x-pku",
    "crh crh-cyrl crh-latn",
    "gan gan-hans gan-hant",
    "iu ike-cans ike-latn",
    "ku ku-arab ku-latn",
    "mni mni-beng",
    "sh sh-cyrl sh-latn",
    "shi shi-latn shi-tfng",
    "sr sr-ec sr-el",
    "tg tg-latn",
    "tly tly-cyrl",
    "uz uz-latn uz-cyrl",
    "wuu wuu-hans wuu-hant",
    "zgh zgh-latn",
    "zh zh-hans zh-hant zh-cn zh-tw zh-hk zh-sg zh-mo zh-my"
  ).map(_.split(' ').toVector).map(codes => codes.head -> codes).toMap

  /** Those of them for which MediaWiki changes a label in another writing. For the others it does
    * so only when a certain way is asked for, `zh-hant`.
    */
  private val Changing = words("sh tly")

  /** Those that MediaWiki does not have. */
  private val Others = words(
    "agq bag bas bax bbj bfd bfw bkc bkh bkm bqz byv cak cal cnh dso dua en-us eto etu ewo fkv fmp " +
      "gju-arab gju-deva gya hoc isu kea ker kgg ksf lem lns mcn mcp mua nan-hani nge nla nmg nnh " +
      "nnz nod osa-latn ota pap-aw quc rmf rwr ryu sjd sje sju smj sms srq sva thq tpv tvu vut wes " +
      "wya yas yat yav ybb"
  )

  private def words(text: String): Set[String] = text.split(' ').toSet
