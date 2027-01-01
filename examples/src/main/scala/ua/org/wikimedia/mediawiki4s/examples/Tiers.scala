package ua.org.wikimedia.mediawiki4s.examples

/** The response tiers of `api/core/README.md` and the packs of `api/README.md`. Compiled, never
  * run.
  */
object Tiers:

  def tiers(): Unit =
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
    import ua.org.wikimedia.mediawiki4s.modules.*
    import ua.org.wikimedia.mediawiki4s.modules.generated.OpenSearchParams
    import ua.org.wikimedia.mediawiki4s.title.{Category, PageTitle}

    val wiki = Wiki("commons.wikimedia.org")

    // raw: any module, the response as JSON
    val raw = wiki.request(ApiRequest("query", "meta" -> ParamValue.Single("siteinfo")))
    val search = wiki.request(OpenSearchParams("Example").limit(5).toRequest)
    println(raw.body("query"))
    println(search.body)

    // fixed: typed rows; the module decides the fields
    val members = wiki.pager(CategoryMembers(Category("Example files"))).take(5)
    println(members.map(_.title))

    // selected: you choose the fields, and a field you did not choose does not compile
    val fields = Revisions.ids ++ Revisions.user
    val history = wiki.pager(Revisions.history(PageTitle("Commons:Sandbox"), fields)).take(5)
    println(history.map(row => (row.revid, row.user)))

  def packs(): Unit =
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.user.UserName
    import ua.org.wikimedia.mediawiki4s.wikibase.WbGetEntities
    import ua.org.wikimedia.mediawiki4s.wikimedia.GlobalUserInfo
    import ua.org.wikimedia.mediawiki4s.wikimedia.generated.GlobalUserInfoParams

    val wiki = Wiki("commons.wikimedia.org")
    wiki.site.require(GlobalUserInfoParams.meta)
    println(wiki.call(GlobalUserInfo.byName(UserName("ExampleUser"))))
    val wikidata = Wiki("www.wikidata.org")
    println(wikidata.call(WbGetEntities.byIds(Seq("Q101"))))

  def statements(): Unit =
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.id.EntityId
    import ua.org.wikimedia.mediawiki4s.wikibase.WbGetEntities
    import ua.org.wikimedia.mediawiki4s.wikibase.model.{EntityLookup, StatementValue, Statements}
    import ua.org.wikimedia.mediawiki4s.wikibase.model.Statements.year

    val wikidata = Wiki("www.wikidata.org")
    val years =
      for
        case EntityLookup.Found(entity) <- wikidata.call(WbGetEntities.byIds(Seq("Q101")))
        claims <- entity.claims.toVector
        statements <- Statements.read(claims).toOption.toVector
        died <- EntityId.parse("P570").toVector
        statement <- Statements.best(statements.getOrElse(died, Vector.empty))
        year <- statement.value match
          case time: StatementValue.Time => time.year
          case _                         => None
      yield year
    println(years)
