package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.Path

/** The golden snapshot set and small hand-built modules, shared by the generator's specs. */
object TestModules:

  lazy val sample: SnapshotSet =
    Snapshot.read(
      Path.of(getClass.getResource("/golden/snapshots/sample/set.json").toURI).getParent
    )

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

  def resource(name: String): String =
    val found = Option(getClass.getResourceAsStream(name))
    require(found.isDefined, s"resource $name is missing")
    val stream = found.get
    try new String(stream.readAllBytes(), StandardCharsets.UTF_8)
    finally stream.close()
