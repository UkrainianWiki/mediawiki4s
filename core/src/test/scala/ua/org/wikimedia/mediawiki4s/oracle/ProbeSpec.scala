package ua.org.wikimedia.mediawiki4s.oracle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.modules.Info
import ua.org.wikimedia.mediawiki4s.modules.Revisions
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.ListModule
import ua.org.wikimedia.mediawiki4s.query.PropModule
import upickle.default.Reader
import upickle.implicits.key

class ProbeSpec extends AnyFlatSpec with Matchers:
  import ProbeSpec.*

  private val content = Fields.computed("content", Gate.anyOf("content")) { obj =>
    obj.value.get("slots").flatMap(_.obj.get("main")).flatMap(_.obj.get("content")).map(_.str)
  }
  private val fields =
    Fields.required[Long]("revid", Gate.anyOf("ids")) ++ Fields.optional[String]("user") ++
      Fields.optionalId[Long]("parentid", Gate.anyOf("ids")) ++
      Fields.flag("minor", Gate.anyOf("flags")) ++ content
  private val body = ujson.read(
    """{"query":{"pages":[{"title":"Oracle 1/A","revisions":[{"revid":5,"parentid":4,
      |"user":"ExampleOracle","minor":true,"slots":{"main":{"content":"x"}}}]}]}}""".stripMargin
  )
  private val request = ApiRequest("query")

  private def path(text: String) = KeyPath.parse(text)

  /** The single field of that label, decoded per page as a prop module's rows. */
  private def probe(label: String, samples: ujson.Value*): ProbeResult =
    val single = Claims.labels(fields).find(Claims.label(_) == label).get
    val unit = ClaimUnit(
      "query+revisions",
      label,
      Some(Claims.gate(single)),
      request,
      Claims.pages(rows(single))
    )
    val bodies = if samples.isEmpty then Seq(body) else samples
    Probe(unit, bodies, bodies.toSet.flatMap(KeyPath.of))

  "Probe" should "find a required key" in {
    probe("revid").requires shouldBe Set(path("query.pages[].revisions[].revid"))
  }

  it should "find an optional key read as None when absent" in {
    probe("user").absentAsNone shouldBe Set(path("query.pages[].revisions[].user"))
    probe("user").requires shouldBe empty
  }

  it should "not take a key read as itself when empty for none" in {
    probe("user").zeroOrEmptyAsNone shouldBe empty
  }

  it should "find an id read as None for 0" in {
    probe("parentid").zeroOrEmptyAsNone should contain(path("query.pages[].revisions[].parentid"))
  }

  it should "find a flag false without its key" in {
    probe("minor").absentAsNone shouldBe Set(path("query.pages[].revisions[].minor"))
  }

  it should "not take an emptied object or text for none" in {
    probe("content").zeroOrEmptyAsNone shouldBe empty
  }

  it should "probe a sample without the oracle's state key" in {
    val labelled = ujson.read(s"""{"query":{"pages":[{"title":"Oracle 1/A","revisions":[
      |{"revid":5,"${Seeded.StateKey}":"ordinary page"}]}]}}""".stripMargin)
    val unit = ClaimUnit("query+revisions", "body", None, request, identity)
    val result = Probe(unit, Seq(labelled), KeyPath.of(labelled))
    result.reads should not be empty
    result.reads.filter(_.segments.contains(Seeded.StateKey)) shouldBe empty
  }

  it should "probe a real binding's single field as its prop module decodes it" in {
    val single =
      Claims.selections(Revisions, Claims.Composites).find(Claims.label(_) == "parentid").get
    val unit = ClaimUnit(
      "query+revisions",
      "parentid",
      Some(Claims.gate(single)),
      request,
      Claims.pages(Revisions(single))
    )
    val result = Probe(unit, Seq(body), KeyPath.of(body))
    result.zeroOrEmptyAsNone shouldBe Set(path("query.pages[].revisions[].parentid"))
    result.absentAsNone shouldBe Set(path("query.pages[].revisions[].parentid"))
    result.failures shouldBe empty
  }

  it should "not alter the page flags of a unit over query.pages" in {
    // Removing `missing` would turn the missing page into a found one, which the engine never
    // decodes so: the flags classify a page, they carry no field.
    val sample = ujson.read(
      """{"query":{"pages":[{"pageid":1,"ns":0,"title":"Oracle 1/A","contentmodel":"wikitext",
        |"pagelanguage":"en","touched":"2026-01-01T00:00:00Z","lastrevid":5,"length":10},
        |{"ns":0,"title":"Oracle 1/B","missing":true,"contentmodel":"wikitext",
        |"pagelanguage":"en"}]}}""".stripMargin
    )
    val single = Claims.labels(Info.default).find(Claims.label(_) == "touched").get
    val unit = ClaimUnit(
      "query+info",
      "touched",
      Some(Claims.gate(single)),
      request,
      Claims.pages(Info(single))
    )
    val result = Probe(unit, Seq(sample), KeyPath.of(sample))
    result.failures shouldBe empty
    result.requires should contain(path("query.pages[].touched"))
    result.requires should not contain path("query.pages[].missing")
    result.reads should not contain path("query.pages[].missing")
  }

  it should "not take an array's elements removed for the key read as none" in {
    val groups = Fields.required[Vector[String]]("groups", Gate.anyOf("groups"))
    val sample = ujson.read(
      """{"query":{"pages":[{"revisions":[{"revid":5,"groups":["sysop","user"]}]}]}}"""
    )
    val single = Claims.labels(groups).head
    val unit = ClaimUnit("query+revisions", "groups", None, request, Claims.pages(rows(single)))
    val result = Probe(unit, Seq(sample), KeyPath.of(sample))
    // Removing every element empties the array: the key is still there, so nothing reads absent.
    result.reads should contain(path("query.pages[].revisions[].groups[]"))
    result.requires should contain(path("query.pages[].revisions[].groups"))
    result.absentAsNone shouldBe empty
    result.zeroOrEmptyAsNone shouldBe empty
  }

  it should "find a list read as None when absent, also when its elements are read" in {
    // Revisions.tags: with a tag in a sample the elements (`tags[]`) are read too; the list is still
    // the key the field reads as none when it is absent.
    val tags = Fields.optional[Vector[String]]("tags", Gate.anyOf("tags"))
    def result(text: String) =
      val sample = ujson.read(text)
      val single = Claims.labels(tags).head
      val unit = ClaimUnit("query+revisions", "tags", None, request, Claims.pages(rows(single)))
      Probe(unit, Seq(sample), KeyPath.of(sample))
    val tagged = result(
      """{"query":{"pages":[{"revisions":[{"revid":5,"tags":[]},{"revid":6,"tags":["mw-x"]}]}]}}"""
    )
    tagged.reads should contain(path("query.pages[].revisions[].tags[]"))
    tagged.absentAsNone shouldBe Set(path("query.pages[].revisions[].tags"))
    result("""{"query":{"pages":[{"revisions":[{"revid":5,"tags":[]}]}]}}""").absentAsNone shouldBe
      Set(path("query.pages[].revisions[].tags"))
  }

  it should "not take the rows for read as none when a field reads only their elements" in {
    // A flag none of whose rows carries its key reads the rows (`revisions[]`), not a key of them;
    // removing the rows empties the page's list, which is no reading of `revisions` as none.
    val sample = ujson.read("""{"query":{"pages":[{"revisions":[{"revid":5},{"revid":6}]}]}}""")
    val single = Claims.labels(fields).find(Claims.label(_) == "minor").get
    val unit = ClaimUnit("query+revisions", "minor", None, request, Claims.pages(rows(single)))
    val result = Probe(unit, Seq(sample), KeyPath.of(sample))
    result.reads should contain(path("query.pages[].revisions[]"))
    result.absentAsNone shouldBe empty
  }

  it should "find a read of a key whose every sample holds 0 or false" in {
    // Lenient readers, as ParamInfo's flags and AllDeletedRevisions' pageid are: a value of
    // another type or none reads as the 0 or false the samples hold.
    val lenient = Fields.computed("pageid", Gate.Always) { obj =>
      obj.value.get("pageid").flatMap(_.numOpt).filter(_ != 0)
    } ++ Fields.computed("required", Gate.Always) { obj =>
      obj.value.get("required").exists(_.boolOpt.contains(true))
    }
    val sample = ujson.read(
      """{"query":{"pages":[{"revisions":[{"revid":5,"pageid":0,"required":false}]}]}}"""
    )
    def reads(label: String): Set[KeyPath] =
      val single = Claims.labels(lenient).find(Claims.label(_) == label).get
      val unit = ClaimUnit("query+revisions", label, None, request, Claims.pages(rows(single)))
      Probe(unit, Seq(sample), KeyPath.of(sample)).reads
    // Removing, nulling, zeroing, emptying or retyping gives the same None or false: only another
    // value of the key's own type shows that the field reads it.
    reads("pageid") should contain(path("query.pages[].revisions[].pageid"))
    reads("required") should contain(path("query.pages[].revisions[].required"))
  }

  it should "find the nested key a computed field reads" in {
    probe("content").reads should contain(path("query.pages[].revisions[].slots.main.content"))
  }

  it should "take as none only the leaf a computed field reads, not the objects above it" in {
    val result = probe("content")
    result.reads should contain allOf (
      path("query.pages[].revisions[].slots"),
      path("query.pages[].revisions[].slots.main")
    )
    result.absentAsNone shouldBe Set(path("query.pages[].revisions[].slots.main.content"))
  }

  it should "keep no rows container of a wrapper model in absentAsNone" in {
    val single = Claims.labels(fields).find(Claims.label(_) == "user").get
    val grouped = ujson.read(
      """{"query":{"allrevisions":[{"title":"Oracle 1/A",
        |"revisions":[{"revid":5,"user":"ExampleOracle"}]}]}}""".stripMargin
    )
    val call = ListModule("allrevisions", Vector.empty[(String, ParamValue)]) { item =>
      Group(item("title").str, single.decodeArray(item, "revisions"))
    }
    val unit = ClaimUnit("query+allrevisions", "user", None, request, Claims.batch(call))
    val result = Probe(unit, Seq(grouped), KeyPath.of(grouped))
    result.absentAsNone shouldBe Set(path("query.allrevisions[].revisions[].user"))
    result.reads should contain(path("query.allrevisions[].revisions"))
  }

  it should "keep a leaf object read as none when empty" in {
    val marks = Fields.computed("marks", Gate.Always) { obj =>
      obj.value.get("marks").filter(_.obj.nonEmpty).map(_ => true)
    }
    val sample = ujson.read(
      """{"query":{"pages":[{"revisions":[{"revid":5,"marks":{"a":1,"b":2}}]}]}}"""
    )
    val single = Claims.labels(marks).head
    val unit = ClaimUnit("query+revisions", "marks", None, request, Claims.pages(rows(single)))
    val result = Probe(unit, Seq(sample), KeyPath.of(sample))
    result.zeroOrEmptyAsNone shouldBe Set(path("query.pages[].revisions[].marks"))
    result.absentAsNone shouldBe Set(path("query.pages[].revisions[].marks"))
  }

  it should "take a key one sample fails without as required, not as none" in {
    val x = Fields.computed("x", Gate.Always) { obj =>
      require(obj.value.contains("x") || !obj.value.contains("strict"), "x is absent")
      obj.value.get("x").map(_.num)
    }
    val lenient = ujson.read("""{"query":{"pages":[{"revisions":[{"x":1}]}]}}""")
    val strict = ujson.read("""{"query":{"pages":[{"revisions":[{"x":1,"strict":true}]}]}}""")
    val single = Claims.labels(x).head
    val unit = ClaimUnit("query+revisions", "x", None, request, Claims.pages(rows(single)))
    val result = Probe(unit, Seq(lenient, strict), KeyPath.of(lenient) ++ KeyPath.of(strict))
    result.requires shouldBe Set(path("query.pages[].revisions[].x"))
    result.absentAsNone shouldBe empty
  }

  it should "read the keys that hold the rows without taking them as none" in {
    val result = probe("user")
    result.reads should contain allOf (
      path("query"),
      path("query.pages"),
      path("query.pages[].revisions")
    )
    result.reads should not contain path("query.pages[].title")
  }

  it should "probe a fixed model through its renamed key" in {
    val list = ujson.read("""{"query":{"list":[{"pageid":1,"ns":0,"title":"Oracle 1/A"}]}}""")
    val unit = ClaimUnit(
      "query+list",
      Claims.Row,
      None,
      request,
      Claims.batch(
        ListModule("list", Vector.empty[(String, ParamValue)])(upickle.default.read[Entry](_))
      )
    )
    val result = Probe(unit, Seq(list), KeyPath.of(list))
    result.requires shouldBe Set(path("query.list[].pageid"), path("query.list[].title"))
    result.reads should not contain path("query.list[].ns")
  }

  it should "report a decode failure on an unaltered sample" in {
    val five = ujson.read("""{"query":{"pages":[{"revisions":[{"revid":"five"}]}]}}""")
    val result = probe("revid", body, five)
    result.failures should have size 1
    result.failures.head should startWith("sample 1: ")
    result.samples shouldBe 2
  }

  it should "probe only the region's paths that a sample holds" in {
    val single = Claims.labels(fields).find(Claims.label(_) == "user").get
    val unit = ClaimUnit("query+revisions", "user", None, request, Claims.pages(rows(single)))
    val region = Set(path("query.pages[].revisions[].user"), path("query.pages[].revisions[].sha1"))
    Probe(unit, Seq(body), region).reads shouldBe Set(path("query.pages[].revisions[].user"))
  }

  "Claims.gate" should "read a field's gate" in {
    Claims.gate(Claims.labels(fields).head) shouldBe Gate.AnyOf(Seq("ids"))
  }

  "Claims.labels" should "split a selection into one field per label, in order" in {
    Claims.labels(fields).map(Claims.label) shouldBe
      Vector("revid", "user", "parentid", "minor", "content")
  }

  "Claims.selections" should "split a binding's selections, skipping the composites" in {
    Claims.selections(Binding, Claims.Composites).map(Claims.label) shouldBe
      Vector("first", "second", "third")
  }

  it should "find the selections of a real binding once per label and gate" in {
    val singles = Claims.selections(Revisions, Claims.Composites)
    singles.map(Claims.label) should contain allOf ("revid", "parentid", "user", "content")
    val claims = singles.map(single => Claims.label(single) -> Claims.gate(single))
    claims.distinct shouldBe claims
  }

  it should "keep a label under another gate as a selection of its own" in {
    Claims
      .selections(Gated, Claims.Composites)
      .map(single => Claims.label(single) -> Claims.gate(single)) shouldBe Vector(
      "sitelinks" -> Gate.anyOf("sitelinks"),
      "sitelinks" -> Gate.anyOf("sitelinks/urls")
    )
  }

  "Claims.call" should "decode a whole body through the call" in {
    val call = ApiCall(request)(_.body("value").num)
    Claims.call(call)(ujson.Obj("value" -> 2)) shouldBe 2.0
  }

