package ua.org.wikimedia.mediawiki4s.oracle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.modules.Info
import ua.org.wikimedia.mediawiki4s.query.Gate

class CompareSpec extends AnyFlatSpec with Matchers:

  private val m = "query+revisions"
  private val Values = Set("ids", "user", "timestamp", "comment")
  private val UserHidden = StateId("user hidden")

  private def path(text: String) = KeyPath.parse(text)

  private val Rows = path("query.pages[].revisions[]")
  private val Containers = Vector(
    path("query"),
    path("query.pages"),
    path("query.pages[]"),
    path("query.pages[].revisions"),
    Rows
  )
  private val userPath = Rows / "user"
  private val commentPath = Rows / "comment"
  private val revidPath = Rows / "revid"
  private val parentPath = Rows / "parentid"
  private val timestampPath = Rows / "timestamp"

  private def unit(label: String, gate: Option[Gate]) =
    ClaimUnit(m, label, gate, ApiRequest("query"), _ => ())

  /** A probe whose reads are the containers and `keys`. */
  private def probe(
      label: String,
      keys: Set[KeyPath],
      gate: Option[Gate] = None,
      requires: Set[KeyPath] = Set.empty,
      absentAsNone: Set[KeyPath] = Set.empty,
      zeroOrEmptyAsNone: Set[KeyPath] = Set.empty,
      failures: Vector[String] = Vector.empty,
      samples: Int = 1,
      lookups: Set[KeyPath] = Set.empty
  ) = ProbeResult(
    unit(label, gate),
    Containers.toSet ++ keys,
    requires,
    absentAsNone,
    zeroOrEmptyAsNone,
    failures,
    samples,
    lookups
  )

  private def facts(
      at: KeyPath,
      presentWith: Set[String],
      absentIn: Set[(StateId, Reader)] = Set.empty,
      fromExamplesOnly: Boolean = false,
      zeroOrEmptySeen: Boolean = false,
      types: Set[JsonType] = Set(JsonType.Text),
      singleValued: Boolean = true,
      absentInNotFound: Set[(StateId, Reader)] = Set.empty
  ) = KeyFacts(
    at,
    types,
    presentWith,
    absentIn ++ absentInNotFound,
    absentIn,
    fromExamplesOnly,
    zeroOrEmptySeen,
    singleValued
  )

  /** The JSON types of the containers: objects, and arrays of objects. */
  private def containerTypes(at: KeyPath): Set[JsonType] =
    if at.segments.lastOption.contains(KeyPath.Elements) || at.segments.size == 1 then
      Set(JsonType.Object)
    else Set(JsonType.List)

  private val PageRowDepth = path("query.pages[]").segments.size

  /** Facts of the containers (sent with every value) and of `keys`; own: everything under rows. */
  private def observed(keys: KeyFacts*) =
    val all = Containers.map(at => facts(at, Values, types = containerTypes(at))) ++ keys
    Observed(
      m,
      all.map(f => f.path -> f).toMap,
      all.map(_.path).filter(p => p.segments.size > PageRowDepth).toSet
    )

  "Compare" should "fail a plain field one reader lacks" in {
    val seen = observed(facts(userPath, Set("user"), Set(UserHidden -> Reader.Anonymous)))
    val probes = Seq(
      probe("user", Set(userPath), Some(Gate.anyOf("user")), requires = Set(userPath))
    )
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.PlainOmitted(m, "user", userPath, UserHidden, Reader.Anonymous))
  }

  it should "fail a plain field of a pages unit only where a found page lacked it" in {
    // A missing page is read with decodeSlice, never with decode: its lacking a key the found
    // page's row requires is no omission.
    val Missing = StateId("missing")
    val touched = path("query.pages[].touched")
    val pages = ClaimUnit(
      "query+info",
      "touched",
      Some(Gate.Always),
      ApiRequest("query"),
      Claims.pages(Info(Info.default))
    )
    def verdict(absences: KeyFacts) =
      val seen = Observed(
        "query+info",
        Map(touched -> absences),
        Set(touched)
      )
      val result = ProbeResult(
        pages,
        Set(touched),
        Set(touched),
        Set.empty,
        Set.empty,
        Vector.empty,
        1,
        Set.empty
      )
      Compare(seen, Seq(result), Nil).failing.collect { case f: Finding.PlainOmitted => f }
    verdict(
      facts(touched, Set(""), absentInNotFound = Set(Missing -> Reader.Anonymous))
    ) shouldBe empty
    verdict(
      facts(
        touched,
        Set(""),
        absentIn = Set(UserHidden -> Reader.Sysop),
        absentInNotFound = Set(Missing -> Reader.Anonymous)
      )
    ) shouldBe Vector(
      Finding.PlainOmitted("query+info", "touched", touched, UserHidden, Reader.Sysop)
    )
  }

  it should "count every row's absence for a unit not over pages" in {
    val Missing = StateId("missing")
    val seen = observed(
      facts(userPath, Set("user"), absentInNotFound = Set(Missing -> Reader.Anonymous))
    )
    val probes = Seq(
      probe("user", Set(userPath), Some(Gate.anyOf("user")), requires = Set(userPath))
    )
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.PlainOmitted(m, "user", userPath, Missing, Reader.Anonymous))
  }

  it should "never accept a plain field one reader lacks" in {
    Finding
      .PlainOmitted(m, "user", userPath, UserHidden, Reader.Anonymous)
      .acceptable shouldBe false
  }

  it should "accept an Option never seen absent only through the table" in {
    val seen = observed(facts(commentPath, Set("comment")))
    val probes = Seq(
      probe(
        "comment",
        Set(commentPath),
        Some(Gate.anyOf("comment")),
        absentAsNone = Set(commentPath)
      )
    )
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.OptionNeverAbsent(m, "comment", commentPath))
    val entry = Accepted.OmissionNotSeeded(
      m,
      "comment",
      commentPath.show,
      "a state",
      "ApiQueryRevisionsBase::extractRevisionInfo"
    )
    Compare(seen, probes, Seq(entry)).failing shouldBe empty
    Compare(seen, probes, Seq(entry)).accepted.map(_.entry) shouldBe Vector(entry)
  }

  it should "accept an Option never seen absent whose none is a value, as NoneByValue" in {
    val seen = observed(facts(commentPath, Set("comment")))
    val probes = Seq(
      probe(
        "comment",
        Set(commentPath),
        Some(Gate.anyOf("comment")),
        absentAsNone = Set(commentPath)
      )
    )
    val entry =
      Accepted.NoneByValue(
        m,
        "comment",
        commentPath.show,
        "ApiQueryRevisionsBase::extractRevisionInfo"
      )
    val verdict = Compare(seen, probes, Seq(entry))
    verdict.failing shouldBe empty
    verdict.accepted shouldBe
      Vector(Acceptance(Finding.OptionNeverAbsent(m, "comment", commentPath), entry))
    Compare.stale(Seq(entry), verdict.accepted.map(_.entry), Seq(seen), probes) shouldBe empty
  }

  it should "accept a flag never seen absent as NoneByValue" in {
    val minor = Rows / "minor"
    val seen = observed(facts(minor, Set("flags")))
    val probes =
      Seq(probe("minor", Set(minor), Some(Gate.anyOf("flags")), absentAsNone = Set(minor)))
    val entry = Accepted.NoneByValue(m, "minor", minor.show, "ApiQueryRevisionsBase")
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.OptionNeverAbsent(m, "minor", minor))
    Compare(seen, probes, Seq(entry)).failing shouldBe empty
  }

  it should "accept a collection never seen absent whose none is empty as NoneByValue" in {
    // userinfo's groups: always sent, `[]` for none, a missing key read as empty too.
    val groups = Rows / "groups"
    val seen = observed(
      facts(groups, Set("groups"), types = Set(JsonType.List)),
      facts(groups.elements, Set("groups"))
    )
    val probes = Seq(
      probe(
        "groups",
        Set(groups, groups.elements),
        Some(Gate.anyOf("groups")),
        absentAsNone = Set(groups)
      )
    )
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.OptionNeverAbsent(m, "groups", groups))
    val entry =
      Accepted.NoneByValue(m, "groups", groups.show, "ApiQueryUserInfo::getCurrentUserInfo")
    Compare(seen, probes, Seq(entry)).failing shouldBe empty
  }

  it should "accept nothing but an Option never seen absent with NoneByValue" in {
    val probes = Seq(probe("sha1", Set.empty, Some(Gate.anyOf("sha1"))))
    val entry = Accepted.NoneByValue(m, "sha1", Rows.show, "ApiQueryRevisionsBase")
    val verdict = Compare(observed(), probes, Seq(entry))
    verdict.failing shouldBe Vector(Finding.NeverSent(m, "sha1", Rows))
    verdict.accepted shouldBe empty
    Compare.stale(Seq(entry), verdict.accepted.map(_.entry), Seq(observed()), probes) shouldBe
      Vector(Finding.Stale(entry))
  }

  it should "accept an Option never seen absent that the binding reads leniently, as Lenient" in {
    // userinfo's ratelimits: always sent with hits and seconds; session.UserInfo drops a limit
    // without them by the owner's choice.
    val hits = Rows / "hits"
    val seen = observed(facts(hits, Set("ratelimits")))
    val probes =
      Seq(probe("ratelimits", Set(hits), Some(Gate.anyOf("ratelimits")), absentAsNone = Set(hits)))
    val entry = Accepted.Lenient(m, "ratelimits", hits.show, "session.UserInfo drops it")
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.OptionNeverAbsent(m, "ratelimits", hits))
    val verdict = Compare(seen, probes, Seq(entry))
    verdict.failing shouldBe empty
    verdict.accepted shouldBe
      Vector(Acceptance(Finding.OptionNeverAbsent(m, "ratelimits", hits), entry))
    Compare.stale(Seq(entry), verdict.accepted.map(_.entry), Seq(seen), probes) shouldBe empty
  }

  it should "accept nothing but an Option never seen absent with Lenient" in {
    val probes = Seq(probe("sha1", Set.empty, Some(Gate.anyOf("sha1"))))
    val entry = Accepted.Lenient(m, "sha1", Rows.show, "a choice")
    val verdict = Compare(observed(), probes, Seq(entry))
    verdict.failing shouldBe Vector(Finding.NeverSent(m, "sha1", Rows))
    verdict.accepted shouldBe empty
    Compare.stale(Seq(entry), verdict.accepted.map(_.entry), Seq(observed()), probes) shouldBe
      Vector(Finding.Stale(entry))
  }

  it should "pass an Option seen absent" in {
    val seen = observed(facts(commentPath, Set("comment"), Set(UserHidden -> Reader.Anonymous)))
    val probes = Seq(
      probe(
        "comment",
        Set(commentPath),
        Some(Gate.anyOf("comment")),
        absentAsNone = Set(commentPath)
      )
    )
    Compare(seen, probes, Nil).failing shouldBe empty
  }

  it should "pass a zero read as none once a zero was seen, but not an absence read as none" in {
    val probes = Seq(
      probe("ids", Set(parentPath), Some(Gate.anyOf("ids")), zeroOrEmptyAsNone = Set(parentPath))
    )
    Compare(
      observed(facts(parentPath, Set("ids"), zeroOrEmptySeen = true)),
      probes,
      Nil
    ).failing shouldBe empty
    Compare(observed(facts(parentPath, Set("ids"))), probes, Nil).failing shouldBe
      Vector(Finding.OptionNeverAbsent(m, "ids", parentPath))
    val absentAsNone = Seq(
      probe("ids", Set(parentPath), Some(Gate.anyOf("ids")), absentAsNone = Set(parentPath))
    )
    Compare(
      observed(facts(parentPath, Set("ids"), zeroOrEmptySeen = true)),
      absentAsNone,
      Nil
    ).failing shouldBe Vector(Finding.OptionNeverAbsent(m, "ids", parentPath))
  }

  it should "never accept a gate mismatch" in {
    val seen = observed(facts(revidPath, Set("timestamp")))
    val probes =
      Seq(probe("revid", Set(revidPath), Some(Gate.anyOf("ids")), requires = Set(revidPath)))
    val mismatch = Finding.GateMismatch(m, "revid", revidPath, Set("ids"), Set("timestamp"))
    val entry = Accepted.PresenceNotSeeded(m, "revid", revidPath.show, "a state")
    Compare(seen, probes, Seq(entry)).failing should contain(mismatch)
    mismatch.acceptable shouldBe false
  }

  it should "pass a key several values bring, gated on a part of them" in {
    val sitelinks = Rows / "sitelinks"
    val seen = observed(facts(sitelinks, Set("sitelinks", "sitelinks/urls")))
    val probes = Seq(probe("sitelinks", Set(sitelinks), Some(Gate.anyOf("sitelinks"))))
    Compare(seen, probes, Nil).failing shouldBe empty
  }

  it should "find a gate mismatch when a value of the gate does not bring the key" in {
    val flags = Rows / "minor"
    val seen = observed(facts(flags, Set("ids")))
    val probes = Seq(probe("minor", Set(flags), Some(Gate.anyOf("ids", "flags"))))
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.GateMismatch(m, "minor", flags, Set("ids", "flags"), Set("ids")))
  }

  it should "pass a key that every value of its gate brings, and a fixed row's" in {
    val alternatives = Seq(probe("revid", Set(revidPath), Some(Gate.anyOf("ids", "timestamp"))))
    Compare(
      observed(facts(revidPath, Set("ids", "timestamp"))),
      alternatives,
      Nil
    ).failing shouldBe empty
    val fixed = Seq(probe("revid", Set(revidPath), Some(Gate.anyOf("ids"))))
    Compare(observed(facts(revidPath, Set(""))), fixed, Nil).failing shouldBe empty
  }

  it should "note a gate checked on the fallback values, and none checked on single values" in {
    val probes = Seq(probe("revid", Set(revidPath), Some(Gate.anyOf("ids"))))
    val fallback = observed(facts(revidPath, Set("ids", "user"), singleValued = false))
    val verdict = Compare(fallback, probes, Nil)
    verdict.failing shouldBe empty
    verdict.notes shouldBe
      Vector(Note.GateWithoutSingleValue(m, "revid", revidPath, Set("ids", "user")))
    Compare(observed(facts(revidPath, Set("ids"))), probes, Nil).notes shouldBe empty
  }

  it should "find a gate mismatch for a field sent always whose key comes only with some values" in {
    val seen = observed(facts(timestampPath, Set("timestamp")))
    val probes = Seq(probe("timestamp", Set(timestampPath), Some(Gate.Always)))
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.GateMismatch(m, "timestamp", timestampPath, Set.empty, Set("timestamp")))
    Compare(observed(facts(timestampPath, Values)), probes, Nil).failing shouldBe empty
  }

  it should "check no gate of a fixed row, nor of a container" in {
    val seen = observed(facts(revidPath, Set("timestamp")))
    Compare(seen, Seq(probe(Claims.Row, Set(revidPath))), Nil).failing shouldBe empty
    val containerOnly = Observed(
      m,
      seen.keys.updated(Rows, facts(Rows, Set("timestamp"))),
      seen.own
    )
    val probes = Seq(probe("revid", Set(revidPath), Some(Gate.anyOf("timestamp"))))
    Compare(containerOnly, probes, Nil).failing shouldBe empty
  }

  it should "fail a key the decoder looked up that no answer held, and only that one" in {
    val misspelt = Rows / "revidd"
    val seen = observed(facts(revidPath, Set("ids")))
    val probes = Seq(
      probe("revid", Set(revidPath), lookups = Set(path("query"), revidPath, misspelt))
    )
    Compare(seen, probes, Nil).failing shouldBe Vector(Finding.NeverSent(m, "revid", misspelt))
  }

  it should "name the missed lookup, not the rows, of a field whose key never came" in {
    val temp = Rows / "temp"
    val seen = observed()
    val probes = Seq(probe("temp", Set.empty, lookups = Set(temp)))
    Compare(seen, probes, Nil).failing shouldBe Vector(Finding.NeverSent(m, "temp", temp))
    Compare(seen, Seq(probe("temp", Set.empty)), Nil).failing shouldBe
      Vector(Finding.NeverSent(m, "temp", Rows))
  }

  it should "fail a decode failure" in {
    val seen = observed(facts(revidPath, Set("ids")))
    val probes = Seq(probe("revid", Set(revidPath), failures = Vector("sample 0: boom")))
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.DecodeFailed(m, "revid", "sample 0: boom"))
    Finding.DecodeFailed(m, "revid", "sample 0: boom").acceptable shouldBe false
  }

  it should "fail a unit without samples" in {
    val probes = Seq(
      ProbeResult(
        unit("user", Some(Gate.anyOf("user"))),
        Set.empty,
        Set.empty,
        Set.empty,
        Set.empty,
        Vector.empty,
        0,
        Set.empty
      )
    )
    Compare(Observed(m, Map.empty, Set.empty), probes, Nil).failing shouldBe
      Vector(Finding.NoSample(m, "user"))
    Finding.NoSample(m, "user").acceptable shouldBe false
  }

  private val groups = Rows / "groups"

  private def groupsObserved(presentWith: Set[String]) = observed(
    facts(groups, presentWith, types = Set(JsonType.List)),
    facts(groups.elements, presentWith)
  )

  it should "take an array of scalars read element by element as the field's key" in {
    val probes = Seq(probe("groups", Set(groups, groups.elements), Some(Gate.anyOf("groups"))))
    Compare(groupsObserved(Set("groups")), probes, Nil).failing shouldBe empty
    Compare(groupsObserved(Set("rights")), probes, Nil).failing shouldBe
      Vector(Finding.GateMismatch(m, "groups", groups, Set("groups"), Set("rights")))
  }

  it should "find a field whose only read leaf is an array of objects never sent" in {
    val slots = Rows / "slots"
    val seen = observed(
      facts(slots, Set("content"), types = Set(JsonType.List)),
      facts(slots.elements, Set("content"), types = Set(JsonType.Object))
    )
    val probes = Seq(probe("content", Set(slots, slots.elements), Some(Gate.anyOf("content"))))
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.NeverSent(m, "content", slots.elements))
  }

  it should "find no read key no answer held: the probe alters only the keys answers hold" in {
    // A read path outside the observed keys cannot arise (the probe's region is the observed
    // keys); a key looked up and never held is found through the lookups instead.
    val probes = Seq(probe("sha1", Set(Rows / "sha1"), Some(Gate.anyOf("sha1"))))
    Compare(observed(), probes, Nil).failing shouldBe empty
  }

  it should "find a field whose key no sample held, acceptable through the table" in {
    val probes = Seq(probe("sha1", Set.empty, Some(Gate.anyOf("sha1"))))
    Compare(observed(), probes, Nil).failing shouldBe Vector(Finding.NeverSent(m, "sha1", Rows))
    val entry = Accepted.PresenceNotSeeded(m, "sha1", Rows.show, "a state")
    val verdict = Compare(observed(), probes, Seq(entry))
    verdict.failing shouldBe empty
    verdict.accepted shouldBe Vector(Acceptance(Finding.NeverSent(m, "sha1", Rows), entry))
  }

  it should "count an example only as presence" in {
    val seen = observed(facts(userPath, Set("user"), fromExamplesOnly = true))
    val probes = Seq(
      probe("user", Set(userPath), Some(Gate.anyOf("user")), requires = Set(userPath))
    )
    seen.own should contain(userPath)
    Compare(seen, probes, Nil).failing shouldBe empty
  }

  it should "give units of one label under different gates the label's findings, accepted by one entry" in {
    val sitelinks = Rows / "sitelinks"
    val probes = Seq(
      probe(
        "sitelinks",
        Set(sitelinks),
        Some(Gate.anyOf("sitelinks")),
        absentAsNone = Set(sitelinks)
      ),
      probe(
        "sitelinks",
        Set(sitelinks),
        Some(Gate.anyOf("sitelinks", "sitelinks/urls")),
        absentAsNone = Set(sitelinks)
      )
    )
    val seen = observed(facts(sitelinks, Set("sitelinks", "sitelinks/urls")))
    Compare(seen, probes, Nil).failing shouldBe
      Vector(Finding.OptionNeverAbsent(m, "sitelinks", sitelinks))
    val entry = Accepted.OmissionNotSeeded(m, "sitelinks", sitelinks.show, "a state", "a reason")
    Compare(seen, probes, Seq(entry)).failing shouldBe empty
  }

  private val s = "meta+siteinfo"
  private val Aliases = path("query.namespacealiases")
  private val Sitename = path("query.general.sitename")

  private def valuesOf(at: KeyPath): Set[String] =
    if Aliases.isPrefixOf(at) then Set("namespacealiases")
    else if at == path("query") then Set("general", "namespacealiases")
    else Set("general")

  private def siteinfo(own: KeyPath*) =
    val paths = Vector(path("query"), path("query.general"), Sitename) ++ own
    Observed(
      s,
      paths.map(p => p -> facts(p, valuesOf(p))).toMap,
      own.toSet + path("query.general") + Sitename
    )

  private val sitenameProbe = ProbeResult(
    ClaimUnit(s, "sitename", Some(Gate.anyOf("general")), ApiRequest("query"), _ => ()),
    Set(path("query"), path("query.general"), Sitename),
    Set(Sitename),
    Set.empty,
    Set.empty,
    Vector.empty,
    1,
    Set.empty
  )

  private val aliasesObserved =
    siteinfo(Aliases, Aliases.elements, Aliases.elements / "id", Aliases.elements / "alias")

  it should "report only the topmost unread own key" in {
    Compare(aliasesObserved, Seq(sitenameProbe), Nil).failing shouldBe
      Vector(Finding.Unread(s, Aliases))
  }

  it should "not report an unread key seen only in examples" in {
    val seen = Observed(
      s,
      aliasesObserved.keys
        .updated(Aliases, facts(Aliases, Set("namespacealiases"), fromExamplesOnly = true)),
      Set(Aliases)
    )
    Compare(seen, Seq(sitenameProbe), Nil).failing shouldBe empty
  }

  it should "accept an unread subtree the binding reads nothing under" in {
    val entry = Accepted.Unread(s, "query.namespacealiases", "raw tier")
    Compare(aliasesObserved, Seq(sitenameProbe), Seq(entry)).failing shouldBe empty
  }

  it should "find a subtree entry stale once a key under it is read" in {
    val other = path("query.general.server")
    val seen = siteinfo(other)
    val entry = Accepted.Unread(s, "query.general", "raw tier")
    val verdict = Compare(seen, Seq(sitenameProbe), Seq(entry))
    verdict.failing shouldBe Vector(Finding.Unread(s, other))
    Compare.stale(Seq(entry), verdict.accepted.map(_.entry), Seq(seen), Seq(sitenameProbe)) shouldBe
      Vector(Finding.Stale(entry))
  }

  it should "find an entry stale when its difference is gone" in {
    val seen = observed(facts(commentPath, Set("comment"), Set(UserHidden -> Reader.Anonymous)))
    val probes = Seq(
      probe(
        "comment",
        Set(commentPath),
        Some(Gate.anyOf("comment")),
        absentAsNone = Set(commentPath)
      )
    )
    val entry = Accepted.OmissionNotSeeded(m, "comment", commentPath.show, "a state", "a reason")
    val used = Compare(seen, probes, Seq(entry)).accepted.map(_.entry)
    Compare.stale(Seq(entry), used, Seq(seen), probes) shouldBe Vector(Finding.Stale(entry))
  }

  it should "keep an entry that accepted a finding" in {
    val seen = observed(facts(commentPath, Set("comment")))
    val probes = Seq(
      probe(
        "comment",
        Set(commentPath),
        Some(Gate.anyOf("comment")),
        absentAsNone = Set(commentPath)
      )
    )
    val entry = Accepted.OmissionNotSeeded(m, "comment", commentPath.show, "a state", "a reason")
    val used = Compare(seen, probes, Seq(entry)).accepted.map(_.entry)
    Compare.stale(Seq(entry), used, Seq(seen), probes) shouldBe empty
    Finding.Stale(entry).acceptable shouldBe false
  }
