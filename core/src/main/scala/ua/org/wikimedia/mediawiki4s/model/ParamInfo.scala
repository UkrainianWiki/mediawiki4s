package ua.org.wikimedia.mediawiki4s.model

import ujson.Arr
import ujson.Bool
import ujson.Null
import ujson.Str
import upickle.default.*

case class ParamInfo(
    helpformat: String,
    modules: List[ModuleInfo]
)

object ParamInfo:
  given paraminfoR: Reader[ParamInfo] =
    reader[ujson.Value].map[ParamInfo] { v =>
      val body = v.obj("paraminfo")
      ParamInfo(
        helpformat = body("helpformat").str,
        modules =
          body.obj.get("modules").fold(List.empty[ModuleInfo])(_.arr.toList.map(readModuleValue))
      )
    }

  private[model] def readModuleValue(v: ujson.Value): ModuleInfo =
    val o = v.obj
    def text(key: String): Option[String] = o.get(key).flatMap(_.strOpt)
    def flag(key: String): Boolean = o.get(key).exists(_.boolOpt.contains(true))
    def params(key: String): List[ParameterInfo] =
      o.get(key).fold(List.empty[ParameterInfo])(_.arr.toList.map(ParameterInfo.read))
    ModuleInfo(
      name = o("name").str,
      classname = o("classname").str,
      path = o("path").str,
      prefix = o("prefix").str,
      group = text("group"),
      source = text("source"),
      sourcename = text("sourcename"),
      licensetag = text("licensetag"),
      licenselink = text("licenselink"),
      readrights = flag("readrights"),
      writerights = flag("writerights"),
      mustbeposted = flag("mustbeposted"),
      generator = flag("generator"),
      deprecated = flag("deprecated"),
      internal = flag("internal"),
      // the flag is set when the key is present with any value other than false or null
      dynamicparameters = o.get("dynamicparameters").exists {
        case Bool(false) | Null => false
        case _                  => true
      },
      helpurls = o.get("helpurls").fold(List.empty[String])(_.arr.toList.flatMap(_.strOpt)),
      parameters = params("parameters"),
      templatedparameters = params("templatedparameters")
    )

/** One module as `action=paraminfo` describes it. Help texts are not modelled. */
case class ModuleInfo(
    name: String,
    classname: String,
    path: String,
    prefix: String,
    group: Option[String] = None,
    source: Option[String] = None,
    sourcename: Option[String] = None,
    licensetag: Option[String] = None,
    licenselink: Option[String] = None,
    readrights: Boolean = false,
    writerights: Boolean = false,
    mustbeposted: Boolean = false,
    generator: Boolean = false,
    deprecated: Boolean = false,
    internal: Boolean = false,
    dynamicparameters: Boolean = false,
    helpurls: List[String] = Nil,
    parameters: List[ParameterInfo] = Nil,
    templatedparameters: List[ParameterInfo] = Nil
)

object ModuleInfo:
  given moduleInfoR: Reader[ModuleInfo] = reader[ujson.Value].map(ParamInfo.readModuleValue)

case class ParameterInfo(
    index: Int,
    name: String,
    `type`: ParameterType,
    required: Boolean = false,
    multi: Boolean = false,
    default: Option[String] = None,
    deprecated: Boolean = false,
    sensitive: Boolean = false,
    lowlimit: Option[Int] = None,
    highlimit: Option[Int] = None,
    limit: Option[Int] = None,
    allowsduplicates: Boolean = false,
    allspecifier: Option[String] = None,
    min: Option[Long] = None,
    max: Option[Long] = None,
    highmax: Option[Long] = None,
    maxbytes: Option[Int] = None,
    maxchars: Option[Int] = None,
    deprecatedvalues: List[String] = Nil,
    internalvalues: List[String] = Nil,
    subtypes: List[String] = Nil,
    mustExist: Boolean = false,
    tokentype: Option[String] = None,
    submodules: Map[String, String] = Map.empty,
    submoduleparamprefix: Option[String] = None,
    templatevars: Map[String, String] = Map.empty
)

object ParameterInfo:
  given parameterInfoR: Reader[ParameterInfo] = reader[ujson.Value].map(read)

  private[model] def read(v: ujson.Value): ParameterInfo =
    val o = v.obj
    def text(key: String): Option[String] = o.get(key).flatMap(_.strOpt)
    def flag(key: String): Boolean = o.get(key).exists(_.boolOpt.contains(true))
    def long(key: String): Option[Long] = o.get(key).flatMap(_.numOpt).map(_.toLong)
    def int(key: String): Option[Int] = long(key).map(_.toInt)
    def texts(key: String): List[String] =
      o.get(key).fold(List.empty[String])(_.arr.toList.map(e => e.strOpt.getOrElse(e.render())))
    def strings(key: String): Map[String, String] =
      o.get(key)
        .fold(Map.empty[String, String])(
          _.obj.iterator
            .flatMap { (k, e) =>
              e.strOpt.map(k -> _)
            }
            .toMap
        )
    ParameterInfo(
      index = o("index").num.toInt,
      name = o("name").str,
      `type` = ParameterType.fromJson(o("type")),
      required = flag("required"),
      multi = flag("multi"),
      default = o.get("default").flatMap {
        case Null   => None
        case Str(s) => Some(s)
        case other  => Some(other.render())
      },
      deprecated = flag("deprecated"),
      sensitive = flag("sensitive"),
      lowlimit = int("lowlimit"),
      highlimit = int("highlimit"),
      limit = int("limit"),
      allowsduplicates = flag("allowsduplicates"),
      allspecifier = text("allspecifier"),
      min = long("min"),
      max = long("max"),
      highmax = long("highmax"),
      maxbytes = int("maxbytes"),
      maxchars = int("maxchars"),
      deprecatedvalues = texts("deprecatedvalues"),
      internalvalues = texts("internalvalues"),
      subtypes = texts("subtypes"),
      mustExist = flag("mustExist"),
      tokentype = text("tokentype"),
      submodules = strings("submodules"),
      submoduleparamprefix = text("submoduleparamprefix"),
      templatevars = strings("templatevars")
    )

enum ParameterType:
  /** `"string"`, `"integer"`, `"limit"`, `"namespace"`, ... */
  case Named(name: String)

  /** An enumeration; a non-string element stays rendered as JSON text. */
  case OneOf(options: List[String])

  def values: List[String] = this match
    case Named(name)    => List(name)
    case OneOf(options) => options

object ParameterType:
  private[model] def fromJson(v: ujson.Value): ParameterType = v match
    case Arr(arr) => OneOf(arr.map(e => e.strOpt.getOrElse(e.render())).toList)
    case Str(str) => Named(str)
    case other    => Named(other.render())

  given parameterTypeReader: Reader[ParameterType] = reader[ujson.Value].map(fromJson)
