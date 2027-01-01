# Wikimedia sign-in and publishing from the page Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A person signs in with their Wikimedia account in the popular bot's page and publishes the list and the cards from it, each after seeing what will be sent.

**Architecture:** `core` gains the OAuth 2 authorisation-code flow with PKCE for a public client. `botsUi` gains a one-use loopback listener for the redirect and `SignIn`, the state of one account. The popular bot's page gets the account's line and a sixth step, Publish, over the engine's own publishing. The desktop app keeps the refresh token in the system's credential store and exchanges it with the bot over the pipes it already holds.

**Tech Stack:** sttp and ujson as they are; the JDK's `HttpServer`; the Rust crate `keyring` 4.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-desktop-design.md`, section 6.

## The precondition, confirmed on 2026-12-25

- A client that is not confidential is allowed, and must send a PKCE challenge (`S256`): https://www.mediawiki.org/wiki/OAuth/For_Developers. Meta's guidelines tell desktop applications to use exactly this: https://meta.wikimedia.org/wiki/OAuth_app_guidelines. (The same page's older paragraph on "apps not requiring review" says desktop applications are registered by each user as owner-only; the request to the OAuth administrators should name the first rule.)
- Since MediaWiki 1.46 such a client refreshes with its id alone (https://phabricator.wikimedia.org/T323855); Meta runs 1.48.0-wmf.9.
- The redirect: `http://127.0.0.1` is accepted at registration (`ConsumerValidator::isSecureContext`), and the server compares it without its port (`RedirectUriValidator` of league/oauth2-server 9.5.0, RFC 8252 section 7.3). The path must be equal, so it holds no random token.
- Access tokens live 4 hours and refresh tokens 365 days on Wikimedia (`$wgOAuth2GrantExpirationInterval`, `$wgOAuth2RefreshTokenTTL` in https://noc.wikimedia.org/conf/highlight.php?file=CommonSettings.php). A refresh gives a new refresh token; the old one works 10 minutes more.

## Global Constraints

- No secret in the repository or an installer. The consumer's id is public.
- The refresh token is never in a file the bot writes, on a command line, in an environment variable, in a log line or on the page. No `toString` shows a token, a code or a verifier.
- Nothing is sent to a wiki before the person has seen it on the page and clicked a second time.
- Signed out, everything works as before.
- No name, contact or local path in the repository; no test contacts a real wiki.
- Merged only on the owner's approval of this pull request.

## Review Focus

1. The person closes the browser's tab, refuses, or never answers: the page says so and signing in can start again.
2. The review is changed, or another count is made, between the preview and the second click: the click is refused, and nothing is sent.
3. The second click comes twice (a double click): one publication.
4. The app closes while a card is uploaded: the write in flight ends, and no other starts.
5. The kept sign-in has expired or was revoked: the page is signed out with the reason, and a count still works.

## Decisions

- One listener for one sign-in: `Server`'s guard keeps its rule that every address has the token. The listener answers only its fixed path, and only the state it was opened with ends it.
- A redirect with a code and another `state`, or none, is answered 400 and does not end the wait. A refusal without a `state` does end it: MediaWiki sends none when the person cancels (`Authorize::execute` builds the exception itself), and a page that forged one could only make the person click again.
- The consumer's id is a constant, empty until the owner has registered the consumer; `MEDIAWIKI4S_OAUTH2_CLIENT_ID` overrides it. Without an id there is no button, and nothing else changes. The owner can test their own consumer before it is approved.
- `popular ui` in a browser can sign in too; there the sign-in lasts until the bot stops. Only the app keeps it.
- The app and the bot speak over the pipes only with the new option `--sign-in-from-input` (it needs `--no-browser`), so nobody's terminal ever shows a token.
- The access token is refreshed at the start of a count or a publication when it has under 3 of its 4 hours left (planned: one), so that a long count ends within it. A count that outlives its token fails, as a lost OAuth 2 session does today; a known gap.
- The environment's credentials, when set, are used as before; a sign-in wins over them while it lasts.
- The cards' descriptions link the list's page when this run of the page has saved the list of the same count there.

### Task 1: The flow in the library

**Files:** Create `core/src/main/scala/ua/org/wikimedia/mediawiki4s/session/OAuth2Client.scala`; test `core/src/test/scala/ua/org/wikimedia/mediawiki4s/session/OAuth2ClientSpec.scala`.

**Interfaces:** Produces, in `session`:
- `final class OAuth2Client[F[_]](clientId: String, restEndpoint: Uri, userAgent: UserAgent, backend: Backend[F])` with `authorize(redirect: Uri): OAuth2Authorization`, `exchange(authorization: OAuth2Authorization, code: String): F[OAuth2Tokens]` and `refresh(refreshToken: String): F[OAuth2Tokens]`; `OAuth2Client.Wikimedia` is `https://meta.wikimedia.org/w/rest.php`;
- `final class OAuth2Authorization` with `address: Uri`, `redirect: Uri` and `read(parameters: Map[String, String]): OAuth2Answer` (`Code(value)`, `Refused(error: LoginFailed)`, `NotOurs`);
- `final class OAuth2Tokens` with `accessToken: String`, `refreshToken: Option[String]`, `expiresIn: Option[FiniteDuration]`, `credentials: Credentials.OAuth2`.

- [ ] Tests first: the RFC 7636 appendix B verifier gives its challenge; the address has `response_type=code`, the id, the redirect, the state, the challenge and `S256`; two authorisations differ; `exchange` posts exactly `grant_type`, `client_id`, `code`, `redirect_uri`, `code_verifier` as a form with the User-Agent; `refresh` posts `grant_type`, `client_id`, `refresh_token`; an answer `{"error":"invalid_grant","error_description":…}` fails as `LoginFailed("invalid_grant", …)`; another status without such a body is `HttpError`; an answer that does not read is `DecodeError` without its text; a redirect is not followed; no `toString` shows a secret.
- [ ] Implement; `sbt core/test`; commit.

### Task 2: The listener and the account

**Files:** Create `bots/ui/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/ui/{RedirectListener,SignIn}.scala` and their specs.

**Interfaces:** Produces:
- `RedirectListener.open(path: String): RedirectListener`, `redirect: URI`, `await(read: Map[String, String] => OAuth2Answer, patience: Duration): Option[OAuth2Answer]` (`None` when it was closed or nobody answered in time), `close()`;
- `final class SignIn(flow: SignInFlow, browse: URI => Unit, keeper: Keeper, start: (() => Unit) => Unit, now: () => Instant)` with `state: Account`, `begin(): Unit`, `cancel(): Unit`, `resume(refreshToken: String): Unit`, `signOut(): Unit`, `credentials(): Option[Credentials]`;
- `enum Account { SignedOut(why: Option[String]); Waiting(address: URI); SignedIn(name: String, kept: Boolean) }`;
- `trait Keeper { def keep(refreshToken: String): Boolean; def forget(): Unit }`, `false` for a token that could not be handed over;
- `trait SignInFlow` (`begin(redirect)`, `exchange`, `refresh`, `nameOf(credentials)`) with `WikimediaSignIn` over Task 1.

- [ ] Tests first, over real loopback HTTP for the listener and a scripted flow for `SignIn`: the Review Focus lines 1 and 5; a wrong state answered 400 and the wait going on; another path 404; one code taken once; the refreshed token given to the keeper each time; a refresh the network failed keeps the sign-in and fails the caller; `invalid_grant` signs out and forgets; a sign-out during the wait wins over a code that arrives later.
- [ ] Implement; `sbt botsUi/test`; commit.

### Task 3: Publishing from the page

**Files:** Modify `bots/popular/core/…/Engine.scala`; create `bots/popular/ui/…/{Publisher,PublishPage}.scala`; modify `Workspace`, `Handlers`, `Pages`, `Ui`, `LiveSources` (credentials asked for at each count), `page.css`; specs beside them.

**Interfaces:**
- `Engine.publishList(options, page, reviewed): Boolean` and `Engine.publishCards(options, listPage, cards: CardPublish, reviewed, names, assets): Boolean`, the same code the command line's run goes through;
- `Publisher.preview(asked: PublishAsked): Either[PublishRefusal, Unit]`, `confirm(id: String): Either[String, Unit]`, `state: Publication` (`Idle`, `Working`, `Previewed(id, lines)`, `Done(lines, ok)`), `stop(patience: Duration): Unit`;
- routes `GET account`, `POST sign-in`, `POST sign-in/cancel`, `POST sign-out`, `GET publication`, `POST publish/list`, `POST publish/cards`, `POST publish/confirm/{id}`.

- [ ] Tests first: Review Focus lines 2, 3 and 4; the preview's lines are the command line's dry run's; no button when signed out or without an id; the form's refusals are `Options.problems`' at their fields; a preview that is refused offers no second click.
- [ ] Implement; `sbt botsPopular/test botsPopularUi/test`; commit.

### Task 4: The command line and the app

**Files:** Modify `bots/popular/cli/…/{CommandLine,Main}.scala`, create `Pipes.scala`; modify `apps/popular-desktop/src-tauri/{Cargo.toml,src/bot.rs,src/window.rs}`, create `src/keeper.rs`; the offline scenarios (`OfflineSites`, `Scenarios`) and the reachability metadata.

**Interfaces:** the lines, each a word and at most one value. To the bot: `sign-in {refresh token}` (the kept one, at the start) or `nothing-kept`, `kept`, `not-kept`. From the bot, after its address: `keep {refresh token}`, `forget`. A token with white space is refused by both.

- [ ] Tests first, on both sides: each line read and written; an unknown line ignored; the end of the input still ends the bot; without the option no such line is printed. In Rust a store in memory stands in for the system's.
- [ ] The offline check signs in, previews and publishes through the native executable against the made-up sites; `sbt botsPopularCli/nativeTrace`.
- [ ] Implement; build the app in the container and check it with a Secret Service running and without one; commit.

### Task 5: Against a real server, and the documents

- [ ] MediaWiki 1.47 with the OAuth extension in a disposable container (outside the repository): a consumer registered as the guide says, the whole flow, a refresh, a publication of the list. Record what differs from the scripted answers.
- [ ] README, CLAUDE.md (the modules, the known gaps "No OAuth 2 authorisation-code flow" and "OAuth 2 login has never been run against a real server"), `docs/compatibility.md`, the bot's and the app's guides with the exact values to register the consumer, the design as built.
- [ ] The whole suite, `scalafixAll --check`, `scalafmtCheckAll`, `compatCheck`; a fresh reviewer; the pull request.
