val ProjectUrl = "https://github.com/UkrainianWiki/mediawiki4s"
val OrgAccount = "UkrainianWiki"

inThisBuild(
  List(
    organization := "ua.org.wikimedia",
    homepage := Some(url(ProjectUrl)),
    licenses := List(License.GPL3_or_later),
    developers := List(
      Developer(OrgAccount, OrgAccount, "", url(s"https://github.com/$OrgAccount"))
    ),
    scmInfo := Some(ScmInfo(url(ProjectUrl), s"scm:git:$ProjectUrl.git")),
    versionScheme := Some("early-semver"),
    scalacOptions ++= Seq("-java-output-version", "21")
  )
)

ThisBuild / scalaVersion := "3.9.0"

val SttpVersion = "4.0.22"
val ScalaTestVersion = "3.2.20"
val CatsEffectVersion = "3.7.0"
val Fs2Version = "3.13.0"
val ZioVersion = "2.1.25"
val PekkoVersion = "1.1.3"
val OxVersion = "1.1.3"
val DeclineVersion = "2.6.2"
val CommonsCompressVersion = "1.28.0"
val FastCsvVersion = "4.4.1"
// BSD-2, with native code for the common systems and no dependency of its own.
val ZstdJniVersion = "1.6.0-3"
val JenaVersion = "6.4.0"
// Only the core of Jetty, without servlets: the server of the wikitext API and of the bots' pages.
val JettyVersion = "12.1.16"
// The annotations that tell Kotlin what is never null: javac alone needs them.
val JSpecifyVersion = "1.0.0"
val MariadbVersion = "3.5.3"
// The slf4j API that jena-arq brings; the replicas' tests take its silent logger.
val Slf4jVersion = "2.0.18"

// Live-API tests (Integration) and disposable-container tests (Container) run only on request.
lazy val integrationSettings = Seq(
  Test / testOptions ++= Seq(
    "MEDIAWIKI4S_INTEGRATION" -> "ua.org.wikimedia.mediawiki4s.Integration",
    "MEDIAWIKI4S_CONTAINER" -> "ua.org.wikimedia.mediawiki4s.Container",
    "MEDIAWIKI4S_REPLICA" -> "ua.org.wikimedia.mediawiki4s.Replica"
  ).collect {
    case (variable, tag) if !sys.env.get(variable).contains("1") =>
      Tests.Argument(TestFrameworks.ScalaTest, "-l", tag)
  }
)

// The shared model (packages id, title and record): depends on no library, JSON included, so that
// dump and database modules and the tables can use it without core (its codecs are core's
// json.IdCodecs).
lazy val model = project
  .in(file("model"))
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-model",
    description := "Shared data model of mediawiki4s: ids, titles, namespaces and page, revision, file and account records, without HTTP or JSON"
  )

