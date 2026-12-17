package ua.org.wikimedia.mediawiki4s.cli

import java.nio.file.Path

/** The shells a completion stub is written for. */
enum Shell:
  case Bash, Zsh, Fish

object Shell:

  /** The shell named `name` (`bash`, `zsh` or `fish`). */
  def of(name: String): Option[Shell] = name match
    case "bash" => Some(Shell.Bash)
    case "zsh"  => Some(Shell.Zsh)
    case "fish" => Some(Shell.Fish)
    case _      => None

/** Tab completion through the program itself: a stub the shell loads calls
  * `{program} __complete {shell} {index} {words…}` and uses the lines it prints as the candidates.
  * `index` is the position of the word being completed among `words`, the program's own name first.
  */
object Completion:

  /** The stub for `shell`, to be written to [[installPath]] or evaluated. */
  def stub(shell: Shell, program: String): String =
    val fn = "_" + program.replaceAll("[^A-Za-z0-9]", "_") + "_complete"
    shell match
      case Shell.Bash =>
        s"""$fn() {
           |  local IFS=$$'\\n'
           |  COMPREPLY=( $$($program __complete bash "$$COMP_CWORD" "$${COMP_WORDS[@]}") )
           |}
           |complete -F $fn $program
           |""".stripMargin
      case Shell.Zsh =>
        s"""#compdef $program
           |$fn() {
           |  local -a candidates
           |  candidates=( "$${(@f)$$($program __complete zsh "$$((CURRENT - 1))" "$${words[@]}")}" )
           |  compadd -- $$candidates
           |}
           |compdef $fn $program
           |""".stripMargin
      case Shell.Fish =>
        s"""function $fn
           |  set -l words (commandline -opc) (commandline -ct)
           |  $program __complete fish (math (count $$words) - 1) $$words
           |end
           |complete -c $program -f -a '($fn)'
           |""".stripMargin

  /** The folder `shell` loads completions from, under the XDG folders of `env` or else `home`. */
  def installPath(shell: Shell, env: Map[String, String], home: Path): Path =
    def folder(variable: String, fallback: String): Path =
      env.get(variable).filter(_.nonEmpty).map(Path.of(_)).getOrElse(home.resolve(fallback))
    shell match
      case Shell.Bash =>
        folder("XDG_DATA_HOME", ".local/share").resolve("bash-completion/completions")
      case Shell.Zsh  => home.resolve(".zfunc")
      case Shell.Fish => folder("XDG_CONFIG_HOME", ".config").resolve("fish/completions")

  /** The file name of `program`'s completion in [[installPath]]. */
  def fileName(shell: Shell, program: String): String = shell match
    case Shell.Bash => program
    case Shell.Zsh  => s"_$program"
    case Shell.Fish => s"$program.fish"

  /** `line` split at the cursor: the words typed before `index` and the word being completed (`""`
    * when the cursor is past the end).
    */
  def words(line: Vector[String], index: Int): (Vector[String], String) =
    (line.take(index), line.lift(index).getOrElse(""))
