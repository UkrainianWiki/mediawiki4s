package ua.org.wikimedia.mediawiki4s.codegen

import scala.collection.mutable.ArrayBuffer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{listModule, param}

/** The probe against a fake wiki that checks its parameters as MediaWiki's four helpers do
  * (`ApiBase::requireOnlyOneParameter`, `requireMaxOneParameter`, `requireAtLeastOneParameter`,
  * `requireNoConflictingParameters`), in the order given, the first failing one answering.
  */
class GroupProbeSpec extends AnyFlatSpec with Matchers:

  private val Prefix = "xx"
  private type Rule = Map[String, String] => Option[ProbeError]

  private final class FakeWiki(rules: Rule*) extends ProbeWiki:
    val sent: ArrayBuffer[Map[String, String]] = ArrayBuffer.empty

    def send(module: SnapshotModule, params: Map[String, String]): Option[ProbeError] =
      sent += params
      rules.iterator.flatMap(_(params)).nextOption()

  private def wire(names: Seq[String]): Vector[String] = names.map(Prefix + _).toVector
  private def present(params: Map[String, String], names: Seq[String]) =
    names.filter(n => params.contains(Prefix + n))
  private def mix(hit: Seq[String]) =
    ProbeError("invalidparammix", "apierror-invalidparammix", Vector(wire(hit), Vector.empty))

  private def only(names: String*): Rule = params =>
    present(params, names) match
      case Seq() =>
        Some(
          ProbeError(
            "missingparam",
            "apierror-missingparam-one-of",
            Vector(wire(names), Vector.empty)
          )
        )
      case hit if hit.size > 1 => Some(mix(hit))
      case _                   => None

  private def max(names: String*): Rule = params =>
    Option.when(present(params, names).size > 1)(mix(present(params, names)))

  private def least(names: String*): Rule = params =>
    Option.when(present(params, names).isEmpty)(
      ProbeError(
        "missingparam",
        "apierror-missingparam-at-least-one-of",
        Vector(wire(names), Vector.empty)
      )
    )

  private def conflict(trigger: String, conflicts: String*): Rule = params =>
    Option.when(params.contains(Prefix + trigger) && present(params, conflicts).nonEmpty)(
      ProbeError(
        "invalidparammix",
        "apierror-invalidparammix-cannotusewith",
        Vector(wire(present(params, conflicts)), Vector(trigger))
      )
    )

  private def module(names: String*) =
    listModule("example", names.zipWithIndex.map((n, i) => param(i, n))*)

  private def groups(m: SnapshotModule, wiki: FakeWiki) = GroupProbe.probe(m, wiki).groups

  "GroupProbe" should "find a group of which exactly one is needed" in {
    groups(module("a", "b", "c"), FakeWiki(only("a", "b"))) shouldBe
      Vector(RecordedGroup(GroupCheck.Only, Vector("a", "b"), None))
  }

  it should "find parse's three overlapping groups of at most one, not their parts" in {
    val wiki = FakeWiki(
      max("page", "pageid", "oldid", "text"),
      max("page", "pageid", "oldid", "title"),
      max("page", "pageid", "oldid", "revid")
    )
    groups(module("page", "pageid", "oldid", "text", "title", "revid"), wiki).toSet shouldBe Set(
      RecordedGroup(GroupCheck.Max, Vector("oldid", "page", "pageid", "text"), None),
      RecordedGroup(GroupCheck.Max, Vector("oldid", "page", "pageid", "title"), None),
      RecordedGroup(GroupCheck.Max, Vector("oldid", "page", "pageid", "revid"), None)
    )
  }

  it should "find block's groups: one target, one of the two kinds, no kind with an id" in {
    val wiki = FakeWiki(
      only("id", "user", "userid"),
      max("newblock", "reblock"),
      conflict("id", "newblock", "reblock")
    )
    groups(module("id", "user", "userid", "reason", "newblock", "reblock"), wiki).toSet shouldBe
      Set(
        RecordedGroup(GroupCheck.Only, Vector("id", "user", "userid"), None),
        RecordedGroup(GroupCheck.Max, Vector("newblock", "reblock"), None),
        RecordedGroup(GroupCheck.Conflict, Vector("newblock", "reblock"), Some("id"))
      )
  }

  it should "find a group of which at least one is needed" in {
    groups(module("text", "appendtext", "summary"), FakeWiki(least("text", "appendtext"))) shouldBe
      Vector(RecordedGroup(GroupCheck.Least, Vector("appendtext", "text"), None))
  }

  it should "keep a member it never sends in a group, as clientlogin's continue" in {
    groups(module("returnurl", "continue"), FakeWiki(least("returnurl", "continue"))) shouldBe
      Vector(RecordedGroup(GroupCheck.Least, Vector("continue", "returnurl"), None))
  }

  it should "record an error that names no parameter as unreached" in {
    val wiki = FakeWiki(
      max("a", "b"),
      params =>
        Option.when(params.contains("xxoldid"))(
          ProbeError("nosuchrevid", "apierror-nosuchrevid", Vector.empty)
        )
    )
    val found = GroupProbe.probe(module("a", "b", "oldid"), wiki)
    found.groups shouldBe Vector(RecordedGroup(GroupCheck.Max, Vector("a", "b"), None))
    found.unreached shouldBe
      Vector(Unreached("optional", "nosuchrevid", "apierror-nosuchrevid"))
  }

  it should "fail, rather than record a part, when its exploration runs away" in {
    val names = (0 until 30).map(i => f"p$i%02d")
    // a clash of two names that depend on the whole set sent, so that the sets explored multiply
    val pairs: Rule = params =>
      val keys = params.keys.toVector.sorted
      Option.when(params.size > 1)(
        mix(keys.sortBy(k => (k + keys.mkString).hashCode).take(2).map(_.drop(2)))
      )
    val wiki = FakeWiki(pairs)
    val thrown = the[CrawlError] thrownBy GroupProbe.probe(module(names*), wiki)
    thrown.getMessage should include("query+example")
    wiki.sent.size shouldBe 1 + GroupProbe.Guard
  }

  it should "also probe without the generator, which hides the page set's checks" in {
    val pageSet: Rule =
      params => if params.contains("xxgenerator") then None else max("titles", "pageids")(params)
    val m = listModule(
      "example",
      param(0, "titles"),
      param(1, "pageids", "integer"),
      param(2, "generator", "enum", Vector("allpages"))
    )
    GroupProbe.probe(m, FakeWiki(pageSet)).groups shouldBe
      Vector(RecordedGroup(GroupCheck.Max, Vector("pageids", "titles"), None))
  }

  it should "send a templated parameter with the slot main" in {
    val wiki = FakeWiki()
    GroupProbe.probe(module("text-{slot}"), wiki)
    wiki.sent.flatMap(_.keys) should contain("xxtext-main")
  }

  it should "never send the token or the continuation" in {
    val wiki = FakeWiki()
    GroupProbe.probe(module("token", "continue", "exportnowrap", "a"), wiki)
    wiki.sent.flatMap(_.keys).toSet shouldBe Set("xxa")
  }

  "GroupProbe.sample" should "give a value each parameter accepts, or none" in {
    GroupProbe.sample(param(0, "title", "title")) shouldBe Some("Main Page")
    GroupProbe.sample(param(0, "expiry")) shouldBe Some("infinite")
    GroupProbe.sample(param(0, "contentmodel", "enum", Vector("css", "wikitext"))) shouldBe
      Some("wikitext")
    GroupProbe.sample(param(0, "contentformat", "enum", Vector("text/css", "text/x-wiki"))) shouldBe
      Some("text/x-wiki")
    GroupProbe.sample(param(0, "limit", "integer")) shouldBe Some("999999")
    GroupProbe.sample(param(0, "n", "integer").copy(max = Some(500L))) shouldBe Some("500")
    GroupProbe.sample(param(0, "n", "integer").copy(min = Some(1000000L))) shouldBe Some("1000000")
    GroupProbe.sample(param(0, "prop", "enum", Vector("ids", "user"))) shouldBe Some("ids")
    GroupProbe.sample(param(0, "tags", "enum", Vector.empty)) shouldBe None
    GroupProbe.sample(param(0, "file", "upload")) shouldBe None
    GroupProbe.sample(param(0, "password", "password")) shouldBe None
  }
