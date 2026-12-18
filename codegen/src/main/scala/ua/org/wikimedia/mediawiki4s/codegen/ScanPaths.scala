package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.Path

import scala.util.matching.Regex

/** Where a version scan keeps its files: `target/version-scan/{version}/` of the repository, never
  * `snapshots/`. A version is checked before any path is built from it.
  *
  * The version pattern is also kept in the scan's tests in core and in its scripts: `codegen`
  * depends on no project of the build and a script cannot share Scala, so each copy is pinned by
  * its own test.
  */
object ScanPaths:

  /** A minor version of the scan: 1.27 to 1.48. */
  val Version: Regex = raw"1\.(2[7-9]|3[0-9]|4[0-8])".r

  /** The folder of a version's `paraminfo` crawl. */
  val ParamInfo: String = "paraminfo"

  /** The manifest of a crawl, in place of a set's `set.json` and `manifest.json`. */
  val Manifest: String = "scan.json"

  val BindingRequests: String = "binding-requests.json"
  val RequestDiff: String = "request-diff.json"
  val RequestProbe: String = "request-probe.json"
  val Response: String = "response.json"
  val SetupFindings: String = "setup-findings.tsv"
  val Image: String = "image.txt"
  val UpFailed: String = "up-failed.txt"

  /** The folder of a version's response oracle output, a module file per observed module. */
  val ResponseOracle: String = "response-oracle"

  /** The newer prop values a version's response run asked, in its `response-oracle/` folder. */
  val NewerValues: String = "newer-values.json"

  /** The comparison of the response shapes, in `target/version-scan/`. */
  val Shapes: String = "shapes.md"
  val ShapesJson: String = "shapes.json"

  /** The version, if it is one of the scan; else a `CrawlError`. */
  def requireVersion(version: String): String =
    if Version.matches(version) then version
    else throw CrawlError(s"not a version of the scan: ${Shown(version)} (1.27 to 1.48)")

  /** `target/version-scan` of the repository. */
  def root(repo: Path): Path = repo.resolve("target").resolve("version-scan")

  /** `target/version-scan/{version}` of the repository; a version that is not one of the scan, or a
    * folder that would not be directly inside `root`, is refused.
    */
  def of(repo: Path, version: String): Path =
    val base = root(repo)
    val folder = base.resolve(requireVersion(version))
    if folder.normalize.getParent != base.normalize then
      throw CrawlError(s"not a version of the scan: ${Shown(version)} (1.27 to 1.48)")
    folder
