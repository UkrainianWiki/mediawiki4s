Tables of [Math](https://github.com/wikimedia/mediawiki-extensions-Math), MediaWiki's extension for formulas, at the commit
`f2a0a12962950c1e1978239006b6690fbb8da1e7` of its branch `REL1_47`. They are under the GNU General Public
License, version 2 or later (`COPYING`).

- `texutil.json`, unchanged: the commands of TeX that it knows and what it makes of each.
- `mathvariant.json`, unchanged: the letters of each font.
- `chemistry.tsv`: the state machines by which it reads chemistry (`MhchemStateMachines.php`), a line for each
  transition: machine, state, pattern, actions, next state, flags. The extension has them from
  [mhchemParser](https://github.com/mhchem/mhchemParser) 4.2.2, which is under the Apache License 2.0
  (`LICENSE.mhchemParser-ts.txt`). The package `wikitext.math.chem` does in Scala what its other files do.

Written by `scripts/math-files.sh` alone.
