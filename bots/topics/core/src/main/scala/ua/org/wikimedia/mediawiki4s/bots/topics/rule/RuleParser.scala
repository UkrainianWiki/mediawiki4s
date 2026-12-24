package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.regex.Pattern

import scala.util.{Failure, Success, Try}

import org.apache.jena.query.{Query, QueryFactory, QueryParseException, Syntax}
import org.apache.jena.sparql.syntax.ElementGroup

/** Reads a rule's file: the header, comment lines before the pattern with `# follow` or `# stop`
  * and `# reason: …`, and the pattern, a closed part of SPARQL 1.1 which Jena parses. The pattern
  * has the prefixes `wd`, `wdt`, `schema`, `mediawiki` and `rdfs`, and selects a `?child` in its
  * `?parent`; `?topic` may stand in it.
  *
  * In the pattern are triples, their paths made with `/`, `|`, and `*` or `+` on one `wdt:`
  * property; and `FILTER`s of comparisons, `&&`, `||`, `!`, `+`, `-`, `CONTAINS`, `STRSTARTS`,
  * `STRENDS`, `REGEX`, `LCASE`, `SUBSTR`, `STRLEN`, `REPLACE`, `STRBEFORE`, `CONCAT`, `EXISTS` and
  * `NOT EXISTS`. Everything else is refused, and so is whatever could fail when the rule runs
  * ([[KindChecker]]).
  *
  * The file has at most 10,000 characters and no `\u` escape, an expression or a path is at most
  * 100 operators deep, a constant has at most nine digits, and every IRI is absolute.
  */
