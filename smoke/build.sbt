// A consumer of the locally published artifacts, its own build and not a project of the root build:
// run it with -Dsmoke.scala={Scala version} -Dsmoke.version={published version} (CONTRIBUTING.md).
name := "mediawiki4s-smoke"
scalaVersion := sys.props("smoke.scala")
publish / skip := true
libraryDependencies ++= Seq("core", "testkit", "cats", "zio", "pekko", "ox", "ext-wikibase", "ext-wikimedia", "ext-wikisource", "apidocs", "cli", "dumps", "dumps-categories", "dumps-history", "dumps-pages", "dumps-wikidata", "pageviews", "cache", "wikitext", "wikitext-expand", "wikitext-language-names", "wikitext-lua", "wikitext-wikidata", "wikitext-math", "wikitext-html", "wikitext-api", "replicas", "tables", "tables-csv", "tables-json")
  .map(m => "ua.org.wikimedia" %% s"mediawiki4s-$m" % sys.props("smoke.version"))
// Written in Java: its name has no Scala version.
libraryDependencies += "ua.org.wikimedia" % "mediawiki4s-wikitext-java" % sys.props("smoke.version")
