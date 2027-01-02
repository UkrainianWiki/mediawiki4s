package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.regex.Pattern

/** Reads a hand-kept tab-separated file: comment lines (`#`) and blank lines are skipped, each
  * entry is checked for its field count, its order and duplicates. Errors name the line number.
  */
private object TsvFile:

  def read(resource: String): String =
    val found = Option(getClass.getResourceAsStream(resource))
    require(found.isDefined, s"resource $resource is missing")
    val stream = found.get
    try new String(stream.readAllBytes(), StandardCharsets.UTF_8)
    finally stream.close()

  /** An entry of a file: its line number, its text and its tab-separated fields. */
  final case class Entry(number: Int, line: String, fields: Vector[String])

  /** The entries of a file, each with `fields` fields; entries must be strictly sorted. */
  def entries(text: String, fields: Int): Vector[Entry] =
    val kept = text.split("\r?\n", -1).toVector.zipWithIndex.collect {
      case (line, index) if line.nonEmpty && !line.startsWith("#") && !line.isBlank =>
        Entry(index + 1, line, line.split("\t", -1).toVector)
    }
    // Checked line by line, so the first bad line is the one reported.
    kept.zip(None +: kept.map(e => Some(e.line))).foreach {
      case (Entry(number, line, parts), previous) =>
        if parts.size != fields then
          throw bad(number, s"expected $fields tab-separated fields, found ${parts.size}: $line")
        if parts.exists(_.isBlank) then throw bad(number, s"an empty field: $line")
        previous.foreach { p =>
          if p == line then throw bad(number, s"duplicate entry: $line")
          if p > line then throw bad(number, s"entries are not sorted: $line")
        }
    }
    kept

  def bad(number: Int, message: String): IllegalArgumentException =
    IllegalArgumentException(s"line $number: $message")

/** The class names of modules whose default (the capitalised words of the module name) is wrong. */
final class ModuleNames(byPath: Map[String, String]):

  def classNameOf(path: String, moduleName: String): String =
    byPath.getOrElse(path, Naming.className(moduleName))

object ModuleNames:

  /** A line of module-names.tsv: the module path and its class name. */
  private val Fields = 2

  def parse(text: String): ModuleNames =
    val entries = TsvFile.entries(text, Fields)
    val pairs = entries.map {
      case TsvFile.Entry(number, _, Vector(path, name)) => entry(number, path, name)
      // entries has checked the count; never reached.
      case TsvFile.Entry(number, line, _) =>
        throw TsvFile.bad(number, s"expected $Fields fields: $line")
    }
    ModuleNames(pairs.toMap)

  private def entry(number: Int, path: String, name: String): (String, String) =
    val segments = Words.pathSegments(path)
    def joined(parts: Vector[String]) =
      parts.flatMap(Words.split).mkString.toLowerCase(Locale.ROOT)
    val allowed = Set(joined(segments.takeRight(1)), joined(segments))
    if !Naming.isIdentifier(name) || !Character.isUpperCase(name.codePointAt(0)) then
      throw TsvFile.bad(number, s"'$name' is not an identifier that starts with a capital: $name")
    if !allowed(name.toLowerCase(Locale.ROOT)) || name.exists(c => !c.isLetterOrDigit) then
      throw TsvFile.bad(
        number,
        s"'$name' is not the name of module '$path' (its last segment, or all segments, " +
          "with the separators removed, in any case)"
      )
    path -> name

  def load(): ModuleNames = parse(TsvFile.read("/module-names.tsv"))

/** The parameters whose enumerations stay open strings, by glob on module path and name. */
final class OpenEnums(rules: Vector[OpenEnums.Rule]):

  private val compiled = rules.map(OpenEnums.Compiled(_))

  def matches(modulePath: String, parameterName: String): Boolean =
    compiled.exists(_.matches(modulePath, parameterName))

  /** The rules that match no parameter, templated ones included, of any module of the sets. */
  def unmatched(sets: Seq[SnapshotSet]): Vector[OpenEnums.Rule] =
    val seen = for
      set <- sets
      module <- set.modules
      param <- module.parameters ++ module.templated
    yield (module.path, param.name)
    compiled.filterNot(c => seen.exists((path, name) => c.matches(path, name))).map(_.rule)