object RuleParser:

  JenaStart.done()

  private val Comment = "#"
  private val ReasonStart = "reason:"

  /** The lines of the query before the rule's file: the prefixes and the opening brace. */
  private val WrapperLines = 1

  /** The most characters of a rule's file, which also bounds how deep a pattern can be. */
  private val LongestFile = 10000

  /** What a relative IRI resolves against, so that nothing of the machine does. It is refused, and
    * no message shows it.
    */
  private val Base = "http://rule.invalid/"

  // Jena resolves `http:x` against the base too, as older standards of IRIs allowed.
  private val Scheme =
    Pattern.compile("(?i)(?!https?:(?!//))[A-Z][A-Z0-9+.\\-]*:")

  // Jena reads these escapes before anything else, so that one can end a comment or a string.
  private val CodepointEscape = Pattern.compile("\\\\[uU][0-9A-Fa-f]{4}")

  /** What a typed literal is written with. */
  private val Typed = "^^"

  private val Word = Pattern.compile("[\\p{L}\\p{N}_:?$.\\-]+|\\S")
  // Jena's lexer names the word it read as a prefix; only a plain word is taken from it.
  private val Prefix = Pattern.compile("after prefix \"([\\p{L}\\p{N}_]+)\"")
  private val Aggregate =
    Pattern.compile("(?i)\\b(COUNT|SUM|MIN|MAX|AVG|SAMPLE|GROUP_CONCAT)\\b")

  private val Directions = Map("follow" -> Direction.Follow, "stop" -> Direction.Stop)

  /** The rule named `name` that `text` holds, or why it holds none. */
  def parse(name: String, text: String): Either[RuleError, Rule] =
    val source = RuleSource(text.stripPrefix("﻿"))
    val rule =
      for
        _ <- Either.cond(
          text.codePointCount(0, text.length) <= LongestFile,
          (),
          Fault(None, "the file has more than 10,000 characters")
        )
        _ <- unescaped(source)
        header <- header(source.text)
        (direction, reason) = header
        query <- parsed(source)
        _ <- absolute(source)
        _ <- untyped(source)
        where <- pattern(source, query)
        _ <- KindChecker(source).check(where)
      yield Rule(name, direction, reason, where, text)
    rule.left.map(fault => RuleError(name, fault.line, fault.message))

  /** The direction and the reason of the comment lines before the pattern. */
  private def header(text: String): Either[Fault, (Direction, String)] =
    val comments = text.linesIterator
      .map(_.trim)
      .zipWithIndex
      .takeWhile((line, _) => line.isEmpty || line.startsWith(Comment))
      .map((line, at) => (line.stripPrefix(Comment).trim, at + 1))
      .toVector
    val directions = comments.flatMap((words, line) => Directions.get(words).map(_ -> line))
    val reasons = comments.collect {
      case (words, line) if words.startsWith(ReasonStart) =>
        words.stripPrefix(ReasonStart).trim -> line
    }
    for
      direction <- one(directions, "a second `# follow` or `# stop`")
        .flatMap(_.toRight(Fault(None, "no `# follow` or `# stop` before the pattern")))
      reason <- one(reasons, "a second `# reason`").flatMap {
        case Some((reason, line)) =>
          Either.cond(reason.nonEmpty, reason, Fault(Some(line), "`# reason:` gives no reason"))
        case None => Left(Fault(None, "no `# reason: …` before the pattern"))
      }
    yield
      val (found, _) = direction
      (found, reason)

  /** The only one of `found`, values with their lines, if any. */
  private def one[A](found: Vector[(A, Int)], twice: String): Either[Fault, Option[(A, Int)]] =
    found.drop(1).headOption match
      case Some((_, line)) => Left(Fault(Some(line), twice))
      case None            => Right(found.headOption)

  private def wrapped(text: String): String =
    val prefixes =
      RuleVocabulary.Prefixes.map((prefix, iri) => s"PREFIX $prefix: <$iri>").mkString(" ")
    s"$prefixes SELECT DISTINCT ?parent ?child WHERE {\n$text\n}"

  private def unescaped(source: RuleSource): Either[Fault, Unit] =
    source.text
      .split("\n", -1)
      .zipWithIndex
      .collectFirst {
        case (line, at) if CodepointEscape.matcher(line).find() => at + 1
      }
      .map(line => Fault(Some(line), "`\\u`: write the character itself, not its code"))
      .toLeft(())

  private def absolute(source: RuleSource): Either[Fault, Unit] =
    source.iris
      .find((iri, _) => !Scheme.matcher(iri).lookingAt())
      .map((iri, line) => Fault(Some(line), s"`<${cut(iri)}>` is a relative IRI"))
      .toLeft(())

  // Once parsed, a typed literal cannot be told from a plain one.
  private def untyped(source: RuleSource): Either[Fault, Unit] =
    source
      .first(Typed)
      .map(line => Fault(Some(line), s"`$Typed`: a literal has no type of its own"))
      .toLeft(())

  private def parsed(source: RuleSource): Either[Fault, Query] =
    // Jena's parser goes down the text: what nests too deep for it overflows the stack, which is
    // no `NonFatal` error.
    try
      Try(QueryFactory.create(wrapped(source.text), Base, Syntax.syntaxSPARQL_11)) match
        case Success(query)                      => Right(query)
        case Failure(error: QueryParseException) => Left(notSparql(source, error))
        case Failure(error)                      => Left(failed(source, message(error)))
    catch case _: StackOverflowError => Left(Fault(None, "not SPARQL: nested too deeply"))

  private def message(error: Throwable): String = Option(error.getMessage).getOrElse("")

  // Jena compiles the constant patterns of REGEX and REPLACE as it parses, and its refusal of one
  // names the function first.
  private def failed(source: RuleSource, message: String): Fault =
    if message.contains("pattern exception") then
      val function = if message.startsWith("REPLACE") then "REPLACE" else "REGEX"
      Fault(source.only(function), s"the pattern of `$function` does not compile")
    else Fault(None, "not SPARQL")

  // Jena's own message quotes the query at length, so only its place is taken.
  private def notSparql(source: RuleSource, error: QueryParseException): Fault =
    val lines = source.text.split("\n", -1)
    val line = Option
      .when(error.getLine > WrapperLines)(math.min(error.getLine - WrapperLines, source.lines))
    val why = message(error)
    // Jena gives no place for a BIND of a variable that is in use.
    if why.startsWith("BIND") then
      Fault(source.first("BIND"), "`BIND` is not part of a rule's language")
    else if why.contains("Aggregate") then
      val word = line.flatMap(at => found(Aggregate, lines(at - 1), 0)).getOrElse("COUNT")
      Fault(line, s"`$word`: an aggregate is not part of a rule's language")
    else
      val prefix = Prefix.matcher(why)
      val word =
        if prefix.find() then Some(cut(prefix.group(1)))
        else
          line
            .filter(_ == error.getLine - WrapperLines)
            .flatMap(at => found(Word, lines(at - 1), math.max(0, error.getColumn - 1)))
      Fault(line, word.fold("not SPARQL")(at => s"not SPARQL at `$at`"))

  private def found(pattern: Pattern, line: String, from: Int): Option[String] =
    val matcher = pattern.matcher(line)
    Option.when(from < line.length && matcher.find(from))(cut(matcher.group()))

  private def pattern(source: RuleSource, query: Query): Either[Fault, Vector[Clause]] =
    // What may follow the closing brace of the pattern.
    val modifiers = Vector(
      query.hasLimit -> "LIMIT",
      query.hasOffset -> "OFFSET",
      query.hasOrderBy -> "ORDER",
      query.hasGroupBy -> "GROUP",
      query.hasHaving -> "HAVING",
      query.hasValues -> "VALUES"
    ).collectFirst { case (true, word) => word }
    modifiers match
      case Some(word) =>
        Left(Fault(source.first(word), s"not SPARQL of a pattern: `$word` after a closing brace"))
      case None =>
        query.getQueryPattern match
          case group: ElementGroup => PatternReader(source).group(group, 0)
          case other               => Left(PatternReader(source).refused(other))
