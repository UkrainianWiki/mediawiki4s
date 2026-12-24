# User names and the user target

Date: 2026-12-24. Status: approved by the owner on 2026-12-24, approach 1 (two pull requests, the exception extended to the second). The third step of the order the owner set in
the opaque-ids design (`2026-12-22-opaque-ids-design.md`, "Continuation: names, titles and sums"),
which decided `UserName` and `UserTarget`; the owner decided on 2026-12-24 that an answer's user
reads as a `UserTarget`.

## Intent

A user is a `String` everywhere in the library: a name, an IP address, a range, `#123` and an
imported user's `imported>Example` look alike to the compiler, and an answer's `user` comes with
the `anon` and `temp` flags beside it for the caller to combine. Give a user name its type, give
the forms a `user` parameter takes a sum whose cases name them, type each generated `user` setter
by the forms its parameter accepts, and read an answer's user as the case it is.

## Decided by the owner

- `UserName`, an opaque type; its equality reads `_` as a space (as `title.UserName.same` does).
- `UserTarget`, a sealed type of `Name`, `Ip`, `Range`, `Id` (`#123`), `Temp` and `Interwiki`.
- Each generated `user` setter typed from its parameter's `subtypes` in `paraminfo` (37 parameters
  in the three sets), with no hand-kept table.
- An answer's user reads as a `UserTarget`, decided by the server's own flags.
- As strict as ids: no `String` overload; sums are tagged, never unions of opaque types.
- Added on 2026-12-24, during the first pull request: `UserTarget.parse(text): UserTarget`, the
  form a text has as a `user` parameter, by the order of MediaWiki's `UserDef::processUser` (`#`
  and digits an `Id`, a text with `>` an `Interwiki`, a range, an address, else a `Name`), and
  `UserTarget.Actor.parse(text): Option[Actor]` (`None` for a range or an id), for text that
  comes untyped (a command line, a form, a file). A temporary account's name reads as a `Name`,
  since only the wiki's own pattern tells it apart; the entry points keep their typed parameters.

## What the server sends (MediaWiki master, read 2026-12-24)

- `anon` is set for every user without an account, an IP address and an imported user alike:
  `!$u->isRegistered()` in `ApiQueryRevisionsBase` and `ApiQueryImageInfo`, `!$row->actor_user` in
  `ApiQueryLogEvents`, and in `ApiQueryRecentChanges` through the API vocabulary
  (`VocabFields::userType` gives `named`, `temp`, `anonymous` (an IP address) or `external`;
  `VocabConversions` sets `anon` for the last two).
- An imported user's name holds `>` (`ExternalUserNames::isExternal`: `str_contains($username, '>')`).
- `temp` is set by name (`UserNameUtils::isTemp`), for a registered account.
- `list=usercontribs` sends `userid` (0 without an account) and no flags; AbuseFilter's
  `list=abuselog` sends `user` alone.

Sources: https://github.com/wikimedia/mediawiki/blob/master/includes/Api/ApiQueryRevisionsBase.php,
`includes/Api/ApiQueryLogEvents.php`, `includes/Api/ApiQueryRecentChanges.php`,
`includes/Api/Vocab/VocabFields.php`, `includes/Api/Vocab/VocabConversions.php`,
`includes/Api/ApiQueryImageInfo.php`, `includes/Api/ApiQueryUserContribs.php`,
`includes/User/ExternalUserNames.php` (same repository and branch).

## The types (author's calls, for the owner to check)

In `mediawiki4s-model`, a new package `user` (`title.UserName` moves there; users are not titles):

```scala
opaque type UserName = String      // UserName("Example_user") == UserName("Example user")
object UserName:
  def apply(name: String): UserName  // every `_` a space, nothing else folded
  extension (n: UserName) def value: String
  given CanEqual[UserName, UserName]

sealed trait UserTarget:
  def wire: String                   // what a `user` parameter sends

object UserTarget:
  /** Who acted: what an answer's user is (MediaWiki's `actor` table). */
  sealed trait Actor extends UserTarget
  final case class Name(name: UserName) extends Actor           // a named account
  final case class Temp(name: UserName) extends Actor           // a temporary account
  final case class Ip(address: String) extends Actor            // no account: an IP address
  final case class Interwiki(name: String) extends Actor        // no account: imported, `prefix>Name`
  final case class Range(cidr: String) extends UserTarget       // `192.0.2.0/24`
  final case class Id(id: UserId) extends UserTarget            // wire `#1001`
