# The containers of the tests

## MediaWiki

The write and session specs tagged `Container` run against a disposable MediaWiki in Docker, only with `MEDIAWIKI4S_CONTAINER=1`:
```bash
scripts/mediawiki-container.sh up                # Start the container (loopback only), print the endpoint
eval "$(scripts/mediawiki-container.sh env)"     # Set MEDIAWIKI4S_CONTAINER=1, the endpoint and the generated bot and account credentials
sbt test                                         # Now with the Container specs
scripts/mediawiki-container.sh down              # Remove the container and its data
```
The output of `env` contains a password: never print or save it.

`MEDIAWIKI4S_CONTAINER_WIKIS` (1 to 3, default 1) is how many wikis `up` starts: wiki `n` is the service `mediawiki` (`n` = 1), `mediawiki2` or `mediawiki3` (compose profile `more`), named `ExampleWiki`, `ExampleWiki2` or `ExampleWiki3`, on the loopback port `MEDIAWIKI4S_CONTAINER_PORT` (8080), `MEDIAWIKI4S_CONTAINER_PORT2` (8081) or `MEDIAWIKI4S_CONTAINER_PORT3` (8082). Each wiki gets the same accounts and rights (`ExampleAdmin` in a `suppress` group with a bot password of the bot's grants, `ExampleVandal` and `ExamplePatroller` with bot passwords of their own, and the response oracle's `ExampleOracle`, `ExampleOracleBlocked`, `ExampleOracleHidden` and `ExampleOraclePartial` in a group `oracle` with `noratelimit`, their bot passwords with `highvolume`; the language prefixes `de` and `fr` make `[[de:…]]` a language link), and `env` prints every running wiki's variables, wiki `n` ≥ 2 with every name ending in `_{n}` (`MEDIAWIKI4S_CONTAINER_URL_2`, `MEDIAWIKI4S_CONTAINER_BOT_PASSWORD_3`). `down` removes all three. `OversightContainerSpec` runs only with three wikis up (it cancels unless `MEDIAWIKI4S_CONTAINER_3` is set, and a missing variable of a wiki fails at once naming it); the other Container specs use the first wiki:
```bash
MEDIAWIKI4S_CONTAINER_WIKIS=3 scripts/mediawiki-container.sh up
eval "$(scripts/mediawiki-container.sh env)"
sbt "botsOversight/testOnly *OversightContainerSpec"
scripts/mediawiki-container.sh down
```
`scripts/mediawiki-container.sh findings` prints what the first wiki's install recorded as missing from its version (`{kind}\t{detail}` lines; nothing when it recorded nothing). `--scan` (before or after the command) acts on the version scan's wiki instead: the compose project `mediawiki4s-version-scan`, one wiki (`ExampleWiki`) on the loopback port `MEDIAWIKI4S_SCAN_PORT` (8090), whatever `MEDIAWIKI4S_CONTAINER_WIKIS` says; its `up` refuses to start while that project has a container or cannot be listed. `--version {v}` (with `up` only; 1.27 to 1.48) picks the image `mediawiki:{v}`, or for 1.48 the local `mediawiki4s-scan/mediawiki:1.48` (`scripts/version-scan.sh image`, never pulled); without `--scan` it is refused while the everyday project has a container or cannot be listed, so the developer's wiki is never replaced by another version. The script's exit status: 0 done, 2 a usage error, 3 an `up` refused before compose's `up` ran (a container in the way, a project that cannot be listed, the 1.48 image not built), so nothing was started; 1 any other failure, every failure of `up` once compose's `up` has run among them (it may have started containers: run `down`). `scripts/version-scan.sh` reads 2 and 3 from its `up` as "nothing started": it records nothing, takes nothing down and stops. Its trace mode (`MEDIAWIKI4S_CONTAINER_TRACE=1`, the commands printed, none run) is what `ContainerScriptSpec` runs.

## Made-up rows through MediaWiki's code