object OpenEnums:

  /** A line of open-enums.tsv: the field, module and parameter patterns of a rule. */
  private val Fields = 3

  final case class Rule(family: String, module: String, parameter: String)

  /** A rule with its globs compiled. */
  private final case class Compiled(rule: Rule):
    private val module = glob(rule.module)
    private val parameter = glob(rule.parameter)

    def matches(modulePath: String, parameterName: String): Boolean =
      module.matcher(modulePath).matches && parameter.matcher(parameterName).matches

  private[codegen] def glob(text: String): Pattern =
    val regex = text.map {
      case '*' => ".*"
      case '?' => "."
      case c   => Pattern.quote(c.toString)
    }
    Pattern.compile(regex.mkString, Pattern.DOTALL)

  def parse(text: String): OpenEnums =
    OpenEnums(TsvFile.entries(text, Fields).map {
      case TsvFile.Entry(_, _, Vector(f, m, p)) => Rule(f, m, p)
      // entries has checked the count; never reached.
      case TsvFile.Entry(number, line, _) =>
        throw TsvFile.bad(number, s"expected $Fields fields: $line")
    })

  def load(): OpenEnums = parse(TsvFile.read("/open-enums.tsv"))

/** The `integer` parameters that hold an id of the shared model, by module path (or `*`, every
  * module) and unprefixed name: `id-params.tsv`.
  */
final class IdParams(rules: Vector[IdParams.Rule]):

  private def matching(modulePath: String, parameterName: String): Vector[IdParams.Rule] =
    rules.filter(r =>
      (r.module == IdParams.AnyModule || r.module == modulePath) && r.parameter == parameterName
    )

  /** The id the parameter holds, `None` when no line names it. */
  def kindOf(modulePath: String, parameterName: String): Option[IdKind] =
    matching(modulePath, parameterName).headOption.map(_.kind)

  /** What is wrong with the file against the sets, one message each: a line that matches no
    * parameter of any set, then the `typeProblems`.
    */
  def problems(sets: Seq[SnapshotSet]): Vector[String] =
    val params = parameters(sets)
    rules
      .filterNot(r => params.exists((path, p) => matching(path, p.name).contains(r)))
      .map(r => s"${r.line}: matches no parameter of any set") ++ typeProblems(params)

  /** What `generate` refuses, whatever sets it reads: a parameter a line matches that is not an
    * `integer`, and a parameter that two lines match. (A line that matches nothing is found by the
    * generator's spec, as an unmatched line of `open-enums.tsv` is: `generate` also runs on sets
    * that are not the repository's.)
    */
  def typeProblems(sets: Seq[SnapshotSet]): Vector[String] = typeProblems(parameters(sets))

  private def typeProblems(params: Vector[(String, SnapshotParam)]): Vector[String] =
    val notInteger = for
      (path, p) <- params
      rule <- matching(path, p.name)
      if p.typeName != IdParams.IntegerType
    yield s"${rule.line}: $path has ${p.name} of type ${p.typeName}"
    val conflicts = params.collect {
      case (path, p) if matching(path, p.name).size > 1 =>
        s"$path: ${p.name} is matched by more than one line: " +
          matching(path, p.name).map(_.line).mkString(", ")
    }
    notInteger ++ conflicts.distinct

  private def parameters(sets: Seq[SnapshotSet]): Vector[(String, SnapshotParam)] =
    for
      set <- sets.toVector
      module <- set.modules
      param <- module.parameters ++ module.templated
    yield (module.path, param)

