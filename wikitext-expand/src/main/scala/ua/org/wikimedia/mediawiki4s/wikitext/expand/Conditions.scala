package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.annotation.tailrec
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.Escapes

import Result.Text

/** The functions of ParserFunctions that choose between their arguments. */
private[expand] object Conditions:

  val ById: Map[String, FunctionCall => Result] = Map(
    "if" -> (call => Text(call.choice(1, call.first.nonEmpty))),
    "ifeq" -> ifEqual,
    "switch" -> switch,
    "iferror" -> ifError,
    "ifexpr" -> ifExpression,
    "ifexist" -> ifExists
  )

  val Plain: Map[String, PlainCall => Result] = Map(
    "expr" -> (call => Text(Expression.value(call.first).fold(message(call.run, _), identity)))
  )

  /** `text` as it is compared: `&#97;` is `a`. */
  private def read(text: String): String = Php.trimmed(Escapes.referencesDecoded(text))

  private def ifEqual(call: FunctionCall): Result =
    val areEqual = PhpNumber.looselyEqual(read(call.first), read(call(1)))
    Text(call.choice(AfterBoth, areEqual))

  /** Where the first of two answers stands after two texts that are compared. */
  private val AfterBoth = 2

  /** What the cases of a `#switch` before one say about it.
    *
    * @param takesNext
    *   one without a `=` was the text sought: the next one with it has the value
    * @param nextIsDefault
    *   the same for `#default`
    * @param default
    *   the case whose value counts when no case is the text sought
    * @param last
    *   the last case when it has no `=`, which counts before that
    */
  private final case class Before(
      takesNext: Boolean,
      nextIsDefault: Boolean,
      default: Option[NamedValue],
      last: Option[String]
  )

  /** The value of the first case that is `first`. */
  private def switch(call: FunctionCall): Result =
    val sought = read(call.first)
    def isSought(name: String) = PhpNumber.looselyEqual(name, sought)
    def isDefault(name: String) = call.run.site.syntax.isWord("default", name)

    @tailrec def from(n: Int, before: Before): String =
      if n >= call.size then before.last.orElse(before.default.map(_.value)).getOrElse("")
      else
        val branch = call.named(n)
        if branch.isNamed && before.takesNext then branch.value
        else
          branch.name match
            case None =>
              val written = branch.value
              val name = read(written)
              val isFound = isSought(name)
              from(
                n + 1,
                before.copy(
                  takesNext = before.takesNext || isFound,
                  nextIsDefault = before.nextIsDefault || (!isFound && isDefault(name)),
                  last = Some(written)
                )
              )
            case Some(written) =>
              val name = read(written)
              if isSought(name) then branch.value
              else if before.nextIsDefault || isDefault(name) then
                from(n + 1, Before(false, false, Some(branch), None))
              else from(n + 1, before.copy(last = None))

    Text(from(1, Before(false, false, None, None)))

  private def ifError(call: FunctionCall): Result =
    Text:
      if hasError(call.first) then call(1)
      else if call.has(WithoutError) then call(WithoutError)
      else call.first

  /** Where the text stands that `#iferror` gives in place of one without an error. */
  private val WithoutError = 2

  private val TagWithError: Regex = "<(?:strong|span|p|div)(?=\\s)([^>]*+)".r
  private val ClassValue: Regex = "(?<=\\s)class=\"([^\"]*+)\"".r

  /** Whether `text` has a tag of the class `error`, as MediaWiki's notices have. */
  private def hasError(text: String): Boolean =
    TagWithError
      .findAllMatchIn(text)
      .flatMap(tag => ClassValue.findAllMatchIn(tag.group(1)))
      .exists(_.group(1).split("\\s").contains("error"))

  private def ifExpression(call: FunctionCall): Result =
    Text(Expression.isTrue(call.first) match
      case Right(isTrue) => call.choice(1, isTrue)
      case Left(error)   => message(call.run, error))

  private def message(run: Run, error: ExpressionError): String =
    Marks.errorStrong(Escaping.htmlWithApostrophe(run.notice(error.key, error.values*)))

  private def ifExists(call: FunctionCall): Result =
    val isThere = call.run.titles.read(call.first).exists(call.run.isThere)
    Text(call.choice(1, isThere))
