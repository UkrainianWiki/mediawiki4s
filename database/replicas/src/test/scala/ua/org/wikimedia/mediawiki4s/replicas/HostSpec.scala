package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HostSpec extends AnyFlatSpec with Matchers:

  private val account = DbAccount("s1", "p1")

  "a wiki's host" should "be named by the wiki's database" in:
    Host.main("commons.wikimedia") shouldBe Host("commonswiki", "commonswiki")
    Host.main("uk.wikipedia") shouldBe Host("ukwiki", "ukwiki")
    Host.main("ukwiki") shouldBe Host("ukwiki", "ukwiki")

  it should "take every form of a real wiki's name" in:
    val databases = Map(
      "uk.wikipedia" -> "ukwiki",
      "ukwiki" -> "ukwiki",
      "commons.wikimedia" -> "commonswiki",
      "zh-min-nan.wikipedia" -> "zh_min_nanwiki",
      "be-tarask.wikipedia" -> "be_x_oldwiki",
      "uk.wikiquote" -> "ukwikiquote",
      "www.wikidata" -> "wikidatawiki",
      "wikimania2012.wikimedia" -> "wikimania2012wiki"
    )
    for (wiki, database) <- databases do Host.main(wiki) shouldBe Host(database, database)

  it should "be refused for a name that could lead elsewhere, without showing it" in:
    val refused = Vector(
      "x7.example.org:3306/x?",
      "x7wiki/",
      "x7wiki:3306",
      "x7wiki?user=root",
      "x7@example",
      "x7wiki&a=b",
      "x7wiki#",
      "a.x7.wikipedia",
      "x7.wikipedia.org",
      "x7 wiki",
      "x7wiki\n",
      "x7,example",
      "x7%2F",
      "x7-wiki",
      "X7wiki",
      "x7ї",
      ""
    )
    for name <- refused do
      for host <- Vector[String => Host](Host.main(_), Host.links(_)) do
        val named = the[IllegalArgumentException] thrownBy host(name)
        named.getMessage should (not include "x7" and not include "X7")
      val fake = FakeReplicas()
      an[IllegalArgumentException] should be thrownBy fake.replicas.wiki(name)
      fake.hosts shouldBe Vector.empty

  "the links host" should "be apart for Commons and Test Commons only" in:
    Host.links("commons.wikimedia") shouldBe Host("links.commonswiki", "commonswiki")
    Host.links("testcommonswiki") shouldBe Host("links.testcommonswiki", "testcommonswiki")
    Host.links("uk.wikipedia") shouldBe Host("ukwiki", "ukwiki")

  "a table's host" should "be the links host for a links table" in:
    Host.of("commonswiki", "page") shouldBe Host("commonswiki", "commonswiki")
    Host.of("commonswiki", "categorylinks") shouldBe Host("links.commonswiki", "commonswiki")
    Host.of("uk.wikipedia", "categorylinks") shouldBe Host("ukwiki", "ukwiki")

  it should "go by the one list of the links tables" in:
    Host.LinksTables shouldBe Set(
      "linktarget",
      "externallinks",
      "pagelinks",
      "templatelinks",
      "categorylinks",
      "collation",
      "imagelinks",
      "globalimagelinks",
      "iwlinks",
      "existencelinks",
      "langlinks"
    )

  "an address" should "be the cluster's service on Toolforge" in:
    val access = Access.Toolforge(account)

    access.address(Host.links("commonswiki"), Cluster.Web) shouldBe
      Address("links.commonswiki.web.db.svc.wikimedia.cloud", 3306, "commonswiki_p")
    access.address(Host.main("ukwiki"), Cluster.Analytics) shouldBe
      Address("ukwiki.analytics.db.svc.wikimedia.cloud", 3306, "ukwiki_p")

  it should "be the host's local port through a tunnel" in:
    Access
      .Tunnel(Map("ukwiki" -> 3307), account)
      .address(Host.main("ukwiki"), Cluster.Analytics) shouldBe
      Address("127.0.0.1", 3307, "ukwiki_p")

  it should "name the -L option of a host the tunnel lacks" in:
    val access = Access.Tunnel(Map("ukwiki" -> 3307), account)
    val missing = the[ReplicaError.NoPort] thrownBy
      access.address(Host.main("commonswiki"), Cluster.Analytics)

    missing shouldBe ReplicaError.NoPort(
      "commonswiki",
      "-L {port}:commonswiki.analytics.db.svc.wikimedia.cloud:3306"
    )
    missing.getMessage should include(missing.option)

  it should "be the one server, with the caller's suffix" in:
    Access
      .Server("db.example.org", 3306, account, "", Tls.Off)
      .address(Host.links("commonswiki"), Cluster.Web) shouldBe
      Address("db.example.org", 3306, "commonswiki")
    Access
      .Server("db.example.org", 3310, account, "_copy", Tls.Verified)
      .address(Host.main("ukwiki"), Cluster.Analytics) shouldBe
      Address("db.example.org", 3310, "ukwiki_copy")

  it should "be refused when a part of it could change where it leads, without showing it" in:
    val signs = Vector("/", "?", "&", " ", "#", "@", ",", "(", "%", "\n")

    def refused(host: String, port: Int, suffix: String): Unit =
      val access = Access.Server(host, port, account, suffix, Tls.Off)
      val named = the[IllegalArgumentException] thrownBy
        access.address(Host.main("ukwiki"), Cluster.Analytics)
      named.getMessage should (not include "x7" and not include "70000"): Unit

    for sign <- signs do
      refused(s"x7${sign}example.org", 3306, "")
      refused("db.example.org", 3306, s"_x7$sign")
    refused("", 3306, "")
    refused("x7.example.org:3307", 3306, "")
    refused("db.example.org", 3306, ".x7")
    for port <- Vector(0, -1, 70000) do
      refused("db.example.org", port, "")
      an[IllegalArgumentException] should be thrownBy
        Access
          .Tunnel(Map("ukwiki" -> port), account)
          .address(Host.main("ukwiki"), Cluster.Analytics)

  it should "take a server by its name or its address" in:
    for host <- Vector("localhost", "db-1.example.org", "192.0.2.1", "[2001:db8::1]") do
      Access
        .Server(host, 3306, account, "", Tls.Off)
        .address(Host.main("ukwiki"), Cluster.Analytics)
        .server shouldBe s"$host:3306"
