# The API client

Every module of the API is reachable, and the most used are typed: you read their answers as rows with named fields. Protocol concerns (the fixed parameters, `maxlag`, retries, continuation, tokens, sessions, pacing of writes) are handled once, in one request pipeline, so a call site only says what it wants.

The modules of the client for the MediaWiki Action API: [`core`](core/README.md), what each [effect library](integrations/README.md) adds, the [answer cache](cache/README.md), the [API's own help](apidocs/README.md), the [command line `mwx`](cli/README.md), `testkit` for tests, and the extension packs below. [How to depend on it](../README.md#install).

## Extension packs

`mediawiki4s-ext-wikibase` types `wbgetentities`, `wbsearchentities` and `wbentityusage` (what a page takes from which item); `mediawiki4s-ext-wikimedia` types `globaluserinfo`, `globalusage`, `pageimages`, `extracts` and `setglobalaccountstatus` (CentralAuth's global lock and hide, a write). `mediawiki4s-ext-wikisource` types `proofread`, `proofreadpagesinindex` and `proofreadinfo` of ProofreadPage: how far a scanned page is (`PageLevel`), the pages of a work, and the wiki's namespaces of both; `PageLevels` reads from the tags of edits what each did to its page's level. The other modules of a pack have generated parameters, and their answers are raw.

```scala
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
```

`wiki.site.require` fails with `ModuleUnavailable` for the first module the wiki lacks; a typed call of an absent module fails the same way. A pack describes Wikidata, Commons, English Wikisource or, for PageAssessments, the English Wikipedia on the day of its snapshot: another wiki may have other parameters. Wikibase edits and a full Wikibase datamodel are not provided.

The statements of an item are read from its `claims` by `Statements.read`: values, ranks and qualifiers. Here, the years of death (`P570`) that the item holds best:

```scala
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
```
