# mediawiki4s-core

[How to depend on it](../../README.md#install).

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

The raw tier takes any module, even one the library has never seen, and gives its JSON. The fixed tier gives typed rows whose fields the module decides. The selected tier takes the fields you choose. [docs/coverage.md](../../docs/coverage.md) lists, for each set, the modules reachable, those with generated parameters and the typed ones.
