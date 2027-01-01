package ua.org.wikimedia.mediawiki4s.apidocs

import java.util.regex.Pattern

import scala.util.Failure
import scala.util.Success

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.Pipeline
import ua.org.wikimedia.mediawiki4s.apidocs.Snippet.NotTyped
import ua.org.wikimedia.mediawiki4s.apidocs.generated.CoreTypedExamples
import ua.org.wikimedia.mediawiki4s.modules.SiteInfo

/** MediaWiki's examples of the core set in the typed form (`CoreTypedExamples`, written by
  * `apidocsGen`'s `WriteExamples`), run on a scripted wiki: each decodes a minimal answer and sends
  * its example's request, up to the differences a typed snippet may make (the typed snippets
  * design, "What a typed snippet may send differently"). `RawOnly` names each example of a module
  * with a typed binding that stays raw, with its reason, so the typed examples cannot fall
  * silently.
  */
class TypedExamplesSpec extends AnyFlatSpec with Matchers:
  import TypedExamplesSpec.*

  private lazy val docs = ApiDocs()
  private val Options = SnippetOptions(comments = false, redactSecrets = false, typed = true)
  private val CoreSet = "core"
  private val QueryAction = "query"
  private val QueryModule = "query+"
  private val ActionName = "action"
  private val PropName = "prop"
  private val LimitName = "limit"
  private val ListName = "list"
  private val MetaName = "meta"
  private val PagesKey = "pages"
  private val SlotsName = "slots"
  private val MainSlot = "main"
  private val Max = "max"
  private val Bar = '|'

  /** Each example of a module with an entry in `TypedBindings` that has no typed form, by
    * `{path}#{index}`, with the reason `Snippet.typed` gives. Kept by hand, each reason read.
    */
  private val RawOnly: Map[String, NotTyped] = Map(
    // `Parse` has no default selection: the server's default props include props without fields.
    "parse#0" -> NotTyped.NoDefault("parse"),
    "parse#1" -> NotTyped.NoDefault("parse"),
    "parse#2" -> NotTyped.NoDefault("parse"),
    // `prop=` selects nothing; the binding would leave the parameter out.
    "parse#3" -> NotTyped.NoSelection("parse", Set.empty),
    // As `Parse`: no default selection.
    "expandtemplates#0" -> NotTyped.NoDefault("expandtemplates"),
    // `rvlimit` is enumeration-only, which `Revisions` refuses in the prop form.
    "query+revisions#1" -> NotTyped.Refused("query+revisions", "rvlimit"),
    "query+revisions#2" -> NotTyped.Refused("query+revisions", "rvlimit"),
    "query+revisions#3" -> NotTyped.Refused("query+revisions", "rvlimit"),
    // No `iiprop`, and `ImageInfo` has no default selection to stand for the fields.
    "query+imageinfo#0" -> NotTyped.NoDefault("query+imageinfo"),
    // No `arvprop` or `adrprop`, and the bindings of revision rows have no default selection.
    "query+allrevisions#0" -> NotTyped.NoDefault("query+allrevisions"),
    "query+allrevisions#1" -> NotTyped.NoDefault("query+allrevisions"),
    "query+alldeletedrevisions#0" -> NotTyped.NoDefault("query+alldeletedrevisions"),
    "query+alldeletedrevisions#1" -> NotTyped.NoDefault("query+alldeletedrevisions"),
    // `siprop` without `general`, which `title.SiteInfo` needs.
    "query+siteinfo#1" -> NotTyped.Unreadable("query+siteinfo"),
    "query+siteinfo#2" -> NotTyped.Unreadable("query+siteinfo"),
    // Another `uiprop` than the one the session's decoder depends on.
    "query+userinfo#1" -> NotTyped.Changed("query+userinfo", "uiprop"),
    // `FileRepoInfo` needs what the server sends without a `friprop`.
    "query+filerepoinfo#0" -> NotTyped.Changed("query+filerepoinfo", "friprop"),
    // A generator beside `titles`: the query engine takes one page set.
    "query+categories#1" -> NotTyped.PageSetWithGenerator,
    "query+images#1" -> NotTyped.PageSetWithGenerator,
    "query+links#1" -> NotTyped.PageSetWithGenerator,
    "query+redirects#1" -> NotTyped.PageSetWithGenerator,
    "query+templates#1" -> NotTyped.PageSetWithGenerator,
    // An upload from a `url`, which `Upload.publish` does not stand for.
    "upload#0" -> NotTyped.Unreadable("upload"),
    // A purge of a generator's pages: `PurgeParams` does not carry the generator's parameters.
    "purge#1" -> NotTyped.Mixed
  )

  /** Each addition of the table that no typed example sends, with the reason; an addition an
    * example sends fails here as stale. Kept by hand.
    */
  private val Unexercised: Map[AdditionKey, String] = Map(
    AdditionKey(
      "query+siteinfo",
      PropName,
      SiteInfo.DefaultProps.mkString(Bar.toString),
      Some(EntryForm.Empty)
    ) ->
      "SiteInfo() is written only for a request without siprop, and every example names its own",
    AdditionKey("query+allrevisions", SlotsName, MainSlot, None) ->
      "no example of allrevisions is typed: each leaves arvprop out (NoDefault)",
    AdditionKey("query+alldeletedrevisions", SlotsName, MainSlot, None) ->
      "no example of alldeletedrevisions is typed: each leaves adrprop out (NoDefault)"
  )

  /** The answers a call's decoder needs beyond an empty one, by module path: a meta module's object
    * under `query`, an action's whole answer. An entry no run uses fails as stale.
    */
  private val MinimalAnswers: Map[String, ujson.Obj] = Map(
    "query+siteinfo" -> ujson.Obj(
      "general" -> ujson.Obj(
        "sitename" -> "ExampleWiki",
        "mainpage" -> "Main Page",
        "base" -> "https://example.org/wiki/Main_Page",
        "generator" -> "MediaWiki 1.43.0",
        "case" -> "first-letter",
        "lang" -> "en",
        "server" -> "https://example.org",
        "articlepath" -> "/wiki/$1",
        "scriptpath" -> "/w",
        "wikiid" -> "examplewiki",
        "minuploadchunksize" -> 1024
      ),
      "namespaces" -> ujson.Obj(
        "0" -> ujson.Obj("id" -> 0, "name" -> "", "case" -> "first-letter")
      )
    ),
    "query+userinfo" -> ujson.Obj(
      "userinfo" -> ujson.Obj(
        "id" -> 0,
        "name" -> "192.0.2.1",
        "anon" -> true,
        "groups" -> ujson.Arr("*"),
        "rights" -> ujson.Arr("read"),
        "ratelimits" -> ujson.Obj()
      )
    ),
    "paraminfo" -> ujson.Obj(
      "paraminfo" -> ujson.Obj("helpformat" -> "none", "modules" -> ujson.Arr())
    ),
    // `Compare.diff` reads `body`; an empty one means no difference.
    "compare" -> ujson.Obj("compare" -> ujson.Obj("body" -> ""))
  )

  private def request(query: String) =
    Query.request(query, docs).getOrElse(fail(s"$query names no action"))

  private def key(path: String, index: Int): String = s"$path#$index"

  private def values(value: String): Set[String] = value.split(Bar).toSet

  /** The entries of `MinimalAnswers` the answer to a request takes: a `query`'s `meta` modules, or
    * another action.
    */
  private def minimalOf(params: Map[String, String]): Vector[String] =
    val action = params.getOrElse(ActionName, "")
    val paths =
      if action != QueryAction then Vector(action)
      else params.get(MetaName).toVector.flatMap(values).map(QueryModule + _)
    paths.filter(MinimalAnswers.contains)

  /** An answer that ends the read after one request: `batchcomplete`, no `continue`, no pages, an
    * empty list of each `list` module, and each `meta` module's minimal object; for another action
    * its minimal answer.
    */
  private def answer(params: Map[String, String]): String =
    val minimal = minimalOf(params).map(MinimalAnswers)
    if !params.get(ActionName).contains(QueryAction) then
      minimal.headOption.getOrElse(ujson.Obj()).render()
    else
      val lists = params.get(ListName).toVector.flatMap(values).map(_ -> ujson.Arr())
      val metas = minimal.flatMap(_.value)
      val query = ujson.Obj.from((PagesKey -> ujson.Arr()) +: (lists ++ metas))
      ujson.Obj("batchcomplete" -> true, QueryAction -> query).render()

  /** A request's parameters as sent, the action among them and the library's left out. */
  private def comparable(params: Map[String, String]): Map[String, String] =
    params.filterNot((name, _) => Typed.LibraryParams(name))

  /** Whether the code calls `entry`'s binding in `form`, the binding's name read at a word boundary
    * (`Info(` is not `CategoryInfo(`).
    */
  private def calls(code: String, entry: TypedBinding, form: EntryForm): Boolean =
    def has(call: String): Boolean =
      Pattern.compile(WordBoundary + Pattern.quote(call)).matcher(code).find()
    form match
      case EntryForm.Empty         => has(s"${entry.binding}()")
      case EntryForm.Named(method) => has(s"${entry.binding}.$method(")
      case EntryForm.Fields | EntryForm.Params | EntryForm.FieldsParams =>
        has(s"${entry.binding}(") && !has(s"${entry.binding}()")

  /** What the example sends beyond the allowed differences, as messages naming the parameter, and
    * the declared additions it used.
    */
  private def differences(
      query: String,
      code: String,
      sent: Map[String, String]
  ): Differences =
    val expected = request(query)
    val wanted = comparable(
      ((ActionName -> expected.action) +:
        expected.params.map((name, value) => name -> Pipeline.encodeValue(value))).toMap
    )
    val got = comparable(sent)
    val layout =
      Layout(Some(expected.action), got.toVector.filterNot((name, _) => name == ActionName), docs)
    def entryOf(name: String): Option[TypedBinding] =
      layout.ownerOf(name).flatMap(o => TypedBindings.byPath(o.module.path))
    def unprefixed(name: String): Option[String] = layout.lookup(name).map(_.doc.name)
    def isProp(name: String): Boolean =
      unprefixed(name).contains(PropName) && entryOf(name).exists(_.selections.nonEmpty)
    // The prop values the owner of `name` sends.
    def propOf(name: String): Set[String] =
      got
        .collectFirst {
          case (other, value) if isProp(other) && layout.ownerOf(other) == layout.ownerOf(name) =>
            values(value)
        }
        .getOrElse(Set.empty)
    val missing = wanted.collect {
      case (name, value) if !got.contains(name) => s"$name=$value not sent"
      case (name, value)
          if got
            .get(name)
            .exists(g => g != value && !(isProp(name) && values(g) == values(value))) =>
        s"$name=$value sent as ${got(name)}"
    }.toVector
    val added = got.toVector.filterNot((name, _) => wanted.contains(name)).map { (name, value) =>
      val generic = unprefixed(name).exists { local =>
        (local == LimitName && value == Max) ||
        (local == PropName && entryOf(name).exists { e =>
          val recorded = layout.lookup(name).flatMap(_.doc.default).fold(Set.empty[String])(values)
          e.default
            .flatMap(d => e.selections.find(_.member == d))
            .exists(s => s.values == values(value) && s.values == recorded)
        })
      }
      val declared = for
        entry <- entryOf(name).toVector
        local <- unprefixed(name).toVector
        addition <- entry.additions
        if addition.wire == local && addition.value == value &&
          addition.whenSelected.forall(propOf(name)) &&
          addition.form.forall(calls(code, entry, _))
      yield AdditionKey.of(entry.path, addition)
      Added(name, value, generic || declared.nonEmpty, declared)
    }
    val unallowed =
      added.filterNot(_.allowed).map(a => s"${a.name}=${a.value} sent, not in the example")
    Differences(missing ++ unallowed, added.flatMap(_.declared).toSet)

  /** Each example: its key, its query, its typed code and its run. */
  private lazy val runs: Vector[ExampleRun] =
    CoreTypedExamples.all.map { (path, index, query, build) =>
      ExampleRun(
        key(path, index),
        query,
        code(path, index, query),
        BindingRuns.recorded(dryRun = true, answer)(build)
      )
    }

  /** What an example's first request sent beyond the allowed differences, and the additions it
    * used.
    */
  private lazy val compared: Vector[Compared] =
    runs.map { example =>
      val sent = example.run.sent.headOption.getOrElse(Map.empty)
      Compared(example.key, differences(example.query, example.code, sent))
    }

  /** The typed snippet of each core example of a module with a typed binding, or its reason. */
  private lazy val typedForms: Vector[TypedForm] = for
    module <- docs.modules.filter(m => m.set == CoreSet && TypedBindings.byPath(m.path).isDefined)
    (example, index) <- module.examples.zipWithIndex
  yield TypedForm(key(module.path, index), Snippet.typed(request(example.query), docs, Options))

  private def code(path: String, index: Int, query: String): String =
    Snippet.typed(request(query), docs, Options).getOrElse(fail(s"${key(path, index)}: not typed"))

  "every typed example" should "be the core examples Snippet.typed writes, and only those" in {
    val written = CoreTypedExamples.all.map((path, index, _, _) => key(path, index)).toSet
    val typed = for
      module <- docs.modules.filter(_.set == CoreSet)
      (example, index) <- module.examples.zipWithIndex
      if Snippet.typed(request(example.query), docs, Options).isRight
    yield key(module.path, index)
    written shouldBe typed.toSet
  }

  it should "run on a scripted wiki, send one request and decode its minimal answer" in {
    val failed = runs.collect {
      case example if example.run.outcome.isFailure || example.run.sent.size != 1 =>
        val reason = example.run.outcome match
          case Failure(error) => error.toString
          case Success(_)     => s"${example.run.sent.size} requests sent"
        s"${example.key} (${example.query}): $reason"
    }
    failed shouldBe empty
  }

  it should "use every entry of MinimalAnswers" in {
    runs.flatMap(_.run.sent).flatMap(minimalOf).toSet shouldBe MinimalAnswers.keySet
  }

  it should "send its example's request, up to the allowed differences" in {
    val found =
      compared.flatMap(c => c.differences.problems.map(problem => s"${c.key}: $problem"))
    found shouldBe empty
  }

  it should "send every addition the table declares, but those of Unexercised" in {
    val used = compared.flatMap(_.differences.used).toSet
    val declared = for
      entry <- TypedBindings.all
      addition <- entry.additions
    yield AdditionKey.of(entry.path, addition)
    declared.toSet -- used shouldBe Unexercised.keySet
  }

  "The comparison" should "find a dropped parameter, a changed value and an undeclared one" in {
    val query = "action=query&list=allpages&apfrom=B&apnamespace=0"
    val problems = differences(
      query,
      "wiki.pager(AllPages(AllPagesParams().namespace(Namespace.Talk))).all",
      Map(
        "action" -> "query",
        "list" -> "allpages",
        "apnamespace" -> "1",
        "aplimit" -> "max",
        "apdir" -> "descending",
        "format" -> "json"
      )
    )
    problems.problems.toSet shouldBe Set(
      "apfrom=B not sent",
      "apnamespace=0 sent as 1",
      "apdir=descending sent, not in the example"
    )
  }

  it should "take a prop's values in any order, and its default selection's when it has none" in {
    val reordered = differences(
      "action=query&prop=info&titles=X&inprop=url|talkid",
      "",
      Map(
        "action" -> "query",
        "prop" -> "info",
        "titles" -> "X",
        "inprop" -> "talkid|url"
      )
    )
    reordered.problems shouldBe empty
    val defaulted = differences(
      "action=query&list=recentchanges",
      "",
      Map(
        "action" -> "query",
        "list" -> "recentchanges",
        "rcprop" -> "title|timestamp|ids",
        "rclimit" -> "max"
      )
    )
    defaulted.problems shouldBe empty
  }

  it should "take a form's addition only from a call of that binding, read at a word boundary" in {
    val query = "action=query&meta=siteinfo"
    val props = SiteInfo.DefaultProps.mkString(Bar.toString)
    val sent = Map("action" -> "query", "meta" -> "siteinfo", "siprop" -> props)
    differences(query, "wiki.call(SiteInfo())", sent).problems shouldBe empty
    differences(query, "wiki.call(ExampleSiteInfo())", sent).problems shouldBe
      Vector(s"siprop=$props sent, not in the example")
  }

  "RawOnly" should "list every example of a typed module that stays raw, with its reason" in {
    val raw = typedForms.collect { case TypedForm(name, Left(reason)) => name -> reason }.toMap
    raw shouldBe RawOnly
  }

