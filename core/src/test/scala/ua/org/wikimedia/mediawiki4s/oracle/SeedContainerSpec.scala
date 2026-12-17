package ua.org.wikimedia.mediawiki4s.oracle

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.DefaultSyncBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.{Container, ContainerWiki, Wiki}

/** The seeding of the response oracle against the disposable wiki, read back by an anonymous reader
  * with raw requests.
  */
class SeedContainerSpec extends AnyFlatSpec with Matchers:

  private def loggedIn(credentials: Credentials): Wiki[Identity] =
    val wiki = ContainerWiki.wiki()
    wiki.session.login(credentials)
    wiki

  private def query(reader: Wiki[Identity], params: (String, ParamValue)*): ujson.Value =
    reader.request(ApiRequest("query", params*)).body("query")

  private def strings(value: ujson.Value, key: String): Vector[String] =
    value.arr.toVector.flatMap(_.obj.get(key)).map(_.str)

  "Seeder" should "make every state of the catalogue under the run's prefix" taggedAs Container in {
    val admin = ContainerWiki.wiki()
    ContainerWiki.requireExampleWiki(admin)
    // The account's own password: a bot password cannot carry `hideuser`, which `hidename` needs.
    admin.session.login(ContainerWiki.account)
    val anonymous =
      Wiki(ContainerWiki.config.copy(anonymousWrites = true), DefaultSyncBackend())
    val seeder = Seeder(
      admin,
      anonymous,
      loggedIn(ContainerWiki.oracle),
      loggedIn(ContainerWiki.oracleBlocked),
      loggedIn(ContainerWiki.oracleHidden)
    )
    val run = Instant.now.getEpochSecond.toString
    val seeded = seeder.seed(run)
    val reader = ContainerWiki.wiki()

    seeded.run shouldBe run
    seeded.prefix shouldBe s"Oracle $run/"
    seeded.titles.keys.filterNot(Seeder.namesRun(seeded.prefix, _)) shouldBe empty
    Catalogue.all.filterNot(seeded.targets.contains) shouldBe empty

    def only(state: StateId): String = seeded.targets(state) match
      case Vector(title) => title
      case other         => fail(s"not one target of $state: $other")

    // Only the hidden revision is in its page's state; the current one, which cannot be hidden, is
    // an ordinary visible revision.
    val hiddenStates =
      Vector(
        Catalogue.UserHidden,
        Catalogue.CommentHidden,
        Catalogue.TextHidden,
        Catalogue.Suppressed
      )
    hiddenStates.foreach { state =>
      val revisions = query(
        reader,
        "prop" -> Multi(Seq("revisions")),
        "titles" -> Multi(Seq(only(state))),
        "rvprop" -> Multi(Seq("ids"))
      )("pages")(0)("revisions")
      val current = revisions(0)("revid").num.toLong
      seeded.revisions.get(current) shouldBe Some(Catalogue.OrdinaryPage)
      seeded.revisions.collect { case (id, `state`) => id }.toVector should have size 1
    }
    // Only the entry whose performer the seeding hid is in PerformerHidden; every other entry of
    // the five pages where something is hidden (creations, the hidings' own entries) is ordinary.
    seeded.logs.values.count(_ == Catalogue.PerformerHidden) shouldBe 1
    seeded.logs.values.filter(hiddenStates.contains) shouldBe empty
    (hiddenStates :+ Catalogue.PerformerHidden).foreach { state =>
      val entries = query(
        reader,
        "list" -> Multi(Seq("logevents")),
        "letitle" -> Single(only(state)),
        "leprop" -> Multi(Seq("ids", "user"))
      )("logevents").arr.toVector
      entries should not be empty
      entries.foreach { entry =>
        val expected =
          if entry.obj.contains("userhidden") then Catalogue.PerformerHidden
          else Catalogue.OrdinaryPage
        seeded.logs.get(entry("logid").num.toLong) shouldBe Some(expected)
      }
    }
    val performerHidden = query(
      reader,
      "list" -> Multi(Seq("logevents")),
      "letitle" -> Single(only(Catalogue.PerformerHidden)),
      "leprop" -> Multi(Seq("ids", "user"))
    )("logevents").arr.count(_.obj.contains("userhidden"))
    performerHidden shouldBe 1

    val hiddenUser =
      seeded.revisions.collect { case (id, Catalogue.UserHidden) => id }.toVector match
        case Vector(id) => id
        case other      => fail(s"not one user-hidden revision: $other")
    val revision =
      query(reader, "prop" -> Multi(Seq("revisions")), "revids" -> Single(hiddenUser.toString))(
        "pages"
      )(0)("revisions")(0).obj
    revision.get("userhidden") shouldBe Some(ujson.True)
    revision.contains("user") shouldBe false

    val redirects =
      query(reader, "titles" -> Multi(Seq(only(Catalogue.Redirect))), "redirects" -> Flag)(
        "redirects"
      )
    strings(redirects, "to") shouldBe Vector(only(Catalogue.OrdinaryPage))

    val linking = query(
      reader,
      "prop" -> Multi(Seq("langlinks")),
      "titles" -> Multi(Seq(only(Catalogue.Linking)))
    )("pages")(0)("langlinks")
    strings(linking, "lang") should contain("de")

    val missing = only(Catalogue.Missing)
    val invalid = only(Catalogue.Invalid)
    val interwiki = only(Catalogue.Interwiki)
    val titles = query(reader, "titles" -> Multi(Seq(missing, invalid, interwiki)))
    val pages = titles("pages").arr.map(page => page("title").str -> page.obj).toMap
    pages(missing).get("missing") shouldBe Some(ujson.True)
    pages(invalid).get("invalid") shouldBe Some(ujson.True)
    strings(titles("interwiki"), "title") shouldBe Vector(interwiki)

    val blocked = only(Catalogue.Blocked)
    val hidden = only(Catalogue.HiddenUser)
    val users = query(
      reader,
      "list" -> Multi(Seq("users")),
      "ususers" -> Multi(Seq(blocked, hidden)),
      "usprop" -> Multi(Seq("blockinfo"))
    )("users").arr.map(user => user("name").str -> user.obj).toMap
    users(blocked).contains("blockid") shouldBe true
    users(hidden).get("missing") shouldBe Some(ujson.True)
  }
