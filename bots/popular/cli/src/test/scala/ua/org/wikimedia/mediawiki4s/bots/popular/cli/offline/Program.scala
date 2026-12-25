package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.popular.cli.Main

/** A way to start the bot: `command` gives the words before the bot's own, with the `-D` settings
  * where that way takes them.
  */
final case class Program(name: String, command: Vector[String] => Vector[String])

object Program:

  private val MainClass = Main.getClass.getName.stripSuffix("$")

  /** The `java` this check runs on. */
  private val Java = Path.of(System.getProperty("java.home"), "bin", "java").toString

  /** From the classes on `path`. */
  def classes(path: String): Program =
    Program("classes", settings => (Java +: settings) ++ Vector("-cp", path, MainClass))

  /** The bot's jar, on the Java this check runs on. */
  def jar(file: Path): Program =
    Program("jar", settings => (Java +: settings) ++ Vector("-jar", file.toString))

  /** The jar on the kit's Java under the tracing agent, which adds what it sees to `metadata`. */
  def traced(kit: Path, file: Path, metadata: Path): Program =
    val java = kit.resolve("bin").resolve("java").toString
    val agent = s"-agentlib:native-image-agent=config-merge-dir=$metadata"
    Program(
      "traced jar",
      settings => Vector(java, agent) ++ settings ++ Vector("-jar", file.toString)
    )

  /** The native executable, which takes the settings before its own words. */
  def native(file: Path): Program = Program("native", settings => file.toString +: settings)