// A parser of wikitext of our own, in which every node is a span of the source. Pure, on the shared
// model; its specs read cases and trees in JSON (ujson) and unpack the archives of two other
// parsers' test suites (commons-compress).
lazy val wikitextCore = project
  .in(file("wikitext/core"))
  .dependsOn(model)
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-wikitext",
    description := "A parser of wikitext for mediawiki4s: a page's templates and links as spans of its source",
    libraryDependencies ++= Seq(
      "com.lihaoyi" %% "ujson" % "4.4.1" % Test,
      "org.apache.commons" % "commons-compress" % CommonsCompressVersion % Test,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// The parser for programs in Java and Kotlin: Java's own types over `wikitextCore`, in Java. Its specs
// compare the two, and read what wikis say of themselves with core; its JUnit tests, in Java too, use
// it as a program does. The plugin sets the version of JUnit that it was built with.
lazy val wikitextJava = project
  .in(file("wikitext/java"))
  .dependsOn(wikitextCore % "compile->compile;test->test", core % Test)
  .settings(
    compatSettings,
    styleChecks,
    javaArtifact,
    name := "mediawiki4s-wikitext-java",
    description := "The parser of wikitext of mediawiki4s for programs in Java and Kotlin",
    libraryDependencies ++= Seq(
      "org.jspecify" % "jspecify" % JSpecifyVersion % CompileOnly,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test,
      "com.github.sbt.junit" % "jupiter-interface" % JupiterKeys.jupiterVersion.value % TestOnly,
      "org.junit.jupiter" % "junit-jupiter" % JupiterKeys.junitJupiterVersion.value % TestOnly
    )
  )

// A page's templates expanded without a wiki, by the parser above; its specs read the wiki's own
// description of itself with core.
lazy val wikitextExpand = project
  .in(file("wikitext/expand"))
  .dependsOn(wikitextCore, core % Test)
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-wikitext-expand",
    description := "The templates of a wikitext page expanded without a wiki, for mediawiki4s",
    libraryDependencies ++= Seq(
      "com.lihaoyi" %% "ujson" % "4.4.1" % Test,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// What languages are called in all languages: files alone, for a caller who wants them.
lazy val wikitextLanguageNames = project
  .in(file("wikitext/language-names"))
  .dependsOn(wikitextExpand)
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-wikitext-language-names",
    description := "What languages are called in each language, as on Wikimedia's wikis, for mediawiki4s",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// The Lua modules of a wiki (Scribunto) run without it, by a Lua 5.1 of our own; its specs read
// cases in JSON and unpack Lua's own test suite.
lazy val wikitextLua = project
  .in(file("wikitext/lua"))
  .dependsOn(
    wikitextExpand % "compile->compile;test->test",
    wikitextCore % "test->test",
    wikitextLanguageNames % Test
  )
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-wikitext-lua",
    description := "The Lua modules of a wikitext page run without a wiki, for mediawiki4s",
    libraryDependencies ++= Seq(
      "com.lihaoyi" %% "ujson" % "4.4.1" % Test,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// What the Lua modules of a page take from Wikidata, from a source that the caller gives.
lazy val wikitextWikidata = project
  .in(file("wikitext/wikidata"))
  .dependsOn(wikitextLua % "compile->compile;test->test")
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-wikitext-wikidata",
    description := "What the Lua modules of a wikitext page take from Wikidata, without a wiki, for mediawiki4s",
    libraryDependencies ++= Seq(
      "com.lihaoyi" %% "ujson" % "4.4.1",
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// A formula in TeX as the MathML of the extension Math, on no library; its specs read cases in JSON
// and the extension's own tests, fetched as the test suites of the parsers are.
lazy val wikitextMath = project
  .in(file("wikitext/math"))
  .dependsOn(wikitextCore % "test->test")
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-wikitext-math",
    description := "Formulas in TeX as the MathML that MediaWiki writes, made without a wiki, for mediawiki4s",
    libraryDependencies ++= Seq(
      "com.lihaoyi" %% "ujson" % "4.4.1" % Test,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// The HTML of a page, made of its expanded text as MediaWiki's classic parser makes it; its specs
// read cases in JSON.
lazy val wikitextHtml = project
  .in(file("wikitext/html"))
  .dependsOn(
    wikitextExpand % "compile->compile;test->test",
    wikitextMath,
    wikitextCore % "test->test",
    wikitextLua % Test,
    wikitextWikidata % Test
  )
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-wikitext-html",
    description := "The HTML of a wikitext page made without a wiki, for mediawiki4s",
    libraryDependencies ++= Seq(
      "com.lihaoyi" %% "ujson" % "4.4.1" % Test,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// MediaWiki's `action=parse` and `action=expandtemplates` answered by the modules above, without
// HTTP; apidocs has the parameters that a request may have.
lazy val wikitextApi = project
  .in(file("wikitext/api"))
  .dependsOn(
    wikitextExpand % "compile->compile;test->test",
    wikitextHtml % "compile->compile;test->test",
    wikitextLanguageNames,
    wikitextLua,
    wikitextWikidata,
    extWikibase,
    apidocs,
    core % "compile->compile;test->test"
  )
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-wikitext-api",
    description := "Answers to the requests of MediaWiki's API that render wikitext, made without a wiki, for mediawiki4s",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// The API above behind HTTP, for one wiki whose templates it asks for: a program to run.
lazy val wikitextServer = project
  .in(file("wikitext/server"))
  .dependsOn(wikitextApi % "compile->compile;test->test", cli)
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-wikitext-server",
    publish / skip := true,
    Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.wikitext.server.Main"),
    botJar,
    assembly / assemblyJarName := "mediawiki4s-wikitext-server.jar",
    libraryDependencies ++= Seq(
      "org.eclipse.jetty" % "jetty-server" % JettyVersion,
      // Jetty logs through slf4j: what fails is told by the server itself.
      "org.slf4j" % "slf4j-nop" % Slf4jVersion % Runtime,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// What parser-features/ asks of the modules above: their answers to its cases. Not published, so it
// may read cases with what their tests have for that.
lazy val wikitextTools = project
  .in(file("wikitext/tools"))
  .dependsOn(
    wikitextHtml % "compile->test",
    wikitextLua % "compile->test",
    wikitextWikidata % "compile->test",
    wikitextLanguageNames,
    core,
    dumpsPages % "compile->compile;test->test"
  )
  .settings(
    compatNotPublished,
    styleChecks,
    name := "mediawiki4s-wikitext-tools",
    publish / skip := true,
    // Of its own JVM: in one that sbt has used for long, Java may name a time zone otherwise.
    fork := true,
    run / baseDirectory := (ThisBuild / baseDirectory).value,
    Test / baseDirectory := (ThisBuild / baseDirectory).value,
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

lazy val wikitext = project
  .in(file("wikitext"))
  .aggregate(
    wikitextCore,
    wikitextJava,
    wikitextExpand,
    wikitextLanguageNames,
    wikitextLua,
    wikitextWikidata,
    wikitextMath,
    wikitextHtml,
    wikitextApi,
    wikitextServer,
    wikitextTools
  )
  .settings(compatNotPublished, publish / skip := true)

// Tables: a row described once as typed columns, written as a text table, TSV, wikitext, HTML, CSV
// or JSON and read back from CSV or TSV by its header. The base module depends on nothing; CSV and
// JSON are modules of their own, so a tool takes FastCSV or ujson only with the format it uses.
lazy val tablesCore = project
  .in(file("tables/core"))
  .dependsOn(model)
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-tables",
    description := "Tables for mediawiki4s: typed columns written as a text table, TSV, wikitext or HTML, and read back by header",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

lazy val tablesCsv = project
  .in(file("tables/csv"))
  .dependsOn(tablesCore)
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-tables-csv",
    description := "CSV for mediawiki4s tables, written and read through FastCSV",
    libraryDependencies ++= Seq(
      "de.siegmar" % "fastcsv" % FastCsvVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val tablesJson = project
  .in(file("tables/json"))
  .dependsOn(tablesCore)
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-tables-json",
    description := "JSON lines and JSON arrays for mediawiki4s tables, through ujson",
    libraryDependencies ++= Seq(
      "com.lihaoyi" %% "ujson" % "4.4.1",
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val tables = project
  .in(file("tables"))
  .aggregate(tablesCore, tablesCsv, tablesJson)
  .settings(compatNotPublished, publish / skip := true)

// The last released version. None until the first release; the release task sets it.
val CompatBaseline: Option[String] = sys.props.get("mediawiki4s.compat.baseline").orElse(None)

// MiMa (class files) and TASTy-MiMa (signatures) against the baseline; both succeed on an empty set.
lazy val compatSettings = Seq(
  mimaPreviousArtifacts := {
    val (org, module) = (organization.value, moduleName.value)
    CompatBaseline.map(version => org %% module % version).toSet
  },
  tastyMiMaPreviousArtifacts := mimaPreviousArtifacts.value,
  tastyMiMaVersionOverride := Some("1.4.1"),
  tastyMiMaTastyQueryVersionOverride := Some("1.10.0"),
  tastyMiMaConfig ~= (_.withMoreArtifactPrivatePackages(
    java.util.Arrays.asList("ua.org.wikimedia.mediawiki4s")
  ))
)

// Libraries that a project is compiled with and that its POM does not name.
lazy val CompileOnly = config("compile-only").hide

// Libraries of a project's tests that its POM does not name either, as it does those in `Test`.
lazy val TestOnly = config("test-only").hide

// An artifact written in Java, after `compatSettings`: its name has no Scala version, MiMa asks for it
// so, and it has no TASTy. javac and javadoc take no warning.
lazy val javaArtifact = Seq(
  crossPaths := false,
  ivyConfigurations ++= Seq(CompileOnly, TestOnly),
  Compile / unmanagedClasspath ++=
    update.value.select(configurationFilter(CompileOnly.name)).map(Attributed.blank),
  // A spec that reads the annotations sees none without their classes.
  Test / unmanagedClasspath ++=
    update.value
      .select(configurationFilter(CompileOnly.name | TestOnly.name))
      .map(Attributed.blank),
  Compile / javacOptions := Seq("--release", "21", "-Xlint:all", "-Werror"),
  Compile / doc / javacOptions := Seq("--release", "21", "-Xdoclint:all", "-Werror", "-quiet"),
  mimaPreviousArtifacts := {
    val (org, module) = (organization.value, moduleName.value)
    CompatBaseline.map(version => org % module % version).toSet
  },
  tastyMiMaPreviousArtifacts := Set.empty
)

// Unpublished projects have no baseline: both gates pass on them without analysing.
lazy val compatNotPublished = Seq(
  mimaPreviousArtifacts := Set.empty,
  tastyMiMaPreviousArtifacts := Set.empty
)

lazy val core = project
  .in(file("api/core"))
  .dependsOn(model)
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-core",
    description := "MediaWiki Action API client for Scala 3: request pipeline, query engine, session and typed module bindings",
    // sbt forbids core(test) -> testkit -> core, so core's tests compile the kit's sources
    Test / unmanagedSourceDirectories +=
      (ThisBuild / baseDirectory).value / "api" / "testkit" / "src" / "main" / "scala",
    Test / unmanagedResourceDirectories += (ThisBuild / baseDirectory).value / "snapshots",
    // open-enums.tsv, against which GeneratedSetBehaviours pins every generated ParamMeta.open
    Test / unmanagedResourceDirectories +=
      (ThisBuild / baseDirectory).value / "codegen" / "src" / "main" / "resources",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "core" % SttpVersion,
      "com.softwaremill.sttp.client4" %% "upickle" % SttpVersion,
      // core reads and writes JSON itself (the models' readers, json.IdCodecs), not only through sttp
      "com.lihaoyi" %% "upickle" % "4.4.1",
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val testkit = project
  .in(file("api/testkit"))
  .dependsOn(core)
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-testkit",
    description := "Scripted sttp backend and fixtures for testing code that uses mediawiki4s"
  )

lazy val cats = project
  .in(file("api/integrations/cats"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-cats",
    description := "fs2 streams and a cats-effect runtime for mediawiki4s",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "cats" % SttpVersion,
      "org.typelevel" %% "cats-effect" % CatsEffectVersion,
      "co.fs2" %% "fs2-core" % Fs2Version,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val zio = project
  .in(file("api/integrations/zio"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-zio",
    description := "ZIO streams and runtime for mediawiki4s",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "zio" % SttpVersion,
      "dev.zio" %% "zio" % ZioVersion,
      "dev.zio" %% "zio-streams" % ZioVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val pekko = project
  .in(file("api/integrations/pekko"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-pekko",
    description := "Pekko Streams sources for mediawiki4s",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "pekko-http-backend" % SttpVersion,
      "org.apache.pekko" %% "pekko-stream" % PekkoVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val ox = project
  .in(file("api/integrations/ox"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-ox",
    description := "Ox flows for mediawiki4s in direct style",
    libraryDependencies ++= Seq(
      "com.softwaremill.ox" %% "core" % OxVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// Extension packs: modules that a MediaWiki extension adds, generated from a set recorded from the
// wiki named in the set's set.json. Their tests reuse core's (GeneratedSetBehaviours, the kit).
lazy val extWikibase = project
  .in(file("api/ext-wikibase"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-ext-wikibase",
    description := "Wikibase modules for mediawiki4s, generated from a wikidata.org snapshot",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

lazy val extWikimedia = project
  .in(file("api/ext-wikimedia"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-ext-wikimedia",
    description := "Wikimedia extension modules for mediawiki4s, generated from snapshots of commons.wikimedia.org and en.wikipedia.org",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

lazy val extWikisource = project
  .in(file("api/ext-wikisource"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-ext-wikisource",
    description := "Wikisource's ProofreadPage modules for mediawiki4s, generated from an en.wikisource.org snapshot",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// Unpublished generator of request-parameter classes from the paraminfo snapshots in snapshots/.
lazy val codegen = project
  .in(file("codegen"))
  .settings(
    compatNotPublished,
    styleChecks,
    name := "mediawiki4s-codegen",
    publish / skip := true,
    Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.codegen.Main"),
    Compile / run / fork := true,
    Compile / run / baseDirectory := (ThisBuild / baseDirectory).value,
    Test / unmanagedResourceDirectories += (ThisBuild / baseDirectory).value / "snapshots",
    // LocaleSpec changes the JVM's default locale: the generator's specs run in a JVM of their own,
    // one suite after another, started in the locale of sbt's JVM.
    Test / fork := true,
    // the forked tests compare generated text with the repository root, not with `codegen/`
    Test / baseDirectory := (ThisBuild / baseDirectory).value,
    Test / javaOptions ++= Seq("user.language", "user.country")
      .flatMap(key => sys.props.get(key).map(value => s"-D$key=$value")),
    libraryDependencies ++= Seq(
      "com.lihaoyi" %% "ujson" % "4.4.1",
      "com.softwaremill.sttp.client4" %% "core" % SttpVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// sbt "snapshotParamInfo core" records snapshots/core from its source (see snapshots/core/set.json).
addCommandAlias("snapshotParamInfo", "codegen/run snapshot")

// sbt "snapshotGroups core" records snapshots/core/groups.json: which parameters of each module
// exclude each other, probed in the running container as its admin (MEDIAWIKI4S_CONTAINER=1 and
// the variables of scripts/mediawiki-container.sh env); it writes to that wiki, never another.
addCommandAlias("snapshotGroups", "codegen/run snapshot-groups")

// sbt snapshotTables records snapshots/tables: the schema files that its sources.tsv lists and the
// CREATE TABLE of every table in the wikis' dumps.
addCommandAlias("snapshotTables", "codegen/run snapshot-tables")

// sbt generateModules writes every set under snapshots/ to its output directories and the dump
// tables of snapshots/tables to dumps, then the sets' examples as code (apidocsGen), then formats.
addCommandAlias("generateModules", "codegen/run generate; apidocsGen/run; scalafmtAll")

// sbt coverageReport writes docs/coverage.md: modules reachable, with generated parameters, typed.
addCommandAlias("coverageReport", "codegen/run coverage")

// sbt compatCheck compares the binary and TASTy interfaces with CompatBaseline (docs/compatibility.md).
addCommandAlias("compatCheck", "mimaReportBinaryIssues; tastyMiMaReportIssues")

// sbt testOthers runs the tests of every project that is in neither "bots/test" nor "wikitext/test": the
// three parts of "test", for CI's three machines. A new project is in one of them by itself.
lazy val testOthers = taskKey[Unit]("Runs the tests of the projects outside bots and wikitext")

testOthers := (Test / test)
  .all(
    ScopeFilter(
      inAggregates(LocalProject("root")) --
        inAggregates(LocalProject("bots")) -- inAggregates(LocalProject("wikitext"))
    )
  )
  .value

// The API's own documentation of every generated module, read at run time from the docs resources
// that sbt generateModules writes to api/apidocs/src/main/resources (one docs.json per set), its
// text as plain text or Markdown, a request as code over the generated classes, and the check of a
// request against the recorded parameters.
lazy val apidocs = project
  .in(file("api/apidocs"))
  // core's tests for TypedBindingsSpec, which finds the bindings through core's BindingStyle; the
  // packs only for the tests: the generated examples of their sets build their classes.
  .dependsOn(
    core % "compile->compile;test->test",
    extWikibase % Test,
    extWikimedia % Test,
    extWikisource % Test
  )
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-apidocs",
    description := "Help text, code names, snippets and error explanations for the MediaWiki API modules of mediawiki4s",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// Unpublished: writes MediaWiki's examples of every set, as code through apidocs' Snippet, to
// apidocs' test sources (generated/{Set}Examples.scala), where ExamplesSpec compiles and checks
// them. sbt generateModules runs it after the generator has written the docs resources.
lazy val apidocsGen = project
  .in(file("api/apidocs/gen"))
  .dependsOn(apidocs)
  .settings(
    compatNotPublished,
    styleChecks,
    name := "mediawiki4s-apidocs-gen",
    publish / skip := true,
    Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.apidocs.gen.WriteExamples"),
    Compile / run / fork := true,
    Compile / run / baseDirectory := (ThisBuild / baseDirectory).value,
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// Unpublished: the snippets of the READMEs and the migration guide, compiled and never run, those of
// Java too.
lazy val examples = project
  .in(file("examples"))
  .dependsOn(
    core % "compile->compile;test->test",
    cats,
    extWikibase,
    extWikimedia,
    pageviews,
    cache,
    wikitextCore,
    wikitextJava,
    wikitextExpand,
    wikitextLanguageNames,
    wikitextLua,
    wikitextWikidata,
    wikitextMath,
    wikitextHtml,
    wikitextApi,
    dumpsCategories,
    dumpsHistory,
    dumpsPages,
    dumpsWikidata,
    replicas,
    apidocs,
    // MwxReadmeSpec runs the tool on cli's recording streams
    cli % "compile->compile;test->test"
  )
  .settings(
    compatNotPublished,
    styleChecks,
    // The compiler's checks only: the snippets are the documents' code, which Scalafix's rules
    // (named numbers, explicit result types) would make harder to read; the spec is checked.
    Compile / scalafix / unmanagedSources := Seq.empty,
    name := "mediawiki4s-examples",
    publish / skip := true,
    Test / fork := true,
    // DocSnippetsSpec reads the READMEs and docs/ from the repository root
    Test / baseDirectory := (ThisBuild / baseDirectory).value,
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// The checks of the code style (CONTRIBUTING.md, "Code style"; docs/code-style-tooling.md): the
// compiler's, fatal, on main code all of them, on tests those that ScalaTest's matchers and DSL do
// not trip (an assertion is a value, and a spec's registrations are not transitively initialised);
// and SemanticDB for scalafix's semantic rules. Every project but the aggregates uses them;
// `examples` leaves its main code out of Scalafix, and the bots add their own (`botsChecks`).
lazy val styleChecks = Seq(
  semanticdbEnabled := true,
  Compile / scalacOptions ++= Seq(
    "-deprecation",
    "-feature",
    "-unchecked",
    "-Wunused:all",
    "-Wvalue-discard",
    "-Wnonunit-statement",
    "-Wimplausible-patterns",
    "-Wsafe-init",
    "-Wshadow:all",
    "-Wrecurse-with-default",
    "-Werror"
  ),
  // Test's options extend Compile's.
  Test / scalacOptions --= Seq(
    "-Wvalue-discard",
    "-Wnonunit-statement",
    "-Wsafe-init"
  ),
  // Scalafix: the shared .scalafix.conf on main code, .scalafix-test.conf on tests.
  Test / scalafixConfig := Some((ThisBuild / baseDirectory).value / ".scalafix-test.conf")
)

// The bots' own checks on their main code: Scalafix's shared file and two more rules, and every
// interpolated value that is not a String written out (`${level.toString}`), so that no case class
// reaches a line of text by accident in a bot that masks what it prints.
lazy val botsChecks = Seq(
  Compile / scalafixConfig := Some((ThisBuild / baseDirectory).value / "bots" / ".scalafix.conf"),
  Compile / scalacOptions += "-Wtostring-interpolated",
  // Tests interpolate endpoints and values freely, as in every other project.
  Test / scalacOptions -= "-Wtostring-interpolated"
)

// The reusable command-line layer (terminal, masking, signals, exit statuses) and the mwx tool, a raw
// API explorer with troubleshooting tools; direct style on Wiki[Identity].
lazy val cli = project
  .in(file("api/cli"))
  .dependsOn(
    core % "compile->compile;test->test",
    apidocs,
    cache,
    extWikibase,
    extWikimedia,
    extWikisource,
    tablesCsv,
    tablesJson
  )
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-cli",
    description := "Command-line layer and the mwx tool for the MediaWiki API, on mediawiki4s",
    Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.cli.mwx.Main"),
    // SuggestLocaleSpec changes the JVM's default locale: the specs run in a JVM of their own, one
    // suite after another, started in the locale of sbt's JVM.
    Test / fork := true,
    Test / javaOptions ++= Seq("user.language", "user.country")
      .flatMap(key => sys.props.get(key).map(value => s"-D$key=$value")),
    libraryDependencies ++= Seq(
      "com.monovore" %% "decline" % DeclineVersion,
      // The API of slf4j 2, which sttp's caching (of --cache) logs through: `Main` names its own
      // no-operation provider, so mwx says nothing of logging, and no logger is forced on users.
      "org.slf4j" % "slf4j-api" % Slf4jVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// The unpublished bots: shared helpers, and the oversight bot, which reads and writes global accounts
// through the Wikimedia pack. Nothing published depends on them.
lazy val botsCommon = project
  .in(file("bots/common"))
  .dependsOn(core % "compile->compile;test->test", ox, cli)
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-common",
    publish / skip := true,
    libraryDependencies ++= Seq(
      // The plural rules of CLDR for the bots' texts (`Messages`); no dependencies of its own.
      "net.xyzsd.plurals" % "cldr-plural-rules" % "48.2",
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val botsOversight = project
  .in(file("bots/oversight"))
  .dependsOn(botsCommon % "compile->compile;test->test", cli, extWikimedia)
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-oversight",
    publish / skip := true,
    Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.bots.oversight.Main"),
    run / fork := true,
    run / connectInput := true,
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// The wikis' database dumps: a table's rows as they stream, the dumps' runs, and the HTTP client of
// Wikimedia's dump and analytics services, in direct style. What is built on the tables is a module
// of its own, so a tool takes it only when it uses it.
lazy val dumpsCore = project
  .in(file("dumps/core"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-dumps",
    description := "Database dumps of Wikimedia wikis for mediawiki4s: a table's rows as they stream, and the dumps' runs",
    libraryDependencies ++= Seq(
      "org.apache.commons" % "commons-compress" % CommonsCompressVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val dumpsCategories = project
  .in(file("dumps/categories"))
  .dependsOn(dumpsCore % "compile->compile;test->test")
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-dumps-categories",
    description := "The category graph of a wiki, read from a run of its database dumps, for mediawiki4s",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

lazy val dumpsHistory = project
  .in(file("dumps/history"))
  .dependsOn(dumpsCore % "compile->compile;test->test")
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-dumps-history",
    description := "The edits of a wiki, read from Wikimedia's monthly edit history files, for mediawiki4s",
    libraryDependencies ++= Seq(
      "org.apache.commons" % "commons-compress" % CommonsCompressVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val dumpsPages = project
  .in(file("dumps/pages"))
  .dependsOn(dumpsCore % "compile->compile;test->test")
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-dumps-pages",
    description := "The text of a wiki's pages, read from Wikimedia's content file exports, for mediawiki4s",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

lazy val dumpsWikidata = project
  .in(file("dumps/wikidata"))
  // The renderer's module in the tests alone: the store must answer as its texts of entities do.
  .dependsOn(dumpsCore % "compile->compile;test->test", wikitextWikidata % "test->compile")
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-dumps-wikidata",
    description := "The items of Wikidata's dump, and a store of those that chosen wikis use, for mediawiki4s",
    libraryDependencies ++= Seq(
      "com.github.luben" % "zstd-jni" % ZstdJniVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val dumps = project
  .in(file("dumps"))
  .aggregate(dumpsCore, dumpsCategories, dumpsHistory, dumpsPages, dumpsWikidata, pageviews)
  .settings(compatNotPublished, publish / skip := true)

// Wikimedia's wiki replicas and a tool's own database on Toolforge, over plain JDBC, in direct style.
lazy val replicas = project
  .in(file("database/replicas"))
  .dependsOn(
    core % "compile->compile;test->test",
    dumpsCore,
    // The API's answers that the live spec compares with.
    extWikimedia % "test->compile"
  )
  .settings(
    compatSettings,
    styleChecks,
    integrationSettings,
    name := "mediawiki4s-replicas",
    description := "Typed lookups on Wikimedia's wiki replicas, and a tool's own database on Toolforge, for mediawiki4s",
    libraryDependencies ++= Seq(
      "org.mariadb.jdbc" % "mariadb-java-client" % MariadbVersion,
      // The driver logs each error of a server, else to the console: silent in the tests alone.
      "org.slf4j" % "slf4j-nop" % Slf4jVersion % Test,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val database = project
  .in(file("database"))
  .aggregate(replicas)
  .settings(compatNotPublished, publish / skip := true)

// Page views: Wikimedia's analytics API and one wiki's part of the pageview dumps, in direct style.
lazy val pageviews = project
  .in(file("dumps/pageviews"))
  .dependsOn(core % "compile->compile;test->test", dumpsCore)
  .settings(
    compatSettings,
    integrationSettings,
    styleChecks,
    name := "mediawiki4s-pageviews",
    description := "Page views of Wikimedia wikis for mediawiki4s: the analytics API and one wiki's part of the pageview dumps",
    libraryDependencies ++= Seq(
      "com.softwaremill.ox" %% "core" % OxVersion,
      // The tests pack files with it; what unpacks them is dumpsCore's.
      "org.apache.commons" % "commons-compress" % CommonsCompressVersion % Test,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// A wiki's answers kept in a folder, as a backend that is asked only for what is not there. A module
// of its own, since sttp's caching backend brings jsoniter-scala and the slf4j API.
lazy val cache = project
  .in(file("api/cache"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    compatSettings,
    styleChecks,
    name := "mediawiki4s-cache",
    description := "Keeps the answers of a MediaWiki API in a folder, so that mediawiki4s sends no read twice",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "caching-backend" % SttpVersion,
      // sttp's caching logs through slf4j: nothing is logged here, and no line says so.
      "org.slf4j" % "slf4j-nop" % Slf4jVersion % Test,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// The popular-articles bot: the most read articles of a wiki over a period. It writes to a
// wiki only when asked to publish and to confirm. The engine, without a `main`, argument reading or
// console.
lazy val botsPopular = project
  .in(file("bots/popular/core"))
  .dependsOn(
    botsCommon % "compile->compile;test->test",
    dumpsCore % "compile->compile;test->test",
    pageviews,
    extWikibase,
    tablesCore,
    tablesCsv
  )
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-popular",
    publish / skip := true,
    // The cards' text widths from the fonts' own tables, without AWT (FontMeasure).
    libraryDependencies += "org.apache.pdfbox" % "fontbox" % "3.0.8",
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// The local web server of the bots that have a page: the guard, the requests and answers, and the
// desktop's browser.
lazy val botsUi = project
  .in(file("bots/ui"))
  .dependsOn(botsCommon % "compile->compile;test->test")
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-ui",
    publish / skip := true,
    libraryDependencies ++= Seq(
      "org.eclipse.jetty" % "jetty-server" % JettyVersion,
      // Jetty logs through slf4j: what fails is told by the server itself.
      "org.slf4j" % "slf4j-nop" % Slf4jVersion % Runtime,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// The popular bot's local web UI, on the engine.
lazy val botsPopularUi = project
  .in(file("bots/popular/ui"))
  .dependsOn(botsPopular % "compile->compile;test->test", botsUi % "compile->compile;test->test")
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-popular-ui",
    publish / skip := true,
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// The popular bot's command line: decline, `Main` and the one jar.
lazy val botsPopularCli = project
  .in(file("bots/popular/cli"))
  .dependsOn(
    botsPopular % "compile->compile;test->test",
    botsPopularUi,
    cli,
    // The dump files made in memory (DumpBytes), for the offline stand-in of the sites.
    pageviews % "test->test"
  )
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-popular-cli",
    publish / skip := true,
    Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.bots.popular.cli.Main"),
    run / fork := true,
    // OfflineRunSpec starts the bot from the class path of the JVM it runs in.
    Test / fork := true,
    libraryDependencies ++= Seq(
      // As for botsUi, whose Runtime libraries do not come with it into the jar.
      "org.slf4j" % "slf4j-nop" % Slf4jVersion % Runtime,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    ),
    botJar,
    assembly / assemblyJarName := "mediawiki4s-popular.jar",
    nativeExecutable
  )

// The metrics bot: an affiliate's year counted from a register of its activities. It only reads. The
// engine, without a `main`, argument reading or console; dumpsCore for the client of the hashtag tool,
// dumpsHistory for the edits, read from the monthly files in one pass and not page by page.
lazy val botsMetrics = project
  .in(file("bots/metrics/core"))
  .dependsOn(
    botsCommon % "compile->compile;test->test",
    cache % "compile->compile;test->test",
    dumpsCore,
    dumpsHistory % "compile->compile;test->test",
    extWikimedia,
    extWikisource,
    replicas % "compile->compile;test->test",
    tablesCore,
    tablesCsv,
    wikitextCore
  )
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-metrics",
    publish / skip := true,
    libraryDependencies ++= Seq(
      // sttp's caching logs through slf4j: nothing is logged, and no line says that there is no logger.
      "org.slf4j" % "slf4j-nop" % Slf4jVersion % Runtime,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// The metrics bot's local page, on the engine: the project's folder and the run in progress.
lazy val botsMetricsUi = project
  .in(file("bots/metrics/ui"))
  .dependsOn(botsMetrics % "compile->compile;test->test", botsUi % "compile->compile;test->test")
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-metrics-ui",
    publish / skip := true,
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// The metrics bot's command line: decline, `Main` and the one jar with the page (`metricsPage`);
// dumpsCore for the cache's folder and the source of the history files.
lazy val botsMetricsCli = project
  .in(file("bots/metrics/cli"))
  .dependsOn(botsMetrics % "compile->compile;test->test", botsMetricsUi, cli, dumpsCore)
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-metrics-cli",
    publish / skip := true,
    Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.bots.metrics.cli.Main"),
    run / fork := true,
    libraryDependencies ++= Seq(
      // As for botsMetrics, whose Runtime libraries do not come with it into the jar.
      "org.slf4j" % "slf4j-nop" % Slf4jVersion % Runtime,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    ),
    botJar,
    assembly / assemblyJarName := "mediawiki4s-metrics.jar",
    pageOfMetrics
  )

lazy val metricsPage =
  taskKey[File]("The metrics bot's page, built by npm: the folder to put on a class path")

/** The metrics bot's page (`bots/metrics/web`), built only for the jar and for `run`, so that
  * nothing else needs Node, and only when a file of it changed since it was built last.
  */
lazy val pageOfMetrics: Seq[Setting[?]] = Seq(
  metricsPage := {
    val web = (ThisBuild / baseDirectory).value / "bots" / "metrics" / "web"
    val dist = web / "dist"
    val log = streams.value.log
    val built = FileFunction.cached(
      streams.value.cacheDirectory / "page",
      FilesInfo.hash,
      FilesInfo.hash
    ) { _ =>
      npm(web, log, "ci", "--ignore-scripts", "--no-fund", "--no-audit")
      npm(web, log, "run", "build")
      dist.allPaths.filter(_.isFile).get().toSet
    }
    val sources = IO.listFiles(web).toSet -- Set(dist, web / "node_modules")
    built(sources.flatMap(_.allPaths.filter(_.isFile).get()))
    dist
  },
  assembly / fullClasspath += Attributed.blank(metricsPage.value),
  Compile / run / fullClasspath := (Runtime / fullClasspath).value :+
    Attributed.blank(metricsPage.value),
  Compile / run := Defaults
    .runTask(
      Compile / run / fullClasspath,
      Compile / run / mainClass,
      Compile / run / runner
    )
    .evaluated
)

/** Runs npm in `folder`. */
def npm(folder: File, log: Logger, words: String*): Unit = {
  import scala.sys.process.{Process, ProcessLogger}
  val program = if (scala.util.Properties.isWin) "npm.cmd" else "npm"
  val status =
    try Process(program +: words, folder) ! ProcessLogger(line => log.info(line))
    catch {
      case _: java.io.IOException =>
        throw new MessageOnlyException("the metrics page needs Node 26 and npm")
    }
  if (status != 0)
    throw new MessageOnlyException(s"npm ${words.mkString(" ")} failed ($status)")
}

lazy val nativeImage = taskKey[File]("The popular bot as an executable that needs no Java")
lazy val nativeTrace = taskKey[Unit]("Record the executable's reachability metadata")

/** The folder of the native image kit, as `GRAALVM_HOME` gives it. */
def nativeKit(): File =
  sys.env.get("GRAALVM_HOME").map(file).getOrElse {
    throw new MessageOnlyException(
      "set GRAALVM_HOME to the folder of a Liberica Native Image Kit (bots/popular/README.md)"
    )
  }

/** The manifest linked into the executable for Windows, as native.yml does it too. */
def windowsOptions(manifest: File): Seq[String] =
  Seq("/MANIFEST:EMBED", s"/MANIFESTINPUT:${manifest.getPath}")
    .map(option => s"-H:NativeLinkerOption=$option")

/** The popular bot's native executable (`nativeImage`), the metadata it needs (`nativeTrace`, whose
  * file is committed) and the jar of its check (`Test/assembly`), which CI runs beside each
  * target's executable.
  */
lazy val nativeExecutable: Seq[Setting[?]] = Seq(
  nativeImage := {
    val folder = target.value / "native"
    IO.delete(folder)
    IO.createDirectory(folder)
    val windows = scala.util.Properties.isWin
    val command = Seq(
      (nativeKit() / "bin" / (if (windows) "native-image.cmd" else "native-image")).getPath,
      s"@${(baseDirectory.value / "native-image.args").getPath}"
    ) ++ (if (windows) windowsOptions(baseDirectory.value / "windows.manifest") else Nil) ++ Seq(
      "-jar",
      assembly.value.getPath,
      "-o",
      (folder / "popular").getPath
    )
    val status = scala.sys.process.Process(command).!(streams.value.log)
    if (status != 0) throw new MessageOnlyException(s"native-image failed ($status)")
    folder / (if (windows) "popular.exe" else "popular")
  },
  nativeTrace := Def.taskDyn {
    val cache = sys.env.get("XDG_CACHE_HOME").map(file).getOrElse(Path.userHome / ".cache")
    val metadata = (Compile / resourceDirectory).value /
      "META-INF" / "native-image" / "ua.org.wikimedia" / "popular"
    val words = Seq(
      nativeKit(),
      assembly.value,
      cache / "mediawiki4s" / "pageviews" / "fonts",
      metadata
    ).map(path => '"' + path.getPath + '"').mkString(" ")
    (Test / runMain).toTask(
      s" ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline.NativeTrace $words"
    )
  }.value
) ++ inConfig(Test)(baseAssemblySettings) ++ Seq(
  Test / assembly / assemblyOutputPath := target.value / "popular-native-check.jar",
  Test / assembly / mainClass :=
    Some("ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline.NativeCheck"),
  Test / assembly / test := {},
  Test / assembly / assemblyMergeStrategy := (assembly / assemblyMergeStrategy).value
)

/** One jar to run a bot with `java -jar` (`sbt {project}/assembly`); the project names it. CI's
  * test runs the tests.
  */
lazy val botJar: Seq[Setting[?]] = Seq(
  assembly / assemblyOutputPath := target.value / (assembly / assemblyJarName).value,
  assembly / mainClass := (Compile / mainClass).value,
  assembly / test := {},
  assembly / assemblyMergeStrategy := {
    case PathList("module-info.class")                            => MergeStrategy.discard
    case PathList("META-INF", "versions", _, "module-info.class") => MergeStrategy.discard
    // Libraries find their parts by these files: every line of each is kept.
    case PathList("META-INF", "services", _*) => MergeStrategy.filterDistinctLines
    // Only the Scala compiler reads these, a third of the jar. The published artifacts keep theirs.
    case other if other.endsWith(".tasty") => MergeStrategy.discard
    case PathList(path @ _*) if LicenceFiles.contains(path.last.toUpperCase) =>
      MergeStrategy.rename
    case other =>
      val default = (assembly / assemblyMergeStrategy).value
      default(other)
  }
)

/** The libraries' licence files, kept apart in a bot's jar (each renamed after its library). */
lazy val LicenceFiles =
  Set("LICENSE", "LICENSE.TXT", "LICENSE.MD", "NOTICE", "NOTICE.TXT", "NOTICE.MD", "COPYING")

// The topics tool: every link of a wiki's category tree decided by a written rulebook. It only
// reads. The engine, without a `main` or console.
lazy val botsTopics = project
  .in(file("bots/topics/core"))
  .dependsOn(
    botsCommon % "compile->compile;test->test",
    dumpsCategories % "compile->compile;test->test",
    dumpsWikidata % "compile->compile;test->test",
    extWikimedia,
    replicas,
    tablesCore
  )
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-topics",
    publish / skip := true,
    // The comparison with Jena sets the JVM's default locale: the specs run in a JVM of their own,
    // one suite after another, started in the locale of sbt's JVM.
    Test / fork := true,
    // They read the rules of bots/topics/rules from the repository's root.
    Test / baseDirectory := (ThisBuild / baseDirectory).value,
    Test / javaOptions ++= Seq("user.language", "user.country")
      .flatMap(key => sys.props.get(key).map(value => s"-D$key=$value")),
    libraryDependencies ++= Seq(
      // Parses the rules, which are SPARQL patterns.
      "org.apache.jena" % "jena-arq" % JenaVersion,
      // Jena logs through slf4j: nothing is logged, and no line says that there is no logger.
      "org.slf4j" % "slf4j-nop" % Slf4jVersion % Runtime,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )

// The topics tool's command line.
lazy val botsTopicsCli = project
  .in(file("bots/topics/cli"))
  // With the runtime dependencies, for the logger jena is given.
  .dependsOn(botsTopics % "compile->compile;runtime->runtime;test->test", cli)
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-topics-cli",
    publish / skip := true,
    Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.bots.topics.cli.Main"),
    run / fork := true,
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test,
    botJar,
    assembly / assemblyJarName := "mediawiki4s-topics.jar"
  )

// The public domain lists bot: the authors whose works become free on 1 January of a year, under
// Article 31 of Ukraine's copyright law. It only reads. The engine, without a `main` or console.
lazy val botsPublicDomain = project
  .in(file("bots/public-domain/core"))
  .dependsOn(
    botsCommon % "compile->compile;test->test",
    dumpsWikidata % "compile->compile;test->test",
    extWikibase,
    pageviews,
    tablesCore,
    wikitextCore,
    testkit % Test
  )
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-public-domain",
    publish / skip := true,
    // As the topics tool's: the specs run in a JVM of their own, started in the locale of sbt's JVM.
    Test / fork := true,
    Test / javaOptions ++= Seq("user.language", "user.country")
      .flatMap(key => sys.props.get(key).map(value => s"-D$key=$value")),
    libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
  )

// The public domain lists bot's command line.
lazy val botsPublicDomainCli = project
  .in(file("bots/public-domain/cli"))
  .dependsOn(botsPublicDomain % "compile->compile;runtime->runtime;test->test", cli)
  .settings(
    compatNotPublished,
    integrationSettings,
    styleChecks,
    botsChecks,
    name := "mediawiki4s-bots-public-domain-cli",
    publish / skip := true,
    Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.bots.publicdomain.cli.Main"),
    run / fork := true,
    libraryDependencies ++= Seq(
      // sttp's libraries may log through slf4j: nothing is logged, and no line says so.
      "org.slf4j" % "slf4j-nop" % Slf4jVersion % Runtime,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    ),
    botJar,
    assembly / assemblyJarName := "mediawiki4s-public-domain.jar"
  )

// Benchmarks of the hot paths of the page views and the dumps with JMH (sbt-jmh):
// `sbt "benchmarks/Jmh/run"`. Not published; the root aggregates it, so it compiles with the code
// it times.
lazy val benchmarks = project
  .in(file("benchmarks"))
  .dependsOn(pageviews)
  .enablePlugins(JmhPlugin)
  .settings(
    compatNotPublished,
    styleChecks,
    name := "mediawiki4s-benchmarks",
    publish / skip := true,
    // Maps compared with the collector's own (MapBenchmark), for the benchmarks only.
    libraryDependencies ++= Seq(
      "org.eclipse.collections" % "eclipse-collections" % "13.0.0",
      "it.unimi.dsi" % "fastutil" % "8.5.19",
      "com.carrotsearch" % "hppc" % "0.13.0"
    )
  )

lazy val bots = project
  .in(file("bots"))
  .aggregate(
    botsCommon,
    botsOversight,
    botsUi,
    botsPopular,
    botsPopularUi,
    botsPopularCli,
    botsMetrics,
    botsMetricsUi,
    botsMetricsCli,
    botsTopics,
    botsTopicsCli,
    botsPublicDomain,
    botsPublicDomainCli
  )
  .settings(compatNotPublished, publish / skip := true)

// The effect-library adapters live under api/integrations/; the aggregate itself is not published.
lazy val integrations = project
  .in(file("api/integrations"))
  .aggregate(cats, zio, pekko, ox)
  .settings(compatNotPublished, publish / skip := true)

// The API client's modules live under api/; the aggregate itself is not published.
lazy val api = project
  .in(file("api"))
  .aggregate(
    core,
    testkit,
    integrations,
    extWikibase,
    extWikimedia,
    extWikisource,
    cache,
    apidocs,
    apidocsGen,
    cli
  )
  .settings(compatNotPublished, publish / skip := true)

lazy val root = project
  .in(file("."))
  .aggregate(
    model,
    wikitext,
    tables,
    api,
    dumps,
    database,
    benchmarks,
    codegen,
    examples,
    bots
  )
  .settings(compatNotPublished, publish / skip := true)

// Extract dependency source jars to target/dep-sources/ as plain .scala/.java files.
lazy val extractDepSources = taskKey[File]("Extract dependency source jars to target/dep-sources")

extractDepSources := {
  val reports = Seq(
    (core / Test / updateClassifiers).value,
    (cats / Test / updateClassifiers).value,
    (zio / Test / updateClassifiers).value,
    (pekko / Test / updateClassifiers).value,
    (ox / Test / updateClassifiers).value,
    (botsCommon / Test / updateClassifiers).value
  )
  val outDir = target.value / "dep-sources"
  val log = streams.value.log
  IO.createDirectory(outDir)
  for {
    report <- reports
    config <- report.configurations
    module <- config.modules
    (art, file) <- module.artifacts
    if art.classifier.contains("sources") && file.exists()
  } {
    val m = module.module
    val dest = outDir / m.organization / s"${m.name}-${m.revision}"
    if (!dest.exists()) {
      IO.createDirectory(dest)
      IO.unzip(file, dest)
      log.info(s"Extracted ${m.name} ${m.revision}")
    }
  }
  outDir
}
