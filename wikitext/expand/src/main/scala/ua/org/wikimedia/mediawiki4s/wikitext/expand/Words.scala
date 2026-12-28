package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

/** The functions that choose or change words by the wiki's language. */
private[expand] object Words:

  val ById: Map[String, PlainCall => Result] =
    Map("plural" -> plural, "grammar" -> grammar, "gender" -> gender)

  /** The form for a number (`Language::convertPlural`). */
  private def plural(call: PlainCall): Result =
    // Without a digit it is 0, and the wiki's words for what is no number need not be known.
    val hasDigit = call.first.exists(char => char >= '0' && char <= '9')
    val count = if hasDigit then counted(call.run.numbers.read(call.first)) else "0"
    val (numbered, forms) = call.rest.partition(isNumbered)
    val exact = numbered.find(form => form.substring(0, form.indexOf('=')) == count)
    Result.Text:
      exact match
        case Some(form)            => form.substring(form.indexOf('=') + 1)
        case None if forms.isEmpty => ""
        case None                  => forms(call.run.language.pluralForm(count).min(forms.size - 1))

  /** Whether `form` is given for one number, as `0=none`: a digit stands before a `=` in it. */
  private def isNumbered(form: String): Boolean =
    form.iterator
      .zip(form.iterator.drop(1))
      .exists: (char, next) =>
        next == '=' && char >= '0' && char <= '9'

  /** The number that `text` begins with, as PHP writes it. */
  private def counted(text: String): String =
    if text.nonEmpty && text.forall(char => char >= '0' && char <= '9') then
      text.toLongOption.getOrElse(Long.MaxValue).toString
    else PhpNumber.text(PhpNumber.number(text))

  private def grammar(call: PlainCall): Result =
    // The rules' authors stand under this name, and MediaWiki takes them for rules.
    if call.first == "@metadata" then throw Unsupported(Problem.Kind.NoFunction("grammar"))
    else
      val word = Marks.removed(call(1))
      Result.Text(call.run.language.inCase(word, call.first))

  /** The form for what an account has told of itself, which only the wiki knows. */
  private def gender(call: PlainCall): Result =
    call.rest match
      case Vector()     => Result.Text("")
      case Vector(form) => Result.Text(form)
      case forms        =>
        if call.run.titles.read(call.first, Namespace.User).exists(mayBeAccount) then
          throw Unsupported(Problem.Kind.NoFunction("gender"))
        else Result.Text(forms.lift(Neutral).getOrElse(forms(0)))

  /** Which form is for somebody who has told nothing. */
  private val Neutral = 2

  /** Whether an account may be called so. What stands after the prefix of another wiki, `w:Name`,
    * is taken for an account of this one, as in MediaWiki.
    */
  private def mayBeAccount(title: Title): Boolean =
    val name = title.text.value
    (title.interwiki.nonEmpty || title.ns == Namespace.User) && name.nonEmpty &&
    !name.contains('/') && !UserTarget.Ip.isLike(name)
