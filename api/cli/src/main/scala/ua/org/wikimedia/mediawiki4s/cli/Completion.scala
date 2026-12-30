package ua.org.wikimedia.mediawiki4s.cli

import java.nio.file.Path
import java.util.Locale

/** The shells a completion stub is written for. */
enum Shell:
  case Bash, Zsh, Fish

  /** The shell's name on a command line: its case's name in lower case (`bash`). */
  def name: String = toString.toLowerCase(Locale.ROOT)

object Shell:

  /** The shells' names, in the order of the cases: `bash`, `zsh`, `fish`. */
  def names: Vector[String] = values.toVector.map(_.name)

  /** The shell whose [[Shell.name]] is `name`, exactly. */
  def of(name: String): Option[Shell] = values.find(_.name == name)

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

  /** Bash splits the line at `=`, `|` and `:` (but not inside quotes), so the stub reads the words
    * again from the line up to the cursor, split at a space or a tab outside quotes and not escaped
    * by a backslash (a quoted value keeps its blanks, and each word its quotes and backslashes as
    * typed), from the program's own word on (after a `;`, `&&`, `||`, `|` or `&`), and takes from
    * each candidate what precedes the last of those marks in the word: what bash replaces is only
    * the part after it. A word that starts with a quote is one word to bash, so its candidates keep
    * the quote and nothing is trimmed. In a word with a quote that opens later (`rvprop='ids|con`),
    * bash replaces what follows the quote, where `=`, `|` and `:` break nothing: each candidate
    * loses what precedes the quote (`rvprop=`), the program having read the word without it. No
    * candidate is expanded as a pattern.
    */
  private def bash(fn: String, program: String): String =
    s"""$fn() {
       |  local line="$${COMP_LINE:0:COMP_POINT}" all=() words cur trim quote candidate prev i
       |  local start=0 noglob= word= open= inquote= c
       |  for ((i = 0; i < $${#line}; i++)); do
       |    c="$${line:i:1}"
       |    if [[ "$$c" == '\\' && "$$inquote" != "'" ]]; then
       |      word+="$${line:i:2}"
       |      open=1
       |      i=$$((i + 1))
       |    elif [[ -n "$$inquote" ]]; then
       |      [[ "$$c" == "$$inquote" ]] && inquote=
       |      word+="$$c"
       |    elif [[ "$$c" == [[:blank:]] ]]; then
       |      [[ -n "$$open" ]] && all+=("$$word")
       |      word=
       |      open=
       |    else
       |      [[ "$$c" == [\\'\\"] ]] && inquote="$$c"
       |      word+="$$c"
       |      open=1
       |    fi
       |  done
       |  all+=("$$word")
       |  for ((i = 1; i < $${#all[@]}; i++)); do
       |    prev="$${all[i-1]}"
       |    if [[ "$${all[i]}" == "$program" ]] && [[ "$$prev" == "&&" || "$$prev" == "||" ||
       |      "$$prev" == "|" || "$$prev" == "&" || "$$prev" == *";" ]]; then
       |      start=$$i
       |    fi
       |  done
       |  words=("$${all[@]:start}")
       |  cur="$${words[$${#words[@]} - 1]}"
       |  quote="$${cur:0:1}"
       |  if [[ "$$quote" == "'" || "$$quote" == '"' ]]; then
       |    trim=""
       |  elif [[ "$$cur" == *[\\'\\"]* ]]; then
       |    quote=""
       |    trim="$${cur%%[\\'\\"]*}"
       |  else
       |    quote=""
       |    trim="$${cur%"$${cur##*[=|:]}"}"
       |  fi
       |  local IFS=$$'\\n'
       |  [[ $$- == *f* ]] || noglob=1
       |  set -f
       |  COMPREPLY=()
       |  for candidate in $$($program __complete bash "$$(($${#words[@]} - 1))" "$${words[@]}"); do
       |    COMPREPLY+=("$$quote$${candidate#"$$trim"}")
       |  done
       |  [[ -z "$$noglob" ]] || set +f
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

  /** The folder `shell` loads completions from, under the XDG folders of `env` (a relative one is
    * ignored, as the XDG specification says) or else `home`.
    */
  def installPath(shell: Shell, env: Map[String, String], home: Path): Path =
    def folder(variable: String, fallback: String): Path =
      env
        .get(variable)
        .filter(_.nonEmpty)
        .map(Path.of(_))
        .filter(_.isAbsolute)
        .getOrElse(home.resolve(fallback))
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