`scripts/binding-rows.sh` finds what a list module answers by giving made-up rows to MediaWiki's own PHP. No spec needs it, and CI does not run it. Each call has a container of its own (`mediawiki4s-binding-rows-{number}`, no network, no port, six CPUs), which it removes, also when it fails or is stopped. After `kill -9` nothing removes it: it ends by itself within two hours, or with `docker rm -f`. Two runs of `facts` for the same module at a time write the same file, and the later one stays.

```bash
scripts/binding-rows.sh facts logevents usercontribs   # Write target/binding-rows/query+{module}.json
scripts/binding-rows.sh check logevents                # Ask for each field and group with its own prop values only
scripts/binding-rows.sh self-test                      # Both, with known answers; about seven minutes
```

The facts are key names, types, states, counts and column names, never a value. `check` reads `codegen/src/main/resources/bindings/core/query+{module}.tsv`, or the file of that name in the folder after `--files`. It prints what a selection reads otherwise than a request for everything does (`hidden.userhidden: true as absent`), and then ends with status 1. It does so too for a file that it can't check whole: a key that no row has, a name in `default` that is no group, a nested key without the line of the key that it is in, or one inside a key that the tool does not open (log parameters, `opaque` below). A selection with a prop value that a reader may not ask for (`patrolled`) is left out for that reader. Where nothing differs and nothing stayed unchecked, it writes `# checked: {fingerprint}` into the file, which the generator asks for; a selection that no reader may ask for, and a key that the module's file names in `unseen`, are unchecked. Otherwise an old fingerprint is gone, and so is `# checked: no, {reason}` when there was a difference.

The tool is in [mediawiki/rows](mediawiki/rows). `columns.tsv` and `MadeUp.php` hold what is kept by hand once for all modules: the kinds of the columns, the rows, their values and the common rules about impossible rows. `modules/{module}.php` holds what one module needs:

| Member | Holds |
|---|---|
| `rowMethod` | the method that makes one row, or null: then there are only real requests |
| `rowCode` | the code whose statements and conditions are counted: functions by file, or the texts of its first line (`from`) and of the line after it (`to`) |
| `columns` | the columns of a row given to the method, by their names in the query: `table.column`, or `from`, `joined` (a left join, so null too) and `values` |
| `prepare` | sets the properties that the module computes for all rows at once |
| `never` | the impossible rows: the reason, which names what in MediaWiki rules the row out, and the rule. It has to hold for imports and maintenance scripts too; where older versions may have written such a row, the reason says so |
| `unreachable` | the lines and outcomes of `rowCode` that no row can reach (`{file}:{line}`, `{file}:{line} false`), each with the reason. The facts list them apart and do not count them as not run; one that did run fails the run |
| `unseen` | the keys of the metadata file that no row can have, each with the reason; `check` then prints them instead of failing |
| `errors` | the errors that MediaWiki gives for possible rows, a part of the text each, with the reason; any other one fails the run |
| `scenarios` | the rows of the database that a request needs, and its parameters; `with` names those that bring keys of their own (`activeusers`), and the facts name them at such a key |
| `opaque`, `refused`, `params` | keys whose content is data; the prop values that a reader may not ask for; what every request of the method needs |

What it found and what it cannot reach: [the note](../docs/research/2027-01-02-binding-rows.md).

## The wiki replicas

The `Container` specs of `replicas` run against two MariaDB servers of their own, on the loopback ports `MEDIAWIKI4S_REPLICA_MAIN_PORT` (13306) and `MEDIAWIKI4S_REPLICA_LINKS_PORT` (13307), and cancel without them:
```bash
scripts/replica-container.sh up                  # Start and fill both servers
eval "$(scripts/replica-container.sh env)"       # Set MEDIAWIKI4S_CONTAINER=1, the ports and the generated account
sbt "replicas/testOnly *ContainerSpec"
scripts/replica-container.sh down                # Remove the servers and their data
```
The output of its `env` contains a password too: never print or save it.
