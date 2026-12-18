A census taken on 18 December 2026, by hand: one read-only request per site, with the project's
User-Agent. It is copied into each report verbatim and is no part of the scan: the report's
reproducibility does not cover it.

The site lists came from WikiApiary: its ten most active wikis, and member wikis of its fifteen
largest farms. The versions came from the sites themselves (`meta=siteinfo`'s `generator`, or
Special:Version), because WikiApiary's own version data is years old. It claims 1.23.16 for a wiki
that runs 1.45.6.

- Of 32 sites asked, 12 answered:
  - 1.39 ×1, 1.43 ×6 (Fandom and ShoutWiki among them), 1.45 ×1, 1.47 ×2 (Miraheze) and 1.48 ×2
    (Wikimedia);
  - none below 1.39.
- Twenty did not answer: seven refused the project's User-Agent with 403 or 406, and the rest had
  connection failures or unknown API paths.
- WikiApiary's counts of thousands of sites on 1.13 to 1.22, 1.37 and 1.39 therefore describe its
  own stale records, not today's wikis.

MediaWiki's lifecycle (mediawiki.org, Version lifecycle): 1.43 is the previous long-term-support
release; 1.47 is the current one (30 November 2026 until November 2029); 1.48 is what Wikimedia's
sites run (`1.48.0-wmf.9` on 18 December 2026). Pywikibot's current stable line (11.x) supports
MediaWiki 1.31 to 1.46, and its development line (12.0) 1.33 to 1.48.
