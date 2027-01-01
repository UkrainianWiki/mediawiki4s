package ua.org.wikimedia.mediawiki4s.apidocs

import java.io.InputStream

import scala.util.Using
import scala.util.control.NonFatal

import upickle.core.LinkedHashMap

/** The API's own documentation of the generated modules of some snapshot sets, read from the docs
  * resources that `sbt generateModules` writes (`{set}/docs.json` beside this class).
  *
  * Nothing is read when it is made: each set's resource is read on the first call that needs it,
  * once per instance. A set without a resource, or whose resource cannot be read, fails that call
  * with an `IllegalArgumentException` naming the set (and the next call that needs it tries again).
  */
final class ApiDocs private (sets: Vector[String]):

  private val loaded: Vector[ApiDocs.LoadedSet] = sets.map(ApiDocs.LoadedSet(_))

  /** The module of this path (`query+categorymembers`, `edit`), from the first set in the order
    * given that has it; the sets after that one are not read.
    */
  def module(path: String): Option[ModuleDoc] =
    loaded.iterator.map(_.byPath.get(path)).collectFirst { case Some(doc) => doc }

  /** Every module of every set, set by set in the order given, each set's in path order. */
  def modules: Vector[ModuleDoc] = loaded.flatMap(_.modules)

  /** The keys that every module's answer may have (`pageid`, `ns`, …), once each, in the first
    * set's order; every set is read.
    */
  def sharedAnswerKeys: Vector[AnswerKey] = loaded.flatMap(_.docs.sharedAnswerKeys).distinct

object ApiDocs:

  /** The sets whose docs resources this project holds, in the order `apply()` searches them. */
  val Sets: Vector[String] = Vector("core", "wikibase", "wikimedia", "wikisource", "assessments")

  /** The resource's file name in a set's folder. */
  private val FileName = "docs.json"

  /** A set's name: a folder of the resources, never a path. */
  private val SetName = "[a-z0-9][a-z0-9-]*".r

  /** The documentation of every set of `Sets`. */
  def apply(): ApiDocs = new ApiDocs(Sets)

  /** The documentation of these sets, searched in this order; each is read lazily, once. */
  def apply(sets: Vector[String]): ApiDocs = new ApiDocs(sets)

  /** One set, read on first use. */
  private final class LoadedSet(set: String):
    lazy val docs: SetDocs = read(set)
    def modules: Vector[ModuleDoc] = docs.modules
    lazy val byPath: Map[String, ModuleDoc] = modules.map(doc => doc.path -> doc).toMap

  private def read(set: String): SetDocs =
    read(set, location => Option(classOf[ApiDocs].getResourceAsStream(location)))

  /** A set's docs from the stream `open` gives for the resource's location, `None` when there is
    * none; a failure to read the stream or its content fails with an `IllegalArgumentException`
    * naming the set.
    */
  private[apidocs] def read(set: String, open: String => Option[InputStream]): SetDocs =
    if !SetName.matches(set) then
      throw IllegalArgumentException(s"apidocs: '$set' is not the name of a set")
    val location = s"/${classOf[ApiDocs].getPackageName.replace('.', '/')}/$set/$FileName"
    val stream = open(location)
      .getOrElse(throw IllegalArgumentException(s"apidocs: no docs resource for the set '$set'"))
    try DocsReader.set(set, ujson.read(Using.resource(stream)(_.readAllBytes())))
    catch
      case NonFatal(e) =>
        throw IllegalArgumentException(
          s"apidocs: the docs resource of the set '$set' cannot be read: ${e.getMessage}",
          e
        )

/** A set's docs resource as read: its modules, and the keys that every module's answer may have. */
private[apidocs] final case class SetDocs(
    modules: Vector[ModuleDoc],
    sharedAnswerKeys: Vector[AnswerKey]
)

