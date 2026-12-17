package ua.org.wikimedia.mediawiki4s.codegen

import scala.jdk.CollectionConverters.*

/** How the API's vocabulary splits into words, for every emitter. Nothing here knows a target
  * language: no keywords, no case conventions, no quoting.
  *
  * A word is a maximal run of letters and digits (`Character.isLetterOrDigit`); every other
  * character separates words. Words keep the case the API gave them, because the API's own capitals
  * (`wgConfirmEditForceShowCaptcha`, `OAuth`) are part of its spelling; an emitter decides how to
  * join them.
  */
object Words:

  /** A parameter name with its `{var}` parts taken out: the words left, and the words of each
    * variable in order of appearance.
    */
  final case class Template(words: Vector[String], variables: Vector[Vector[String]])

  /** An enumeration value as words. */
  enum EnumValue:
    /** The empty string. */
    case Empty

    /** A value without any word; the code points of its characters. */
    case Symbols(codePoints: Vector[Int])

    /** A value with words (`*` counts as the word `all`); `negated` for a leading `!`. */
    case Named(negated: Boolean, words: Vector[String])

  private val Variable = "\\{([^}]+)\\}".r

  def split(text: String): Vector[String] =
    val words = Vector.newBuilder[String]
    val current = new java.lang.StringBuilder
    def flush(): Unit =
      if current.length > 0 then
        words += current.toString
        current.setLength(0)
    text.codePoints().forEach { cp =>
      if Character.isLetterOrDigit(cp) then
        val _ = current.appendCodePoint(cp)
      else flush()
    }
    flush()
    words.result()

  /** The `{var}` tokens of a name, by the old rule (any text between braces). Only for callers that
    * have no snapshot to say which variables a name has; the generator takes them from
    * `templatevars`.
    */
  def tokensIn(apiName: String): Vector[String] =
    Variable.findAllMatchIn(apiName).map(_.group(1)).toVector

  /** The literal parts of `name` around exactly the tokens `{v}` of the declared variables, which
    * must be the name's tokens, in order. A brace that is not part of such a token is text. Throws
    * `IllegalArgumentException` when the name's tokens are not the declared variables.
    */
  def literals(name: String, declared: Vector[String]): Vector[String] =
    if declared.isEmpty then Vector(name)
    else
      val token = java.util.regex.Pattern.compile(
        declared.distinct
          .sortBy(v => -v.length)
          .map(v => java.util.regex.Pattern.quote("{" + v + "}"))
          .mkString("|")
      )
      val matches = token.matcher(name).results().toList.asScala.toVector
      val found = matches.map(_.group().drop(1).dropRight(1))
      // The literal pieces: before the first token, between two, after the last.
      val parts = (0 +: matches.map(_.end)).zip(matches.map(_.start) :+ name.length).map {
        (from, to) => name.substring(from, to)
      }
      if found != declared then
        throw IllegalArgumentException(
          s"the template variables ${declared.map(v => "{" + v + "}").mkString("(", ", ", ")")} " +
            s"are not the tokens of the name ${Naming.stringLiteral(name)} in that order"
        )
      parts

  /** The words of a possibly templated name, and the words of its declared variables, whose tokens
    * the name must hold. A `-` next to a variable is a separator like any other. Throws
    * `IllegalArgumentException` for a variable without a word.
    */
  def template(apiName: String, declared: Vector[String]): Template =
    val pieces = literals(apiName, declared)
    val variables = declared.map(split)
    if variables.exists(_.isEmpty) then
      throw IllegalArgumentException(s"a variable without a word in parameter '$apiName'")
    Template(split(pieces.mkString(" ")), variables)

  def template(apiName: String): Template = template(apiName, tokensIn(apiName))

  def enumValue(wire: String): EnumValue =
    if wire.isEmpty then EnumValue.Empty
    else
      val words = starredWords(wire)
      if words.isEmpty then EnumValue.Symbols(wire.codePoints().toArray.toVector)
      else EnumValue.Named(wire.startsWith("!"), words)

  /** The words of a value, with each `*` as the word `all`. */
  private def starredWords(wire: String): Vector[String] =
    val out = Vector.newBuilder[String]
    val current = new java.lang.StringBuilder
    def flush(): Unit =
      if current.length > 0 then
        out += current.toString
        current.setLength(0)
    wire.codePoints().forEach { cp =>
      if Character.isLetterOrDigit(cp) then
        val _ = current.appendCodePoint(cp)
      else
        flush()
        if cp == '*' then out += "all"
    }
    flush()
    out.result()

  /** The segments of a module path (`query+categorymembers`). */
  def pathSegments(path: String): Vector[String] = path.split('+').toVector
