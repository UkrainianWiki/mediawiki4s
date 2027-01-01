# Users in the link graph

The third of the four pieces that follow the [response-metadata design](2026-12-24-response-metadata-design.md):
[the link graph](2027-01-01-link-graph-design.md) joins answer fields with parameters by their
kinds, and a user is no kind yet.

Status: approved by the owner on 2027-01-01, without timestamps and tags.

## Why

The commonest step from an answer, from a change to its author, has no link. `mwx` takes it only
written out (`--then query list=usercontribs ucuser={user}`), help does not show it, and nothing
stops an IP address from being sent where an account is needed.

## Goals

- `mwx query list=recentchanges --then query list=usercontribs ucuser` takes each change's author.
- `mwx help` and `apidocs`' `Links` show which fields feed a user parameter.
- A bare parameter sends only the forms of user that it takes: an IP address, a temporary account
  or an imported author (`en>Example`) is left out of `userrights`' kind of parameter and counted.
- A field of another kind written into a user parameter (`ucuser={pageid}`) is refused, as it is
  for ids; a page's title is taken for user pages alone (see "A page's title").

## Non-goals

- **Timestamps.** Of the 35 time parameters, 31 are the start or the end of a list and the others
  belong to writes or a feed. Which of the two a row's time should fill is the person's intention,
  not a fact of the API, so a bare parameter could not choose. Written out it works today
  (`rvstart={timestamp}`).
- **Tags.** Seven read parameters of `core` take one, all typed `string`, and a row has many tags.
  `rctag={name}` after `list=tags` works today. Marking them would take a table by hand for little.
- **A user's id into a user parameter** (`#5`): a row with an id nearly always has the name, and
  `rcuser=#{userid}` can be written.
- **A user's page** (`User:Example`) from a name, or a name from a title: `titles=User:{user}` can
  be written.
- **New setter types.** The generated classes do not change.

## Approaches

1. **Two kinds, and the parameter's own forms (chosen).** `UserName` is an account's name
   (`list=users`' `name`), `Actor` whoever did something (`recentchanges`' `user`). The docs
   already give each user parameter the forms it takes, so the join needs no table for 37 of them.
2. **One kind, `User`.** Less to add, but a name that is always an account's would carry a
   condition it does not need, and the typed side already tells the two apart.
3. **A kind for each form** (name, IP address, …). An answer's key holds any of them, by the row,
   so no single kind would be right.

## Design

### The answer side

- `id-keys.tsv` takes the kinds `UserName` and `Actor`, and `ValueKind` gives them to the types
  `UserName` and `UserTarget.Actor`.
- Lines for every such field of the bindings: the `user` of recent changes, revisions, log entries,
  contributions, uploads and the abuse log, `compare`'s `fromuser` and `touser`, and the names of
  `users`, `allusers`, `userinfo` and `globaluserinfo`. `IdKeyCheck` then holds them both ways.
- Lines for lists without a binding whose rows name a user, for the chains: `blocks`,
  `watchlist`, `allimages`, `filearchive`, `protectedtitles`. The builder checks each key in
  MediaWiki's source. `protectedtitles`' is a `UserName`, since it comes from the `user` table.
- `blockedby` of `users` and `allusers` is an `Actor`: a suppressed global account is blocked by a
  user of another wiki.
- `allrevisions` and `alldeletedrevisions` hold theirs at `revisions[].user`.
- `user` is not made a key of every answer: it is not known to name a user in each.

### The request side

- The 37 parameters of type `user`, by their `userTypes`.
- Parameters typed `string` that take a user: `ususers`, `gususers`, `afluser`, and those of three
  writes (`createlocalaccount`, `deleteglobalaccount`, `setglobalaccountstatus`). A small table in
  `Links`, beside `OtherWiki`, gives their forms, and its spec holds it to the docs.

### The join

- A `UserName` feeds every user parameter without a condition, since each takes a name. It may be a
  temporary account's (`list=allusers` and `list=users` give those too, and their rows do not say
  so), which a parameter for names only refuses: the same known gap as an `Actor`'s below.
- `afluser` is the exception of both kinds: AbuseFilter leaves its filter out silently for a text
  that is no address and no valid name (`192.0.2.xxx`, `Old/name`) and answers everybody's log. Its
  condition takes valid names and addresses only, by the strictest settings a wiki may have.
- An `Actor` feeds them all too. Where a parameter does not take every form an actor can have
  (name, IP address, temporary account, imported author), the link carries a condition with the
  forms it does take.
- A key that holds a name of another wiki goes into `OtherWiki`.

### `mwx`

- **The condition** reads the form from the value by `UserTarget.parse`, and a temporary account
  from the row's `temp`, beside the value as `ns` is for titles. A row whose user the parameter
  does not take is left out and counted on stderr.
- **A temporary account in a row without `temp`** (`usercontribs`, `abuselog`, `blocks`,
  `filearchive`, and the names of `allusers`, `users` and `protectedtitles`) cannot be told from a
  name, since each wiki sets the form of those names, and is sent as one: a parameter that does not
  take it is refused by the wiki, for the whole batch. It is a known gap.
- **A row of `list=users` with `invalid`** names no user and is left out; one with `missing` stays.
- **After a generator** a row is a page, so the generator's own user is no candidate; a prop's is.
- **Which field a bare parameter takes:** the rule stays, and for a user parameter `name` counts as
  named like it beside `user`. So after `list=users`, `ucuser` takes `name` and not `blockedby`.
- **A hidden user** has no `user` key, so its row is left out, as any row without the field.

### A page's title (the owner's decision, 2027-01-02)

- `ususers={title}` after `list=embeddedin einamespace=2` is a real use: the users whose pages have
  a template. So a page's title written alone into a user parameter is accepted, for user pages
  only; refusing it, as this design first did, took that away, and sending every title would read the
  article "Example" as the user "Example".
- **Which rows:** those with `ns` 2 and a title without `/`. Every other one is left out and
  counted. A title whose row has no `ns` of its own (`search`'s `redirecttitle`) is refused before
  anything is sent, with the reason. A bare user parameter still never takes a title.
- **What is sent:** the name after the first colon, which ends the prefix in any language. With the
  prefix some consumers read it wrong: `UserDef` asks `isTemp` of the text as it stands, and
  AbuseFilter `IPUtils::isIPAddress`. `getCanonical`, which `ususers` and `gususers` use, reads both.
- **The forms hold:** `User:192.0.2.1` is an address, left out of a parameter for accounts only. A
  page of a name in another namespace (`User:Talk:Example`) is sent, and the wiki refuses it.
- **The prefix doubled** (`User:User:Example`, `Benutzer:Benutzer:Example`) is left out: the wiki
  would take the second one off too and read the user "Example", whose page this is not. Another
  alias of the namespace there is a known gap.

### What changes for a user of `mwx`

- New bare parameters, and lines in the help.
- A chain that writes `{user}` or `{name}` alone into a title's or an id's parameter is refused
  now: a user's name is not a page's title. `titles=User:{user}` still works.

### Pull requests

1. The kinds, the lines and the regenerated `docs.json`, with `apidocs` reading the new kinds.
2. The join, the condition, `mwx`'s choice and help, and the documents.

What every bare parameter takes after every read is listed before and after, as for #310: nothing
but user parameters, and the refusals above, may change.

## Left to the builder

- The names of the condition and of the table.
- How the help words the forms ("an account only").
- Whether a field read from several keys (`user`, `anon`, `temp`) records its kind in
  `Fields.keyed` or in the helpers that read actors.
