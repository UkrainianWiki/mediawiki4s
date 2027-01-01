package ua.org.wikimedia.mediawiki4s.wikitext.api

/** What of MediaWiki's requests is refused, though MediaWiki answers it. Nothing else of a request
  * is left out without a word, but for what `DECISIONS.md` lists.
  */
private[api] object Unsupported:

  /** The code of the error, which MediaWiki never gives. */
  val Code: String = "mediawiki4s-unsupported"

  /** A parameter with any value, or with one of `values`. */
  final case class Parameter(module: String, name: String, values: Vector[String], reason: String)

  private val ParserOnly = "pages are rendered as MediaWiki's classic parser does it"
  val OnlyWikitext: String = "only wikitext is rendered"
  private val NoSkins = "there are no skins"

  /** Those of the modules `main` and `json`, which are looked at before the action's. */
  val ofAnyAction: Vector[Parameter] = Vector(
    Parameter("main", "errorformat", Vector("raw"), "messages are kept in English only"),
    Parameter("json", "callback", Vector.empty, "answers are JSON, never a script")
  )

  val parameters: Vector[Parameter] = ofAnyAction ++ Vector(
    Parameter("parse", "parsoid", Vector.empty, ParserOnly),
    Parameter("parse", "parser", Vector("parsoid"), ParserOnly),
    Parameter("parse", "generatexml", Vector.empty, "there is no parse tree"),
    Parameter(
      "parse",
      "disablestylededuplication",
      Vector.empty,
      "a style sheet stands once in a page"
    ),
    Parameter("parse", "useskin", Vector.empty, NoSkins),
    Parameter("parse", "prop", Vector("parsetree"), "there is no parse tree"),
    Parameter("parse", "prop", Vector("headhtml"), NoSkins),
    Parameter("parse", "prop", Vector("parseroutput"), "it is for MediaWiki's own code"),
    Parameter(
      "parse",
      "prop",
      Vector("limitreportdata", "limitreporthtml"),
      "the work that a page takes is not told"
    ),
    Parameter("expandtemplates", "generatexml", Vector.empty, "there is no parse tree"),
    Parameter("expandtemplates", "prop", Vector("parsetree"), "there is no parse tree")
  )

  /** The error for the first of what `module` was given, by the names of its parameters, that is
    * not supported.
    */
  def in(module: String, sent: String => Vector[String]): Option[ApiFailure] =
    parameters
      .filter(_.module == module)
      .flatMap: one =>
        val asked = sent(one.name)
        if one.values.isEmpty then
          asked.headOption.map(_ => failure(module, one.name, None, one.reason))
        else
          asked.find(one.values.contains).map(v => failure(module, one.name, Some(v), one.reason))
      .headOption

  def failure(
      module: String,
      name: String,
      value: Option[String],
      reason: String
  ): ApiFailure =
    val written = name + value.fold("")(one => s"=$one")
    ApiFailure(module, Code, ApiText("<kbd>$1</kbd> is not supported here: $2.", written, reason))
