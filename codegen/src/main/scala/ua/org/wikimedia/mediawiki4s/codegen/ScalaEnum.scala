package ua.org.wikimedia.mediawiki4s.codegen

import ScalaText.code

/** One case of an enum: its Scala name and the value it stands for. */
private[codegen] final case class EnumCase(name: String, value: ApiValue)

/** Values of an open enumeration that would all be the case `name`, so none is a case. */
private[codegen] final case class LeftOut(name: String, values: Vector[ApiValue])

/** The Scala enum of one enumeration parameter, nested in the companion of its class, or of one
  * column of a dump table, nested in the table's object: simple cases with a wire-value array, and
  * for an open enumeration a last case `Other(value)`, `known` and `of`. Scala imports the cases
  * into the enum's own body and defines them in its companion, so in both a case shadows an outside
  * name: the outside names the enum's text uses (`String`, `Array`, `Vector`) are written plainly
  * unless one of this enum's own cases has that name, and only then from `_root_`. Nothing else
  * shadows them there: a sibling enum's type that would is renamed (`Naming.ReservedTypes`) and the
  * companion's own members are `apply` and `meta`. A case may also have the enum's name, so the
  * body reaches the companion through the class (`SamplesParams.Format.wires`), and no case may
  * have the class's name.
  *
  * @param cases
  *   case identifiers with their values, in the server's order
  * @param leftOut
  *   for an open enumeration, the values that would share one case name, by that name
  * @param caseDocs
  *   the scaladoc text of each value that has a text in the help, by wire value
  */
private[codegen] final case class ScalaEnum(
    cls: String,
    typeName: String,
    wireName: String,
    open: Boolean,
    cases: Vector[EnumCase],
    leftOut: Vector[LeftOut],
    warnings: Vector[String],
    caseDocs: Map[String, String]
):
  import ScalaEnum.*

  /** The case an example uses: the first that is not deprecated, else the first. */
  def sampleCase: Option[String] = sample.map(_.name)

  /** The wire value of [[sampleCase]]. */
  def sampleWire: Option[String] = sample.map(_.value.wire)

  /** Whether the case an example uses is deprecated: only when every case is. */
  def sampleDeprecated: Boolean = sample.exists(_.value.deprecated)

  private def sample: Option[EnumCase] =
    cases.find(!_.value.deprecated).orElse(cases.headOption)

  /** An outside name (a key of `Qualified`) as the enum writes it: plain, or from `_root_` when one
    * of the enum's cases (`Other` is never one of these names) has it.
    */
  private def outside(name: String): String =
    if cases.exists(_.name == name) then Qualified(name) + name else name

  private def string = outside("String")

  def render: String =
    val t = typeName
    val lines = Vector.newBuilder[String]
    val note = if open then "; any other value through `Other`" else ""
    lines += ScalaText.doc("  ", s"Values of ${code(wireName)}$note.")
    lines += s"  enum $t extends WireValue:"
    leftOut.foreach { out =>
      lines += s"    // ${out.values.map(v => code(v.wire)).mkString(", ")} would all be the case " +
        s"`${out.name}`: left out, they go through `Other`."
    }
    cases.foreach { c =>
      caseDocs.get(c.value.wire).foreach(text => lines += ScalaText.doc("    ", text))
      if c.value.deprecated then lines += s"    ${ScalaText.Deprecated}"
      lines += s"    case ${c.name}"
    }
    if open then lines += s"    case Other(value: $string)"
    lines ++= wire
    lines += ""
    lines += s"  object $t:"
    if cases.nonEmpty then
      lines += s"    private val wires: ${outside("Array")}[$string] ="
      lines += array(outside("Array"), cases.map(c => Naming.stringLiteral(c.value.wire)))
    if open then
      lines += s"    val known: ${outside("Vector")}[$t] ="
      lines += array(outside("Vector"), cases.map(_.name))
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
      open: Boolean,
      classOf: String => Option[String]
  ): ScalaEnum =
    build(
      Owner(module.path, s"parameter ${Naming.stringLiteral(param.name)}"),
      cls,
      param.wireName,
      typeName,
      values,
      open,
      param.valueText.map((wire, text) => wire -> HelpText.scaladoc(text, classOf))
    )

  /** The enumeration of the column `column` of a dump table, nested in the table's object `cls`:
    * always open, since a wiki may be ahead of the recorded schema.
    */
  def ofColumn(
      table: String,
      column: String,
      cls: String,
      typeName: String,
      values: Vector[String]
  ): ScalaEnum =
    build(
      Owner(table, s"column ${Naming.stringLiteral(column)}"),
      cls,
      column,
      typeName,
      values.map(ApiValue(_, deprecated = false)),
      open = true,
      Map.empty
    )

  /** What an enumeration belongs to, as an error names it: a module and its parameter, or a table
    * and its column.
    */
  private final case class Owner(path: String, member: String)

  private def build(
      owner: Owner,
      cls: String,
      wireName: String,
      typeName: String,
      values: Vector[ApiValue],
      open: Boolean,
      caseDocs: Map[String, String]
  ): ScalaEnum =
    val named = values.map { v =>
      val name = Renderer.guarded(
        owner.path,
        s"${owner.member}, value ${Naming.stringLiteral(v.wire)}"
      )(Naming.identifier(Naming.enumCase(v.wire)))
      EnumCase(name, v)
    }
    val byName = named.groupMap(_.name)(_.value)
    // In the order the server gives the values.
    val ordered =
      named.map(_.name).distinct.filter(byName(_).size > 1).map(n => LeftOut(n, byName(n)))
    val clashing = ordered.map(_.name).toSet
    def describe(out: LeftOut) =
      s"${owner.path}: ${owner.member}: the values " +
        s"${out.values.map(v => Naming.stringLiteral(v.wire)).mkString(" and ")} would all be " +
        s"the case ${out.name}"
    named.find(_.name == cls).foreach { c =>
      throw GenerationError(
        s"${owner.path}: ${owner.member}: the value " +
          s"${Naming.stringLiteral(c.value.wire)} would be the case ${c.name}, the name of the class"
      )
    }
    ordered.headOption.filter(_ => !open).foreach { out =>
      throw GenerationError(
        describe(out) + "; add the parameter to open-enums.tsv to leave them out " +
          "(they stay reachable through Other)"
      )
    }
    ScalaEnum(
      cls = cls,
      typeName = typeName,
      wireName = wireName,
      open = open,
      cases = named.filterNot(c => clashing.contains(c.name)),
      leftOut = ordered,
      warnings = ordered.map(out => describe(out) + "; they are left out"),
      caseDocs = caseDocs
    )
