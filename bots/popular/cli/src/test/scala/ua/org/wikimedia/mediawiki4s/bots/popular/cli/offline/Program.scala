package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.popular.cli.Main

/** A way to start the bot: `command` gives the words before the bot's own, with the `-D` settings
  * where that way takes them. `readsAnyWord` is false where the way loses the letters of a word
  * that the system's own encoding lacks: `java` on a Windows of another language.
  */
final case class Program(
    name: String,
    readsAnyWord: Boolean,
    command: Vector[String] => Vector[String]
)

object Program:

  private val MainClass = Main.getClass.getName.stripSuffix("$")

  /** The `java` this check runs on. */
  private val Java = Path.of(System.getProperty("java.home"), "bin", "java").toString

  /** What a person's console decides, and a file's reader must know. */
  private val Encodings = Vector("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")

  private val JavaReadsAnyWord = System.getProperty("sun.jnu.encoding") == "UTF-8"

  private def java(name: String, start: Vector[String], bot: Vector[String]): Program =
    Program(name, JavaReadsAnyWord, settings => start ++ Encodings ++ settings ++ bot)

  /** From the classes on `path`. */
  def classes(path: String): Program =
    java("classes", Vector(Java), Vector("-cp", path, MainClass))

  /** The bot's jar, on the Java this check runs on. */
  def jar(file: Path): Program = java("jar", Vector(Java), Vector("-jar", file.toString))

  /** The jar on the kit's Java under the tracing agent, which adds what it sees to `metadata`. */
  def traced(kit: Path, file: Path, metadata: Path): Program =
    val command = kit.resolve("bin").resolve("java").toString
    val agent = s"-agentlib:native-image-agent=config-merge-dir=$metadata"
    java("traced jar", Vector(command, agent), Vector("-jar", file.toString))

  /** The native executable, which takes the settings before its own words. */
  def native(file: Path): Program =
    Program("native", readsAnyWord = true, settings => file.toString +: settings)
