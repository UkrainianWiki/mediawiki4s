package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.nio.file.{Files, Path}

/** Records the native executable's reachability metadata: the bot's jar goes through every scenario
  * under the kit's tracing agent, which writes what the runs reached by name (reflection,
  * resources). `sbt botsPopularCli/nativeTrace` runs it; the file is never written by hand.
  */
object NativeTrace:

  /** `{the kit's folder} {the bot's jar} {the folder of the fonts} {the metadata's folder}`. */
  def main(args: Array[String]): Unit =
    val Array(kit, jar, fonts, metadata) = args.map(Path.of(_))
    Files.createDirectories(metadata)
    val problems = Folders.temporary { folder =>
      // Recorded apart and copied when whole, so that a failed run leaves the old file.
      val recorded = folder.resolve("metadata")
      val program = Program.traced(kit, jar, recorded)
      val outputs = NativeCheck.offline(fonts, folder)(Scenarios.run(program, _, folder))
      if outputs.problems.isEmpty then
        Files.write(
          metadata.resolve(MetadataFile),
          Files.readAllBytes(recorded.resolve(MetadataFile))
        )
      outputs.problems
    }
    problems.foreach(System.err.println)
    sys.exit(if problems.isEmpty then 0 else 1)

  private val MetadataFile = "reachability-metadata.json"
