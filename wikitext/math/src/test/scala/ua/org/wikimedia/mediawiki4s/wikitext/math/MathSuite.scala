package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.wikitext.suites.SuiteFiles

/** The formulas with which the extension Math tests itself. They are read from the cache and never
  * copied here.
  */
object MathSuite:

  /** A formula with the `<math>` that the extension expects. */
  final case class Case(id: String, tex: String, parameters: Map[String, String], html: String):

    def isChemistry: Boolean = parameters.get("type").contains("chem")

    /** Where the extension expects an error, its file has a `<math>` with nothing in it. */
    def isError: Boolean = html.contains("MathML\"></math>") && tex.nonEmpty

  private lazy val files: Map[String, Array[Byte]] = SuiteFiles.load(SuiteFiles.Math)

  private def json(path: String): ujson.Value = ujson.read(String(files(path), UTF_8))

  /** `reference.json`: a formula may have several answers, one for each set of parameters. */
  lazy val reference: Vector[Case] =
    json("data/reference.json").obj.toVector.flatMap: (id, value) =>
      val tex = value("input").str
      value.obj.get("output") match
        case Some(output) => Vector(Case(id, tex, Map.empty, output.str))
        case None         =>
          value("outputs").arr.toVector.map: answer =>
            val parameters = answer.obj
              .get("params")
              .flatMap(_.objOpt)
              .fold(Map.empty):
                _.collect { case (name, ujson.Str(value)) => name -> value }.toMap
            Case(id, tex, parameters, answer("output").str)

  /** `Mhchemv4mml.json`: chemistry and units with the TeX that they are translated into.
    *
    * @param kind
    *   the command without its backslash
    */
  final case class Chemistry(kind: String, text: String, tex: String)

  lazy val chemistry: Vector[Chemistry] =
    json("Mhchem/Mhchemv4mml.json").arr.toVector.map: one =>
      Chemistry(one("typeC").str, one("tex").str, one("texNew").str)
