package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.nio.file.Path
import java.util.Arrays

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Face, Fonts, HttpFetch}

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
    val expected = outputs(Program.jar(jar), fonts)
    val native = outputs(Program.native(executable), fonts)
    beside.toVector.map(name => s"beside the executable: $name") ++
      expected.problems ++ native.problems ++ native.warnings ++
      differences(expected.files, native.files)

  /** Ends the program: with 1 and the `problems` told, else with 0 and `well`. */
  private[offline] def exit(problems: Vector[String], well: String): Nothing =
    problems.foreach(problem => System.err.print(problem + "\n"))
    if problems.isEmpty then System.out.print(well + "\n")
    sys.exit(if problems.isEmpty then 0 else 1)

  /** What the scenarios of `program` leave, over a stand-in for the sites of its own, with the
    * bot's fonts from the folder `fonts`, fetched there when they are not; what was asked in vain
    * is a problem too.
    */
  def outputs(program: Program, fonts: Path): Outputs =
    outputs(program, Fonts.load(fonts, HttpFetch(DefaultSyncBackend(), UserAgent.Default)))

  def outputs(program: Program, fonts: Map[Face, Array[Byte]]): Outputs =
    Folders.temporary { folder =>
      OfflineProxy.using(OfflineSites(fonts), folder) { proxy =>
        val left = Scenarios.run(program, proxy, folder)
        val vain = proxy.unanswered.map(asked => s"${program.name}: unanswered: $asked")
        left.copy(problems = left.problems ++ vain)
      }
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
