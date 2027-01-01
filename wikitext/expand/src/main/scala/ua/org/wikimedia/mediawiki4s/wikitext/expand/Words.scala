package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

import PluralRules.Count

/** The functions that choose or change words by the wiki's language. */
private[expand] object Words:

  val ById: Map[String, PlainCall => Result] =
    Map("plural" -> plural, "grammar" -> grammar, "gender" -> gender, "language" -> language)

  /** The name of a language, by default of that of the page. */
  private def language(call: PlainCall): Result =
    val code = if call.first.isEmpty then call.run.language.code else call.first
    Result.Text(call.run.scripting.languageName(code, Option(call(1)).filter(_.nonEmpty)))

  /** The form for a number (`Language::convertPlural`). */
  private def plural(call: PlainCall): Result =
    // Without a digit it is 0, and the wiki's words for what is no number need not be known.
    val numbers = call.run.numbers
    val count = if numbers.hasDigit(call.first) then counted(numbers.read(call.first)) else NoCount
    Result.Text(formFor(count, call.rest, call.run.language))

  /** What PHP makes of a text without a number. */
  private val NoCount = Count("0", isWhole = false)

  /** The one of the forms `all` for the number `count`. */
  def formFor(count: Count, all: Seq[String], language: => LanguageRules): String =
    val (numbered, forms) = all.partition(isNumbered)
    val exact = numbered.find(form => form.substring(0, form.indexOf('=')) == count.text)
    exact match
      case Some(form)            => form.substring(form.indexOf('=') + 1)
      case None if forms.isEmpty => ""
      case None                  => forms(language.plural.form(count).min(forms.size - 1))

  /** Whether `form` is given for one number, as `0=none`: a digit stands before a `=` in it. */
  private def isNumbered(form: String): Boolean =
    form.iterator
      .zip(form.iterator.drop(1))
      .exists: (char, next) =>
        next == '=' && char >= '0' && char <= '9'

  /** The number that `text` begins with. */
  private def counted(text: String): Count =
    if text.nonEmpty && text.forall(char => char >= '0' && char <= '9') then
      Count(text.toLongOption.getOrElse(Long.MaxValue).toString, isWhole = true)
    else Count(PhpNumber.text(PhpNumber.number(text)), isWhole = false)

  private def grammar(call: PlainCall): Result =
    // The rules' authors stand under this name, and MediaWiki takes them for rules.
    if call.first == "@metadata" then throw Unsupported(Problem.Kind.NoFunction("grammar"))
    else
      val word = Marks.removed(call(1))
      call.run.language.cases.inCase(word, call.first) match
        case WordCases.Changed.To(changed) => Result.Text(changed)
        case WordCases.Changed.NotHere     => throw Unsupported(Problem.Kind.NoFunction("grammar"))

  /** The form for what an account has told of itself, which only the wiki knows. */
  private def gender(call: PlainCall): Result =
    Result.Text(formOf(call.first, call.rest.toVector, call.run.titles))

  /** The one of `forms` for the account `name`. */
  def formOf(name: String, forms: Vector[String], titles: Titles): String = forms match
    case Vector()     => ""
    case Vector(form) => form
    case _            =>
      if titles.read(name, Namespace.User).exists(mayBeAccount) then
        throw Unsupported(Problem.Kind.NoFunction("gender"))
      else forms.lift(Neutral).getOrElse(forms(0))

  /** Which form is for somebody who has told nothing. */
  private val Neutral = 2

  /** Whether an account may be called so. What stands after the prefix of another wiki, `w:Name`,
    * is taken for an account of this one, as in MediaWiki.
    */
  private def mayBeAccount(title: Title): Boolean =
    val name = title.text.value
    (title.interwiki.nonEmpty || title.ns == Namespace.User) && name.nonEmpty &&
    !name.contains('/') && !UserTarget.Ip.isLike(name)
