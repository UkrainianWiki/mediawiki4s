package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.nio.file.Path
import java.util.Arrays

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Fonts, HttpFetch}

/** Compares the native executable with the jar it was made from: both go through every scenario,
  * and the executable must leave the same files byte for byte, warn of nothing and need no library
  * beside it.
  */
object NativeCheck:

  /** `{the executable} {the jar} {the folder of the fonts}`; exits with 1 when something differs.
    */
  def main(args: Array[String]): Unit =
    args.toVector.map(Path.of(_).toAbsolutePath) match
      case Vector(executable, jar, fonts) => exit(problems(executable, jar, fonts), Same)
      case _ => exit(Vector("give the executable, the jar and the folder of the fonts"), Same)

  private val Same = "the native executable does what the jar does"

  private def problems(executable: Path, jar: Path, fonts: Path): Vector[String] =
    val beside = Folders.files(executable.getParent).keySet - executable.getFileName.toString
    beside.toVector.map(name => s"beside the executable: $name") ++
      Folders.temporary { folder =>
        offline(fonts, folder) { proxy =>
          val expected = Scenarios.run(Program.jar(jar), proxy, folder)
          val native = Scenarios.run(Program.native(executable), proxy, folder)
          expected.problems ++ native.problems ++ native.warnings ++
            differences(expected.files, native.files)
        }
      }

  /** Ends the program: with 1 and the `problems` told, else with 0 and `well`. */
  private[offline] def exit(problems: Vector[String], well: String): Nothing =
    problems.foreach(problem => System.err.print(problem + "\n"))
    if problems.isEmpty then System.out.print(well + "\n")
    sys.exit(if problems.isEmpty then 0 else 1)

  /** Gives `use` the stand-in for the sites, with the bot's fonts from the folder `fonts`, fetched
    * there when they are not; what was asked in vain is a failure.
    */
  def offline[A](fonts: Path, folder: Path)(use: OfflineProxy => A): A =
    val faces = Fonts.load(fonts, HttpFetch(DefaultSyncBackend(), UserAgent.Default))
    OfflineProxy.using(OfflineSites(faces), folder) { proxy =>
      val used = use(proxy)
      if proxy.unanswered.isEmpty then used
      else throw IllegalStateException(proxy.unanswered.mkString("unanswered:\n", "\n", ""))
    }

  /** The files only one of the two has, and those whose bytes differ. */
  private[offline] def differences(
      expected: Map[String, Array[Byte]],
      native: Map[String, Array[Byte]]
  ): Vector[String] =
    (expected.keySet ++ native.keySet).toVector.sorted.flatMap { name =>
      (expected.get(name), native.get(name)) match
        case (Some(a), Some(b)) => Option.when(!Arrays.equals(a, b))(s"$name differs")
        case (Some(_), None)    => Some(s"$name is the jar's alone")
        case _                  => Some(s"$name is the executable's alone")
    }
