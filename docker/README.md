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

## The wiki replicas

The `Container` specs of `replicas` run against two MariaDB servers of their own, on the loopback ports `MEDIAWIKI4S_REPLICA_MAIN_PORT` (13306) and `MEDIAWIKI4S_REPLICA_LINKS_PORT` (13307), and cancel without them:
```bash
scripts/replica-container.sh up                  # Start and fill both servers
eval "$(scripts/replica-container.sh env)"       # Set MEDIAWIKI4S_CONTAINER=1, the ports and the generated account
sbt "replicas/testOnly *ContainerSpec"
scripts/replica-container.sh down                # Remove the servers and their data
```
The output of its `env` contains a password too: never print or save it.
