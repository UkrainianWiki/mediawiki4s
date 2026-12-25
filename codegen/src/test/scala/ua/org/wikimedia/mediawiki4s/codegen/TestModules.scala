package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.Path

import scala.annotation.tailrec

/** The golden snapshot set and small hand-built modules, shared by the generator's specs. */
object TestModules:

  lazy val sample: SnapshotSet =
    Snapshot.read(
      Path.of(getClass.getResource("/golden/snapshots/sample/set.json").toURI).getParent
    )

  /** The id parameters of the golden set: `query+samples`' `pageid` and `sampleedit`'s `ids`. */
  val sampleIds: IdParams =
    IdParams.parse("query+samples\tpageid\tPageId\nsampleedit\tids\tRevisionId\n")

  /** The title parameter of the golden set: `query+samples`' `title`, any page. */
  val sampleTitles: TitleParams = TitleParams.parse("query+samples\ttitle\tpage\n")

  def module(path: String): SnapshotModule =
    sample.modules.find(_.path == path).getOrElse(throw new NoSuchElementException(path))

  private val Variable = "\\{([^}]+)\\}".r

  /** An optional, single-valued parameter with no constraints; change it with `copy`. */
  def param(
      index: Int,
      name: String,
      typeName: String = "string",
      values: Vector[String] = Vector.empty
  ): SnapshotParam =
    SnapshotParam(
      index = index,
      name = name,
      typeName = typeName,
      values = values,
      required = false,
      multi = false,
      default = None,
      deprecated = false,
      sensitive = false,
      lowLimit = None,
      highLimit = None,
      min = None,
      max = None,
      highMax = None,
      maxBytes = None,
      maxChars = None,
      allSpecifier = None,
      deprecatedValues = Set.empty,
      internalValues = Set.empty,
      subtypes = Vector.empty,
      tokenType = None,
      selectsSubmodules = false,
      submoduleParamPrefix = None,
      templateVars = Variable.findAllMatchIn(name).map(_.group(1)).toVector
    )

  /** An action module of source `MediaWiki` with no prefix and no flags. */
  def action(path: String, params: SnapshotParam*): SnapshotModule =
    SnapshotModule(
      path = path,
      name = path,
      prefix = "",
      group = Some("action"),
      source = Some("MediaWiki"),
      generator = false,
      mustBePosted = false,
      readRights = false,
      writeRights = false,
      deprecated = false,
      internal = false,
      dynamicParameters = false,
      parameters = params.toVector.filter(_.templateVars.isEmpty),
      templated = params.toVector.filter(_.templateVars.nonEmpty)
    )

  /** A `list=` module `query+{name}` with the prefix `xx`. */
  def listModule(name: String, params: SnapshotParam*): SnapshotModule =
    action(s"query+$name", params*).copy(name = name, prefix = "xx", group = Some("list"))

  /** Every run of whitespace as one space. */
  def flat(text: String): String = text.replaceAll("\\s+", " ")

  /** The reviewed text of one generated file of the golden set. */
  def golden(name: String): String = resource(s"/golden/expected/$name.scala.txt")

  /** The reviewed text of one module file of the golden set read without its help: the text the
    * generator wrote before it read help.
    */
  def goldenWithoutHelp(name: String): String =
    resource(s"/golden/expected-without-help/$name.scala.txt")

  /** Every comment of a Scala source closes once and holds no comment opener or terminator: the
    * problems, empty when there are none. String literals and line comments are skipped.
    */
  def commentProblems(source: String): Vector[String] =
    def at(i: Int, token: String) = source.startsWith(token, i)
    @tailrec def stringEnd(i: Int): Int =
      if i >= source.length || source.charAt(i) == '"' then i + 1
      else stringEnd(i + (if source.charAt(i) == '\\' then 2 else 1))
    @tailrec def scan(i: Int, opened: Option[Int], problems: Vector[String]): Vector[String] =
      if i >= source.length then problems ++ opened.map(o => s"the comment at $o is not closed")
      else
        opened match
          case Some(_) if at(i, "*/") => scan(i + 2, None, problems)
          case Some(o) if at(i, "/*") =>
            scan(i + 2, opened, problems :+ s"a comment opener inside the comment at $o")
          case Some(_)             => scan(i + 1, opened, problems)
          case None if at(i, "/*") => scan(i + 2, Some(i), problems)
          case None if at(i, "*/") =>
            scan(i + 2, None, problems :+ s"a comment terminator outside a comment at $i")
          case None if at(i, "//") =>
            val end = source.indexOf('\n', i)
            scan(if end < 0 then source.length else end, None, problems)
          case None if source.charAt(i) == '"' => scan(stringEnd(i + 1), None, problems)
          case None                            => scan(i + 1, None, problems)
    scan(0, None, Vector.empty)

  def resource(name: String): String =
    val found = Option(getClass.getResourceAsStream(name))
    require(found.isDefined, s"resource $name is missing")
    val stream = found.get
    try new String(stream.readAllBytes(), StandardCharsets.UTF_8)
    finally stream.close()
