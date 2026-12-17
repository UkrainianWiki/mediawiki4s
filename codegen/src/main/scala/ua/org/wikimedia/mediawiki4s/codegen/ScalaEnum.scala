package ua.org.wikimedia.mediawiki4s.codegen

import ScalaText.code

/** The Scala enum of one enumeration parameter, nested in the companion of its class: simple cases
  * with a wire-value array, and for an open enumeration a last case `Other(value)`, `known` and
  * `of`. Scala imports the cases into the enum's own body and defines them in its companion, so in
  * both a case shadows an outside name: the outside names the enum's text uses (`String`, `Array`,
  * `Vector`) are written plainly unless one of this enum's own cases has that name, and only then
  * from `_root_`. Nothing else shadows them there: a sibling enum's type that would is renamed
  * (`Naming.ReservedTypes`) and the companion's own members are `apply` and `meta`. A case may also
  * have the enum's name, so the body reaches the companion through the class
  * (`SamplesParams.Format.wires`), and no case may have the class's name.
  *
  * @param cases
  *   case identifiers with their values, in the server's order
  * @param leftOut
  *   for an open enumeration, the values that would share one case name, by that name
  */
private[codegen] final case class ScalaEnum(
    cls: String,
    typeName: String,
    wireName: String,
    open: Boolean,
    cases: Vector[(String, ApiValue)],
    leftOut: Vector[(String, Vector[ApiValue])],
    warnings: Vector[String]
):
  import ScalaEnum.*

  /** The case an example uses: the first that is not deprecated, else the first. */
  def sampleCase: Option[String] =
    cases.find((_, v) => !v.deprecated).orElse(cases.headOption).map((name, _) => name)

  /** An outside name (a key of `Qualified`) as the enum writes it: plain, or from `_root_` when one
    * of the enum's cases (`Other` is never one of these names) has it.
    */
  private def outside(name: String): String =
    if cases.exists((c, _) => c == name) then Qualified(name) + name else name

  private def string = outside("String")

  def render: String =
    val t = typeName
    val lines = Vector.newBuilder[String]
    val note = if open then "; any other value through `Other`" else ""
    lines += ScalaText.doc("  ", s"Values of ${code(wireName)}$note.")
    lines += s"  enum $t extends WireValue:"
    leftOut.foreach { (name, values) =>
      lines += s"    // ${values.map(v => code(v.wire)).mkString(", ")} would all be the case " +
        s"`$name`: left out, they go through `Other`."
    }
    cases.foreach { (name, value) =>
      if value.deprecated then lines += s"    ${ScalaText.Deprecated}"
      lines += s"    case $name"
    }
    if open then lines += s"    case Other(value: $string)"
    lines ++= wire
    lines += ""
    lines += s"  object $t:"
    if cases.nonEmpty then
      lines += s"    private val wires: ${outside("Array")}[$string] ="
      lines += array(outside("Array"), cases.map((_, v) => Naming.stringLiteral(v.wire)))
    if open then
      lines += s"    val known: ${outside("Vector")}[$t] ="
      lines += array(outside("Vector"), cases.map((name, _) => name))
      lines += s"    def of(value: $string): $t ="
      lines += "      known.find(_.wire == value).getOrElse(Other(value))"
    lines.result().mkString("\n")

  private def wire: Vector[String] =
    val companion = s"$cls.$typeName"
    val head = s"    def wire: $string ="
    if !open then
      Vector(ScalaText.define("    ", s"def wire: $string", s"$companion.wires(ordinal)"))
    else
      val other = s"case $companion.Other(value)"
      if cases.isEmpty then Vector(s"$head this match", s"      $other => value")
      else
        val pad = " " * (other.length - "case _".length)
        Vector(
          s"$head this match",
          s"      $other => value",
          s"      case _$pad => $companion.wires(ordinal)"
        )

  private def array(head: String, items: Vector[String]): String =
    val line = s"      $head(${items.mkString(", ")})"
    if line.length <= ScalaText.MaxColumn then line
    else items.map(i => s"        $i").mkString(s"      $head(\n", ",\n", "\n      )")

private[codegen] object ScalaEnum:

  /** The package of each outside name the enum's text uses, from `_root_`. */
  private val Qualified = Map(
    "String" -> "_root_.java.lang.",
    "Array" -> "_root_.scala.",
    "Vector" -> "_root_.scala.collection.immutable."
  )

  /** Names the cases. Two values with one case name stop the generation in a closed enumeration; in
    * an open one both are left out, named in a comment and reported.
    */
  def apply(
      module: ApiModule,
      cls: String,
      param: ApiParam,
      typeName: String,
      values: Vector[ApiValue],
      open: Boolean
  ): ScalaEnum =
    val named = values.map { v =>
      val name = Renderer.guarded(
        module.path,
        s"parameter ${Naming.stringLiteral(param.name)}, value ${Naming.stringLiteral(v.wire)}"
      )(Naming.identifier(Naming.enumCase(v.wire)))
      name -> v
    }
    val clashes = named
      .groupBy((name, _) => name)
      .collect { case (name, group) if group.size > 1 => name -> group.map((_, v) => v) }
    val ordered =
      named.map((name, _) => name).distinct.filter(clashes.contains).map(n => n -> clashes(n))
    def describe(name: String, vs: Vector[ApiValue]) =
      s"${module.path}: parameter ${Naming.stringLiteral(param.name)}: the values " +
        s"${vs.map(v => Naming.stringLiteral(v.wire)).mkString(" and ")} would all be the case $name"
    named.find((name, _) => name == cls).foreach { (name, v) =>
      throw GenerationError(
        s"${module.path}: parameter ${Naming.stringLiteral(param.name)}: the value " +
          s"${Naming.stringLiteral(v.wire)} would be the case $name, the name of the class"
      )
    }
    if ordered.nonEmpty && !open then
      val (name, vs) = ordered.head
      throw GenerationError(
        describe(name, vs) + "; add the parameter to open-enums.tsv to leave them out " +
          "(they stay reachable through Other)"
      )
    ScalaEnum(
      cls = cls,
      typeName = typeName,
      wireName = param.wireName,
      open = open,
      cases = named.filterNot((name, _) => clashes.contains(name)),
      leftOut = ordered,
      warnings = ordered.map((name, vs) => describe(name, vs) + "; they are left out")
    )