/** The reader of a docs resource, after the contract of the generator's `DocsResource`. */
private[apidocs] object DocsReader:

  /** The largest whole number a JSON reader holds exactly as a double. */
  private val MaxExact = (1L << 53).toDouble

  /** The modules of a set's resource, which must name that set. */
  def resource(set: String, json: ujson.Value): Vector[ModuleDoc] = this.set(set, json).modules

  /** A set's resource, which must name that set: its modules and the keys of every answer, none for
    * a resource written before them.
    */
  def set(set: String, json: ujson.Value): SetDocs =
    val file = json.obj
    val named = string(file, "set")
    if named != set then throw IllegalArgumentException(s"the resource names the set '$named'")
    val pkg = string(file, "package")
    SetDocs(
      array(file, "modules").map(module(set, pkg, _)),
      absentAsNone(file, "sharedAnswerKeys").map(answerKey)
    )

  private def module(set: String, pkg: String, json: ujson.Value): ModuleDoc =
    val m = json.obj
    val path = string(m, "path")
    try
      ModuleDoc(
        set = set,
        path = path,
        name = string(m, "name"),
        prefix = string(m, "prefix"),
        group = string(m, "group"),
        generator = bool(m, "generator"),
        dynamicParameters = bool(m, "dynamicParameters"),
        packageName = pkg,
        className = string(m, "className"),
        licenseTag = optional(m, "licenseTag")(_.str),
        licenseLink = optional(m, "licenseLink")(_.str),
        helpUrls = array(m, "helpUrls").map(_.str),
        description = optional(m, "description")(text),
        examples = array(m, "examples").map { e =>
          val example = e.obj
          ExampleDoc(string(example, "query"), optional(example, "description")(text))
        },
        parameters = array(m, "parameters").map(parameter),
        groups = absentAsNone(m, "groups").map(groupOf),
        sums = absentAsNone(m, "sums").map(sumOf),
        answerKeys = absentAsNone(m, "answerKeys").map(answerKey)
      ).checked
    catch case NonFatal(e) => throw IllegalArgumentException(s"module '$path': ${e.getMessage}", e)

  private def parameter(json: ujson.Value): ParamDoc =
    val p = json.obj
    val wireName = string(p, "wireName")
    try
      ParamDoc(
        name = string(p, "name"),
        wireName = wireName,
        kind = ParamKind.of(string(p, "kind")),
        role = ParamRole.of(string(p, "role")),
        argumentPosition = optional(p, "argumentPosition")(wholeInt),
        setter = optional(p, "setter")(_.str),
        groups = absentAsNone(p, "groups").map(wholeInt),
        maxSetter = optional(p, "maxSetter")(_.str),
        allSetter = optional(p, "allSetter")(_.str),
        required = bool(p, "required"),
        multi = bool(p, "multi"),
        deprecated = bool(p, "deprecated"),
        sensitive = bool(p, "sensitive"),
        templateVars = array(p, "templateVars").map(_.str),
        allSpecifier = optional(p, "allSpecifier")(_.str),
        default = optional(p, "default")(_.str),
        lowLimit = optional(p, "lowLimit")(wholeInt),
        highLimit = optional(p, "highLimit")(wholeInt),
        min = optional(p, "min")(whole),
        max = optional(p, "max")(whole),
        highMax = optional(p, "highMax")(whole),
        maxBytes = optional(p, "maxBytes")(wholeInt),
        maxChars = optional(p, "maxChars")(wholeInt),
        submodules = bool(p, "submodules"),
        submoduleParamPrefix = optional(p, "submoduleParamPrefix")(_.str),
        enumeration = optional(p, "enum")(enumeration),
        description = optional(p, "description")(text),
        info = array(p, "info").map { i =>
          val info = i.obj
          InfoDoc(string(info, "name"), text(field(info, "text")))
        },
        idType = optional(p, "idType")(v => IdType.of(v.str)),
        userTypes =
          p.get("userTypes").fold(Vector.empty)(_.arr.toVector.map(v => UserType.of(v.str))),
        titleForm = p.get("titleForm").filterNot(_.isNull).map(v => TitleForm.of(v.str))
      )
    catch
      case NonFatal(e) =>
        throw IllegalArgumentException(s"parameter '$wireName': ${e.getMessage}", e)

  /** The array of `key`, empty when the key is absent (a resource written before it). */
  private def absentAsNone(obj: JsonObject, key: String): Vector[ujson.Value] =
    obj.get(key).fold(Vector.empty)(_.arr.toVector)

  private def answerKey(json: ujson.Value): AnswerKey =
    val key = json.obj
    AnswerKey(string(key, "path"), AnswerKind.of(string(key, "kind")))

  private def groupOf(json: ujson.Value): GroupDoc =
    val g = json.obj
    GroupDoc(
      check = GroupCheck.of(string(g, "check")),
      members = array(g, "members").map(_.str),
      trigger = optional(g, "trigger")(_.str),
      recorded = bool(g, "recorded"),
      sum = optional(g, "sum")(wholeInt)
    )

  private def sumOf(json: ujson.Value): SumDoc =
    val s = json.obj
    SumDoc(
      setter = string(s, "setter"),
      argumentPosition = optional(s, "argumentPosition")(wholeInt),
      typeName = string(s, "type"),
      cases = array(s, "cases").map { c =>
        val one = c.obj
        CaseDoc(string(one, "name"), array(one, "sends").map(sendOf))
      }
    )

  private def sendOf(json: ujson.Value): SendDoc =
    val send = json.obj
    send.keySet.toSet match
      case keys if keys == Set("wire", "field", "optional", "kind", "encoding") =>
        SendDoc.Field(
          string(send, "wire"),
          string(send, "field"),
          bool(send, "optional"),
          optional(send, "kind")(_.str),
          optional(send, "encoding")(_.str)
        )
      case keys if keys == Set("wire", "value") =>
        SendDoc.Fixed(string(send, "wire"), string(send, "value"))
      case keys if keys == Set("wire", "flag") && bool(send, "flag") =>
        SendDoc.Flag(string(send, "wire"))
      case keys if keys == Set("type", "members") =>
        SendDoc.Nested(string(send, "type"), array(send, "members").map(_.str))
      case _ => throw IllegalArgumentException(s"a send of unknown form: ${json.render()}")

  /** A module whose every group names a sum it has. */
  extension (doc: ModuleDoc)
    private def checked: ModuleDoc =
      doc.groups.flatMap(_.sum).find(i => i < 0 || i >= doc.sums.size).foreach { i =>
        throw IllegalArgumentException(s"a group names no sum $i")
      }
      doc

  private def enumeration(json: ujson.Value): EnumDoc =
    val e = json.obj
    EnumDoc(
      typeName = string(e, "type"),
      open = bool(e, "open"),
      values = array(e, "values").map { v =>
        val value = v.obj
        ValueDoc(
          wire = string(value, "wire"),
          caseName = string(value, "case"),
          deprecated = bool(value, "deprecated"),
          description = optional(value, "description")(text)
        )
      },
      internalValues = array(e, "internalValues").map(_.str)
    )

  /** A text in the `DocText` JSON form: blocks `{"p": [...]}` or `{"li": [...]}`. */
  private def text(json: ujson.Value): DocText =
    DocText(json.arr.toVector.map { b =>
      val block = b.obj
      (block.get("p"), block.get("li")) match
        case (Some(parts), None) => DocBlock.Paragraph(inlines(parts))
        case (None, Some(parts)) => DocBlock.Item(inlines(parts))
        case _ => throw IllegalArgumentException(s"a text block of unknown form: ${b.render()}")
    })

  /** Running text: `{"t"}`, `{"c"}`, `{"m", "l"}`, `{"u", "l"}` or `{"e": [...]}`. */
  private def inlines(json: ujson.Value): Vector[Inline] = json.arr.toVector.map { i =>
    val piece = i.obj
    piece.keySet.toSet match
      case keys if keys == Set("t")      => Inline.Text(string(piece, "t"))
      case keys if keys == Set("c")      => Inline.Code(string(piece, "c"))
      case keys if keys == Set("m", "l") =>
        Inline.ModuleLink(string(piece, "m"), string(piece, "l"))
      case keys if keys == Set("u", "l") => Inline.Link(string(piece, "u"), string(piece, "l"))
      case keys if keys == Set("e")      => Inline.Emphasis(inlines(field(piece, "e")))
      case _ => throw IllegalArgumentException(s"a piece of text of unknown form: ${i.render()}")
  }

  private type JsonObject = LinkedHashMap[String, ujson.Value]

  private def field(obj: JsonObject, key: String): ujson.Value =
    obj.getOrElse(key, throw IllegalArgumentException(s"no key '$key'"))

  private def string(obj: JsonObject, key: String): String = field(obj, key).str

  private def bool(obj: JsonObject, key: String): Boolean = field(obj, key).bool

  private def array(obj: JsonObject, key: String): Vector[ujson.Value] =
    field(obj, key).arr.toVector

  /** A key the contract writes as `null` for a fact or text that is not there. */
  private def optional[A](obj: JsonObject, key: String)(read: ujson.Value => A): Option[A] =
    field(obj, key) match
      case ujson.Null => None
      case value      => Some(read(value))

  /** A whole number; the resource writes none that a double cannot hold exactly. */
  private def whole(json: ujson.Value): Long =
    val n = json.num
    if !n.isWhole || n.abs > MaxExact then
      throw IllegalArgumentException(s"not a whole number: ${json.render()}")
    n.toLong

  private def wholeInt(json: ujson.Value): Int = Math.toIntExact(whole(json))
