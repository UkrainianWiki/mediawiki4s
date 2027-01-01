#!/usr/bin/env bash
# Writes the table of the languages that the extension SyntaxHighlight of MediaWiki's image knows, for
# mediawiki4s-wikitext-html: a line for each name in small letters, with the name that Pygments has for
# it, first those of Pygments itself, then the older ones of GeSHi. Nothing else writes it. The
# container has no network.
#   highlight-languages.sh {out.tsv}
# Exit status: 0 done, 1 a failure, 2 a usage error. The file is written only when the status is 0.
set -euo pipefail

IMAGE=mediawiki:1.47

if [ "$#" -ne 1 ]; then
  echo "usage: scripts/highlight-languages.sh {out.tsv}" >&2
  exit 2
fi
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

docker run --rm -i --network none "$IMAGE" php -d display_errors=stderr > "$WORK/languages.tsv" << 'END'
<?php
$extension = '/var/www/html/extensions/SyntaxHighlight_GeSHi';
preg_match( "/'MW_VERSION', '([^']+)'/", file_get_contents( '/var/www/html/includes/Defines.php' ), $version );
require "$extension/includes/SyntaxHighlightGeSHiCompat.php";
$lexers = require "$extension/SyntaxHighlight.lexers.php";
$older = MediaWiki\SyntaxHighlight\SyntaxHighlightGeSHiCompat::getGeSHiToPygmentsMap();
echo '# Languages of SyntaxHighlight in MediaWiki ', $version[1],
	", written by scripts/highlight-languages.sh: name, Pygments' name\n";
ksort( $lexers, SORT_STRING );
ksort( $older, SORT_STRING );
foreach ( $lexers as $name => $_ ) {
	echo "$name\t$name\n";
}
foreach ( $older as $name => $lexer ) {
	if ( !isset( $lexers[$name] ) && isset( $lexers[$lexer] ) ) {
		echo "$name\t$lexer\n";
	}
}
END
if [ "$(wc -l < "$WORK/languages.tsv")" -lt 100 ]; then
  echo "highlight-languages: the table is too short" >&2
  exit 1
fi
cp "$WORK/languages.tsv" "$1"
