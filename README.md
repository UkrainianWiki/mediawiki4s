# mediawiki4s

mediawiki4s is a Scala 3 client for the MediaWiki Action API. Every module of the API is reachable, and the most used are typed: you read their answers as rows with named fields. Protocol concerns (the fixed parameters, `maxlag`, retries, continuation, tokens, sessions, pacing of writes) are handled once, in one request pipeline, so a call site only says what it wants.

## Install

Thirty artifacts, all under the organization `ua.org.wikimedia` and all at one version:

| Artifact | What it is |
|---|---|
| `mediawiki4s-model` | ids, titles, namespaces, the page, revision, file and account records and `EntitySource`, the port for Wikidata's items, without HTTP or JSON (it comes with `core`) |
| `mediawiki4s-core` | `Wiki`, the pipeline, the query engine, the generated request classes and the typed modules |
| `mediawiki4s-testkit` | a scripted backend and fixtures for testing code that uses the library |
| `mediawiki4s-cats` | the effect runtime for cats-effect and fs2 streams |
| `mediawiki4s-zio` | the same for ZIO |
| `mediawiki4s-pekko` | pekko-stream sources over `Future` |
| `mediawiki4s-ox` | `Flow`s over the blocking API, for ox's direct style |
| `mediawiki4s-ext-wikibase` | the Wikibase modules |
| `mediawiki4s-ext-wikimedia` | the Wikimedia extension modules |
| `mediawiki4s-ext-wikisource` | the modules of ProofreadPage, the extension of the Wikisources |
| `mediawiki4s-apidocs` | the API's own help for every generated module, requests written as code, and checks of a request |
| `mediawiki4s-cli` | `mwx`, a command-line explorer of the API, and the command-line layer it is built on |
| `mediawiki4s-dumps` | the tables of Wikimedia wikis' database dumps, read by typed columns |
| `mediawiki4s-dumps-categories` | the category graph of a wiki, read from a run of its database dumps |
| `mediawiki4s-dumps-history` | every edit of a wiki without its text, read from Wikimedia's monthly edit history files |
| `mediawiki4s-dumps-pages` | the text of every page of a wiki with its newest revision, read from Wikimedia's content file exports |
| `mediawiki4s-dumps-wikidata` | the items of Wikidata that chosen wikis use, taken from its dump into a store on the disk |
| `mediawiki4s-replicas` | the live copies of Wikimedia wikis' databases, read by typed columns or asked for pages, revisions, accounts, the members of a category, the pages with a template and the uploads of files, and a tool's own database on Toolforge |
| `mediawiki4s-pageviews` | page views of Wikimedia wikis, from the analytics API and from one wiki's part of the dumps |
| `mediawiki4s-cache` | a wiki's answers kept in a folder, so that the same read is not sent twice |
| `mediawiki4s-wikitext` | the templates and links of a wikitext, read as MediaWiki reads them, and changes of a template's parameters |
| `mediawiki4s-wikitext-expand` | a page's templates filled in as MediaWiki does it, without asking the wiki, from pages that you give |
| `mediawiki4s-wikitext-lua` | the Lua modules of a page run as MediaWiki does it with Scribunto, without a wiki: Lua 5.1 and the libraries of `mw` but Wikidata's |
| `mediawiki4s-wikitext-language-names` | what languages are called in each language, as on Wikimedia's wikis, for `{{#language:…}}` and Lua modules |
| `mediawiki4s-wikitext-wikidata` | what a page and its Lua modules take from Wikidata, from entities that you give or, with `mediawiki4s-wikitext-api`, that it asks Wikidata for |
| `mediawiki4s-wikitext-html` | the HTML of a page as MediaWiki makes it, without asking the wiki, with its footnotes, pictures and galleries |
| `mediawiki4s-wikitext-api` | answers to `action=parse` and `action=expandtemplates` in the form of MediaWiki's API, without asking a wiki |
| `mediawiki4s-tables` | a row described once as typed columns, written as a text table, TSV, a wikitext or HTML table, and read back from TSV by its header |
| `mediawiki4s-tables-csv` | the same tables as CSV, written and read through FastCSV |
| `mediawiki4s-tables-json` | the same tables as JSON lines or a JSON array, through ujson |

```
libraryDependencies += "ua.org.wikimedia" %% "mediawiki4s-core" % "{version}"
```

Every mediawiki4s artifact of a build must have the same version; mixing versions is not supported. Keep it in one value:

```
val mediawiki4sVersion = "{version}"
libraryDependencies ++= Seq(
  "ua.org.wikimedia" %% "mediawiki4s-core" % mediawiki4sVersion,
  "ua.org.wikimedia" %% "mediawiki4s-ext-wikibase" % mediawiki4sVersion
)
```

It needs Scala 3.9 or a newer minor and Java 21 or newer. A project on an older Scala 3 minor cannot read the library's compiled signatures, and its compiler stops with a message such as:

```
error while loading language,
TASTy file scala/language.tasty could not be read, failing with:
Forward incompatible TASTy file has version 28.9, produced by Scala 3.9.0-bin-nonbootstrapped,
expected stable TASTy from 28.0 to 28.8.
```

The consumer's compiler is older than the one that built the library: raise the project's `scalaVersion` to 3.9 or newer.

## Quick start

```scala
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.{Category, PageTitle}

val wiki = Wiki("commons.wikimedia.org")
val pages = wiki.query
  .generator(CategoryMembers(Category("Example files")))
  .prop(Info())
  .prop(Revisions(Revisions.ids ++ Revisions.timestamp))
  .pages
  .take(10)
pages.foreach {
  case PageResult.Found(_, _, title, row, _) =>
    val revision = row.info.lastrevid.value
    println(s"$title: revision $revision, ${row.revisions.head.timestamp}")
  case _ => ()
}
println(wiki.pages.text(PageTitle("Commons:Sandbox")))
```

`pages` is a pager of complete pages: a `Found` page carries the props you asked for, as named fields, and a field you did not select does not compile. `Wiki(host)` runs with no effect library, each call returning its value.

## Streaming

The same pagers become streams with the adapter of your effect library. With cats-effect (`mediawiki4s-cats`):

```scala
import cats.effect.IO
import cats.effect.unsafe.implicits.global
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}
import ua.org.wikimedia.mediawiki4s.modules.CategoryMembers
import ua.org.wikimedia.mediawiki4s.title.Category

val titles = HttpClientCatsBackend.resource[IO]().use { backend =>
  val wiki = Wiki("commons.wikimedia.org", backend)
  wiki
    .pager(CategoryMembers(Category("Example files")))
    .stream
    .map(_.title)
    .take(100)
    .compile
    .toList
}
println(titles.unsafeRunSync())
```

With ZIO, `import ua.org.wikimedia.mediawiki4s.zio.syntax.{*, given}` adds `pager.zstream`. With pekko, `import ua.org.wikimedia.mediawiki4s.pekko.syntax.*` adds `pager.source`, a `Source` over a `Pager[Future, A]`. With ox, `import ua.org.wikimedia.mediawiki4s.ox.syntax.*` adds `pager.flow`, an ox `Flow` over a `Pager[Identity, A]`.

## Logging in and editing

