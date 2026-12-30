package ua.org.wikimedia.mediawiki4s.codegen

import java.util.Locale

/** The Scala identifier rules, over the language-neutral `Words`. */
object Naming:

  /** The words the Scala 3 scanner reads as keywords wherever they stand: the hard keywords, with
    * `forSome`, `macro` and `this`, which the 3.9 parser also rejects as a name. A name that is one
    * is written in backticks. The soft keywords are names (`using` aside, see `argument`).
    */
  val HardKeywords: Set[String] = Set(
    "abstract",
    "case",
    "catch",
    "class",
    "def",
    "do",
    "else",
    "enum",
    "export",
    "extends",
    "false",
    "final",
    "finally",
    "for",
    "forSome",
    "given",
    "if",
    "implicit",
    "import",
    "lazy",
    "macro",
    "match",
    "new",
    "null",
    "object",
    "override",
    "package",
    "private",
    "protected",
    "return",
    "sealed",
    "super",
    "then",
    "this",
    "throw",
    "trait",
    "true",
    "try",
    "type",
    "val",
    "var",
    "while",
    "with",
    "yield"
  )

  /** Members of a generated params class, those of every object included: a parameter of this name
    * gets the suffix `Param`.
    */
  val ReservedMembers: Set[String] = Set(
    "param",
    "toParams",
    "get",
    "contains",
    "toFiles",
    "toRequest",
    "toGeneratorParams",
    "underlying",
    "fileParts",
    "withParam",
    "without",
    "toString",
    "hashCode",
    "equals",
    "getClass",
    "notify",
    "notifyAll",
    "wait",
    "clone",
    "finalize",
    "eq",
    "ne",
    "synchronized",
    "asInstanceOf",
    "isInstanceOf"
  )

  /** Names the companion of a params class uses: an enum type of this name gets `Value`. */
  val ReservedTypes: Set[String] = Set(
    "String",
    "Int",
    "Long",
    "Boolean",
    "Seq",
    "Vector",
    "Array",
    "Instant",
    "ParamValue",
    "FilePart",
    "ApiRequest",
    "ModuleMeta",
    "ParamMeta",
    "ModuleGroup",
    "WireValue",
    "ParamsSupport",
    "Option",
    "Some",
    "None"
  )

  /** A method name before backticks, and the template variables that become leading arguments,
    * named by the same rules (also before backticks).
    */
  final case class Method(name: String, variables: Vector[String])

  private def startsWithDigit(text: String): Boolean =
    text.nonEmpty && Character.isDigit(text.codePointAt(0))

  private def endsWithDigit(text: String): Boolean =
    text.nonEmpty && Character.isDigit(text.codePointBefore(text.length))

  private def capitalise(word: String): String =
    if word.isEmpty then word
    else
      val first = word.codePointAt(0)
      new String(Character.toChars(Character.toUpperCase(first))) +
        word.substring(Character.charCount(first))

  private def pascal(words: Vector[String]): String = words.map(capitalise).mkString

  /** Whether the text is one plain identifier: a Unicode identifier start, then identifier parts
    * that are not ignorable characters.
    */
  private[codegen] def isIdentifier(text: String): Boolean =
    val points = text.codePoints().toArray
    points.nonEmpty && Character.isUnicodeIdentifierStart(points.head) &&
    points.tail.forall(cp =>
      Character.isUnicodeIdentifierPart(cp) && !Character.isIdentifierIgnorable(cp)
    )

  /** The backstop of every function that returns an identifier. */
  private def checked(function: String, input: String, result: String): String =
    if isIdentifier(result) then result
    else
      throw IllegalArgumentException(
        s"$function(${stringLiteral(input)}) is not an identifier: ${stringLiteral(result)}"
      )

  /** The default class name of a module: its words capitalised and joined. Throws
    * `IllegalArgumentException` for a name with no usable word, or one that starts with a digit.
    */
  def className(moduleName: String): String =
    checked("className", moduleName, pascal(Words.split(moduleName)))

  private def camel(words: Vector[String]): String =
    val joined = words.head + pascal(words.tail)
    if startsWithDigit(joined) then "p" + joined else joined

  /** Rules 1 to 3 of "Parameter to method": template variables, camel case, the digit prefix. A
    * name that is not templated has no variables: its braces are separators like any other.
    */
  private def baseMethod(apiName: String, declared: Vector[String]): Method =
    val t = Words.template(apiName, declared)
    val words = t.words ++ t.variables.flatten
    if words.isEmpty then
      throw IllegalArgumentException(s"parameter name without a word: ${stringLiteral(apiName)}")
    val variables = t.variables.map(camel)
    variables.diff(variables.distinct).headOption.foreach { v =>
      throw IllegalArgumentException(
        s"two variables of ${stringLiteral(apiName)} are both named '$v'"
      )
    }
    Method(camel(words), variables)

  /** Rules 1 to 4 of "Parameter to method"; keywords are left to `identifier`. A name stays as the
    * API spells it and is camel-cased only at a separator, since the API's names have no word
    * boundaries (`pageids`; `fromtext-{slot}` is `fromtextSlot`). Throws `IllegalArgumentException`
    * for a name with no usable word.
    */
  def method(apiName: String): Method = method(apiName, templated = true)

  /** `method` for a parameter the API marks as templated or not. */
  def method(apiName: String, templated: Boolean): Method =
    method(apiName, if templated then Words.tokensIn(apiName) else Vector.empty)

  /** `method` for a parameter whose template variables are the given ones (none when it is not
    * templated).
    */
  def method(apiName: String, declared: Vector[String]): Method =
    val base = baseMethod(apiName, declared)
    val name = if ReservedMembers(base.name) then base.name + "Param" else base.name
    Method(
      checked("method", apiName, name),
      base.variables.map(checked("method", apiName, _))
    )

  /** The argument name of one template variable (its text between the braces), as `method` names
    * the variables, before backticks. Throws `IllegalArgumentException` for a text without a word.
    */
  def variable(text: String): String =
    val words = Words.split(text)
    if words.isEmpty then
      throw IllegalArgumentException(s"template variable without a word: ${stringLiteral(text)}")
    checked("variable", text, camel(words))

  /** Rule 5: a hard keyword in backticks. Throws `IllegalArgumentException` when the name is not an
    * identifier.
    */
  def identifier(name: String): String =
    val id = checked("identifier", name, name)
    if HardKeywords(id) then s"`$id`" else id

  /** Soft keywords that are no argument name as they are: `using` opens a using clause where it
    * starts a parameter list, and also in an argument list (`f(using)`).
    */
  val ArgumentKeywords: Set[String] = Set("using")

  /** `identifier` for the name of an argument or a template variable, which the generated code
    * declares and also passes on: a hard keyword or one of `ArgumentKeywords` in backticks.
    */
  def argument(name: String): String =
    val id = identifier(name)
    if ArgumentKeywords(name) then s"`$name`" else id

  /** The enum type of a parameter: its method name before rules 4 and 5, capitalised. Throws
    * `IllegalArgumentException` for a name with no usable word.
    */
  def enumType(apiName: String): String = enumType(apiName, templated = true)

  /** `enumType` for a parameter the API marks as templated or not. */
  def enumType(apiName: String, templated: Boolean): String =
    enumType(apiName, if templated then Words.tokensIn(apiName) else Vector.empty)

  /** `enumType` for a parameter whose template variables are the given ones. */
  def enumType(apiName: String, declared: Vector[String]): String =
    val name = capitalise(baseMethod(apiName, declared).name)
    checked("enumType", apiName, if ReservedTypes(name) then name + "Value" else name)

  /** The case name of an enumeration value, rules 1 to 5 of "Enum value to case". */
  def enumCase(wireValue: String): String =
    val name = Words.enumValue(wireValue) match
      case Words.EnumValue.Empty               => "Empty"
      case Words.EnumValue.Symbols(codePoints) =>
        codePoints.map(cp => "U%04X".formatLocal(Locale.ROOT, cp)).mkString
      case Words.EnumValue.Named(negated, words) =>
        val joined = words
          .map(capitalise)
          .reduceLeft((a, b) =>
            if endsWithDigit(a) && startsWithDigit(b) then a + "_" + b else a + b
          )
        if negated then "Not" + joined else joined
    val prefixed = if startsWithDigit(name) then "V" + name else name
    checked("enumCase", wireValue, if prefixed == "Other" then "OtherValue" else prefixed)

  /** Characters that generated text never holds raw, in literals and in comments alike: controls
    * (below U+0020, DEL, U+0080 to U+009F), format characters (the bidirectional controls,
    * zero-width characters, the byte-order mark, the soft hyphen), line and paragraph separators,
    * unassigned and private-use code points and lone surrogates.
    */
  private[codegen] def invisible(codePoint: Int): Boolean =
    Character.getType(codePoint) match
      case Character.CONTROL | Character.FORMAT | Character.LINE_SEPARATOR |
          Character.PARAGRAPH_SEPARATOR | Character.SURROGATE | Character.UNASSIGNED |
          Character.PRIVATE_USE =>
        true
      case _ => false

  /** A Scala string literal of the text: `\` and `"` are escaped, and every `invisible` code point
    * is written as `\uXXXX` (a supplementary one as its two escaped surrogates), so a literal shows
    * its text as it is and cannot reorder or hide the code around it.
    */
  def stringLiteral(text: String): String =
    val pieces = text.codePoints().toArray.map { cp =>
      if cp == '\\' then "\\\\"
      else if cp == '"' then "\\\""
      else if invisible(cp) then
        Character
          .toChars(cp)
          .map(c => "\\u%04x".formatLocal(Locale.ROOT, c.toInt))
          .mkString
      else Character.toString(cp)
    }
    pieces.mkString("\"", "", "\"")