```

- **`Actor` inside `UserTarget`:** an answer gives only the four cases that act, so its field is
  an `Actor`. A setter whose parameter takes all four takes an `Actor` whole, so a user read from
  one answer is passed to the next request without a match. MediaWiki's own name for who did
  something is the actor (`actor_name`, `actor_user`).
- **A setter's type:** the union of the cases its `subtypes` allow, with a bare `UserName` beside
  `Name` so the common call stays short: `subtypes` `name` gives `UserName | UserTarget.Name`,
  `ip` `UserTarget.Ip`, `temp` `UserTarget.Temp`, `interwiki` `UserTarget.Interwiki`, `cidr`
  `UserTarget.Range`, `id` `UserTarget.Id`; when all four actor forms are allowed the union names
  `UserTarget.Actor` instead of its cases (a union of the four case classes does not take an
  `Actor`), and when all six are, `UserTarget`. So `UserContribsParams().user(UserName("Example"))`,
  `BlockParams().user(UserTarget.Range("192.0.2.0/24"))`, and `RevisionsParams().user(actor)`
  for an `actor` read from an answer. A `multi` parameter (`query+blocks`' `users`,
  `query+usercontribs`' `user`) takes varargs of its union. The union mixes one opaque type with
  case classes, which a match tells apart (a `String` at run time against case classes).
- **No validation in the constructors**, as the ids have none: `UserTarget.Ip("x")` compiles and the
  wiki refuses it. `UserTarget.Ip.parse(text): Option[Ip]` (MediaWiki's `IPUtils::isIPAddress`
  rules, IPv4 and IPv6) exists for the decoders below and for callers.

## Answers

- **With flags** (`Revisions`, `ImageInfo`, `LogEvents`, `RecentChanges`): the field labelled `user`
  becomes `Option[UserTarget.Actor]`, read from `user`, `anon` and `temp`: `temp` gives `Temp`,
  else `anon` gives `Interwiki` for a name holding `>` and `Ip` otherwise, else `Name`. `None` when
  the server sends no `user` (hidden from the reader). The separate `anon` and `temp` fields go
  away; the field's gate is the one `user` has today.
- **Without flags:** `UserContribs`' `user` reads `userid` 0 (or absent) as `Interwiki` or `Ip` by
  the same `>` test, any other id as `Name`; `AbuseLog`'s `user` reads `Ip.parse` as `Ip`, else
  `Name`. These answers carry no `temp` flag, so a temporary account reads as `Name` there (a known
  gap, written down: telling it needs the wiki's `$wgAutoCreateTempUser` pattern from site info).
- **`Compare`'s sides** (`fromuser` with `fromuserid`, `touser` with `touserid`) read by the
  flagless rule of `UserContribs`: id 0 gives `Interwiki` or `Ip`, any other id `Name`; each side's
  user is an `Option[UserTarget.Actor]` (author's call: an address is no `UserName`).
- **The session's user:** `session.UserInfo` replaces `name: String` and `anonymous: Boolean` with
  `user: UserTarget.Actor`, read from `meta=userinfo`'s `name`, `anon` and `temp` by the flag rule
  (an anonymous session is `Ip`, a temporary account `Temp`; author's call, following the owner's
  decision on answers). `assertuser` is sent only while a user is stored, which is then a `Name` or
  a `Temp`, as that name's text; `mwx whoami`, the resume token's account and the bots read the
  name from it.
- **Names of accounts** become `UserName`: `UserBlock.by`, `UserLookup.MissingName`, `Users`' and
  `AllUsers`' `name` (registered accounts only), `AccountRecord.name`, the Wikimedia pack's
  `GlobalUserInfo` names and its `MergedAccount` and `UnattachedAccount` rows.
  `UserLookup.Invalid` keeps its `String` (an invalid name is no user name).
- **`record.Contributor`** takes `UserName` in its cases and is built from the `Actor`: it read an
  imported user (`anon`, no `temp`) as `Ip` before, since `anon` is set for both; with the `>`
  test it reads as `Unregistered`, which is what the case says.

## The response checks (author's call)

A user field reads several keys (`user`, `anon`, `temp`; or `user` with `userid`), which
`IdKeyCheck` refuses today. It learns one rule: a field of no id kind may read several keys when
every id-like key among them is also read, with its kind, by a field of its own (`UserContribs`
keeps `userid` as an `Option[UserId]` field beside `user`). The response oracle's `Lookups` sees the
user field look up `anon` and `temp`, so those keys stay read; any `OracleTable` entry that named
the removed `anon` and `temp` fields moves to the `user` field. Users get no `ValueKind` and no
`id-keys.tsv` lines in this step: the table is for ids and namespaces.

## Hand-written entry points

`Users.byNames(names: Seq[UserName])`, `GlobalUserInfo.byName(UserName)`, and the `byUser`
conveniences of `UserContribs`, `AllRevisions`, `AllDeletedRevisions` and the pack's `AbuseLog`
take the same union as the parameter they set (`AbuseLog`'s `afluser` is a plain string in
`paraminfo`; its convenience takes `UserName | UserTarget.Ip`). The session sends `assertuser` as
the stored `UserName`'s text. The oversight bot holds its account as a `UserName`, compares with
`==` where it calls `UserName.same` today (six files), and its ports take `UserName`.

## The docs and the snippets

The docs resource gains each `user` parameter's `subtypes` (`userTypes`), `apidocs`' `ParamDoc`
reads it, and `Snippet` writes a `user` value as the case its text is (`#n` an `Id`, an address
an `Ip`, an address with `/` a `Range`, a name with `>` an `Interwiki`, any other a bare
`UserName("…")`; a temporary account's name is written as a name, which its setter takes), each
type imported once, so `ExamplesSpec` keeps building every example exactly. It reads the form with
`UserTarget.parse`, keeping the fallback to `.param` for a name that `UserName` would change.