Credentials come from the environment, never from code. Set one of three pairs of variables: `MEDIAWIKI4S_BOT_USER` with `MEDIAWIKI4S_BOT_PASSWORD` (a bot password), `MEDIAWIKI4S_OAUTH2_TOKEN` (an OAuth 2 bearer token), or `MEDIAWIKI4S_ACCOUNT_USER` with `MEDIAWIKI4S_ACCOUNT_PASSWORD` (an account's own password). `Credentials.fromEnv` reads them.

```scala
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.modules.EditError
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.title.PageTitle

val wiki = Wiki("test.wikipedia.org")
Credentials.fromEnv match
  case None              => println("Set MEDIAWIKI4S_BOT_USER and MEDIAWIKI4S_BOT_PASSWORD")
  case Some(credentials) =>
    val me = wiki.session.login(credentials)
    println(s"Logged in as ${me.user.wire}")
    try println(wiki.pages.edit(PageTitle("Sandbox"), "Add a line")(_ + "\nA line."))
    catch case EditError.Conflict(info) => println(s"Edit conflict: $info")
```

`edit` reads the page, applies your function and saves guarded by that read; an edit made since is never overwritten, and a conflict the wiki cannot merge fails with `EditError.Conflict` (inside `F`; thrown for `Identity`). With `dryRun` a write is not sent:

```scala
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

val config = WikiConfig.forHost("test.wikipedia.org").copy(dryRun = true)
val wiki = Wiki(config, DefaultSyncBackend())
println(wiki.pages.save(PageTitle("Sandbox"), "Text", "Summary"))
```

An account that the wiki asks for more (a second factor) logs in with `wiki.session.clientLogin(account)(respond)`, where the responder you pass answers each challenge.

A program that people run themselves lets them sign in with OAuth 2 and PKCE, with no secret of its own. `session.OAuth2Client` has the three steps: open `authorize(redirect).address` in the person's browser, read the redirect with `OAuth2Authorization.read`, and trade its code for tokens with `exchange`. `OAuth2Tokens.credentials` then logs in, and `refresh` gives the next tokens.

## Three response tiers

Every module is reachable in the raw tier; the most used have typed answers.

```scala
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
```

The raw tier takes any module, even one the library has never seen, and gives its JSON. The fixed tier gives typed rows whose fields the module decides. The selected tier takes the fields you choose. [docs/coverage.md](docs/coverage.md) lists, for each set, the modules reachable, those with generated parameters and the typed ones.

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

`wiki.site.require` fails with `ModuleUnavailable` for the first module the wiki lacks; a typed call of an absent module fails the same way. A pack describes Wikidata, Commons or English Wikisource on the day of its snapshot: another wiki may have other parameters. Wikibase edits and a Wikibase datamodel are not provided.

## Keeping answers

`mediawiki4s-cache` keeps a wiki's answers in a folder, so that a program that is run again asks only for what it has not asked within the time you choose:

```scala
import java.nio.file.Path
import scala.concurrent.duration.*
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.cache.AnswerCache
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}

val answers = AnswerCache(Path.of("answers"), 1.day)
val config = WikiConfig.forHost("en.wikipedia.org")
val wiki = Wiki(config, answers.over(DefaultSyncBackend()))
println(wiki.site.info.namespaces.size) // a second run within a day sends nothing
```

Only answers to reads are kept: no error, no write, no login, and nothing sent with a token or a password. An answer to an account is given to that account only. An answer is as old as it is, so do not give such a wiki to code that must see the wiki as it is now: `wiki.pages.edit` and `save` read the page before they write it. The files may name accounts; only you can read them, and nothing removes them but you. For now it takes the blocking backend only.

## Reading wikitext

Which tags, functions, variables and switches the wikitext modules have is on [a page of its own](docs/parser-features.md).

`mediawiki4s-wikitext` finds the template calls, the links and the categories of a wikitext as MediaWiki reads them, inside other templates too. The text is read as its own page shows it, so a call inside `<includeonly>` is not found. Nor are calls through a redirect to a template: ask for each redirect's name too. A wiki is asked only for the names of its namespaces, once. `value` gives a parameter of a call as the template gets it, its text not expanded, and `values` gives all of them:

```scala
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

val syntax = WikiSyntax.wikimedia(Wiki("commons.wikimedia.org").site.titleCodec)
val text = "{{Information|description=An example|author=[[User:ExampleUser|Example]]}}"
val page = Wikitext.parse(text, syntax)
val authors = page.templates("information").flatMap(_.value("author"))
println(authors) // Vector([[User:ExampleUser|Example]])
```

`set` and `remove` change a parameter of a call, and `edited` gives the text with the changes. Each part of a text is known by its place in the source, so the rest stays as it was, blanks and comments too; only parameters without a name may get their numbers written out. A change after which the text would read otherwise than asked, such as a value with a `|` outside links and calls, is refused with an `IllegalArgumentException`. So is a change made for another `Document`: for a page that is read again, find the calls and make the changes anew. In a page that was broken before, a parameter may have swallowed other rows, as after a `<ref name="x">` that lacks its slash. A change that would take away other calls of the same template is refused too, unless you ask for it with `Swallowed.Drop` as the last argument.

```scala
val list = Wikitext.parse("{{Row|name=A|photo=|note=none}} {{Row|photo=B.jpg}}", syntax)
val edits = list.templates("Row").filter(_.value("photo").contains("")).flatMap { row =>
  Vector(row.set("photo", "Example.jpg"), row.remove("note"))
}
println(list.edited(edits)) // {{Row|name=A|photo=Example.jpg}} {{Row|photo=B.jpg}}
```

`links` gives the links, also those in a file's caption, and `categories` the categories that the text itself puts the page in, with their sort keys:

```scala
val article = Wikitext.parse(
  "[[Example|An example]] [[File:Example.jpg|thumb|From [[A]]]] [[Category:Example files|key]]",
  syntax
)
println(article.links.map(link => article.text(link.target.span)))
// Vector(Example, File:Example.jpg, A, Category:Example files)
println(article.categories.map(category => category.name -> category.sortKey))
// Vector((Example files,Some(key)))
```

Templates are found, not expanded: that is for the [next section](#expanding-templates). Tables, lists, HTML tags, links to the web, bold and italic are still text. `WikiSyntax.wikimedia` has the English words of functions and variables; `WikiSyntax.of(wiki.site.titleCodec, wiki.site.markupWords)` takes the wiki's own. Where the parser reads otherwise than MediaWiki, and which edits it refuses, is in [its list of decisions](wikitext/core/DECISIONS.md).

## Expanding templates

`mediawiki4s-wikitext-expand` fills in the templates of a page as MediaWiki 1.47 does it, with its parser functions (`#if`, `#switch`, `#expr`, `padleft`, `fullurl` and so on), without asking the wiki to: the templates come from a `PageSource`. That is a map of texts (`PageSource.of`), one of your own over a dump or a database or, as here, the wiki itself: `LiveWiki`, of `mediawiki4s-wikitext-api`, asks it for templates, links and files and keeps what it was told for 5 minutes (of Wikidata's properties for a day). A source is asked for each template at every page, one after another, so let one of your own keep its answers; for many pages take the templates from a dump. Use one `Expander` for all pages of a wiki: it keeps the templates that it has taken apart. This finds the categories of a page with those that its templates add:

```scala
import java.time.Instant
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.api.LiveWiki
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Expander

val wiki = Wiki("en.wikipedia.org")
val commons = Wiki("commons.wikimedia.org") // has the tables that modules read
// has the items of pages, which wait neither for the lag of its query service nor for long
val ofItems = WikiConfig
  .forHost("www.wikidata.org")
  .copy(maxLag = None, retry = RetryPolicy(maxAttempts = 2))
val wikidata = Wiki(ofItems, DefaultSyncBackend())
val live = LiveWiki(wiki, commons, wikidata)
val expander = Expander(live.site, live.source)

val title = PageTitle("Example")
val text = wiki.pages.text(title).fold("")(_.content)
val page = expander.expand(title, text, Instant.now())
println(page.categories.map(_.name)) // those that templates add too
println(page.problems.map(_.kind)) // what could not be expanded, as NoFunction(invoke)
```

No page makes it fail. A call that needs what the module does not have stays in the text as it is written, and `problems` tells which call and why: Lua modules (`#invoke`), which [another module](#running-lua-modules) runs, Wikidata, what the wiki counts (`{{NUMBEROFARTICLES}}`), the gender that an account has told of itself, and `grammar` in a language whose cases MediaWiki has in a program (Finnish, Hungarian, Armenian). Numbers, plurals and dates are written in every language that MediaWiki knows. Only what the `PageSource` throws comes through. `used` tells which pages the text was made of, with their revisions, so that you know when to make it again. The addresses of pages of other wikis and the names of special pages come from the `ExpansionSite` too (`interwiki` and `specialPages`, which `LiveWiki` loads): a prefix or a special page that it does not have is a problem. `ExpansionSite` also takes texts of the wiki's interface: those of `ExpansionSite.MessageKeys`, the names of months and days and MediaWiki's notices of errors, which `LiveWiki` loads, and those that pages ask for by `{{int:…}}`. Without them the notices are in English. Tags such as `<ref>` are kept, not rendered. Where the module does otherwise than MediaWiki is in [its list of decisions](wikitext/expand/DECISIONS.md).

### Running Lua modules

`mediawiki4s-wikitext-lua` runs the Lua modules that templates call by `{{#invoke:…}}`, as MediaWiki 1.47 does with Scribunto: Lua 5.1, written in Scala, and Scribunto's own libraries (`mw.title`, `mw.ustring`, `mw.html` and so on). Give a `LuaModules` to the `Expander`; the modules come from the same `PageSource`, as templates do:

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, Limits}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

val withLua = Expander(live.site, live.source, Limits.Default, LuaModules())
val whole = withLua.expand(title, text, Instant.now())
println(whole.problems.map(_.kind)) // as NoLuaLibrary(mw.wikibase)
```

A module gets the pages of the `PageSource` and the time of the expansion, and nothing else: no files, no network, no clock. `LuaLimits` says how much work and memory the modules of one page may use, by default as much as on Wikimedia's wikis; work is counted and not timed, so a page gives the same on a slow computer. A module that asks for a table of Commons (`mw.ext.data.get`), as the one of citations does, gets it when the `PageSource` tells it (`data`, the page's JSON), and the prefixes of other wikis are those of `ExpansionSite`. A module that asks for Wikidata, for the size of a file or for the number of pages in a category leaves its call as it is written, with a problem that names what is missing. So does one that asks for a page's number (`mw.title.new(…).id`), unless the `PageSource` tells it (`ids`), or about a file, unless the `PageSource` tells that there is none (`filesExist`). For a wiki that has no Wikidata either, `LuaModules().without(Set("mw.wikibase"))` lets the modules see that. An error in a module is the notice that MediaWiki shows in its place, and no problem. What the module does otherwise is in [its list of decisions](wikitext/lua/DECISIONS.md).

What languages are called in other languages (`{{#language:de|fr}}`, `mw.language.fetchLanguageName`) is in a module of its own, `mediawiki4s-wikitext-language-names`:

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames

val named = LuaModules().naming(AllLanguageNames)
```

Without it there are the names in English, in Ukrainian and of each language in itself; in others a language has the name that Java has for it, which may differ from the wiki's and from one version of Java to another. What Java lacks, and a list of all names, is the problem `NoLanguageNames`.

Modules take labels, statements and links of Wikidata's items when `mediawiki4s-wikitext-wikidata` tells them where the items are:

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{EntityTexts, Wikidata, WikidataSettings}

val items = EntityTexts.of(entities, "enwiki") // each as wbgetentities writes it in JSON
val wikidata = Wikidata(items, WikidataSettings.wikimedia("enwiki"))
val lua = LuaModules().having(wikidata)
val described = Expander(live.site, live.source, Limits.Default, lua).expand(title, text, at)
println(described.used.entities) // the items that the page took, and what of each
```

`EntityTexts.of` is for items that you have; `live.entities` asks Wikidata for them; [a store](#wikidatas-items) has them on the disk; implement `EntitySource` to take them from elsewhere. An item that the source does not know leaves the call as it is written, with the problem `ItemNotKnown`; one that it tells is missing is `nil` to the module. `{{#property:…}}` and `mw.wikibase.renderSnak` write values as text, `{{#statements:…}}` and `mw.wikibase.formatValue` with links and pictures. More is in [its list of decisions](wikitext/wikidata/DECISIONS.md).

## Rendering pages

`mediawiki4s-wikitext-html` makes the HTML of a page as MediaWiki 1.47 does, without asking the wiki to. Give it the same `ExpansionSite` and `PageSource` as an `Expander`, the wiki's `PageRules` and, when templates call modules, a `LuaModules`. With the `live` of [the last section](#expanding-templates):

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Limits, PageState}
import ua.org.wikimedia.mediawiki4s.wikitext.html.HtmlRenderer
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

val limits = Limits.Default
val renderer = HtmlRenderer(live.site, live.rules, live.source, limits, LuaModules())
// the text and its revision by one reading: most citations ask whether a text is saved
val saved = wiki.pages.text(title)
val state = saved.fold(PageState.Unsaved)(page => PageState.Saved(page.revId))
val shown = renderer.render(title, saved.fold("")(_.content), Instant.now(), state)
println(shown.html)
println(shown.problems.map(_.kind)) // what is shown as it is written, as NoTag(math)
```

No page makes it fail. Templates of citations, as `{{Cite web}}`, ask whether the page is saved (`{{REVISIONID}}`): without a `PageState` each of them is shown as it is written, with a problem. They also read a table of Commons, so they need `data`. **Sound, video, books and TIFF pictures, and the tags of extensions but `<ref>`, `<references>`, `<gallery>`, `<templatestyles>`, `<mapframe>` and `<maplink>` are not there yet**: each is shown as it is written, in `<span class="mw4s-unsupported">`, as a call is that could not be expanded, and `problems` tells what and where. The source is asked once for all pages that the page has links to (`linked`), so that links to missing ones are red; a page that it does not know about gets a plain link and a problem. It is asked for the files that the page shows in the same way (`files`: their sizes and kinds), and `FileRules` (`wiki.site.fileRules`) has the wiki's sizes and addresses of pictures. `ReferenceRules` tells whether the wiki puts long lists of footnotes in columns: `Wikimedia` for most of its wikis, `Default` as MediaWiki comes. The style sheets of templates (`<templatestyles>`) are asked of the source as pages, and stand in the page with only what MediaWiki lets through; `StyleRules` has the addresses that they may ask for, `Wikimedia` those of its wikis. Maps are shown as a picture and a link where `PageRules` has `MapRules`, which `live.rules` has for a wiki of Wikimedia with maps; the pictures are those of Wikimedia's map server, which sites outside its projects [may not show without permission](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use_for_Wikimedia_Maps). A page that is too long is cut where MediaWiki cuts it, with its words in the place; `Limits.Large` instead of `Limits.Default` shows long lists and pages of thousands of pictures whole. The HTML has only the tags, attributes and addresses that MediaWiki lets a page have, whatever its text is. It is the content of a page without the wiki's styles, contents box and links for editing; `headings` has what a contents box needs, and beside it are the `categories`, `links`, `languageLinks` and `webLinks` of the page. Where the module does otherwise than MediaWiki is in [its list of decisions](wikitext/html/DECISIONS.md).

## Answering as the API

`mediawiki4s-wikitext-api` answers `action=parse` and `action=expandtemplates` as the API of MediaWiki 1.47 does, with its parameters, warnings and errors and in both versions of its JSON, so that what is written for a wiki can use the renderer above instead. It takes the parameters of a request and gives the answer; there is no HTTP server in it. Give it a `ServedWiki`: `LiveWiki`, as here with the `live` of [Expanding templates](#expanding-templates), or one of your own, which has the `ExpansionSite`, `PageRules` and `PageSource` of the sections above and the saved texts of pages. `LiveWiki` asks for the templates that a page is known to have in one go before the page is rendered (`expect`), and for a page that a request names anew each time. It also asks Wikidata for the items that the page takes something from: use its `scripting` rather than a `LuaModules` of your own, which has none. When Wikidata does not answer the page is there without them, with problems that say so.

```scala
import java.time.Instant
import ua.org.wikimedia.mediawiki4s.wikitext.api.WikitextApi
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Limits

val api = WikitextApi(live, live.scripting, Limits.Default, () => Instant.now())
val answer = api.answer(
  Vector(
    "action" -> "parse",
    "format" -> "json",
    "formatversion" -> "2",
    "contentmodel" -> "wikitext",
    "text" -> "== History ==\nSee [[Example]]."
  )
)
println(answer.json("parse")("text").str)
println(answer.problems.map(_.kind)) // what is not as the wiki would show it
```

Every parameter that MediaWiki knows is read by its rules. One that is not supported is refused with the code `mediawiki4s-unsupported`, and not left out in silence, but for a few that the list below names: Parsoid's HTML, skins, parse trees, reports of limits, and signatures in a text that is to be saved are refused. What of a page is not as the wiki would show it is told in the answer too, by a warning with the code `mediawiki4s-notrendered`. A `ServedWiki` of your own should load the messages of `WikitextApi.MessageKeys` instead of those of `ExpansionSite.MessageKeys`, so that the box of categories and the page of a redirect are in the wiki's language. Whoever sends a request can have any page rendered that the `ServedWiki` gives, so give it only what they may read. Where the answers differ from MediaWiki's is in [the module's list of decisions](wikitext/api/DECISIONS.md).

The same over HTTP is a program of its own, for tools that know only the address of an API ([its decisions and gaps](wikitext/server/DECISIONS.md)):

```bash
sbt wikitextServer/assembly
java -jar wikitext/server/target/mediawiki4s-wikitext-server.jar --wiki uk.wikipedia.org
curl 'http://127.0.0.1:8100/w/api.php?action=expandtemplates&format=json&prop=wikitext&text=%7B%7Blc:ABC%7D%7D'
```

It listens for this computer alone unless `--listen` says otherwise, makes the pages itself with the templates of the wiki, and passes `action=query` and `action=paraminfo` on to the wiki without anything about who asks. A page of another site that a browser shows may ask it only when `--allow-origin` names that site. `--ask-wiki` gives the wiki's own answer where a page cannot be made whole here.

## Page views

`mediawiki4s-pageviews` reads how often the pages of a Wikimedia wiki were viewed, from both of Wikimedia's sources. `PageviewsApi` asks the [analytics API](https://doc.wikimedia.org/generated-data-platform/aqs/analytics-api/) for a page's or a wiki's views over some days, or a month's or a day's 1,000 most viewed pages. `Dumps` reads the [`pageview_complete` dumps](https://dumps.wikimedia.org/other/pageview_complete/readme.html), which count every page, not only the first 1,000: a file holds every wiki (4 to 5 GB for a month), so `Dumps` downloads only the wiki's part of it, by byte ranges, and keeps those lines and their counts in a folder (`SliceStore`), reading the network again only when Wikimedia publishes the file anew. With `DumpSource.fromEnv()`, as here, the same program reads the mounted files on Toolforge where they lie; `DumpSource.site(sys.env)` always takes the site ([more](#the-site-or-a-folder)). It is blocking code, on a synchronous sttp backend.

```scala
import java.time.{LocalDate, YearMonth}
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.pageviews.*

val http = Http(DefaultSyncBackend())
val (from, to) = (LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))
println(PageviewsApi(http).total("uk.wikipedia", Agent.User, from, to))
val dumps = Dumps(http, SliceStore(SliceStore.defaultFolder(sys.env)), DumpSource.fromEnv())
val december = DumpFile(DumpSpan.Month(YearMonth.of(2025, 12)), Agent.User)
dumps.counts("uk.wikipedia", december).pages.top(10).foreach(page => println(page.title))
```

The requests carry the User-Agent of `MEDIAWIKI4S_USER_AGENT`, as the client's do; Wikimedia asks for a way to reach the operator in it. `Http`, the client both sources share, comes from `mediawiki4s-dumps`, which also reads the wikis' database dumps ([below](#database-dumps)). [The popular-articles bot](bots/popular/README.md) is built on it.

## Database dumps

`mediawiki4s-dumps` reads the SQL tables of the wikis' [database dumps](https://dumps.wikimedia.org/backup-index.html), which are made [once a month](https://meta.wikimedia.org/wiki/Data_dumps). Each table Wikimedia publishes has an object in `dumps.tables` with a typed value for each of its columns. You select the columns you want: only those are decoded, and reading another does not compile. Columns are found by their names in the dump, never by position. It is blocking code, as the page views' is.

```scala
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.dumps.tables.PageTable
import ua.org.wikimedia.mediawiki4s.title.Namespace

val dumps = DatabaseDumps(Http(DefaultSyncBackend()), DumpSource.site(sys.env))
val fields = PageTable.namespace ++ PageTable.title ++ PageTable.length
dumps.latest("uk.wikipedia", Set(PageTable)).foreach { run =>
  // every row in the file's order, on this thread
  val large = Vector.newBuilder[fields.Row]
  val pages = run.foreach(PageTable)(fields) { page =>
    if page.namespace == Namespace.Main && page.length > 300_000 then large += page
  }
  println(s"$pages pages on ${run.date}, the largest articles:")
  large.result().sortBy(-_.length).foreach(page => println(s"${page.title}: ${page.length}"))

  // a sum over all rows, on several threads
  val bytes = run.fold(PageTable)(PageTable.length)(0L)((sum, page) => sum + page.length, _ + _)
  println(s"$bytes bytes of text")
}
```

The example downloads one file of about 180 MB, ukwiki's `page` table (182,967,299 bytes in the [run of 1 December 2026](https://dumps.wikimedia.org/ukwiki/20261201/)), which stays in the folder of downloads until you delete it or the site makes it again.

`DumpSource.site` keeps every downloaded file in `$XDG_CACHE_HOME/mediawiki4s/dumps` (else `~/.cache/mediawiki4s/dumps`), checked against the size and SHA-1 its run gives, so the second read above downloads nothing. With `DumpSource.site(sys.env).streaming` nothing is kept and a table is read as it streams. `fold` cuts the table into blocks, folds them on two threads (or as many as you say) and joins the results in the file's order, so the function that adds a row must not touch shared state.

`CategoryGraph`, of `mediawiki4s-dumps-categories` (package `dumps.categories`), reads from a run its categories with their subcategories, articles and Wikidata items, and keeps them in a file.

`run.raw("page")` gives every row by the names of its columns, also of a table the library has no object for; `TableFile` reads a file or a stream of your own in the same ways; and `PageIndex` holds a run's `page` and `redirect` tables in memory and follows a title through its redirects, offline.

### The site or a folder

The tables, the [edit history files](#edit-history-files), the [page texts](#page-texts) and the [page views](#page-views) are read from a `DumpSource`: the dumps' site or a folder with its files. Choose it once for a run, and say which it is:

```scala
import java.time.LocalDate
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryFiles
import ua.org.wikimedia.mediawiki4s.pageviews.*

val source = DumpSource.fromEnv()
println(s"reading ${source.line}")
val http = Http(DefaultSyncBackend())
val tables = DatabaseDumps(http, source)
val edits = HistoryFiles(http, source)
val views = Dumps(http, SliceStore(SliceStore.defaultFolder(sys.env)), source)
println(tables.runs("uk.wikipedia").take(3))
println(edits.versions)
val day = DumpFile(DumpSpan.Day(LocalDate.of(2026, 12, 1)), Agent.User)
println(views.counts("uk.wikipedia", day).pages.top(3))
```

- **Which one.** `DumpSource.fromEnv()` takes the folder that `MEDIAWIKI4S_DUMPS` names, else `/public/dumps/public`, where [Toolforge](https://wikitech.wikimedia.org/wiki/Help:Shared_storage) has the dumps, when that is there, else the site. `MEDIAWIKI4S_DUMPS=site` takes the site also where a folder is mounted. A variable that names no folder is an error. `DumpSource.site(sys.env)` and `DumpSource.folder(path)` choose one outright.
- **The layout** is the site's own, in a mounted folder, in the folder of downloads and in one you fill by hand, so a wiki's folder can be copied from one to another as it is:

  ```text
  ukwiki/20261201/dumpstatus.json
  ukwiki/20261201/ukwiki-20261201-page.sql.gz
  other/mediawiki_history/2026-11/ukwiki/2026-11.ukwiki.2025.tsv.bz2
  other/mediawiki_content_current/ukwiki/2026-12-01/xml/bzip2/SHA256SUMS
  other/pageview_complete/…
  ```

- **A folder** is only read, and nothing is asked of the network. A folder that is not there, or a file that it is asked for and lacks, is an error that names it (`NoFile`). A wiki or a version of which it has nothing is an empty list, or no run, as at the site (for the page texts a `NoFile` that names the wiki). Nothing is ever downloaded instead. The size of a table's file is compared with the run's `dumpstatus.json`. `DumpSource.Folder(path, verify = true)` compares its SHA-1 too, and the SHA-256 of a file of page texts, which reads the whole file once more. The site gives no checksums of the history and the page view files, so there `verify` changes nothing.
- **By hand.** Copy `dumpstatus.json` along with the tables: without it nothing of them is checked, and a program that reads the same run from the site first hashes them all.
- **Downloads.** Tables, history files and page texts stay in the folder until you delete them. When the site has made a table or a file of page texts again, the old file is removed as soon as the run is read from the site, and the new one is downloaded when you read it. Two programs of one account may use the folder at once; another account, or a mirror of the site, needs a folder of its own. `Dumps` keeps its parts of the page view files in its `SliceStore`, not there.
- **Files of earlier builds**, with a SHA-1 in their names or in `mediawiki4s/history`, are not read any more and never deleted. Move a history file `{version}.{db}.{…}.tsv.bz2` to `other/mediawiki_history/{version}/{db}/` in the folder of downloads. Tables are downloaded again; delete the old ones.

### Edit history files

`mediawiki4s-dumps-history` (package `dumps.history`) reads Wikimedia's [edit history files](https://dumps.wikimedia.org/other/mediawiki_history/readme.html): every edit of a wiki with its time, page, user, summary, size and tags, without the text ([the fields](https://wikitech.wikimedia.org/wiki/Data_Platform/Data_Lake/Edits/MediaWiki_history_dumps)). `HistoryFiles` lists the versions and a wiki's files and downloads one, and `HistoryPart.revisions` gives the edits of a span in the order of time. This counts the edits of one month by namespace:

```scala
import java.time.ZoneOffset
import scala.collection.mutable
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryFiles
import ua.org.wikimedia.mediawiki4s.title.Namespace

val files = HistoryFiles(Http(DefaultSyncBackend()), DumpSource.site(sys.env))
files.versions.headOption.foreach { version =>
  // the last month the newest version covers
  val from = version.month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant
  val edits = mutable.Map.empty[Option[Namespace], Int].withDefaultValue(0)
  // the files that may hold its edits: here one, the wiki's only file
  val parts =
    files.parts(version, "uk.wikiquote").filter(_.name.span.overlaps(from, version.until))
  parts.foreach { part =>
    println(s"${part.name.fileName}, size in bytes: ${part.size.fold("unknown")(_.toString)}")
    // the file is downloaded the first time only
    val read = files.file(part).revisions(from, version.until)(row => edits(row.namespace) += 1)
    println(s"${read.revisions} edits, and ${read.deleted} deleted ones not given")
  }
  edits.foreach {
    case (Some(namespace), count) => println(s"namespace ${namespace.value}: $count")
    case (None, count)            => println(s"pages the file gives no namespace for: $count")
  }
}
```

- **Versions.** The whole set, all years since 2001, is [made anew each month](https://dumps.wikimedia.org/other/mediawiki_history/readme.html) and named by the last month it covers; the site keeps [the newest two](https://dumps.wikimedia.org/other/mediawiki_history/readme.html). Names, titles and what is deleted or hidden are those of the version's time, not of the edit's. A version covers up to the end of its month (`HistoryVersion.until`). Its files also hold some edits of the first day after, not all of them, so read only up to `until`.
- **Files.** The site splits the largest wikis by month, others by year, and gives the rest [one file for all years](https://dumps.wikimedia.org/other/mediawiki_history/readme.html); `parts` reads the split from the site's listing, and `PartSpan.overlaps` tells which of them may hold the edits of a time. A file can be large: in the version 2026-11 the year 2025 of Ukrainian Wikipedia had 240 MB, and the one month 2026-11 of Wikimedia Commons 1.3 GB. `PartFile.size` tells it before the download.
- **The folder.** A file is downloaded once into the folder of downloads (`$XDG_CACHE_HOME/mediawiki4s/dumps`, else `~/.cache/mediawiki4s/dumps`), to its place in [the site's layout](#the-site-or-a-folder), and stays there until you delete it. Keep it if you need the same figures later, since the site drops old versions. `HistoryFiles.kept`, a `HistoryStore`, lists and opens the files of the folder without the site, also ones you put there by hand. A download is checked by its length, and `HistoryFiles.file` downloads a kept file again when its size is not the one the site lists. From a `DumpSource.folder` the files are read where they lie; nothing there tells that a new version is still being copied. Opened from the folder alone, a file is not checked for its size, one put there by hand included: a damaged one fails each time it is read until somebody deletes it, and one cut exactly between two of its bzip2 streams is not noticed. The files hold account names.
- **Rows.** `namespace` and `title` are `None` together for a few edits whose page the files give by its id only. `hidden` names the hidden parts of an edit (text, summary, user), so a hidden `user` or `summary`, which is `None`, is told from one the files do not give. `revisions` counts the deleted edits (`HistoryRead.deleted`) and does not give them; `HistoryPart.edits` gives them too, as `DeletedRow`s in the same order of time, which have no summary and, for many edits of 2004 to 2007, no page id; `titleIsOfEditTime` tells when a title and its namespace are not the version's. A file cut short, or a row of another layout, stops the read with `DumpError.Damaged`.

### Page texts

`mediawiki4s-dumps-pages` (package `dumps.pages`) reads the text of every page of a wiki, talk and user pages too, from Wikimedia's monthly [content file exports](https://wikitech.wikimedia.org/wiki/MediaWiki_Content_File_Exports). `PageDumps` finds a wiki's runs in the [site or a folder](#the-site-or-a-folder), and a `PageRun` reads all files of one:

```scala
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.dumps.pages.PageDumps
import ua.org.wikimedia.mediawiki4s.title.Namespace

val dumps = PageDumps(Http(DefaultSyncBackend()), DumpSource.fromEnv())
val run = dumps.latest("uk.wikivoyage")
println(s"${run.date}: ${run.files.size} file(s), ${run.files.map(_.bytes).sum} bytes")

// every page in the files' order, on this thread
val pages = run.foreach { page =>
  if page.text.length > 100_000 then println(s"${page.title}: ${page.text.length}")
}
println(s"$pages pages")

// a sum over the articles, on eight threads; no text is made of the other pages
val articles = run.pages(page => page.namespace == Namespace.Main && page.redirect.isEmpty)
val withTables = articles.fold(8)(0)(
  (count, page) => if page.text.contains("{|") then count + 1 else count,
  _ + _
)
println(s"$withTables articles with a table")
```

`PageFile` reads one file that you have:

```scala
import java.nio.file.Path
import ua.org.wikimedia.mediawiki4s.dumps.pages.PageFile

val file = PageFile(Path.of("ukwikinews-20261201-pages-articles.xml.bz2"))
println(s"${file.head.siteName}, written by ${file.head.generator}")
println(s"${file.foreach(page => println(page.title))} pages")
```

- **A page** is a `PageText`: its id, namespace, title and redirect, and its newest revision with the time, the author, the summary, the content model and the text. On Wikimedia Commons `slots` has the file's structured data as JSON.
- **Which files.** XML with one revision for each page, packed with bzip2 or not: the exports of `mediawiki_content_current`, and the older `pages-articles` dumps. Not every wiki has the exports: `latest` then fails with `DumpError.NoFile`, which names the wiki, and nothing else is read in their place. Such a wiki still has its `pages-articles` dump in its folder at [dumps.wikimedia.org](https://dumps.wikimedia.org/backup-index.html), without talk and user pages, which `PageFile` reads. A file with older revisions too, or one of stubs, is refused with `DumpError.Damaged`, which says what it seems to be.
- **Downloads and checks.** Where no folder of dumps is found, `DumpSource.fromEnv()` is `DumpSource.site(sys.env)`, so the example downloads into the folder of downloads. From that source a file is downloaded once, when it is first read, to its place there, checked against the run's `SHA256SUMS`, and stays there until you delete it; `run.files` tells the sizes before that. With `.streaming` nothing is kept: a file is read as it arrives, its checksum is compared at its end, so a `DumpError.Mismatch` comes after its pages, and each read asks the site again. In a folder that is only read the checksums are compared with `verify = true`, else nothing is.
- **One question at a time.** While a run streams, the functions you give to `foreach`, `fold` and `pages` must not ask the run or its `PageDumps` for anything: that is an `IllegalStateException`. Take what they need, such as `run.head.titleCodec`, before the read.
- **Threads.** `foreach` gives the pages in the file's order on your thread. `fold` reads them on as many threads as you say and joins the results in the file's order, so the function that adds a page must not touch shared state. Memory is a few MB for each thread and the longest page ([measured on whole wikis](docs/research/2026-12-26-dumps-page-text.md)).
- **Damage.** A file cut short, or one that does not read, fails with `DumpError.Damaged`, which names the file and the last whole page; the count that `foreach` gives is always of the whole file. `PageFile` compares no checksum: check a download against the list beside it.
- **Texts that are not there.** A hidden text is `""` and `visibility.contentHidden` tells it. In rare cases the wiki could not give a text when the file was written: that is `""` too, and `textMissing` tells it from an empty page. A temporary account cannot be told from a named one in these files.

### Wikidata's items

`mediawiki4s-dumps-wikidata` (package `dumps.wikidata`) makes a store of the items and properties that chosen wikis use, in one pass over [Wikidata's dump](https://dumps.wikimedia.org/wikidatawiki/entities/), so that pages with what they take from Wikidata are rendered [without asking it](#running-lua-modules):

```scala
import java.nio.file.Path
import java.time.LocalDate
import ua.org.wikimedia.mediawiki4s.dumps.tables.*
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{ItemDump, ItemExtract, ItemStore}
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{Wikidata, WikidataSettings}

val dump = ItemDump.in(Path.of("dumps"), LocalDate.of(2026, 12, 21))
val folder = Path.of("items")
for
  wiki <- dumps.latest("uk.wikipedia", Set(WbcEntityUsageTable))
  // tells which items were merged, which the dump leaves out
  wikidata <- dumps.latest("www.wikidata", Set(PageTable, RedirectTable))
do
  val extract = ItemExtract(dump, Vector(wiki), Vector("ukwiki"), Some(wikidata))
  println(extract.write(folder, Vector("uk", "mul", "en"), 8, println(_)))

val items = ItemStore.open(folder).of("ukwiki") // an EntitySource
val wikidata = Wikidata(items, WikidataSettings.wikimedia("ukwiki")) // for the Lua modules
```

The dump has over 100 GB, and you download it yourself. How, which languages to name and what a store cannot tell is in [the module's own page](dumps/wikidata/README.md).

## The wiki replicas

`mediawiki4s-replicas` reads the [wiki replicas](https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas), Wikimedia's live copies of every wiki's database, which show what anybody may see: hidden and deleted things are left out or empty. They can be reached from [Toolforge](https://wikitech.wikimedia.org/wiki/Help:Toolforge), or from your own machine through an SSH tunnel, with a Toolforge account. `read` gives the columns you select of a table that the [database dumps](#database-dumps) have too, as the same typed rows, but as the wiki is now. It is blocking code, as the dumps' is.

```scala
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.dumps.tables.PageTable
import ua.org.wikimedia.mediawiki4s.replicas.Replicas

val wiki = Replicas.fromEnv().within(10.minutes).wiki("uk.wikiquote")
println(s"the copy is ${wiki.lag.toSeconds} s behind the wiki")

val fields = PageTable.namespace ++ PageTable.title ++ PageTable.isRedirect
val pages = wiki.read(PageTable)(fields)
pages.take(10).foreach(page => println(s"${page.namespace.value}: ${page.title}"))
val redirects = pages.foldLeft(0)((sum, page) => if page.isRedirect then sum + 1 else sum)
println(s"$redirects redirects")
```

Lookups answer the common questions about pages, revisions, tags, accounts, categories, templates and files in the library's types:

```scala
import java.time.Instant
import ua.org.wikimedia.mediawiki4s.replicas.Replicas
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, FileName, Namespace, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserName

val replicas = Replicas.fromEnv()
val wiki = replicas.wiki("uk.wikiquote")
val from = Instant.parse("2026-01-01T00:00:00Z")
val until = Instant.parse("2026-02-01T00:00:00Z")

val pages = wiki.pagesByTitle(Seq(Title(Namespace.Main, TitleText("Example page"))))
val first = wiki.firstRevisions(pages.values.map(_.id).toSeq)
first.foreach((page, revision) => println(s"$page began at ${revision.record.timestamp}"))

val edits = wiki.revisionsBy(Seq(UserName("ExampleUser")), from, until).toVector
val deltas = edits.flatMap(_.delta)
println(s"${edits.size} edits, ${deltas.sum} bytes in the ${deltas.size} whose change is known")
val reverted = wiki.tagsOf(edits.map(_.record.revId)).values.count(_.contains("mw-reverted"))
println(s"$reverted of them were reverted")
val tagged = wiki.revisionsMentioning("#example", from, until).toVector
println(s"${tagged.size} edits with the hashtag")

val members = wiki.categoryMembers(CategoryName("Example category"), Namespace.Main).toVector
val template = Title(Namespace.Template, TitleText("Example"))
val withTemplate = wiki.embeddedIn(template).foreach(_ => ())
println(s"${members.size} articles in the category, $withTemplate pages with the template")

val commons = replicas.wiki("commons.wikimedia")
val files = commons.uploads(Seq(FileName("Example.jpg")))
files.values.flatMap(_.first).flatMap(_.contributor).foreach(who => println(s"first by $who"))
```

- **Lookups.** `pages`, `pagesByTitle`, `accounts`, `accountsById`, `tagsOf`, `firstRevisions` and `uploads` give a `Map`, in which what was not found has no entry. `revisionsOf` (of pages), `revisionsBy` (by accounts, addresses or imported authors) and `revisionsMentioning` (a text in the summary, in any case) give `Rows` of the revisions from the first instant on and before the second. The last reads every revision of the period, so ask it for months, not for years. `categoryMembers` and `embeddedIn` (the pages with a template) give `Rows` of `Page`s, of all namespaces or of the one you name. A list can have any length: it goes out 500 values at a time.
- **Redirects.** `embeddedIn` finds also the pages that call the template by the name of a redirect to it. A category has only the pages whose text, or a template in it, names it, not those that name a redirect to it. Asking either lookup by a redirect's name is not turned into asking for its target.
- **Revisions.** A `Revision` has the shared `record.RevisionRecord` and its `parent`, so `delta`, the change in bytes, needs no second question; it is `None` where a length is not known. A hidden user is `Contributor.Hidden`, a hidden summary or length `None`. The replicas have no page text.
- **Files.** `uploads` gives a `record.FileSummary` of each file: its first and its latest version, how many there are, and its page's id. Deleted versions are missing without a sign: of a file that was deleted and uploaded again, the first version is the new upload. A hidden version is counted. It lacks its size, dimensions and hash when its file is hidden; a hidden summary is `None`, a hidden uploader `Contributor.Hidden`. Ask Commons for Commons' files: another wiki has only its own.
- **Rows.** `read` and the lookups that give `Rows` ask nothing yet. Each `foreach`, `foldLeft`, `take` or `toVector` of the `Rows` opens a connection, asks and closes it. `take` stops without reading the rest; the others read the whole answer, which for `read` is the whole table, so for a large wiki use the dumps. The order of the rows is not promised.
- **Connections.** There is no pool: Wikimedia [does not allow one](https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas) that keeps unused connections open. The lookups of one `Replicas` have at most 4 connections open at once, and more lookups wait; make one `Replicas` and ask it for each wiki, since every other has 4 of its own and the account has 10 in all. A lookup inside another on the same thread does not wait and is open beyond the 4. The connections of your own data sources are not counted. `within` sets a time limit for each query. Set one: only then is a dead network noticed, half a minute after the limit, as `ReplicaError.Lost`; without a limit such a lookup may wait for hours.
- **Commons.** Its links tables, such as `categorylinks`, are [on a host of their own](https://wikitech.wikimedia.org/wiki/News/2026_Commons_links_tables_database_split); `read` picks the host by the table, and `categoryMembers` and `embeddedIn` ask that host.
- **Your own SQL.** `wiki.dataSource` and `wiki.linksDataSource` are plain `javax.sql.DataSource`s for any library over JDBC.
- **Errors.** The lookups, `read`, `lag` and `linksLag` fail with a `ReplicaError`, which names hosts, tables and columns, never a value, the account or the SQL. A data source's connection that cannot be opened is an `SQLException` with a `ReplicaError` as its cause, and holds none of these either. The errors of your own SQL are the driver's own `SQLException`s: their messages may hold the SQL, values and the account's name, so do not publish them.

**The account** is taken from the variables `TOOL_REPLICA_USER` and `TOOL_REPLICA_PASSWORD`, else from the file `replica.my.cnf` in `$TOOL_DATA_DIR` or the home folder, where [Toolforge puts it](https://wikitech.wikimedia.org/wiki/Help:Toolforge/Database). Never copy `replica.my.cnf`, or the name and password in it, into code or a repository.

**The driver logs refused logins.** MariaDB's driver writes the text of each error of the server to the console, and for a refused login that text holds the account's name. Run the JVM with `-Dmariadb.logging.disable=true` to stop it, or have `slf4j` in your program and configure it: the driver then logs there.

**Through a tunnel**, open one port for each host you need, and name the ports in `MEDIAWIKI4S_REPLICA_TUNNEL`:

```sh
ssh -N -o ServerAliveInterval=30 {shell-name}@login.toolforge.org \
  -L 3307:ukwikiquote.analytics.db.svc.wikimedia.cloud:3306 \
  -L 3308:tools.db.svc.wikimedia.cloud:3306

export MEDIAWIKI4S_REPLICA_TUNNEL=ukwikiquote=3307,toolsdb=3308
```

`ServerAliveInterval` lets `ssh` notice that the network is gone and end, and the connections through it end too. A wiki's host is named by its database; that of Commons' links tables is `links.commonswiki`. A host that has no port fails with the `-L` option it needs. Without the variable the replicas are asked by their own names, which works on Toolforge only.

**A check against the real replicas.** The tests tagged `Replica` run the lookups through such a tunnel, each on `ukwiki` or on `commonswiki` (the lag and `categoryMembers` on both), and compare the answers with the API's; `revisionsMentioning`, which the API has no like of, is only timed. What changed on the wiki meanwhile is left out and counted, and a test fails when too little is left to compare. They print counts, times, ids and names of fields, never a title or a user's name. From a clone of this repository, with the account as above:

```sh
ssh -N -o ServerAliveInterval=30 {shell-name}@login.toolforge.org \
  -L 3307:ukwiki.analytics.db.svc.wikimedia.cloud:3306 \
  -L 3308:commonswiki.analytics.db.svc.wikimedia.cloud:3306 \
  -L 3309:links.commonswiki.analytics.db.svc.wikimedia.cloud:3306

export MEDIAWIKI4S_REPLICA_TUNNEL=ukwiki=3307,commonswiki=3308,links.commonswiki=3309
MEDIAWIKI4S_REPLICA=1 sbt --server "replicas/testOnly *ReplicaLiveSpec"
```

`--server` starts an sbt of its own, since the server that a native client (`sbt --client`) talks to does not see these variables.

### A tool's own database

`ToolsDb` opens a database of your tool on [ToolsDB](https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB), for any library over JDBC:

```scala
import scala.util.Using
import ua.org.wikimedia.mediawiki4s.replicas.ToolsDb

val notes = ToolsDb.fromEnv().dataSource("notes")
Using.resource(notes.getConnection) { connection =>
  Using.resource(connection.prepareStatement("INSERT INTO note (body) VALUES (?)")) { insert =>
    insert.setString(1, "Example")
    println(s"${insert.executeUpdate()} row written")
  }
}
```

The account is that of `TOOL_TOOLSDB_USER` and `TOOL_TOOLSDB_PASSWORD`, else of `replica.my.cnf`. The database's full name is [the account's name, `__` and yours](https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB); `databaseName("notes")` gives it. Create the database once yourself, by [the steps of its help page](https://wikitech.wikimedia.org/wiki/Help:Toolforge/ToolsDB): on Toolforge's login host run `become {tool}`, then `sql tools`, and there `CREATE DATABASE {account}__notes;`, where `{account}` is the `user` of the tool's `replica.my.cnf`. Then create its tables. There is no pool here either: close each connection when its work is done.

A connection that cannot be opened is an `SQLException` with a `ReplicaError` as its cause. Every error of your SQL is the driver's own, whose message may hold the SQL, values and the account's name: do not publish it. When the database is missing or not yours, the driver also logs a text with its full name, and so the account's, unless its log is off (`-Dmariadb.logging.disable=true`).

## API help and request checks

`mediawiki4s-apidocs` holds the facts and code names of every generated module of the four sets, and the API's own help for the modules of `core` and `wikisource`, in English, as it was recorded with the snapshots; it reads them without asking a wiki. The `wikibase` and `wikimedia` sets were recorded before help was kept, so their modules have no help text and no examples. It also writes a request as Scala code over the generated classes, and checks a request against the recorded parameters, before it is sent or after the wiki refused it.

```scala
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.apidocs.{ApiDocs, Explain, Snippet, SnippetOptions}

val docs = ApiDocs()
docs.module("query+categorymembers").foreach { module =>
  println(s"${module.className}: ${module.description.fold("")(_.plain)}")
  module.parameter("cmtype").flatMap(_.enumeration).foreach(e => println(e.values.map(_.wire)))
}

// a raw request, written as code over the generated classes and checked before it is sent
val request = ApiRequest(
  "query",
  "list" -> ParamValue.Single("categorymembers"),
  "cmtitel" -> ParamValue.Single("Category:Example files"),
  "cmlimit" -> ParamValue.Single("5000")
)
println(Snippet.render(request, docs, SnippetOptions(comments = true)))
Explain.check(request, docs).foreach(finding => println(finding.summary))

val wiki = Wiki("commons.wikimedia.org")
if Explain.refusals(request, docs).isEmpty then
  try println(wiki.request(request).body)
  catch
    case error: ApiError =>
      println(s"${error.code}: ${error.info}")
      Explain(error, request, docs).causes.foreach(cause => println(cause.summary))
```

`ApiDocs()` gives a `ModuleDoc` per module: its class and setter names, its parameters' facts (kind, limits, values) and its help, as plain text or Markdown. `Snippet.render` writes the request above as `QueryParams.meta.request(QueryParams().list(QueryParams.List.Categorymembers).toParams ++ CategoryMembersParams()….limit(5000).toParams)`, each call commented with its help, and the name it does not know as `.param("cmtitel", …)`. `Explain.check` finds `cmtitel` unknown, with `cmtitle` suggested, and `cmlimit` above its maximum of 500; both are `Warned`, because the server ignores the name and lowers the limit, so `Explain.refusals`, the findings for which the server would refuse the request, is empty. Each finding names the parameter as the request sends it and its module (`wireName`, `path`), and `summary` is one line such as `Warned cmtitel (query+categorymembers): unknown parameter; nearest: cmtitle`. The bounds are those of a caller without `apihighlimits`; a bot that has the right passes `Limits.High` (`Explain.check(request, docs, Limits.High)`). `Explain(error, request, docs)` explains an `ApiError` of parameter validation by the same findings, split into likely causes and warnings; the handler prints the error's own code and message first, since an error of another kind (`permissiondenied`) has no findings. Neither a snippet nor a finding shows the value of a password or a token: it is written as `"<redacted>"`.

## mwx, the command line

`mediawiki4s-cli` holds `mwx`, a raw explorer of the Action API for a terminal, built on the other artifacts. It is not a typed client: it sends the module you name with the parameters you give and prints what the wiki answers, and it uses the recorded docs to read your words, check them and write them as code. Run it once with Coursier, `cs launch ua.org.wikimedia:mediawiki4s-cli_3:{version} -- {arguments}`, or install a launcher named `mwx` with Coursier's `bootstrap`, in a folder on your `PATH`:

```sh
cs bootstrap ua.org.wikimedia:mediawiki4s-cli_3:{version} -M ua.org.wikimedia.mediawiki4s.cli.mwx.Main -o ~/.local/bin/mwx
```

Below `mwx` stands for either; the shell completion needs the launcher, since its stubs call `mwx` itself. `mwx --version` prints the version, and `mwx --help` lists the commands, the options and every action; `mwx help {command}` shows one command, `mwx help {action}` an action's parameters (`mwx help help` with a word, such as `modules=main`, those of MediaWiki's own `action=help`, whose name the command takes).

Options are `--` flags (`--wiki=example.org`, `-o table`); everything else is the action followed by its parameters as `name=value` words, a flag parameter as the bare name. Words that select a module (`list=allpages`, `prop=info`) bring that module's parameters; a name the docs do not know is refused with the nearest names unless `--unknown` is given, which also lets an action the docs lack stand as the command (`mwx someaction x=1 --unknown` is posted as a write, so a dry run without `--confirm`). The wiki is `--wiki` (a host, an `api.php` address or an alias) or the variable `MWX_WIKI`.

```sh
# a read: the first answer's rows, then a resume token on stderr to go on from
mwx query list=allpages aplimit=5 --wiki=example.org -o table
mwx query list=allpages aplimit=5 --rows=20 --resume='{token}'
mwx query list=allpages aplimit=5 --all -o jsonl

# what was sent and answered, secrets redacted
mwx query list=allpages aplimit=5 --trace

# which account the session is, with its groups, rights and limits
mwx whoami

# check a request against the recorded parameters, then send it; or only check, without a wiki
mwx query list=allpages aplimt=5 --unknown --explain
mwx query list=allpages aplimit=5 --check

# the request as Scala code, with each call's help as a comment: a call of the typed bindings
# where one expresses it, here wiki.pager(AllPages(AllPagesParams().limit(5))).all
mwx query list=allpages aplimit=5 --print-code
mwx examples query+allpages --print-code
# always over the generated params classes: QueryParams.meta.request(…)
mwx query list=allpages aplimit=5 --print-code=raw

# replay a request from a log's query string
mwx request 'action=query&list=allpages&aplimit=5'
```

A read prints its rows on stdout (`table` on a terminal, else `jsonl`; `json` and `csv` too) and a count on stderr. Without `--rows` or `--all` it prints the first answer and a resume token, which `--resume` takes on a later run of the same read: the same wiki (its api.php address, whether `--wiki` gives an alias, the host or the address, with the scheme and host in any case and with or without the default port or a fragment; http and https, another port or another path are other wikis), the same account (the user name the wiki reports after the login, whatever the credentials were, bot password, account or OAuth 2; none for an anonymous read or `--no-login`) and the same action and parameters, the output format and the row limit free to change (a token of another read is refused before the read is sent, right after the login when there is one, so it never skips rows of a read it does not belong to). The token's `read` is a hash of those inputs, none of them secret: whoever holds a token can test guesses of the wiki, the account and the parameters that printed it. Ctrl-C during a read lets the request in flight end, prints the rows read and the token (none when that request was the last), and exits with 130 (SIGTERM 143). A stdout that cannot be written (a closed pipe, a full disk) ends the read before its next request, the count leaves out the rows lost with it, and the run exits with 1 (with the signal's status when Ctrl-C or SIGTERM stopped it too, the lost output still said on stderr). `--raw` prints one row per answer as the wiki sent it. In every format a string, number or boolean under a key that names a token or a password, at any depth below it, is printed as `<redacted>`, so `mwx query meta=tokens` shows the token types but no token; under such a key only the description of an input is shown: in an object that is an AuthManager field descriptor (a `type` of AuthManager's field types and a `label`, as `authmanagerinfo` gives a password field), its `type`, `label`, `help`, `optional`, `sensitive` and `skippable`, spelled exactly so; anything else under such a key stays hidden. Elsewhere `tokentype` (exactly so) names a kind of token and its value is shown; any other name that names a token or a password (`passwordtype` too) is hidden. The library's retry notices (`maxlag`, rate limits) appear as `notice:` lines on stderr.

A write is a dry run: it prints the request it would send and sends nothing of the write (a login still happens when credentials are set), until `--confirm` is given (which needs credentials). `--rows`, `--all` and `--resume` are refused with a write, which reads one answer.

```sh
mwx edit title=Sandbox text='Hello' --wiki=example.org
mwx edit title=Sandbox text='Hello' --wiki=example.org --confirm
```

Credentials come only from the environment, never from the command line: `MEDIAWIKI4S_BOT_USER` with `MEDIAWIKI4S_BOT_PASSWORD`, `MEDIAWIKI4S_OAUTH2_TOKEN`, or `MEDIAWIKI4S_ACCOUNT_USER` with `MEDIAWIKI4S_ACCOUNT_PASSWORD`; `--no-login` ignores them, and a login over plain `http` to a host that is not loopback is refused. A secret parameter of a module (a password, for one) is given as the variable `MWX_{NAME}` of its upper-cased name, and a word that names one on the line is refused; a request that carries a secret (from `MWX_{NAME}`, or a replay's) is refused over plain `http` to a host that is not loopback, as a login is, when it would be sent (a read, or a write with `--confirm`; a dry run sends nothing and shows the secret as `<redacted>`). `token`, `format`, `formatversion`, `errorformat`, `assert` and `assertuser` are the library's own and are refused as words; `maxlag=` sets the configuration's `maxlag`. `--trace=bodies` shows the bodies too, and `mwx request` is the way to reach MediaWiki's own `action=help`, whose name the tool's `help` takes.

`--print-code` sends nothing and needs no wiki. It writes the request as a call of the library's typed bindings (`wiki.call(…)`, `wiki.pager(…)` or a `wiki.query` chain) when one sends that request, else, and always with `--print-code=raw`, over the generated params classes; a request of an extension pack's module is always written so. When `--print-code` falls back to the raw form it says why on stderr, as a Scala comment (`// mwx: stays raw: …`), so the output still compiles with both streams merged; `examples --print-code` puts that line above the example's code. A secret's value is written as `<redacted>`.

`mwx completion install {bash|zsh|fish}` writes the shell's completion stub, which asks the tool for the words by running `mwx __complete` (a TAB starts a JVM), so the `mwx` launcher above must be on the `PATH`. The facts the tool checks against, the parameters, their kinds, limits and values, are those recorded in the docs of `mediawiki4s-apidocs`, not those of the wiki you ask; `--unknown` sends what the docs do not know. The command line may change before 1.0.

## Etiquette defaults

- `maxlag=5` is sent with every request, and the library waits when the wiki is lagged.
- One request at a time per wiki (`maxConcurrent`, up to 3).
- 10 seconds between writes (`writeInterval`).
- Retries with back-off, honouring `Retry-After`.
- `assert=user` once logged in, so a request that reaches the wiki in another account's session is refused.
- The default User-Agent names only this project. A bot's operator sets the environment variable `MEDIAWIKI4S_USER_AGENT`, for example `ExampleBot/1.0 (https://example.org/ExampleBot; bot@example.org)`. A Wikimedia host asked without that contact gives a warning.
- Excluding bots with `{{bots}}` and `{{nobots}}` is the caller's responsibility.

## Compatibility

The artifacts follow `early-semver`, and CI compares each release's binary and TASTy interfaces with the previous one. `core` supports MediaWiki 1.35 and later. The policy, the MediaWiki versions and what a snapshot refresh may change are in [docs/compatibility.md](docs/compatibility.md).

## Not in scope

- The REST API.
- OAuth 1.0a, and OAuth 2 for a client that holds a secret.
- A Wikibase datamodel and typed Wikibase edits.
- A bot framework in the published packages. The bots under `bots/` are unpublished applications built on the library.
- `{{bots}}` exclusion compliance (the caller's responsibility).
- Anything but the JVM.

## Licence

GPL-3.0-or-later; see [LICENSE](LICENSE). A program that includes the library and is distributed must be under a GPL-compatible licence; a program that is only run is not affected.
