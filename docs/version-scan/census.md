A census taken on 18 December 2026, by hand: one read-only request per site, with the project's
User-Agent. It is copied into each report verbatim and is no part of the scan: the report's
reproducibility does not cover it.

The site lists came from WikiApiary: its ten most active wikis
(<https://wikiapiary.com/wiki/Statistics>), and member wikis of its fifteen largest farms
(<https://wikiapiary.com/wiki/Farm:Farms>). The versions came from the sites themselves
(`meta=siteinfo`'s `generator`, or Special:Version), because WikiApiary's own version data is years
old. It claims 1.23.16 for a wiki that runs 1.45.6.

- Of 32 sites asked, 12 answered:
  - 1.39 ×1, 1.43 ×6 (Fandom and ShoutWiki among them), 1.45 ×1, 1.47 ×2 (Miraheze) and 1.48 ×2
    (Wikimedia);
  - none below 1.39.
- Twenty did not answer: seven refused the project's User-Agent with 403 or 406, and the rest had
  connection failures or unknown API paths.
- WikiApiary's counts of thousands of sites on 1.13 to 1.22, 1.37 and 1.39
  (<https://wikiapiary.com/wiki/Statistics#MediaWiki_branches_usage>) therefore describe its own
  stale records, not today's wikis.

W3Techs (<https://w3techs.com/technologies/details/cm-mediawiki/1>, 18 December 2026) gives each 1.x
version's share of the websites it knows to use MediaWiki: 1.48 0.4%, 1.47 1.0%, 1.46 12.6%, 1.45
6.8%, 1.44 3.7%, 1.43 25.6%, 1.42 2.8%, 1.41 3.4%, 1.40 2.0%, 1.39 7.3%, 1.38 2.0%, 1.37 1.8%, 1.36
1.5%, 1.35 5.6%, 1.34 2.7%, 1.33 1.8%, 1.32 1.4%, 1.31 3.5%, 1.30 1.6%, 1.29 0.9%, 1.28 1.2%, 1.27
1.4%, and 9.4% on 1.13 to 1.26. Summed: 65.6% on 1.39 or later, 76.5% on 1.35 or later, 85.9% on
1.31 or later. Its per-site records lag too: it lists UESP on 1.32.6
(<https://w3techs.com/sites/info/uesp.net>), which runs 1.35.14 by its own
<https://en.uesp.net/wiki/Special:Version>. Since wikis upgrade and do not go back, each share of
the newer versions is a lower bound. W3Techs counts websites, not wikis: a farm is one site, and
Wikimedia's wikis make 1.48 only 0.4%.

MediaWiki's lifecycle (<https://www.mediawiki.org/wiki/Version_lifecycle>): 1.43 is the previous
long-term-support release; 1.47 is the current one (30 November 2026 until November 2029); 1.48 is
what Wikimedia's sites run (`1.48.0-wmf.9` on 18 December 2026). Pywikibot's current stable line
(11.x) supports MediaWiki 1.31 to 1.46, and its development line (12.0) 1.33 to 1.48
(<https://doc.wikimedia.org/pywikibot/master/compatibility.html>).
