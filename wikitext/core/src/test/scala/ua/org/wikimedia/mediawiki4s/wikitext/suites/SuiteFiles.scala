package ua.org.wikimedia.mediawiki4s.wikitext.suites

import java.io.{ByteArrayInputStream, IOException, UncheckedIOException}
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{FileSystemException, Files, NoSuchFileException, Path, StandardCopyOption}
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.zip.GZIPInputStream

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.apache.commons.compress.archivers.tar.{TarArchiveEntry, TarArchiveInputStream}

/** The test files of other parsers and of Lua. They are downloaded once, at a pinned commit, into
  * the cache folder and never copied into the repository, since they hold whole pages that name
  * accounts.
  */
object SuiteFiles:

  /** The files below `root` in the packed folder at `archive`, which is `version` of it. `sha256`
    * is the [[hash]] they must have: that of the files and not of the archive, which a site may
    * pack anew.
    */
  final case class Suite(
      name: String,
      version: String,
      archive: URI,
      root: String,
      sha256: String
  )

  object Suite:
    /** The files of `folder` in a GitHub `repository` at `commit`. */
    def gitHub(
        name: String,
        repository: String,
        commit: String,
        folder: String,
        sha256: String
    ): Suite = Suite(
      name,
      commit,
      URI(s"https://codeload.github.com/$repository/tar.gz/$commit"),
      s"${repository.split('/').last}-$commit/$folder/",
      sha256
    )

  val MwParserFromHell: Suite = Suite.gitHub(
    name = "mwparserfromhell",
    repository = "earwig/mwparserfromhell",
    commit = "83758238bd392847816d269652e60eddc1561949",
    folder = "tests/tokenizer",
    sha256 = "f59ebb9236eee5f591cd4ca3fcbcb36dba1f5b31a96404fe36e91df764fa122e"
  )

  val Sweble: Suite = Suite.gitHub(
    name = "sweble-wikitext",
    repository = "rzo1/sweble-wikitext",
    commit = "8d0bb4aac52ce2a79687231b3a3c7052712aad3c",
    folder = "sweble-wikitext-components-parent/swc-parser-lazy/src/test/resources",
    sha256 = "5e10d5f9e0493cef24bc147dabe69db93a92accd3064166c462273cd8dc05484"
  )

  /** The tests of Lua itself. */
  val Lua: Suite = Suite(
    name = "lua",
    version = "5.1",
    archive = URI("https://www.lua.org/tests/lua5.1-tests.tar.gz"),
    root = "lua5.1-tests/",
    sha256 = "953c31930500b4fc811b9f42b35352e70db6e3bf494be04784ca2692ef44f13f"
  )

  /** The tests of Scribunto's libraries, at the commit of `scripts/extension-source.sh`. */
  val Scribunto: Suite = Suite.gitHub(
    name = "scribunto",
    repository = "wikimedia/mediawiki-extensions-Scribunto",
    commit = "dd9f03d3c410917c1c43b79efa830d8a4eb5135c",
    folder = "tests/phpunit/Engines/LuaCommon",
    sha256 = "b1e3af3830c0ed837d1ed67687f92fe824b018339b9421e11c9770f1802d2716"
  )

  /** Wikibase's tests of what it gives to modules, at the commit of `scripts/wikibase-files.sh`. */
  val Wikibase: Suite = Suite.gitHub(
    name = "wikibase",
    repository = "wikimedia/mediawiki-extensions-Wikibase",
    commit = "551f71f0ea5a44eb83663fe24cb13761ca9db330",
    folder = "client/tests/phpunit/integration/includes/DataAccess/Scribunto",
    sha256 = "7b7e0577484848eed1cf8611ad3e60e3ba23841e6e8f28c53bfba3a890c25f56"
  )

  /** MediaWiki's own tests of its parser, at the tag 1.47.1. */
  val MediaWiki: Suite = Suite(
    name = "mediawiki-parser-tests",
    version = "1.47.1",
    archive = URI(
      "https://gerrit.wikimedia.org/g/mediawiki/core/+archive/" +
        "5ed4906769d591101b6a19812102b8bfdee50528/tests/parser.tar.gz"
    ),
    root = "",
    sha256 = "8b42fc4bfd18b4ace240b4fe5ccf92401ab0eea2b51c23787a2d474930058018"
  )

  /** The formulas of the extension Math, at the commit of `scripts/extension-source.sh`. */
  val Math: Suite = Suite.gitHub(
    name = "math",
    repository = "wikimedia/mediawiki-extensions-Math",
    commit = "f2a0a12962950c1e1978239006b6690fbb8da1e7",
    folder = "tests/phpunit/integration/WikiTexVC",
    sha256 = "b0cd5899ea9c2fef66c89d28a088028c2852fd1f8c2086d7bcf5a4129be78cbd"
  )

  /** The tests of its extension Cite, at the last commit of the branch REL1_47: the same files as
    * in MediaWiki 1.47.1.
    */
  val Cite: Suite = Suite.gitHub(
    name = "cite",
    repository = "wikimedia/mediawiki-extensions-Cite",
    commit = "63e28d3506de494e40343654dc403e826e006089",
    folder = "tests/parser",
    sha256 = "b535d388f9fe93ee9fb4891f5d2b2b6afb62b2cc109014d0b9485e3994268dc6"
  )

  /** The tests of its extension Kartographer, at the commit of `scripts/extension-source.sh`. */
  val Kartographer: Suite = Suite.gitHub(
    name = "kartographer",
    repository = "wikimedia/mediawiki-extensions-Kartographer",
    commit = "f07cb83abaa84a4249204145085d597c3a790fa4",
    folder = "tests/parser",
    sha256 = "d5371341d66f99bfad5551a480f2439dd104d99b2d1bed109c4bddd959eb9a68"
  )

  /** The tests of its extension ParserFunctions, at the last commit of the branch REL1_47: the same
    * files as in MediaWiki 1.47.
    */
  val ParserFunctions: Suite = Suite.gitHub(
    name = "parserfunctions",
    repository = "wikimedia/mediawiki-extensions-ParserFunctions",
    commit = "4564102029dd6a58d3cd3f4e036cde83ddced40b",
    folder = "tests/parser",
    sha256 = "4456568171c0333bb49ff7d349f69d82ea11584eff353ad6d72745b3a9980afc"
  )

  /** The tests of its extension ImageMap, at a commit of the branch REL1_47: the same file as in
    * MediaWiki 1.47.1.
    */
  val ImageMap: Suite = Suite.gitHub(
    name = "imagemap",
    repository = "wikimedia/mediawiki-extensions-ImageMap",
    commit = "87bf6e54bb3368926ed3e3eb7a0137ba29d6ffa9",
    folder = "tests/parser",
    sha256 = "d6f51f4fe37787d27789ce3236a95c91dadbc10517f3ede36ae6a86e114c539b"
  )

  /** The tests of its extension Poem, at a commit of the branch REL1_47: the same file as in
    * MediaWiki 1.47.1.
    */
  val Poem: Suite = Suite.gitHub(
    name = "poem",
    repository = "wikimedia/mediawiki-extensions-Poem",
    commit = "e9b878bf3ebe72bd12a7f7f68074de66b32895c5",
    folder = "tests/parser",
    sha256 = "20dbe218a2fbd71ac4021dce1efe7876976e0f3f49709c1bbe6aa2e6df5019c0"
  )

  /** The tests of its extension SyntaxHighlight, at a commit of the branch REL1_47: the same file
    * as in MediaWiki 1.47.1.
    */
  val SyntaxHighlight: Suite = Suite.gitHub(
    name = "syntaxhighlight",
    repository = "wikimedia/mediawiki-extensions-SyntaxHighlight_GeSHi",
    commit = "19492d3b0887957a28d1465d4f975d4580b806de",
    folder = "tests/parser",
    sha256 = "dce223a7b333b54556c58f8d89137a10536c86cdf90f6cba4aa5a17fcdd8965f"
  )

  /** The tests of its extension LabeledSectionTransclusion, at a commit of the branch REL1_47,
    * which `scripts/extension-source.sh` has too.
    */
  val LabeledSections: Suite = Suite.gitHub(
    name = "labeled-sections",
    repository = "wikimedia/mediawiki-extensions-LabeledSectionTransclusion",
    commit = "4343d886b1d9c3cc80c894e9a4fafca379612b14",
    folder = "tests/parser",
    sha256 = "77d0a3db8645b66493f95bc38fc0fef014ee7bfd917c52018cec04cc625ec4d8"
  )

  /** The tests of its extension ProofreadPage, at the commit of `scripts/extension-source.sh`. */
  val ProofreadPage: Suite = Suite.gitHub(
    name = "proofreadpage",
    repository = "wikimedia/mediawiki-extensions-ProofreadPage",
    commit = "806cb9b3f6e0080f6618108e420c79f7c5b52990",
    folder = "tests/parser",
    sha256 = "e457515f2f4a2145a5836c102262a4f037a400ced6f278ba7acfe5dc7b4b86bd"
  )

  /** That of `core`'s `UserAgent.Default`: this module does not depend on `core`. */
  val UserAgent: String = "mediawiki4s/0.1 (https://github.com/UkrainianWiki/mediawiki4s)"

  /** The files of `suite` by their paths in its folder. */
  def load(suite: Suite): Map[String, Array[Byte]] = load(suite, cacheFolder(sys.env), download)

  /** The same from the folder `cache`, or, when they are not there as pinned, from `fetch`. */
  def load(suite: Suite, cache: Path, fetch: URI => Array[Byte]): Map[String, Array[Byte]] =
    val folder = cache.resolve(s"${suite.name}-${suite.version}")
    kept(folder)
      .filter(isPinned(suite, _))
      .getOrElse:
        val files = unpacked(suite, fetched(suite, fetch))
        if !isPinned(suite, files) then
          throw IllegalStateException(
            s"${suite.archive} holds ${files.size} files of ${suite.root}, but not the files " +
              s"that are pinned: their hash is ${hash(files)}"
          )
        keep(files, folder)
        files

  /** The SHA-256 of the sorted paths, each with the SHA-256 of its file. */
  def hash(files: Map[String, Array[Byte]]): String =
    val lines =
      files.toVector.sortBy((path, _) => path).map((path, file) => s"$path\t${sha(file)}\n")
    sha(lines.mkString.getBytes(UTF_8))

  def cacheFolder(env: Map[String, String]): Path =
    env
      .get("XDG_CACHE_HOME")
      .filter(_.nonEmpty)
      .fold(Path.of(sys.props("user.home"), ".cache"))(Path.of(_))
      .resolve("mediawiki4s")
      .resolve("suites")

  private def isPinned(suite: Suite, files: Map[String, Array[Byte]]): Boolean =
    hash(files) == suite.sha256

  private def sha(bytes: Array[Byte]): String =
    HexFormat.of.formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

  // The download

  private val ConnectTimeout = Duration.ofSeconds(30)
  private val AnswerTimeout = Duration.ofMinutes(5)
  private val Ok = 200

  private def download(uri: URI): Array[Byte] =
    val request =
      HttpRequest.newBuilder(uri).header("User-Agent", UserAgent).timeout(AnswerTimeout).build()
    Using.resource(HttpClient.newBuilder().connectTimeout(ConnectTimeout).build()): client =>
      val answer = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
      if answer.statusCode != Ok then throw IOException(s"HTTP status ${answer.statusCode}")
      answer.body

  private def fetched(suite: Suite, fetch: URI => Array[Byte]): Array[Byte] =
    try fetch(suite.archive)
    catch
      case e: IOException =>
        throw IllegalStateException(
          s"The tests of ${suite.name} could not be downloaded from ${suite.archive} ($e). " +
            "They are downloaded once and then kept: run the tests again with a network.",
          e
        )

  private def unpacked(suite: Suite, archive: Array[Byte]): Map[String, Array[Byte]] =
    Using.resource(TarArchiveInputStream(GZIPInputStream(ByteArrayInputStream(archive)))): tar =>
      Iterator
        .continually(Option(tar.getNextEntry))
        .takeWhile(_.isDefined)
        .flatten
        .filter(entry => entry.isFile && entry.getName.startsWith(suite.root))
        .map(entry => pathIn(suite, entry) -> tar.readAllBytes())
        .toMap

  private def pathIn(suite: Suite, entry: TarArchiveEntry): String =
    val path = entry.getName.stripPrefix(suite.root)
    if path.split('/').contains("..") || Path.of(path).isAbsolute then
      throw IllegalStateException(s"${suite.archive}: the path of a file leaves its folder")
    path

  // The cache

  /** The files of `folder`, `None` without one. Another build may be putting it in its place, so
    * what cannot be read is as good as missing.
    */
  private def kept(folder: Path): Option[Map[String, Array[Byte]]] =
    try
      Option.when(Files.isDirectory(folder)):
        filesIn(folder)
          .filter(Files.isRegularFile(_))
          .map(file =>
            folder.relativize(file).iterator.asScala.mkString("/") -> Files.readAllBytes(file)
          )
          .toMap
    catch case _: (IOException | UncheckedIOException) => None

  /** Writes the files beside `folder` and then moves them into its place, so that nobody sees a
    * part of them. Another build may have done the same meanwhile; then its files stay.
    */
  private def keep(files: Map[String, Array[Byte]], folder: Path): Unit =
    Files.createDirectories(folder.getParent)
    val work = Files.createTempDirectory(folder.getParent, ".part-")
    try
      val ours = work.resolve("new")
      files.foreach: (path, bytes) =>
        val file = ours.resolve(path)
        Files.createDirectories(file.getParent)
        Files.write(file, bytes)
      if Files.exists(folder) then
        // Another build may have moved it away first.
        try move(folder, work.resolve("old"))
        catch case _: NoSuchFileException => ()
      try move(ours, folder)
      catch case _: FileSystemException if Files.isDirectory(folder) => ()
    finally filesIn(work).reverse.foreach(Files.delete)

  private def move(from: Path, to: Path): Unit =
    Files.move(from, to, StandardCopyOption.ATOMIC_MOVE): Unit

  /** `folder` and all that is in it, a folder before its files. */
  private def filesIn(folder: Path): Vector[Path] =
    Using.resource(Files.walk(folder))(_.iterator().asScala.toVector)
