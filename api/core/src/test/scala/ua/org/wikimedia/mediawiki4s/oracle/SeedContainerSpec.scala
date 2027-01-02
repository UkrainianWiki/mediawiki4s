package ua.org.wikimedia.mediawiki4s.oracle

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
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
    ContainerWiki.requireExampleWiki(wiki)
    wiki.session.login(credentials)
    wiki

  private def query(reader: Wiki[Identity], params: (String, ParamValue)*): ujson.Value =
    reader.request(ApiRequest("query", params*)).body("query")

  private def strings(value: ujson.Value, key: String): Vector[String] =
    value.arr.toVector.flatMap(_.obj.get(key)).map(_.str)

  "Seeder" should "make every state of the catalogue under the run's prefix" taggedAs Container in {
    // The JVM's one seeding, shared with the other container specs of the oracle.
    val seeded = OracleContainer.shared.seeded
    // The account's own password: a bot password cannot carry `hideuser`, which reading the hidden
    // account's revision needs.
    val admin = loggedIn(ContainerWiki.account)
    val reader = ContainerWiki.wiki()

    seeded.run should fullyMatch regex "[0-9]+-[a-z0-9]{4}"
    seeded.prefix shouldBe s"Oracle ${seeded.run}/"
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
    // Only the entry whose part the seeding hid is in its state (the performer, the action or the
    // comment); every other entry of the pages where something is hidden (creations, the hidings'
    // own entries) is ordinary.
    val hiddenEntries = Vector(
      Catalogue.PerformerHidden -> Vector("userhidden"),
      Catalogue.ActionHidden -> Vector("actionhidden"),
      Catalogue.LogCommentHidden -> Vector("commenthidden"),
      Catalogue.LogSuppressed -> Vector("actionhidden", "commenthidden", "suppressed")
    )
    hiddenEntries.foreach { case (state, _) =>
      seeded.logs.values.count(_ == state) shouldBe 1
    }
    seeded.logs.values.filter(hiddenStates.contains) shouldBe empty
    val hiddenFlags = Vector("userhidden", "actionhidden", "commenthidden", "suppressed")
    (hiddenStates ++ hiddenEntries.map { case (state, _) => state }).foreach { state =>
      val entries = query(
        reader,
        "list" -> Multi(Seq("logevents")),
        "letitle" -> Single(only(state)),
        "leprop" -> Multi(Seq("ids", "user", "comment"))
      )("logevents").arr.toVector
      entries should not be empty
      entries.foreach { entry =>
        val flags = hiddenFlags.filter(entry.obj.contains)
        val expected = hiddenEntries
          .collectFirst { case (hiding, `flags`) => hiding }
          .getOrElse(Catalogue.OrdinaryPage)
        seeded.logs.get(entry("logid").num.toLong) shouldBe Some(expected)
      }
    }
    // A reader without `deletedhistory` gets no entry whose action is hidden when it asks by title,
    // so the hidden entries are read among the newest deletions, by id.
    val deletions = query(
      reader,
      "list" -> Multi(Seq("logevents")),
      "letype" -> Single("delete"),
      "leprop" -> Multi(Seq("ids", "user", "comment")),
      "lelimit" -> Single("max")
    )("logevents").arr.toVector.map(entry => entry("logid").num.toLong -> entry.obj).toMap
    hiddenEntries.foreach { case (state, flags) =>
      val id = seeded.logs.collect { case (logid, `state`) => logid }.toVector match
        case Vector(logid) => logid
        case other         => fail(s"not one entry of $state: $other")
      // The hidden parts, and no other.
      deletions.get(id).map(entry => hiddenFlags.filter(entry.contains)) shouldBe Some(flags)
    }

    // The anonymous reader's row of recentchanges for the entry whose action is hidden carries no
    // title and no logid: only its rcid, which the seeding recorded, tells its state.
    val actionHiddenChange =
      seeded.changes.collect { case (rcid, Catalogue.ActionHidden) => rcid }.toVector match
        case Vector(rcid) => rcid
        case other        => fail(s"not one change of ${Catalogue.ActionHidden}: $other")
    val changes = query(
      reader,
      "list" -> Multi(Seq("recentchanges")),
      "rctype" -> Multi(Seq("log")),
      "rcprop" -> Multi(Seq("ids", "title", "loginfo")),
      "rclimit" -> Single("max")
    )("recentchanges").arr.toVector
    val hiddenChange = changes.find(_("rcid").num.toLong == actionHiddenChange).map(_.obj)
    hiddenChange.flatMap(_.get("actionhidden")) shouldBe Some(ujson.True)
    hiddenChange.exists(row => row.contains("title") || row.contains("logid")) shouldBe false
    seeded.stateOf(ujson.Obj.from(hiddenChange.toVector.flatten)) shouldBe
      Some(Catalogue.ActionHidden)

    // The deleted pages whose earlier revision's text was hidden (or suppressed) before the
    // deletion: only that revision is in the state, and it keeps its bits in the archive.
    for (state, suppressed) <- Vector(
        Catalogue.DeletedTextHidden -> false,
        Catalogue.DeletedTextSuppressed -> true
      )
    do
      withClue(state) {
        val hiddenRevision =
          seeded.revisions.collect { case (id, `state`) => id }.toVector match
            case Vector(id) => id
            case other      => fail(s"not one revision of $state: $other")
        val archived = admin
          .request(
            ApiRequest(
              "query",
              "prop" -> Multi(Seq("deletedrevisions")),
              "titles" -> Multi(Seq(only(state))),
              "drvprop" -> Multi(Seq("ids", "content")),
              "drvslots" -> Multi(Seq("main"))
            )
          )
          .body("query")("pages")(0)("deletedrevisions")
          .arr
          .toVector
        archived should have size 2
        archived.map(revision => revision("revid").num.toLong) should contain(hiddenRevision)
        archived.foreach { revision =>
          val isHidden = revision("revid").num.toLong == hiddenRevision
          revision("slots")("main").obj.get("texthidden").contains(ujson.True) shouldBe isHidden
          revision.obj.get("suppressed").contains(ujson.True) shouldBe (isHidden && suppressed)
        }
      }

    // The deleted pages whose first revision is an IP address's edit, or has its user and comment
    // hidden (or suppressed): the archive keeps both.
    for (state, flags) <- Vector(
        Catalogue.DeletedIpEdit -> Vector("anon"),
        Catalogue.DeletedPartsHidden -> Vector("userhidden", "commenthidden"),
        Catalogue.DeletedPartsSuppressed -> Vector("userhidden", "commenthidden", "suppressed")
      )
    do
      withClue(state) {
        val first = seeded.revisions.collect { case (id, `state`) => id }.toVector match
          case Vector(id) => id
          case other      => fail(s"not one revision of $state: $other")
        val archived = admin
          .request(
            ApiRequest(
              "query",
              "prop" -> Multi(Seq("deletedrevisions")),
              "titles" -> Multi(Seq(only(state))),
              "drvprop" -> Multi(Seq("ids", "user", "comment"))
            )
          )
          .body("query")("pages")(0)("deletedrevisions")
          .arr
          .toVector
          .map(_.obj)
        archived should have size 2
        archived
          .find(_("revid").num.toLong == first)
          .map(row => flags.filter(row.contains)) shouldBe
          Some(flags)
      }

    // The files whose old version has its file, uploader and comment hidden (or suppressed) by
    // revision deletion: every reader still gets its timestamp and the flags; the anonymous reader
    // nothing of the hidden parts, and no reader the file's address or hash (getInfo returns early
    // for a hidden file). Their log entries are ordinary.
    val oldVersionStates = Set(Catalogue.OldVersionHidden, Catalogue.OldVersionSuppressed)
    seeded.logs.values.filter(oldVersionStates) shouldBe empty
    val hiddenVersionFlags = Vector("filehidden", "userhidden", "commenthidden")
    def versions(
        wiki: Wiki[Identity],
        state: StateId
    ): Vector[collection.Map[String, ujson.Value]] =
      wiki
        .request(
          ApiRequest(
            "query",
            "prop" -> Multi(Seq("imageinfo")),
            "titles" -> Multi(Seq(only(state))),
            "iiprop" -> Multi(Seq("timestamp", "user", "comment", "url", "sha1")),
            "iilimit" -> Single("max")
          )
        )
        .body("query")("pages")(0)("imageinfo")
        .arr
        .toVector
        .map(_.obj)
    for (state, suppressed) <- Vector(
        Catalogue.OldVersionHidden -> false,
        Catalogue.OldVersionSuppressed -> true
      )
    do
      withClue(state) {
        versions(reader, state) match
          case Vector(current, old) =>
            hiddenVersionFlags.map(old.get) shouldBe hiddenVersionFlags.map(_ => Some(ujson.True))
            old.contains("timestamp") shouldBe true
            Vector("user", "comment", "url", "sha1").filter(old.contains) shouldBe empty
            old.get("suppressed").contains(ujson.True) shouldBe suppressed
            Vector("user", "url", "sha1").filterNot(current.contains) shouldBe empty
            (hiddenVersionFlags :+ "suppressed").filter(current.contains) shouldBe empty
          case other => fail(s"not two versions: $other")
        versions(admin, state) match
          case Vector(_, old) =>
            Vector("url", "sha1").filter(old.contains) shouldBe empty
            Vector("user", "comment").filterNot(old.contains) shouldBe empty
          case other => fail(s"not two versions: $other")
      }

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
    val toOrdinary = query(
      reader,
      "prop" -> Multi(Seq("redirects")),
      "rdprop" -> Multi(Seq("title", "fragment")),
      "titles" -> Multi(Seq(only(Catalogue.OrdinaryPage)))
    )("pages")(0)("redirects")
    strings(toOrdinary, "title").toSet shouldBe
      Set(only(Catalogue.Redirect), only(Catalogue.SectionRedirect))
    strings(toOrdinary, "fragment") shouldBe Vector(Catalogue.SectionFragment)
    val toElsewhere = query(
      reader,
      "list" -> Multi(Seq("allredirects")),
      "arprop" -> Multi(Seq("ids", "title", "interwiki")),
      "arprefix" -> Single(seeded.prefix + Catalogue.InterwikiTarget)
    )("allredirects")
    strings(toElsewhere, "title") shouldBe Vector(seeded.prefix + Catalogue.InterwikiTarget)
    strings(toElsewhere, "interwiki") shouldBe Vector(Seeder.InterwikiPrefix)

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

    // Each run edits once as each blocked account between unblocking and blocking it again, so the
    // lists read back to the seeding's start hold a row of both: one revision of this run each, by
    // the account, which the admin sees (the hidden account's name is hidden from others).
    for (state, name) <- Vector(Catalogue.Blocked -> blocked, Catalogue.HiddenUser -> hidden) do
      withClue(state) {
        val ids = seeded.revisions.collect { case (id, `state`) => id }.toVector
        ids should have size 1
        val revision = admin
          .request(
            ApiRequest(
              "query",
              "prop" -> Multi(Seq("revisions")),
              "revids" -> Multi(ids.map(_.toString)),
              "rvprop" -> Multi(Seq("ids", "timestamp", "user"))
            )
          )
          .body("query")("pages")(0)("revisions")(0)
        revision("user").str shouldBe name
        Instant.parse(revision("timestamp").str).isBefore(seeded.since) shouldBe false
      }
  }

  /** What the lists give as the end of a block or a protection without one. */
  private val NoEnd = "infinity"

  /** The rows of a list, by what `key` holds. */
  private def rowsBy(
      wiki: Wiki[Identity],
      list: String,
      key: String,
      params: (String, ParamValue)*
  ): Map[String, collection.Map[String, ujson.Value]] =
    query(wiki, (("list" -> Single(list)) +: params)*)(list).arr
      .map(row => row(key).str -> row.obj)
      .toMap

  private def only(seeded: Seeded, state: StateId): String = seeded.targets(state) match
    case Vector(target) => target
    case other          => fail(s"not one target of $state: $other")

  it should "block an account from a page and a namespace, and a range, until a date" taggedAs
    Container in {
      val seeded = OracleContainer.shared.seeded
      val blocks = rowsBy(
        ContainerWiki.wiki(),
        "blocks",
        "user",
        "bkprop" -> Single("user|expiry|flags|range|restrictions"),
        "bklimit" -> Single("max")
      )
      val partial = blocks(only(seeded, Catalogue.PartialBlock))
      partial("partial") shouldBe ujson.True
      partial("expiry").str should not be NoEnd
      strings(partial("restrictions")("pages"), "title") shouldBe
        Vector(only(seeded, Catalogue.OrdinaryPage))
      partial("restrictions")("namespaces").arr.map(_.num.toInt).toVector shouldBe Vector(1)
      val range = blocks(only(seeded, Catalogue.RangeBlock))
      Vector("rangestart", "rangeend").map(range(_).str) shouldBe
        Vector("198.51.100.0", "198.51.100.255")
      range("partial") shouldBe ujson.False
      range("expiry").str should not be NoEnd
      blocks(only(seeded, Catalogue.EndlessBlock))("expiry").str shouldBe NoEnd
    }

  it should "watch a page, one until a date and one changed since" taggedAs Container in {
    val seeded = OracleContainer.shared.seeded
    val watched = rowsBy(
      loggedIn(ContainerWiki.patroller),
      "watchlist",
      "title",
      "wlprop" -> Single("title|expiry|notificationtimestamp"),
      "wllimit" -> Single("max")
    )
    def expires(state: StateId): Boolean =
      watched(only(seeded, state))("expiry") != ujson.False
    def marked(state: StateId): Boolean =
      watched(only(seeded, state))("notificationtimestamp").str.nonEmpty
    val states = Vector(Catalogue.Watched, Catalogue.WatchedUntil, Catalogue.WatchedChanged)
    states.map(expires) shouldBe Vector(false, true, false)
    states.map(marked) shouldBe Vector(false, false, true)
  }

  it should "protect two titles against creation, one until a date" taggedAs Container in {
    val seeded = OracleContainer.shared.seeded
    val titles = rowsBy(
      ContainerWiki.wiki(),
      "protectedtitles",
      "title",
      "ptprop" -> Single("level|expiry"),
      "ptlimit" -> Single("max")
    )
    val endless = titles(only(seeded, Catalogue.TitleProtected))
    val until = titles(only(seeded, Catalogue.TitleProtectedUntil))
    Vector(endless, until).map(_("level").str) shouldBe Vector("sysop", "sysop")
    endless("expiry").str shouldBe NoEnd
    until("expiry").str should not be NoEnd
  }

  it should "delete a file, and one whose old version has its parts hidden" taggedAs Container in {
    val seeded = OracleContainer.shared.seeded
    val versions = query(
      loggedIn(ContainerWiki.account),
      "list" -> Single("filearchive"),
      "faprefix" -> Single(Seeder.fileNamePrefix(seeded.prefix)),
      "faprop" -> Single("user|description"),
      "falimit" -> Single("max")
    )("filearchive").arr.toVector.map(_.obj).groupBy(_("title").str)
    val flags = Vector("filehidden", "userhidden", "commenthidden")
    def hidden(state: StateId): Vector[Vector[String]] =
      versions(only(seeded, state)).map(row => flags.filter(row.contains))
    hidden(Catalogue.DeletedFile) shouldBe Vector(Vector.empty)
    hidden(Catalogue.DeletedFilePartsHidden) should contain theSameElementsAs
      Vector(Vector.empty, flags)
    hidden(Catalogue.DeletedFilePartsSuppressed) should contain theSameElementsAs
      Vector(Vector.empty, flags)
    versions(only(seeded, Catalogue.DeletedFilePartsSuppressed)).count(
      _.contains("suppressed")
    ) shouldBe 1
  }

  it should "suppress a watched change's user and comment for the watcher" taggedAs Container in {
    val seeded = OracleContainer.shared.seeded
    val row = rowsBy(
      loggedIn(ContainerWiki.patroller),
      "watchlist",
      "title",
      "wlprop" -> Single("title|user|comment"),
      "wllimit" -> Single("max")
    )(only(seeded, Catalogue.WatchedSuppressed))
    Vector("userhidden", "commenthidden", "suppressed").filterNot(row.contains) shouldBe empty
    Vector("user", "comment").filter(row.contains) shouldBe empty
  }
