package ua.org.wikimedia.mediawiki4s.codegen

import java.util.Locale

/** Text rules of the Scala emitter. Every string taken from a snapshot reaches the generated file
  * through one of them: a string literal (`Naming.stringLiteral`), a wire-name expression of
  * literals and variables, or comment text, so that no snapshot value can end a literal or a
  * comment, start a scaladoc tag or otherwise become code.
  */
private[codegen] object ScalaText:

  val MaxColumn: Int = 100

  val Deprecated: String = "@deprecated(\"Deprecated in the MediaWiki API.\", \"\")"

  private def invisible(codePoint: Int): Boolean = Naming.invisible(codePoint)

  /** Snapshot text made inert inside a comment. A slash next to an asterisk becomes `&#47;`, so the
    * text can neither close the comment nor open a nested one; a backtick, `@`, the dollar sign and
    * the backslash become `&#96;`, `&#64;`, `&#36;` and `&#92;` (no broken code span, no scaladoc
    * tag or variable, nothing that reads as an escape); an invisible character becomes `&#x{hex};`.
    * Everything else is kept.
    */
  def comment(text: String): String =
    val points = text.codePoints().toArray
    def star(j: Int) = j >= 0 && j < points.length && points(j) == '*'
    points.indices.map { i =>
      points(i) match
        case '/' if star(i - 1) || star(i + 1) => "&#47;"
        case '`'                               => "&#96;"
        case '@'                               => "&#64;"
        case '$'                               => "&#36;"
        case '\\'                              => "&#92;"
        case c if invisible(c)                 => "&#x%02X;".formatLocal(Locale.ROOT, c)
        case c                                 => Character.toString(c)
    }.mkString

  /** Snapshot text as a code span in a comment. */
  def code(text: String): String = "`" + comment(text) + "`"

  /** The expression of the wire name of a templated parameter: the prefix and the literal parts of
    * the name as string literals, joined with `+` to the variables (identifiers, one per declared
    * variable `{v}` of the name, in order). Nothing from the snapshot is ever inside an
    * interpolated string, so no text of it can reach a name in scope. Only the declared tokens are
    * variables; any other brace is text. Throws `IllegalArgumentException` when the name's tokens
    * are not the declared variables.
    */
  def templatedWire(
      prefix: String,
      name: String,
      declared: Vector[String],
      variables: Vector[String]
  ): String =
    val literals = Words.literals(name, declared)
    // Left: a literal piece; Right: a template variable.
    val pieces = Left(prefix + literals.head) +:
      variables.zip(literals.tail).flatMap((v, l) => Vector(Right(v), Left(l)))
    pieces
      .collect {
        case Right(variable)                   => variable
        case Left(literal) if literal.nonEmpty => Naming.stringLiteral(literal)
      }
      .mkString(" + ")

  /** `signature = body` on one line when it fits, else the body on the next line (always when the
    * signature or the body has several lines).
    */
  def define(indent: String, signature: String, body: String): String =
    val line = s"$indent$signature = $body"
    if line.length <= MaxColumn && !line.contains('\n') then line
    else s"$indent$signature =\n$indent  $body"

  /** `head(a, b)tail` on one line when it fits, else one argument per line, as scalafmt has it. */
  def arguments(indent: String, head: String, args: Seq[String], tail: String): String =
    val line = s"$indent$head(${args.mkString(", ")})$tail"
    if line.length <= MaxColumn then line
    else args.map(a => s"$indent    $a").mkString(s"$indent$head(\n", ",\n", s"\n$indent)$tail")

  /** A scaladoc of `text` (already safe for a comment), filled to the column as scalafmt fills it.
    * The text goes through `HelpText.guard` first, so that pieces joined into it form no comment
    * terminator or opener. A text of one line that fits stays on one line (`/** text */`); a line
    * break of the text starts a new line, an empty line is a blank scaladoc line, a line that
    * starts with `- ` (a list item) continues two columns further in.
    */
  def doc(indent: String, text: String): String =
    val body = HelpText.guard(text)
    val one = s"$indent/** $body */"
    if one.length <= MaxColumn && !body.contains('\n') then one
    else
      val opener = s"$indent/** "
      val star = s"$indent  * "
      val lines = body.split("\n", -1).toVector.zipWithIndex.flatMap { (line, index) =>
        val lead = if index == 0 then opener else star
        if line.trim.isEmpty then Vector(lead.stripTrailing)
        else if line.startsWith(ListItem) then fill(lead, star + ListIndent, line)
        else fill(lead, star, line)
      }
      (lines :+ s"$indent  */").mkString("\n")

  private val ListItem = "- "
  private val ListIndent = "  "

  /** The words of `text` on lines of at most `MaxColumn`, the first after `first`, the others after
    * `next`; a word longer than a line has a line of its own, and a dash that would start a wrapped
    * line (and read as a list item) is escaped.
    */
  private def fill(first: String, next: String, text: String): Vector[String] =
    val words = text.split(" +").toVector.filter(_.nonEmpty)
    words.drop(1).foldLeft(Vector(first + words.headOption.getOrElse(""))) { (lines, word) =>
      val line = lines.last
      if line.length + 1 + word.length <= MaxColumn then lines.init :+ s"$line $word"
      else lines :+ s"$next${HelpText.lineStart(word)}"
    }

  /** The package clause; `GenerationError` unless every segment is a plain identifier. */
  def packageClause(pkg: String): String =
    val segments = pkg.split("\\.", -1).toVector
    if segments.exists(s => !Naming.isIdentifier(s) || Naming.HardKeywords(s)) then
      throw GenerationError(s"the package ${Naming.stringLiteral(pkg)} is not a dotted name")
    s"package $pkg"
