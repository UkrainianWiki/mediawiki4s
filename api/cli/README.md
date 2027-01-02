# mediawiki4s-cli

[How to depend on it](../../README.md#install).

## mwx, the command line

`mediawiki4s-cli` holds `mwx`, a raw explorer of the Action API for a terminal, built on the other artifacts. It is not a typed client: it sends the module you name with the parameters you give and prints what the wiki answers, and it uses the recorded docs to read your words, check them and write them as code. Run it once with Coursier, `cs launch ua.org.wikimedia:mediawiki4s-cli_3:{version} -- {arguments}`, or install a launcher named `mwx` with Coursier's `bootstrap`, in a folder on your `PATH`:

```sh
cs bootstrap ua.org.wikimedia:mediawiki4s-cli_3:{version} -M ua.org.wikimedia.mediawiki4s.cli.mwx.Main -o ~/.local/bin/mwx
```

Below `mwx` stands for either; the shell completion needs the launcher, since its stubs call `mwx` itself. `mwx --version` prints the version, and `mwx --help` lists the commands, the options and every action; `mwx help {command}` shows one command, `mwx help {action}` an action's parameters, with the answer fields of other requests that feed each one and those of the action's own answer that feed other requests (`mwx help help` with a word, such as `modules=main`, those of MediaWiki's own `action=help`, whose name the command takes).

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

# keep the answers to reads in a folder for a day: the same read run again sends nothing
mwx query list=allpages aplimit=5 --cache=answers --cache-age=1d

# replay a request from a log's query string
mwx request 'action=query&list=allpages&aplimit=5'
```

A read prints its rows on stdout (`table` on a terminal, else `jsonl`; `json` and `csv` too) and a count on stderr. Without `--rows` or `--all` it prints the first answer and a resume token, which `--resume` takes on a later run of the same read: the same wiki (its api.php address, whether `--wiki` gives an alias, the host or the address, with the scheme and host in any case and with or without the default port or a fragment; http and https, another port or another path are other wikis), the same account (the user name the wiki reports after the login, whatever the credentials were, bot password, account or OAuth 2; none for an anonymous read or `--no-login`) and the same action and parameters, the output format and the row limit free to change (a token of another read is refused before the read is sent, right after the login when there is one, so it never skips rows of a read it does not belong to). The token's `read` is a hash of those inputs, none of them secret: whoever holds a token can test guesses of the wiki, the account and the parameters that printed it. Ctrl-C during a read lets the request in flight end, prints the rows read and the token (none when that request was the last), and exits with 130 (SIGTERM 143). A stdout that cannot be written (a closed pipe, a full disk) ends the read before its next request, the count leaves out the rows lost with it, and the run exits with 1 (with the signal's status when Ctrl-C or SIGTERM stopped it too, the lost output still said on stderr). `--raw` prints one row per answer as the wiki sent it. In every format a string, number or boolean under a key that names a token or a password, at any depth below it, is printed as `<redacted>`, so `mwx query meta=tokens` shows the token types but no token; under such a key only the description of an input is shown: in an object that is an AuthManager field descriptor (a `type` of AuthManager's field types and a `label`, as `authmanagerinfo` gives a password field), its `type`, `label`, `help`, `optional`, `sensitive` and `skippable`, spelled exactly so; anything else under such a key stays hidden. Elsewhere `tokentype` (exactly so) names a kind of token and its value is shown; any other name that names a token or a password (`passwordtype` too) is hidden. The library's retry notices (`maxlag`, rate limits) appear as `notice:` lines on stderr.

A write is a dry run: it prints the request it would send and sends nothing of the write (a login still happens when credentials are set), until `--confirm` is given (which needs credentials). `--rows`, `--all` and `--resume` are refused with a write, which reads one answer.

```sh
mwx edit title=Sandbox text='Hello' --wiki=example.org
mwx edit title=Sandbox text='Hello' --wiki=example.org --confirm
```

### Values from stdin

A placeholder in a parameter's value takes values from stdin, a line at a time: `{}` the whole line, `{field}` a field of a JSON line (`{a.b}` below it, `{a[]}` each value of an array); `\{` is a brace, and so is a run of two or more. It goes in any parameter but a text, a password and a raw one, a flag, and one that selects a module (`list`, `prop`, `meta`, `generator`, read before the placeholders), and blank lines are left out and the spaces around a line cut.

```sh
# a title per line: 50 to a request (500 with apihighlimits), each title sent once
printf 'Kyiv\nLviv\n' | mwx query prop=info titles={}
# a field of each JSON line, as another read prints them
mwx query list=categorymembers cmtitle=Category:Rivers --all -o jsonl | mwx query prop=info pageids={pageid} --all
mwx query list=recentchanges -o jsonl | jq -c 'select(.minor)' | mwx query prop=info revids={revid}
# in one run: a step after --then takes the rows of the step before it, a bare parameter by the
# link graph (revids takes each change's revid) and a {field} as written
mwx query list=recentchanges rctype=edit --then query prop=revisions rvprop=content revids
mwx query list=recentchanges --then query list=users usprop=editcount ususers
mwx query list=allimages --then query prop=imageinfo titles=File:{name}
```

A parameter of one value sends a request per line. The bound is the chain's own (`--rows`, `--all`, else the first answer): once it is reached stdin is read no further, and stderr says so when the chain was cut. To tell, a chain of one step reads one line more when nothing else shows more to come, and on a pipe that stays open it waits for that line, the end of stdin or Ctrl-C. Stderr gives each step's requests and rows, then the count. A bare parameter after `--then` (a word without `=` of a parameter that is not a flag) takes the field of the step before's rows that the recorded answer keys link to it: the one named like it (`revid` for `revids`, `title` for `cmtitle`, `user` or `name` for a user's parameter), else the one key of that step's module; a key nested in the module's answer (`redirlinks[].title` of `backlinks`) is passed over beside one of its kind that is not; none or several are refused with the candidates, to be written as `{field}`. It follows the link's conditions: a page's title reaches a file's or a category's parameter only in that namespace, with the prefix cut or added (the canonical `File:` and `Category:`), a user only in a form the parameter takes (`ucuser` takes an IP address and an imported author, `en>Example`; `ususers` only accounts; `afluser` only a name valid on any wiki), and stderr counts as left out each row that sends nothing (a field with an empty array, or none the link takes) and each value a condition drops from a row that sends others. A `{field}` the answer keys know must be of a kind the parameter takes (a page's `{title}` alone in a user parameter gives the user of each user page, without the prefix, and leaves out and counts subpages and other namespaces: `list=embeddedin eititle=Template:Example einamespace=2 --then query list=users ususers={title}`), and no field of another wiki (a global account's `merged[].id`, a language link's `title`) fills a parameter. The options stand before the first `--then` and hold for the whole chain, whose bound is its last step's. A chain only reads: a write, `--resume` and `--print-code` are refused, and so is a placeholder when stdin is a terminal; `--check` checks the step with a sample value and reads no stdin. A failed request is named with its step and parameters.

Credentials come only from the environment, never from the command line: `MEDIAWIKI4S_BOT_USER` with `MEDIAWIKI4S_BOT_PASSWORD`, `MEDIAWIKI4S_OAUTH2_TOKEN`, or `MEDIAWIKI4S_ACCOUNT_USER` with `MEDIAWIKI4S_ACCOUNT_PASSWORD`; `--no-login` ignores them, and a login over plain `http` to a host that is not loopback is refused. A secret parameter of a module (a password, for one) is given as the variable `MWX_{NAME}` of its upper-cased name, and a word that names one on the line is refused; a request that carries a secret (from `MWX_{NAME}`, or a replay's) is refused over plain `http` to a host that is not loopback, as a login is, when it would be sent (a read, or a write with `--confirm`; a dry run sends nothing and shows the secret as `<redacted>`). `token`, `format`, `formatversion`, `errorformat`, `assert` and `assertuser` are the library's own and are refused as words; `maxlag=` sets the configuration's `maxlag`. `--trace=bodies` shows the bodies too, and `mwx request` is the way to reach MediaWiki's own `action=help`, whose name the tool's `help` takes.

`--print-code` sends nothing and needs no wiki. It writes the request as a call of the library's typed bindings (`wiki.call(…)`, `wiki.pager(…)` or a `wiki.query` chain) when one sends that request, else, and always with `--print-code=raw`, over the generated params classes; a request of an extension pack's module is always written so. When `--print-code` falls back to the raw form it says why on stderr, as a Scala comment (`// mwx: stays raw: …`), so the output still compiles with both streams merged; `examples --print-code` puts that line above the example's code. A secret's value is written as `<redacted>`.

`mwx completion install {bash|zsh|fish}` writes the shell's completion stub, which asks the tool for the words by running `mwx __complete` (a TAB starts a JVM), so the `mwx` launcher above must be on the `PATH`. The facts the tool checks against, the parameters, their kinds, limits and values, are those recorded in the docs of `mediawiki4s-apidocs`, not those of the wiki you ask; `--unknown` sends what the docs do not know. The command line may change before 1.0.
