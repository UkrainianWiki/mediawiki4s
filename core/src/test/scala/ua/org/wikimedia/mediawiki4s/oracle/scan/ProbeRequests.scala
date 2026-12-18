package ua.org.wikimedia.mediawiki4s.oracle.scan

import sttp.client4.Backend
import sttp.client4.DefaultSyncBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki

/** Sends every typed read binding's request ([[ExportBindingRequests]]) once, anonymously, to the
  * scan's container of one version and writes `target/version-scan/{version}/request-probe.json`.
  * Run with `sbt "core/Test/runMain ua.org.wikimedia.mediawiki4s.oracle.scan.ProbeRequests
  * {version} [{endpoint}]"`; the endpoint is the argument, else the scan's port
  * ([[ScanTarget.endpoint]]), never `MEDIAWIKI4S_CONTAINER_URL`. It fails by throwing, never by
  * `sys.exit`, because the main runs inside sbt's JVM.
  */
object ProbeRequests:

  val FileName = "request-probe.json"

  def main(args: Array[String]): Unit =
    val line = args.toVector match
      case Vector(version)           => run(version, None, sys.env, DefaultSyncBackend())
      case Vector(version, endpoint) => run(version, Some(endpoint), sys.env, DefaultSyncBackend())
      case _ => throw IllegalArgumentException("usage: ProbeRequests {version} [{endpoint}]")
    // The probe's one line of output, at the command's edge.
    println(line) // scalafix:ok DisableSyntax.println

  /** Checks the version, then that the wiki reports it, then probes and writes the file; gives the
    * line that counts the outcomes. Nothing is written of a wiki of another version.
    */
  def run(
      version: String,
      endpoint: Option[String],
      env: Map[String, String],
      backend: Backend[Identity]
  ): String =
    val directory = ScanTarget.directory(version)
    val wiki = Wiki(RequestProbe.config(ScanTarget.endpoint(endpoint, env)), backend)
    val mediawiki = ScanTarget.requireGenerator(wiki, version)
    val results =
      RequestProbe.probe(wiki, ExportBindingRequests.units(Placeholder.seeded(Placeholder.Started)))
    ScanJson.write(directory.resolve(FileName), RequestProbe.json(version, mediawiki, results))
    val counts = results.groupMapReduce((_, outcome) => RequestProbe.kind(outcome))(_ => 1)(_ + _)
    def count(kind: String): Int = counts.getOrElse(kind, 0)
    s"target/version-scan/$version/$FileName: ${results.size} requests, ${count("accepted")} " +
      s"accepted, ${count("warned")} warned, ${count("refused")} refused, " +
      s"${count("unreadable")} unreadable"
