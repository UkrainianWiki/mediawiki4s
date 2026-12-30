package ua.org.wikimedia.mediawiki4s.oracle

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.modules.CoreSnapshot

/** MediaWiki's documented examples of a module, as the core snapshot's help records them. */
object Examples:

  private val ExamplesKey = "examples"
  private val QueryKey = "query"
  private val Action = "action"
  private val Separator = "&"
  private val Assignment = "="
  private val KeyAndValue = 2

  /** The prefix of a list module's parameters in its generator form. */
  private val GeneratorPrefix = "g"

  /** MediaWiki's examples of a module from the test classpath's `core/help/{path}.json`, as decoded
    * wire parameters (`%XX` and `+` decoded), with their index in the help file, counted before an
    * example without a query is left out.
    */
  def of(path: String): Vector[(Int, Vector[(String, String)])] =
    CoreSnapshot
      .help(path)
      .obj
      .get(ExamplesKey)
      .fold(Vector.empty[ujson.Value])(_.arr.toVector)
      .zipWithIndex
      .flatMap((example, index) =>
        example.obj.get(QueryKey).map(query => index -> parameters(query.str))
      )

  private def parameters(query: String): Vector[(String, String)] =
    query
      .split(Separator)
      .toVector
      .filter(_.nonEmpty)
      .map(_.split(Assignment, KeyAndValue) match
        case Array(key, value) => decode(key) -> decode(value)
        case parts             => decode(parts.mkString) -> "")

  /** The separator of a multi-value. */
  private val ValueSeparator = "|"

  /** Whether the example's own page set names one page: a value of `titles`, `pageids` or `revids`
    * without a separator (enumeration mode, `rvlimit`, takes one page only).
    */
  private def onePage(example: Vector[(String, String)]): Boolean =
    val pageSet = example.collect {
      case (key, value) if OracleModules.PageSetParams(key) => value
    }
    pageSet.nonEmpty && pageSet.forall(!_.contains(ValueSeparator))

  /** The page set of an example that names one page: the ordinary page's current revision when it
    * names a revision, else the module's [[OracleModule.exampleTarget]].
    */
  private def onePageTarget(
      module: OracleModule,
      seeded: Seeded,
      example: Vector[(String, String)]
  ): (String, ParamValue) =
    if example.toMap.contains(OracleModules.RevIds) then
      OracleModules.RevIds -> Multi(Seq(OracleModules.ordinaryCurrentRevision(seeded).toString))
    else OracleModules.Titles -> Multi(Seq(module.exampleTarget(seeded)))

  private def decode(text: String): String = URLDecoder.decode(text, StandardCharsets.UTF_8)

  /** The example as a request with the parameters of `targetParams` replaced by the module's
    * targets: in a list module's generator form (`gcmtitle`) the targets go with the prefix `g`, a
    * page set (`titles`) without it; when the example's own page set names one page, the page set
    * is that of [[onePageTarget]]. An example that names none of them is sent as it is, unless the
    * module's targets are a page set, which it then lacks: None. None also for an example without
    * an action.
    */
  def request(
      module: OracleModule,
      seeded: Seeded,
      example: Vector[(String, String)]
  ): Option[ApiRequest] =
    def generated(key: String): Boolean =
      key.startsWith(GeneratorPrefix) && module.targetParams(key.drop(GeneratorPrefix.length))
    def names(key: String): Boolean = module.targetParams(key) || generated(key)
    val keys = example.toMap.keySet
    val generatorForm = keys.exists(key => !module.targetParams(key) && generated(key))
    val targets = module.targets(seeded)
    val needsPageSet = targets.exists((key, _) => OracleModules.PageSetParams(key))
    example.collectFirst { case (Action, action) => action }.flatMap { action =>
      val rest = example.filterNot((key, _) => key == Action)
      def sent(params: Vector[(String, String)]): Vector[(String, ParamValue)] =
        params.map((key, value) => key -> Single(value))
      if keys.exists(names) then
        val (pageSet, others) = targets.partition((key, _) => OracleModules.PageSetParams(key))
        val pages =
          if pageSet.nonEmpty && onePage(example) then
            Vector(onePageTarget(module, seeded, example))
          else pageSet
        val put = pages ++ others.map { (key, value) =>
          (if generatorForm then GeneratorPrefix + key else key) -> value
        }
        Some(ApiRequest(action, sent(rest.filterNot((key, _) => names(key))) ++ put))
      else Option.unless(needsPageSet)(ApiRequest(action, sent(rest)))
    }
