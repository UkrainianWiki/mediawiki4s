package ua.org.wikimedia.mediawiki4s.wikitext.server

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.{ResponseStub, SyncBackendStub}
import ua.org.wikimedia.mediawiki4s.id.EntityId

class MainSpec extends AnyFlatSpec with Matchers:

  "The server" should "give Wikidata 10 s for an answer, and not wait for its query service" in:
    val item = EntityId.parse("Q1").get
    val backend = SyncBackendStub.whenRequestMatchesPartial:
      case request
          if request.uri.host.contains("www.wikidata.org") &&
            request.options.readTimeout == 10.seconds &&
            !request.uri.params.toMap.contains("maxlag") =>
        ResponseStub.adjust("""{"entities":{"Q1":{"id":"Q1","missing":""}},"success":1}""")
    val wiki = Main.liveWiki("example.org", backend)
    wiki.entities.entities(Vector(item)).keySet shouldBe Set(item)