object IdParams:

  /** A line of id-params.tsv: the module path or `*`, the unprefixed name and the type. */
  private val Fields = 3

  /** The module field of a line that applies to every module. */
  val AnyModule: String = "*"

  private val IntegerType = "integer"

  final case class Rule(module: String, parameter: String, kind: IdKind):
    /** The line as the file writes it. */
    def line: String = s"$module\t$parameter\t${kind.modelName}"

  val Empty: IdParams = IdParams(Vector.empty)

  def parse(text: String): IdParams =
    IdParams(TsvFile.entries(text, Fields).map {
      case TsvFile.Entry(number, line, Vector(module, parameter, typeName)) =>
        if module != AnyModule && module.exists(c => c == '*' || c == '?') then
          throw TsvFile.bad(number, s"a module is a path or `*` alone, not a pattern: $line")
        val kind = IdKind
          .byModelName(typeName)
          .getOrElse(
            throw TsvFile.bad(
              number,
              s"unknown id type $typeName (one of ${IdKind.values.map(_.modelName).mkString(", ")})"
            )
          )
        Rule(module, parameter, kind)
      // entries has checked the count; never reached.
      case TsvFile.Entry(number, line, _) =>
        throw TsvFile.bad(number, s"expected $Fields fields: $line")
    })

  def load(): IdParams = parse(TsvFile.read("/id-params.tsv"))

/** The `string` and `title` parameters that take a title of the shared model, by module path (or
  * `*`, every module) and unprefixed name, with the form they take it in: `title-params.tsv`.
  */
final class TitleParams(rules: Vector[TitleParams.Rule]):

  private def matching(modulePath: String, parameterName: String): Vector[TitleParams.Rule] =
    rules.filter(r =>
      (r.module == TitleParams.AnyModule || r.module == modulePath) && r.parameter == parameterName
    )

  /** The form the parameter takes a title in, `None` when no line names it. */
  def formOf(modulePath: String, parameterName: String): Option[TitleForm] =
    matching(modulePath, parameterName).headOption.map(_.form)

  /** What is wrong with the file against the sets, one message each: a line that matches no
    * parameter of any set, then the `typeProblems`.
    */
  def problems(sets: Seq[SnapshotSet]): Vector[String] =
    val params = parameters(sets)
    rules
      .filterNot(r => params.exists((path, p) => matching(path, p.name).contains(r)))
      .map(r => s"${r.line}: matches no parameter of any set") ++ typeProblems(params)

  /** What `generate` refuses, whatever sets it reads: a parameter a line matches that is neither a
    * `string` nor a `title`, and a parameter that two lines match.
    */
  def typeProblems(sets: Seq[SnapshotSet]): Vector[String] = typeProblems(parameters(sets))

  private def parameters(sets: Seq[SnapshotSet]): Vector[(String, SnapshotParam)] =
    for
      set <- sets.toVector
      module <- set.modules
      param <- module.parameters ++ module.templated
    yield (module.path, param)

  private def typeProblems(params: Vector[(String, SnapshotParam)]): Vector[String] =
    val notTitle = for
      (path, p) <- params
      rule <- matching(path, p.name)
      if !TitleParams.TitleTypes(p.typeName)
    yield s"${rule.line}: $path has ${p.name} of type ${p.typeName}"
    val conflicts = params.collect {
      case (path, p) if matching(path, p.name).size > 1 =>
        s"$path: ${p.name} is matched by more than one line: " +
          matching(path, p.name).map(_.line).mkString(", ")
    }
    notTitle ++ conflicts.distinct

object TitleParams:

  /** A line of title-params.tsv: the module path or `*`, the unprefixed name and the form. */
  private val Fields = 3

  /** The module field of a line that applies to every module. */
  val AnyModule: String = "*"

  /** The `paraminfo` types a line may name: a title is a `string` or a `title`. */
  val TitleTypes: Set[String] = Set("string", "title")

  final case class Rule(module: String, parameter: String, form: TitleForm):
    /** The line as the file writes it. */
    def line: String = s"$module\t$parameter\t${form.wire}"

  val Empty: TitleParams = TitleParams(Vector.empty)

  def parse(text: String): TitleParams =
    TitleParams(TsvFile.entries(text, Fields).map {
      case TsvFile.Entry(number, line, Vector(module, parameter, formName)) =>
        if module != AnyModule && module.exists(c => c == '*' || c == '?') then
          throw TsvFile.bad(number, s"a module is a path or `*` alone, not a pattern: $line")
        val form = TitleForm
          .byWire(formName)
          .getOrElse(
            throw TsvFile.bad(
              number,
              s"unknown title form $formName (one of ${TitleForm.values.map(_.wire).mkString(", ")})"
            )
          )
        Rule(module, parameter, form)
      // entries has checked the count; never reached.
      case TsvFile.Entry(number, line, _) =>
        throw TsvFile.bad(number, s"expected $Fields fields: $line")
    })

  def load(): TitleParams = parse(TsvFile.read("/title-params.tsv"))

