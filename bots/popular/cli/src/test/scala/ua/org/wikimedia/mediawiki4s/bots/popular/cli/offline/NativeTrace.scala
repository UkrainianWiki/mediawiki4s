package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.nio.file.{Files, Path}

/** Records the native executable's reachability metadata: the bot's jar goes through every scenario
  * under the kit's tracing agent, which writes what the runs reached by name (reflection,
  * resources). `sbt botsPopularCli/nativeTrace` runs it; the file is never written by hand.
  */
object NativeTrace:

  /** `{the kit's folder} {the bot's jar} {the folder of the fonts} {the metadata's folder}`. */
  def main(args: Array[String]): Unit =
    args.toVector.map(Path.of(_)) match
      case Vector(kit, jar, fonts, metadata) =>
        NativeCheck.exit(record(kit, jar, fonts, metadata), "the metadata is recorded")
      case _ =>
        val usage = "give the kit's folder, the jar, the folder of the fonts and the metadata's"
        NativeCheck.exit(Vector(usage), "")

  private def record(kit: Path, jar: Path, fonts: Path, metadata: Path): Vector[String] =
    Files.createDirectories(metadata)
    Folders.temporary { folder =>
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

  private val MetadataFile = "reachability-metadata.json"
