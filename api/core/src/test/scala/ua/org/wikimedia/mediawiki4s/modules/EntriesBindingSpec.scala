package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.modules.example.EntriesBinding.*
import ua.org.wikimedia.mediawiki4s.modules.example.{
  EntriesBinding,
  EntriesParams,
  ReportsBinding,
  ReportsParams
}
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** What the code that codegen writes of a made-up module's metadata reads and sends. Its text is
  * codegen's golden file (`BindingCodeSpec`).
  */
class EntriesBindingSpec extends AnyFlatSpec with Matchers:

  private def read[N <: Tuple, V <: Tuple](fields: Fields[N, V], json: String): fields.Row =
    fields.decode(ujson.read(json).obj)

  private def response(json: String): ApiResponse =
    ApiResponse(ujson.read(json), List.empty, None, batchComplete = true)

  private def failure(fields: Fields[?, ?], json: String): String =
    (the[RuntimeException] thrownBy fields.decode(ujson.read(json).obj)).getMessage

  "A generated binding" should "read the keys that are always there" in {
    val row = read(
      page ++ title ++ time,
      """{"id":5,"ns":0,"oldid":7,"title":"Example",
      "added":"2027-01-02T03:04:05Z"}"""
    )
    row.id shouldBe PageId(5)
    row.ns shouldBe Namespace.Main
    row.oldid shouldBe Some(RevisionId(7))
    row.title shouldBe PageTitle("Example")
    row.added shouldBe Instant.parse("2027-01-02T03:04:05Z")
    failure(title, "{}") should include("title")
    failure(title, """{"title":null}""") should include("title")
  }

  it should "read null as a missing key where one may be missing" in {
    def none(json: String) =
      val row = read(
        page ++ who ++ count ++ extra ++ flags ++ comment ++ expiry ++ target,
        s"""{"id":5,"ns":0,"actor":"192.0.2.1"$json}"""
      )
      row.oldid shouldBe None
      row.user shouldBe None
      row.editors shouldBe None
      row.count shouldBe None
      row.extra shouldBe None
      row.comment shouldBe None
      row.expiry shouldBe None
      row.target shouldBe None
      (row.bot, row.newpage) shouldBe (false, false)
    none("")
    val keys = Vector("oldid", "user", "editors", "count", "extra", "comment", "expiry", "target")
    none((keys ++ Vector("bot", "new")).map(key => s""","$key":null""").mkString)
  }

  it should "read 0 and an empty text as none, where the metadata says so" in {
    val row = read(
      page ++ count ++ comment ++ expiry ++ target,
      """{"id":5,"ns":0,"oldid":0,"count":0,"comment":"","expiry":"","target":""}"""
    )
    (row.oldid, row.comment, row.expiry, row.target) shouldBe (None, None, None, None)
    row.count shouldBe Some(0L)
    val full = read(expiry ++ target, """{"expiry":"2027-01-02T03:04:05Z","target":"Example"}""")
    full.expiry shouldBe Some(Instant.parse("2027-01-02T03:04:05Z"))
    full.target shouldBe Some(PageTitle("Example"))
  }

  it should "read users by their flags or their text" in {
    val row = read(
      who,
      """{"actor":"192.0.2.1","editors":["ExampleUser"],"user":"Example",
      "temp":true}"""
    )
    row.actor shouldBe UserTarget.Ip("192.0.2.1")
    row.editors shouldBe Some(Vector(UserTarget.Name(UserName("ExampleUser"))))
    row.user shouldBe Some(UserTarget.Temp(UserName("Example")))
  }

  it should "read the objects in a row, those in arrays and those keyed by data" in {
    val row = read(
      extra ++ parts ++ labels ++ raw,
      """{"extra":{"hidden":true,"size":3},
      "parts":[{"title":"A","user":"192.0.2.1","anon":true,"where":[1]},{"title":"B","where":null}],
      "labels":{"one":{"by":"","text":"x"}},"params":{"kind":"k"}}"""
    )
    row.extra shouldBe Some(EntriesExtra(hidden = true, bytes = Some(3L)))
    row.parts shouldBe Vector(
      EntriesParts(
        PageTitle("A"),
        Some(UserTarget.Ip("192.0.2.1")),
        Some(ujson.Arr(1))
      ),
      EntriesParts(PageTitle("B"), None, None)
    )
    row.labels shouldBe Map("one" -> EntriesLabels(None, "x"))
    row.params shouldBe EntriesParamsValue("k")
    failure(parts, """{"parts":[{"title":"A"},{}]}""") should include("title")
  }

  it should "read the empty array that PHP writes for an object without keys" in {
    val row = read(extra ++ labels, """{"extra":[],"labels":[]}""")
    row.extra shouldBe Some(EntriesExtra(hidden = false, bytes = None))
    row.labels shouldBe Map.empty
    // One of whose keys is always there is no such object.
    failure(raw, """{"params":[]}""") should include("params")
  }

  it should "send the prop values of the selection and the limit" in {
    EntriesBinding().params should contain theSameElementsAs Vector(
      "enprop" -> ParamValue.Multi(Seq("ids", "title", "user")),
      "enlimit" -> ParamValue.Single("max")
    )
    val own = EntriesBinding(flags, EntriesParams().limit(5))
    own.params should contain theSameElementsAs Vector(
      "enprop" -> ParamValue.Multi(Seq("flags")),
      "enlimit" -> ParamValue.Single("5")
    )
    own.generatorParams.toMap.keySet shouldBe Set("generator", "genlimit")
    EntriesBinding(title).params should contain("enprop" -> ParamValue.Multi(Seq("title")))
  }

  it should "ask for a flag's whole share of the prop values when it is selected alone" in {
    def props(fields: Fields[?, ?]) = fields.values
    props(suppressed) shouldBe Set("ids", "user")
    // what the selection asks for anyway is enough
    props(title ++ suppressed) shouldBe Set("title", "user")
    props(suppressed ++ visibility) shouldBe Set("ids", "user", "comment")
  }

  it should "read a boolean that is always sent as false where it is missing, and a later one as none" in {
    val row = read(flags ++ count, "{}")
    row.patrolled shouldBe false
    row.unseen shouldBe None
    row.watchers shouldBe None
    val sent = read(count, """{"unseen":false,"watchers":0}""")
    (sent.unseen, sent.watchers) shouldBe (Some(false), Some(0L))
  }

  it should "read a closed list and a shared type, and name a value that is not among them" in {
    val row = read(kind ++ change, """{"kind":"new page","kinds":["edit","2fa"],"change":"log"}""")
    row.kind shouldBe EntryKind.NewPage
    row.kinds shouldBe Some(Vector(EntryKind.Edit, EntryKind.V2fa))
    row.change shouldBe Some(RecentChanges.ChangeType.Log)
    failure(kind, """{"kind":"moved"}""") should include("""unknown EntryKind "moved"""")
    failure(kind, """{"kind":5}""") should include("kind")
  }

  "A generated fixed row" should "read the rows at their place, a later key as none" in {
    val body = """{"query":{"reports":{"name":"Example","results":[
      {"pageid":5,"title":"Example","value":3,"links":[{"ns":0,"user":"192.0.2.1"}],"data":{"a":1}},
      {"pageid":0,"title":"B"}]}}}"""
    val list = ReportsBinding()
    list.decodeBatch(response(body)) shouldBe Vector(
      ReportsBinding.ReportRow(
        Some(PageId(5)),
        PageTitle("Example"),
        Some(3L),
        Some(
          Vector(
            ReportsBinding
              .ReportsLinks(Namespace.Main, Some(UserTarget.Ip("192.0.2.1")))
          )
        ),
        Some(ujson.Obj("a" -> 1))
      ),
      ReportsBinding.ReportRow(None, PageTitle("B"), None, None, None)
    )
    def read(json: String) = list.decodeBatch(response(json))
    read("{}") shouldBe empty
    read("""{"query":{"reports":null}}""") shouldBe empty
    read("""{"query":{"reports":{}}}""") shouldBe empty
    def refused(json: String) = (the[RuntimeException] thrownBy read(json)).getMessage
    refused("""{"query":{"reports":[]}}""") should include("query.reports.results")
    refused("""{"query":{"reports":{"results":{}}}}""") should include("query.reports.results")
    refused("""{"query":{"reports":{"results":[{"pageid":5}]}}}""") should include("title")
  }

  it should "send the limit, be a generator and declare its keys" in {
    val own = ReportsBinding(ReportsParams().page("Example"))
    own.params should contain theSameElementsAs Vector(
      "rppage" -> ParamValue.Single("Example"),
      "rplimit" -> ParamValue.Single("max")
    )
    own.generatorParams.toMap.keySet shouldBe Set("generator", "grppage", "grplimit")
    ReportsBinding.keys.map(key => key.path -> key.kind) shouldBe Vector(
      "pageid" -> Some("PageId"),
      "title" -> Some("PageTitle"),
      "value" -> None,
      "links[].ns" -> Some("Namespace"),
      "links[].user" -> Some("Actor")
    )
  }
