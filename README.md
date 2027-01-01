# mediawiki4s

mediawiki4s is a set of Scala 3 libraries for working with MediaWiki wikis, Wikipedia and its sister projects above all, and bots and apps built on them:

- **[The API client](api/README.md)** reads and edits a wiki through the Action API: every module of the API is reachable, and the most used are typed.
- **[Dumps](dumps/README.md) and [databases](database/README.md)** give what is too much to ask the API for: the database dumps, every edit, the texts of all pages, Wikidata's items, page views, and the live replicas on Toolforge.
- **[Wikitext](wikitext/core/README.md)** is parsed, changed and [rendered as HTML](wikitext/html/README.md) as MediaWiki does it, templates and Lua modules included, without asking the wiki to.
- **Tables** write rows of any of these as text, TSV, CSV, JSON, wikitext or HTML.

Each part is used alone or with the others, and all share the same types for ids, titles and users.

## Install

Thirty-two artifacts, all under the organization `ua.org.wikimedia` and all at one version, in six groups:

### The API client

Most programs need only `core`.

| Artifact | What it is |
|---|---|
| [`mediawiki4s-core`](api/core) | `Wiki`, the pipeline, the query engine, the generated request classes and the typed modules |
| [`mediawiki4s-model`](model) | ids, titles, namespaces, the page, revision, file and account records and `EntitySource`, the port for Wikidata's items, without HTTP or JSON (it comes with `core`) |
| [`mediawiki4s-testkit`](api/testkit) | a scripted backend and fixtures for testing code that uses the library |
| [`mediawiki4s-cache`](api/cache) | a wiki's answers kept in a folder, so that the same read is not sent twice |
| [`mediawiki4s-apidocs`](api/apidocs) | the API's own help for every generated module, requests written as code, and checks of a request |
| [`mediawiki4s-cli`](api/cli) | `mwx`, a command-line explorer of the API, and the command-line layer it is built on |

### Effect libraries

One of them beside `core`, for streams in the type of the library that your program uses.

| Artifact | What it is |
|---|---|
| [`mediawiki4s-cats`](api/integrations/cats) | the effect runtime for cats-effect and fs2 streams |
| [`mediawiki4s-zio`](api/integrations/zio) | the same for ZIO |
| [`mediawiki4s-pekko`](api/integrations/pekko) | pekko-stream sources over `Future` |
| [`mediawiki4s-ox`](api/integrations/ox) | `Flow`s over the blocking API, for ox's direct style |

### Extension packs

| Artifact | What it is |
|---|---|
| [`mediawiki4s-ext-wikibase`](api/ext-wikibase) | the Wikibase modules |
| [`mediawiki4s-ext-wikimedia`](api/ext-wikimedia) | the Wikimedia extension modules |
| [`mediawiki4s-ext-wikisource`](api/ext-wikisource) | the modules of ProofreadPage, the extension of the Wikisources |

### Wikimedia's dumps and databases

| Artifact | What it is |
|---|---|
| [`mediawiki4s-dumps`](dumps) | the tables of Wikimedia wikis' database dumps, read by typed columns |
| [`mediawiki4s-dumps-categories`](dumps/categories) | the category graph of a wiki, read from a run of its database dumps |
| [`mediawiki4s-dumps-history`](dumps/history) | every edit of a wiki without its text, read from Wikimedia's monthly edit history files |
| [`mediawiki4s-dumps-pages`](dumps/pages) | the text of every page of a wiki with its newest revision, read from Wikimedia's content file exports |
| [`mediawiki4s-dumps-wikidata`](dumps/wikidata) | the items of Wikidata that chosen wikis use, taken from its dump into a store on the disk, or any item, found in the dump by an index |
| [`mediawiki4s-pageviews`](dumps/pageviews) | page views of Wikimedia wikis, from the analytics API and from one wiki's part of the dumps |
| [`mediawiki4s-replicas`](database) | the live copies of Wikimedia wikis' databases, read by typed columns or asked for pages, revisions, accounts, the members of a category, the pages with a template and the uploads of files, and a tool's own database on Toolforge |

### Wikitext without a wiki

