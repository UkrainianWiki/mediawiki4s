# Decisions and known gaps of `mediawiki4s-model`

A new decision or gap goes here.

## Known gaps

- `TitleCodec` leaves percent sequences, relative paths, bidi marks and talk-namespace rules to the server and is more lenient than it; it applies the 255-byte limit (512 for `Special:`). It leaves a first `ß` as it is, as Wikimedia's wikis do, where a wiki without their setting writes `Ss`; a codec made of parts (`TitleCodec(namespaces, …)`, the one of a file of page texts too) knows a language's own first letters (`İ` on a Turkish wiki) only by `forLanguage`. An IPv6 address of a user page stays as written, where MediaWiki writes it out in capitals, and so does a second `:` after an interwiki prefix (`meatball::a`), which MediaWiki drops.
