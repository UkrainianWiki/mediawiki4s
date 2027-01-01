# Migrating from the legacy library

This guide maps the patterns of the old library to the calls of this one. It names the old shape in words and shows the new call; no legacy code is copied. In the snippets `wiki` is a `Wiki[Identity]`, the result of `Wiki(host)`; the imports are those of the examples under `examples/src/main/scala`.

## A bot per host, from a process-wide cache

The old library kept one bot per host in a cache, logged in from `SCALAWIKI_LOGIN` and `SCALAWIKI_PASSWORD`. Make one `Wiki` per host and log it in with credentials from the environment: a bot password in `MEDIAWIKI4S_BOT_USER` and `MEDIAWIKI4S_BOT_PASSWORD`. `Wiki(config, backend)` takes your own configuration and sttp backend.

```scala
val wiki = Wiki("commons.wikimedia.org")
val me = wiki.session.login(Credentials.fromEnv.get)
println(s"Logged in as ${me.user.wire}")
```

## A generator with info, revisions and imageinfo, held in memory

The old code accumulated a generator's pages (`categorymembers`, `embeddedin`) with `info`, `revisions` and `imageinfo` in memory. One query gives complete pages as a pager, or as a stream.

```scala
val rows = wiki.query
  .generator(CategoryMembers(Category("Example files")))
  .prop(Info())
  .prop(Revisions(Revisions.ids ++ Revisions.timestamp))
  .prop(ImageInfo(ImageInfo.timestamp ++ ImageInfo.url))
  .pages
println(rows.take(100))
```

## Ids first, then details in slices of 50

Give the ids (`PageId` values, `PageId(101)`) to the query: it splits them by 50, or by 500 with `apihighlimits`.

```scala
val rows = wiki.query
  .pageIds(ids)
  .prop(Info())
  .prop(Revisions(Revisions.ids ++ Revisions.timestamp))
  .pages
println(rows.all)
```

## A cheap listing to detect changes

The page id, revision id and timestamp of every page of a generator:

```scala
val changes = wiki.pages.revisionIds(CategoryMembers(Category("Example files")))
println(changes.all)
```

## Page ids absent from an answer, treated as deleted

Ask the wiki: `exists` answers by title, and a page id that is gone is a `PageResult.Missing`.

```scala
println(wiki.pages.exists(titles))
println(wiki.query.pageIds(ids).pages.all)
```

## The text of one page, or of a batch

```scala
println(wiki.pages.text(PageTitle("Commons:Sandbox")))
println(
  wiki.pages.texts(Seq(PageTitle("Commons:Sandbox"), PageTitle("Commons:Village pump"))).all
)
```

## The whole history of a page

```scala
val fields = Revisions.ids ++ Revisions.timestamp ++ Revisions.user
println(wiki.pager(Revisions.history(PageTitle("Commons:Sandbox"), fields)).take(50))
```

## Whole-page replacement

`save` replaces a page and is guarded by the revision it read (or creates the page only if it is absent).

```scala
println(wiki.pages.save(PageTitle("User:ExampleUser/Sandbox"), "Text", "Summary"))
```

## Read, modify, write

`edit` reads the page, applies the function and saves guarded by that read; a conflict is read again and retried.

```scala
println(wiki.pages.edit(PageTitle("User:ExampleUser/Sandbox"), "Summary")(_ + "\nA line."))
```

## A new section on a talk page

```scala
println(wiki.pages.addSection(PageTitle("User talk:ExampleUser"), "Heading", "Text", "Summary"))
```

## Upload of a local file, with a hard-coded media type

The content type comes from the file name's extension unless `UploadOptions` gives one. A file over `chunkSize` goes in chunks.

```scala
val options = UploadOptions(ignoreWarnings = true)
println(wiki.pages.upload(FileName("Example.png"), bytes, "Description", "Comment", options))
```

## User lookups and contributions

```scala
import ua.org.wikimedia.mediawiki4s.user.UserName
println(wiki.pager(Users.byNames(Seq(UserName("ExampleUser"), UserName("ExampleBot")))).all)
println(wiki.pager(UserContribs.byUser(UserName("ExampleUser"))).take(50))
println(wiki.pager(AllUsers()).take(50))
```

## Global user info

`globaluserinfo` is in `mediawiki4s-ext-wikimedia`.

```scala
import ua.org.wikimedia.mediawiki4s.user.UserName
import ua.org.wikimedia.mediawiki4s.wikimedia.GlobalUserInfo
println(wiki.call(GlobalUserInfo.byName(UserName("ExampleUser"))))
```

## Subcategories

```scala
val params = CategoryMembersParams(PageRef.category(Category("Example files")))
  .`type`(CategoryMembersParams.Type.Subcat)
println(wiki.pager(CategoryMembers(params)).all)
```

## Pages that transclude a template

```scala
println(wiki.pager(EmbeddedIn(PageTitle("Template:Example"))).all)
```

## Links and language links

Props of a query, next to the others:

```scala
val rows = wiki.query
  .titles(Seq(PageTitle("Commons:Sandbox")))
  .prop(Links())
  .prop(LangLinks())
  .pages
println(rows.all)
```

## A hand-built parameter map, posted directly

```scala
val response = wiki.request(
  ApiRequest(
    "query",
    "list" -> ParamValue.Single("random"),
    "rnnamespace" -> ParamValue.Single("0")
  )
)
println(response.body)
```

## Templates of a page's text

`mediawiki4s-wikitext` ([README](../wikitext/core/README.md#reading-wikitext)) takes the place of the old `TemplateParser` and `SwebleParser`, with a parser of its own and none of Sweble's types. `Wikitext.parse(text, syntax)` gives a `Document`: `templates(name)` are the calls of a template, `value` and `values` of a call its parameters, `links` the links, and `edited` the page's text with parameters set (`TemplateCall.set`) or removed. A template's name is compared as the wiki compares it, and calls inside other templates are found too. A parameter without a name is numbered among those without one (`{{T|a=x|y}}` has `1`, where the old one had `2`). Comments are not in names and values. For tables (`TableParser`) there are `tables` and their `records`. `to`, `as` and `over` read a call or a record into a case class or a named tuple by the wiki's names, which takes the place of code such as `WlxTemplateParser` and `WlxTableParser` ([how](../wikitext/core/README.md#parameters-and-rows-as-values-of-your-own)).

## A response cache around the bot

`mediawiki4s-cache` keeps a wiki's answers in a folder for a time you choose, for the blocking backend ([README](../api/cache/README.md#keeping-answers)). To keep a page for as long as it is unchanged, cache in your code, keyed by what `wiki.pages.revisionIds` gives: a page is unchanged while its revision id is.

## Process-wide switches for dry run and write limits

The old switches were global. They are now fields of one wiki's configuration: `dryRun`, `writeInterval` and `maxConcurrent`.

```scala
val config = WikiConfig
  .forHost("commons.wikimedia.org")
  .copy(dryRun = true, writeInterval = 30.seconds)
println(Wiki(config, DefaultSyncBackend()).config.maxConcurrent)
```

## `assert=bot` on every write

The default is `assert=user` once logged in. For a bot account:

```scala
val config = WikiConfig.forHost("commons.wikimedia.org").copy(assertAs = AssertAs.Bot)
println(Wiki(config, DefaultSyncBackend()).config.assertAs)
```
