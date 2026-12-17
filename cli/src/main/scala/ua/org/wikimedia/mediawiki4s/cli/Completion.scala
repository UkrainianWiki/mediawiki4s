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
      case Shell.Bash => bash(fn, program)
      case Shell.Zsh  => zsh(program)
      case Shell.Fish => fish(fn, program)

  /** Bash splits the line at `=`, `|` and `:`, so the stub reads the words again from the line up
    * to the cursor and takes from each candidate what precedes the last of those marks in the word
    * (what bash replaces is only the part after it).
    */
  private def bash(fn: String, program: String): String =
    s"""$fn() {
       |  local line="$${COMP_LINE:0:COMP_POINT}" words cur trim candidate
       |  IFS=' ' read -ra words <<< "$$line"
       |  [[ "$$line" == *[[:space:]] ]] && words+=("")
       |  cur="$${words[$${#words[@]} - 1]}"
       |  trim="$${cur%"$${cur##*[=|:]}"}"
       |  local IFS=$$'\\n'
       |  COMPREPLY=()
       |  for candidate in $$($program __complete bash "$$(($${#words[@]} - 1))" "$${words[@]}"); do
       |    COMPREPLY+=("$${candidate#"$$trim"}")
       |  done
       |  if (( $${#COMPREPLY[@]} == 1 )) && [[ "$${COMPREPLY[0]}" == *= ]]; then
       |    compopt -o nospace 2>/dev/null || true
       |  fi
       |}
       |complete -F $fn $program
       |""".stripMargin

  /** The standard autoloadable form: the file's body is the completion function itself (zsh runs it
    * as `_{program}` at the first TAB), with `#compdef` on its first line.
    */
  private def zsh(program: String): String =
    s"""#compdef $program
       |local -a candidates keys others
       |candidates=( $${(f)"$$($program __complete zsh "$$((CURRENT - 1))" "$${words[@]}")"} )
       |keys=( $${(M)candidates:#*=} )
       |others=( $${candidates:#*=} )
       |compadd -S '' -- $$keys
       |compadd -- $$others
       |""".stripMargin

  /** Fish gives the words before the cursor and the one at it apart: the index is how many come
    * before, and an empty current word (which a command substitution drops) is left out.
    */
  private def fish(fn: String, program: String): String =
    s"""function $fn
       |  set -l before (commandline -opc)
       |  set -l current (commandline -ct)
       |  $program __complete fish (count $$before) $$before $$current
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
