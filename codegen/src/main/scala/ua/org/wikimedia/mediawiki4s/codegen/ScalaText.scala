package ua.org.wikimedia.mediawiki4s.codegen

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
    val out = new java.lang.StringBuilder
    points.indices.foreach { i =>
      val cp = points(i)
      def star(j: Int) = j >= 0 && j < points.length && points(j) == '*'
      cp match
        case '/' if star(i - 1) || star(i + 1) => out.append("&#47;")
        case '`'                               => out.append("&#96;")
        case '@'                               => out.append("&#64;")
        case '$'                               => out.append("&#36;")
        case '\\'                              => out.append("&#92;")
        case c if invisible(c) => out.append("&#x%02X;".formatLocal(java.util.Locale.ROOT, c))
        case c                 => out.appendCodePoint(c)
    }
    out.toString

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
    */
  def doc(indent: String, text: String): String =
    val one = s"$indent/** $text */"
    if one.length <= MaxColumn then one
    else
      val words = text.split(" +").toVector.filter(_.nonEmpty)
      val (full, last) =
        words.tail.foldLeft((Vector.empty[String], s"$indent/** ${words.head}")) {
          case ((full, line), word) =>
            if line.length + 1 + word.length <= MaxColumn then (full, s"$line $word")
            else (full :+ line, s"$indent  * $word")
        }
      (full :+ last).mkString("", "\n", s"\n$indent  */")

  /** The package clause; `GenerationError` unless every segment is a plain identifier. */
  def packageClause(pkg: String): String =
    val segments = pkg.split("\\.", -1).toVector
    if segments.exists(s => !Naming.isIdentifier(s) || Naming.HardKeywords(s)) then
      throw GenerationError(s"the package ${Naming.stringLiteral(pkg)} is not a dotted name")
    s"package $pkg"
