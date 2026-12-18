package ua.org.wikimedia.mediawiki4s.apidocs

import scala.util.Failure
import scala.util.Success

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.Pipeline
import ua.org.wikimedia.mediawiki4s.apidocs.Snippet.NotTyped
import ua.org.wikimedia.mediawiki4s.apidocs.generated.CoreTypedExamples

/** MediaWiki's examples of the core set in the typed form (`CoreTypedExamples`, written by
  * `apidocsGen`'s `WriteExamples`), run on a scripted wiki: each decodes a minimal answer and sends
  * its example's request, up to the differences a typed snippet may make (the typed snippets
  * design, "What a typed snippet may send differently"). `RawOnly` names each example of a module
  * with a typed binding that stays raw, with its reason, so the typed examples cannot fall
  * silently.
  */
class TypedExamplesSpec extends AnyFlatSpec with Matchers:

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
    // A generator beside `titles`: the query engine takes one page set.
    "query+categories#1" -> NotTyped.PageSetWithGenerator,
    "query+images#1" -> NotTyped.PageSetWithGenerator,
    "query+links#1" -> NotTyped.PageSetWithGenerator,
    "query+templates#1" -> NotTyped.PageSetWithGenerator,
    // An upload from a `url`, which `Upload.publish` does not stand for.
    "upload#0" -> NotTyped.Unreadable("upload"),
    // A purge of a generator's pages: `PurgeParams` does not carry the generator's parameters.
    "purge#1" -> NotTyped.Mixed
  )

  /** Each addition of the table, by its entry's path and its unprefixed name, that no typed example
    * sends, with the reason; an addition an example sends fails here as stale. Kept by hand.
    */
  private val Unexercised: Map[(String, String), String] = Map(
    ("query+siteinfo", "prop") ->
      "SiteInfo() is written only for a request without siprop, and every example names its own",
    ("query+allrevisions", "slots") ->
      "no example of allrevisions is typed: each leaves arvprop out (NoDefault)",
    ("query+alldeletedrevisions", "slots") ->
      "no example of alldeletedrevisions is typed: each leaves adrprop out (NoDefault)"
  )

  /** The answers a call's decoder needs beyond an empty one, by module path: a meta module's object
    * under `query`, an action's whole answer.
    */
  private val MinimalAnswers: Map[String, ujson.Obj] = Map(
    "query+siteinfo" -> ujson.Obj(
      "general" -> ujson.Obj(
        "sitename" -> "ExampleWiki",
        "mainpage" -> "Main Page",
        "base" -> "https://example.org/wiki/Main_Page",
        "generator" -> "MediaWiki 1.43.0",
        "case" -> "first-letter",
        "lang" -> "en"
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
    "compare" -> ujson.Obj("compare" -> ujson.Obj("body" -> "")),
    "parse" -> ujson.Obj("parse" -> ujson.Obj("title" -> "Example", "pageid" -> 1)),
    "expandtemplates" -> ujson.Obj("expandtemplates" -> ujson.Obj("wikitext" -> ""))
  )

  private def request(query: String) =
    Query.request(query, docs).getOrElse(fail(s"$query names no action"))

  private def key(path: String, index: Int): String = s"$path#$index"

  private def values(value: String): Set[String] = value.split(Bar).toSet

  /** An answer that ends the read after one request: `batchcomplete`, no `continue`, no pages, an
    * empty list of each `list` module, and each `meta` module's minimal object; for another action
    * its minimal answer.
    */
  private def answer(params: Map[String, String]): String =
    val action = params.getOrElse(ActionName, "")
    if action != QueryAction then MinimalAnswers.getOrElse(action, ujson.Obj()).render()
    else
      val lists = params.get(ListName).toVector.flatMap(values).map(_ -> ujson.Arr())
      val metas = for
        meta <- params.get(MetaName).toVector.flatMap(values)
        minimal <- MinimalAnswers.get(QueryModule + meta).toVector
        field <- minimal.value
      yield field
      val query = ujson.Obj.from((PagesKey -> ujson.Arr()) +: (lists ++ metas))
      ujson.Obj("batchcomplete" -> true, QueryAction -> query).render()

  /** A request's parameters as sent, the action among them and the library's left out. */
  private def comparable(params: Map[String, String]): Map[String, String] =
    params.filterNot((name, _) => Typed.LibraryParams(name))

  /** Whether the code calls `entry`'s binding in `form`. */
  private def calls(code: String, entry: TypedBinding, form: EntryForm): Boolean = form match
    case EntryForm.Empty         => code.contains(s"${entry.binding}()")
    case EntryForm.Named(method) => code.contains(s"${entry.binding}.$method(")
    case EntryForm.Fields | EntryForm.Params | EntryForm.FieldsParams =>
      code.contains(s"${entry.binding}(") && !code.contains(s"${entry.binding}()")

  /** What the example sends beyond the allowed differences, as messages naming the parameter, and
    * the declared additions it used.
    */
  private def differences(
      query: String,
      code: String,
      sent: Map[String, String]
  ): (Vector[String], Set[(String, Addition)]) =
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
      yield entry.path -> addition
      (name, value, generic || declared.nonEmpty, declared)
    }
    val unallowed = added.collect { case (name, value, false, _) =>
      s"$name=$value sent, not in the example"
    }
    (missing ++ unallowed, added.flatMap((_, _, _, declared) => declared).toSet)

  /** Each example: its key, its query, its typed code and its run. */
  private lazy val runs: Vector[(String, String, String, BindingRuns.Run)] =
    CoreTypedExamples.all.map { (path, index, query, build) =>
      (
        key(path, index),
        query,
        code(path, index, query),
        BindingRuns.recorded(dryRun = true, answer)(build)
      )
    }

  /** What an example's first request sent beyond the allowed differences, and the additions it
    * used.
    */
  private lazy val compared: Vector[(String, Vector[String], Set[(String, Addition)])] =
    runs.map { (name, query, code, run) =>
      val (problems, declared) = differences(query, code, run.sent.headOption.getOrElse(Map.empty))
      (name, problems, declared)
    }

  /** The typed snippet of each core example of a module with a typed binding, or its reason. */
  private lazy val typedForms: Vector[(String, Either[NotTyped, String])] = for
    module <- docs.modules.filter(m => m.set == CoreSet && TypedBindings.byPath(m.path).isDefined)
    (example, index) <- module.examples.zipWithIndex
  yield key(module.path, index) -> Snippet.typed(request(example.query), docs, Options)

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

  it should "run on a scripted wiki and decode its minimal answer" in {
    val failed = runs.collect {
      case (name, query, _, run) if run.outcome.isFailure || run.sent.isEmpty =>
        val reason = run.outcome match
          case Failure(error) => error.toString
          case Success(_)     => "nothing sent"
        s"$name ($query): $reason"
    }
    failed shouldBe empty
  }

  it should "send its example's request, up to the allowed differences" in {
    val found = compared.flatMap((name, problems, _) => problems.map(p => s"$name: $p"))
    found shouldBe empty
  }

  it should "send every addition the table declares, but those of Unexercised" in {
    val used = compared.flatMap((_, _, declared) => declared).toSet
    val declared = for
      entry <- TypedBindings.all
      addition <- entry.additions
    yield entry.path -> addition
    (declared.toSet -- used).map((path, addition) => (path, addition.wire)) shouldBe
      Unexercised.keySet
  }

  "The comparison" should "find a dropped parameter, a changed value and an undeclared one" in {
    val query = "action=query&list=allpages&apfrom=B&apnamespace=0"
    val (problems, _) = differences(
      query,
      "wiki.pager(AllPages(AllPagesParams().namespace(1))).all",
      Map(
        "action" -> "query",
        "list" -> "allpages",
        "apnamespace" -> "1",
        "aplimit" -> "max",
        "apdir" -> "descending",
        "format" -> "json"
      )
    )
    problems.toSet shouldBe Set(
      "apfrom=B not sent",
      "apnamespace=0 sent as 1",
      "apdir=descending sent, not in the example"
    )
  }

  it should "take a prop's values in any order, and its default selection's when it has none" in {
    val (reordered, _) = differences(
      "action=query&prop=info&titles=X&inprop=url|talkid",
      "",
      Map(
        "action" -> "query",
        "prop" -> "info",
        "titles" -> "X",
        "inprop" -> "talkid|url"
      )
    )
    reordered shouldBe empty
    val (defaulted, _) = differences(
      "action=query&list=recentchanges",
      "",
      Map(
        "action" -> "query",
        "list" -> "recentchanges",
        "rcprop" -> "title|timestamp|ids",
        "rclimit" -> "max"
      )
    )
    defaulted shouldBe empty
  }

  "RawOnly" should "list every example of a typed module that stays raw, with its reason" in {
    val raw = typedForms.collect { case (name, Left(reason)) => name -> reason }.toMap
    raw shouldBe RawOnly
  }