/** The response keys that hold an id of the shared model, a namespace, a title or a user, by module
  * path (or `*`, every module) and key path in the answer object a selection reads (`merged[].id`
  * for a key of the objects of an array): `id-keys.tsv`. Its kinds are `id-params.tsv`'s type
  * names, `Namespace`, the title types (`TitleKinds`) and the user types (`UserKinds`). The
  * generator writes its lines into each set's docs resource as the answer keys (`DocsResource`);
  * core's test `IdKeyCheck` compares it with the bindings' fields, and this loader is what refuses
  * a malformed line.
  */
final class IdKeys(val rules: Vector[IdKeys.Rule]):

  /** A line whose module no set of `sets` generates, each as `{line}: no set generates {module}`:
    * its keys would be written nowhere.
    */
  def moduleProblems(sets: Seq[SnapshotSet]): Vector[String] =
    val generated = sets.flatMap(_.modules.filter(ApiModel.isGenerated).map(_.path)).toSet
    rules.collect {
      case rule if rule.module != IdKeys.AnyModule && !generated(rule.module) =>
        s"${rule.line}: no set generates ${rule.module}"
    }

object IdKeys:

  /** A line of id-keys.tsv: the module path or `*`, the key path and the kind. */
  private val Fields = 3

  /** The module field of a line that applies to every module. */
  val AnyModule: String = "*"

  /** No line. */
  val Empty: IdKeys = IdKeys(Vector.empty)

  /** The kind of a namespace key, beside the id types' names. */
  val NamespaceKind: String = "Namespace"

  /** The kinds of a title key: the title types of the shared model. */
  val TitleKinds: Set[String] =
    Set("PageTitle", "FileTitle", "CategoryTitle", "FileName", "CategoryName", "TitleText")

  /** The kinds of a user key: an account's name (`user.UserName`), and whoever did something, an
    * account or not (`user.UserTarget.Actor`).
    */
  val UserKinds: Set[String] = Set("UserName", "Actor")

  /** Every kind a line may name. */
  val Kinds: Set[String] =
    IdKind.values.map(_.modelName).toSet + NamespaceKind ++ TitleKinds ++ UserKinds

  final case class Rule(module: String, path: String, kind: String):
    /** The line as the file writes it. */
    def line: String = s"$module\t$path\t$kind"

  def parse(text: String): IdKeys =
    val numbered = TsvFile.entries(text, Fields).map {
      case TsvFile.Entry(number, line, Vector(module, path, kind)) =>
        if module != AnyModule && module.exists(c => c == '*' || c == '?') then
          throw TsvFile.bad(number, s"a module is a path or `*` alone, not a pattern: $line")
        if path.exists(_.isWhitespace) then
          throw TsvFile.bad(number, s"a key path has no space: $line")
        if !Kinds(kind) then
          throw TsvFile.bad(
            number,
            s"unknown kind $kind (one of ${Kinds.toVector.sorted.mkString(", ")})"
          )
        (number, Rule(module, path, kind))
      // entries has checked the count; never reached.
      case TsvFile.Entry(number, line, _) =>
        throw TsvFile.bad(number, s"expected $Fields fields: $line")
    }
    // Two lines for one key path decide its kind by their order unless they are told apart.
    for
      (firstNumber, first) <- numbered
      (number, rule) <- numbered
      if firstNumber < number && first.path == rule.path &&
        (first.module == rule.module || first.module == AnyModule || rule.module == AnyModule)
    do
      throw TsvFile.bad(
        number,
        s"${rule.path} is given a kind by line $firstNumber too: ${first.line}; ${rule.line}"
      )
    IdKeys(numbered.map((_, rule) => rule))

  def load(): IdKeys = parse(TsvFile.read("/id-keys.tsv"))