| Artifact | What it is |
|---|---|
| [`mediawiki4s-wikitext`](wikitext/core) | the templates and links of a wikitext, read as MediaWiki reads them, and changes of a template's parameters |
| [`mediawiki4s-wikitext-java`](wikitext/java) | the same parser for programs in Java and Kotlin, which see no type of Scala |
| [`mediawiki4s-wikitext-expand`](wikitext/expand) | a page's templates filled in as MediaWiki does it, without asking the wiki, from pages that you give |
| [`mediawiki4s-wikitext-lua`](wikitext/lua) | the Lua modules of a page run as MediaWiki does it with Scribunto, without a wiki: Lua 5.1 and the libraries of `mw` but Wikidata's |
| [`mediawiki4s-wikitext-language-names`](wikitext/language-names) | what languages are called in each language, as on Wikimedia's wikis, for `{{#language:…}}` and Lua modules |
| [`mediawiki4s-wikitext-wikidata`](wikitext/wikidata) | what a page and its Lua modules take from Wikidata, from entities that you give or, with `mediawiki4s-wikitext-api`, that it asks Wikidata for |
| [`mediawiki4s-wikitext-math`](wikitext/math) | a formula in TeX as the MathML that MediaWiki writes for `<math>` |
| [`mediawiki4s-wikitext-html`](wikitext/html) | the HTML of a page as MediaWiki makes it, without asking the wiki, with its footnotes, pictures and galleries |
| [`mediawiki4s-wikitext-api`](wikitext/api) | answers to `action=parse` and `action=expandtemplates` in the form of MediaWiki's API, without asking a wiki |

### Tables

| Artifact | What it is |
|---|---|
| [`mediawiki4s-tables`](tables/core) | a row described once as typed columns, written as a text table, TSV, a wikitext or HTML table, and read back from TSV by its header |
| [`mediawiki4s-tables-csv`](tables/csv) | the same tables as CSV, written and read through FastCSV |
| [`mediawiki4s-tables-json`](tables/json) | the same tables as JSON lines or a JSON array, through ujson |

### In a build

**No version is published yet.** Until the first release, publish the artifacts on your own computer with `sbt 'set ThisBuild / version := "0.0.0-SMOKE"' publishLocal`, and take `0.0.0-SMOKE` for `{version}`.

With sbt:

```
libraryDependencies += "ua.org.wikimedia" %% "mediawiki4s-core" % "{version}"
```

With [Scala CLI](https://scala-cli.virtuslab.org/), at the top of a file ([an example](smoke/scala-cli/values.scala)):

```
//> using scala 3.9.0
//> using dep ua.org.wikimedia::mediawiki4s-core:{version}
```

Every mediawiki4s artifact of a build must have the same version; mixing versions is not supported. Keep it in one value:

```
val mediawiki4sVersion = "{version}"
libraryDependencies ++= Seq(
  "ua.org.wikimedia" %% "mediawiki4s-core" % mediawiki4sVersion,
  "ua.org.wikimedia" %% "mediawiki4s-ext-wikibase" % mediawiki4sVersion
)
```

A program in Java or Kotlin takes the one artifact that is made for it, whose name has no Scala version ([its README](wikitext/java/README.md)):

```xml
<dependency>
  <groupId>ua.org.wikimedia</groupId>
  <artifactId>mediawiki4s-wikitext-java</artifactId>
  <version>{version}</version>
</dependency>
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

## Bots and apps

Programs built on the library, not published as artifacts; [bots/README.md](bots/README.md) is the guide for who runs them.

- [The popular bot](bots/popular/README.md) lists the most read articles of a wiki, with [a desktop app](apps/popular-desktop/README.md).
- [The metrics bot](bots/metrics/README.md) counts a year's activities of an affiliate.
- [The topics tool](bots/topics/README.md) tells which articles belong to a topic.
- [The oversight bot](bots/README.md) hides what a vandal left on several wikis.
- [The monument lists editor](apps/monument-lists/README.md) shows the lists of the photo contests as tables.

## Etiquette defaults

- `maxlag=5` is sent with every request, and the library waits when the wiki is lagged.
- One request at a time per wiki (`maxConcurrent`, up to 3).
- 10 seconds between writes (`writeInterval`).
- Retries with back-off, honouring `Retry-After`.
- One minute for the answer to each attempt (`readTimeout`); a slow query may need more.
- `assert=user` once logged in, so a request that reaches the wiki in another account's session is refused.
- The default User-Agent names only this project. A bot's operator sets the environment variable `MEDIAWIKI4S_USER_AGENT`, for example `ExampleBot/1.0 (https://example.org/ExampleBot; bot@example.org)`. A Wikimedia host asked without that contact gives a warning.
- Excluding bots with `{{bots}}` and `{{nobots}}` is the caller's responsibility.

## Compatibility

The artifacts follow `early-semver`, and CI compares each release's binary and TASTy interfaces with the previous one. `core` supports MediaWiki 1.35 and later. The policy, the MediaWiki versions and what a snapshot refresh may change are in [docs/compatibility.md](docs/compatibility.md).

## Not in scope

- The REST API.
- OAuth 1.0a, and OAuth 2 for a client that holds a secret.
- A full Wikibase datamodel (only statements are read) and typed Wikibase edits.
- A bot framework in the published packages. The bots under `bots/` are unpublished applications built on the library.
- `{{bots}}` exclusion compliance (the caller's responsibility).
- Anything but the JVM.

## Licence

GPL-3.0-or-later; see [LICENSE](LICENSE). A program that includes the library and is distributed must be under a GPL-compatible licence; a program that is only run is not affected.
