package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HostSpec extends AnyFlatSpec with Matchers:

  private val account = DbAccount("s1", "p1")

  "a wiki's host" should "be named by the wiki's database" in:
    Host.main("commons.wikimedia") shouldBe Host("commonswiki", "commonswiki")
    Host.main("uk.wikipedia") shouldBe Host("ukwiki", "ukwiki")
    Host.main("ukwiki") shouldBe Host("ukwiki", "ukwiki")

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
