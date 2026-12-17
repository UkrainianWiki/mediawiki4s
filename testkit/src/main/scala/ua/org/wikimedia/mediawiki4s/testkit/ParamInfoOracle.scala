package ua.org.wikimedia.mediawiki4s.testkit

import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Flag
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.model.ModuleInfo
import ua.org.wikimedia.mediawiki4s.model.ParameterInfo
import ua.org.wikimedia.mediawiki4s.model.ParameterType

/** Checks a request's parameters against the module descriptions of `action=paraminfo`. */
object ParamInfoOracle:

  /** Empty when every parameter and enum value exists in `modules`; else one line per violation. */
  def violations(
      action: String,
      params: Vector[(String, ParamValue)],
      modules: Seq[ModuleInfo]
  ): Vector[String] =
    actionViolations(action, modules) ++ params.flatMap((name, value) =>
      paramViolations(name, value, modules)
    )

  /** Checks the `generator=` parameter and the g-prefixed parameters of a generator.
    *
    * `params` holds only the generator's part of a query request: `generator` and the parameters of
    * the module under a `g` before its prefix (`gcmlimit` for `cmlimit`). The `generator` value
    * must be the name of `generator`, which must have `generator = true` and be an option of the
    * `generator` parameter of `query`. Every other parameter must start with `g` and, with it
    * removed, pass [[violations]] against `generator` alone. Empty when nothing is wrong, else one
    * line per violation.
    */
  def generatorViolations(
      params: Vector[(String, ParamValue)],
      generator: ModuleInfo,
      query: ModuleInfo
  ): Vector[String] =
    val named = params.collect { case ("generator", v) => v }
    val nameViolations = named match
      case Seq(Single(v)) if v == generator.name => Vector.empty
      case Seq(v) => Vector(s"generator '${wire(v)}' is not the module '${generator.name}'")
      case other  =>
        Vector(s"expected one 'generator' parameter but got ${other.size}")
    val capable =
      if generator.generator then Vector.empty
      else Vector(s"module '${generator.name}' cannot be used as a generator")
    val listed = query.parameters.find(_.name == "generator").map(_.`type`) match
      case Some(ParameterType.OneOf(options)) if options.contains(generator.name) => Vector.empty
      case _ => Vector(s"'${generator.name}' is not an option of the generator parameter of query")
    val others = params.filterNot((k, _) => k == "generator").flatMap { (k, v) =>
      if k.startsWith("g") then violations("query", Vector(k.drop(1) -> v), Seq(generator))
      else Vector(s"generator parameter '$k' does not start with 'g'")
    }
    nameViolations ++ capable ++ listed ++ others

  /** A value as the request sends it: one text, `|`-joined values, or nothing for a flag. */
  private def wire(value: ParamValue): String = value match
    case Single(v) => v
    case Multi(vs) => vs.mkString("|")
    case Flag      => ""

  private def actionViolations(action: String, modules: Seq[ModuleInfo]): Vector[String] =
    modules.find(_.name == "main").flatMap(_.parameters.find(_.name == "action")) match
      case Some(p) if !p.`type`.values.contains(action) =>
        Vector(s"action '$action' is not one of the actions of the main module")
      case _ => Vector.empty

  private def paramViolations(
      name: String,
      value: ParamValue,
      modules: Seq[ModuleInfo]
  ): Vector[String] =
    val candidates = modules.flatMap(m => matching(name, m))
    if candidates.isEmpty then Vector(s"parameter '$name' is not known to any of the modules")
    else
      val each = candidates.map(valueViolations(name, value, _))
      if each.exists(_.isEmpty) then Vector.empty else each.head

  private def matching(name: String, module: ModuleInfo): Seq[ParameterInfo] =
    module.parameters.filter(p => module.prefix + p.name == name) ++
      module.templatedparameters.filter(p => template(module.prefix + p.name).matcher(name).matches)

  /** `contentformat-{slot}` becomes a pattern with `{slot}` matching any text. */
  private def template(name: String): Pattern =
    Pattern.compile(name.split("\\{[^}]*\\}", -1).map(Pattern.quote).mkString(".+"))

  private def valueViolations(name: String, value: ParamValue, p: ParameterInfo): Vector[String] =
    // MediaWiki reads an empty value of a multi-valued parameter as no values
    // (`ParamValidator::explodeMultiValue`): `srprop=` asks for no prop.
    val sent = value match
      case Single("") if p.multi => Vector.empty
      case Single(v)             => Vector(v)
      case Multi(vs)             => vs.toVector
      case Flag                  => Vector.empty
    val shape = value match
      case Multi(vs) if !p.multi =>
        Vector(s"parameter '$name' is not multi-valued but got ${vs.size} values")
      case Multi(vs) if p.lowlimit.exists(vs.size > _) =>
        Vector(s"parameter '$name' takes at most ${p.lowlimit.get} values but got ${vs.size}")
      case Flag if p.`type` != ParameterType.Named("boolean") =>
        Vector(s"parameter '$name' is sent as a flag but its type is ${p.`type`.values.mkString}")
      case _ => Vector.empty
    val enumerated = p.`type` match
      case ParameterType.OneOf(options) =>
        sent.filterNot(options.contains).map(v => s"value '$v' is not an option of '$name'")
      case _ => Vector.empty
    shape ++ enumerated