object TypedExamplesSpec:

  /** The start of a name: no letter, digit or `_` before it. */
  private val WordBoundary = "\\b"

  /** An addition of the table, by its entry's path, its unprefixed name, its value and the form it
    * is tied to.
    */
  private final case class AdditionKey(
      path: String,
      wire: String,
      value: String,
      form: Option[EntryForm]
  )

  private object AdditionKey:
    def of(path: String, addition: Addition): AdditionKey =
      AdditionKey(path, addition.wire, addition.value, addition.form)

  /** A typed example: its `{path}#{index}`, its query, its typed code and its run. */
  private final case class ExampleRun(
      key: String,
      query: String,
      code: String,
      run: BindingRuns.Run
  )

  /** What a request sent beyond the allowed differences, as messages naming the parameter, and the
    * declared additions it used.
    */
  private final case class Differences(problems: Vector[String], used: Set[AdditionKey])

  /** An example of a module with a typed binding, by `{path}#{index}`: its typed snippet, or why it
    * has none.
    */
  private final case class TypedForm(key: String, form: Either[NotTyped, String])

  /** An example's first request compared with its query. */
  private final case class Compared(key: String, differences: Differences)

  /** A parameter the example lacks: whether an allowed difference covers it, and the declared
    * additions that do.
    */
  private final case class Added(
      name: String,
      value: String,
      allowed: Boolean,
      declared: Vector[AdditionKey]
  )