## Non-goals

- The plain-string parameters that name users without `subtypes` in `paraminfo` (`emailuser`'s
  `target`, `query+users`' `users`, `revisiondelete`'s `target`, the pack's `abuselog` `user`,
  `setglobalaccountstatus` `user`, `deleteglobalaccount` `user`, `globalusers` `users`,
  `createlocalaccount` `username`): their generated setters stay `String`; the hand-written entry
  points over them take the types. A hand-kept table for them is a later step if a use asks.
- `UserTitle` (decided for later), user pages and `title.user` (the titles step).
- Telling a temporary account in a flagless answer.

### An option to look at later: plain strings at the conveniences

Raised by the owner on 2026-12-24 and set aside for now. Most libraries take a plain value where
this one asks for `UserName(…)` or a `UserTarget` case, and finding the wrapper costs a lookup
(the compiler names it: `Required: UserName | UserTarget.Actor`). The option: a `String` overload
on the hand-written conveniences only (`UserContribs.byUser`, `AllRevisions.byUser`,
`AllDeletedRevisions.byUser`, `AbuseLog.byUser`, `GlobalUserInfo.byName`, `Users.byNames`), read
through `UserTarget.parse`, a form the parameter does not take (a range given to
`UserContribs.byUser`) refused inside `F` before anything is sent; the generated setters stay
typed. It gives up the check that a title or a misplaced argument never lands in a user slot, which
matters little where the one key is plain; the overloads stay distinct after erasure (a `UserName`
parameter is a `String`, the unions `Object` or `Serializable`). An implicit `String` to
`UserName` conversion is not the way: Scala 3 warns where it is applied unless the caller imports
`scala.language.implicitConversions`, which breaks builds with fatal warnings, and it would drop
the check on the setters too.
The titles step meets the same question, and the option would cover its typed titles as well, with
one difference: a user target reads offline, but a title's namespace is read by the wiki's own
names (`siteinfo`), so a `String` overload there would read the title inside `F` through
`wiki.site.titleCodec`, and a name the wiki does not know as a namespace stays part of a main
namespace title.

## Approaches

1. **Two pull requests** (chosen by the owner): first the types, the answers, the hand-written entry points
   and the bot, with the generated setters still `String` (callers send `.value` or `.wire`), under
   the usual rule (no generated change); then the generator, the regenerated set, the docs
   resource's `userTypes`, `apidocs`' `ParamDoc` and `Snippet` writing a user value as its case,
   and the call sites the typed setters force. The second needs the owner's exception extended to
   it, and beyond mechanical edits: the regenerated `CoreExamples.scala` writes `.user(...)` through
   `Snippet`, so the examples compile only with `Snippet`'s new rule in the same pull request.
2. One pull request, as the remaining ids had: the generator, the regenerated set and all the
   hand-written work together; one review, a large diff, the exception extended to all of it.
3. Response side only, setters left `String`: leaves the owner's decision on the setters undone.

## Left to the builder

- The scaladoc of each type names its MediaWiki counterpart (`User::getName()`, `actor_name`,
  `UserDef`'s `name`, `ip`, `cidr`, `temp`, `interwiki`, `id`).
- `Range`'s text check, if any, beyond what the wiki refuses.
- Where `UserTarget.wire` and the setters' match live so that the opaque `UserName` is transparent
  there (its own file).