object ProbeSpec:

  final case class Entry(@key("pageid") pageId: Long, title: String)

  given Reader[Entry] = upickle.default.macroR

  /** A prop module over the `revisions` rows of each page. */
  def rows(single: Fields[Tuple, Tuple]): PropModule["revisions", Vector[Any], Vector[Any]] =
    new PropModule["revisions", Vector[Any], Vector[Any]]:
      def name: "revisions" = "revisions"
      def params: Vector[(String, ParamValue)] = Vector.empty
      def decode(page: ujson.Obj): Vector[Any] = single.decodeArray(page, "revisions")
      def decodeSlice(page: ujson.Obj): Vector[Any] = decode(page)

  /** A wrapper model holding rows, as `PageRevisions` does. */
  final case class Group(title: String, revisions: Vector[Any])

  /** A binding object with one label under two gates, and an exact duplicate of one of them. */
  object Gated:
    val sitelinks: Fields["sitelinks" *: EmptyTuple, Option[ujson.Value] *: EmptyTuple] =
      Fields.optional[ujson.Value]("sitelinks", Gate.anyOf("sitelinks"))
    val sitelinksAgain: Fields["sitelinks" *: EmptyTuple, Option[ujson.Value] *: EmptyTuple] =
      Fields.optional[ujson.Value]("sitelinks", Gate.anyOf("sitelinks"))
    val sitelinksUrls: Fields["sitelinks" *: EmptyTuple, Option[ujson.Value] *: EmptyTuple] =
      Fields.optional[ujson.Value]("sitelinks", Gate.anyOf("sitelinks/urls"))

  /** A binding object: three single fields in two selections and a composite. */
  object Binding:
    val ab: Fields["first" *: "second" *: EmptyTuple, Long *: Boolean *: EmptyTuple] =
      Fields.required[Long]("first", Gate.Always) ++ Fields.flag("second", Gate.anyOf("b"))
    val c: Fields["third" *: EmptyTuple, Option[String] *: EmptyTuple] =
      Fields.optional[String]("third")
    val default: Fields[
      "first" *: "second" *: "third" *: EmptyTuple,
      Long *: Boolean *: Option[String] *: EmptyTuple
    ] = ab ++ c
    def apply(): Int = 0
