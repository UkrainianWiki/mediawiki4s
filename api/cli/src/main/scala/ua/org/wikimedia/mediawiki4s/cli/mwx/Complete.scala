package ua.org.wikimedia.mediawiki4s.cli.mwx

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.apidocs.{Found, Layout, ParamDoc, ParamKind}
import ua.org.wikimedia.mediawiki4s.cli.Shell

/** The candidates the shell's completion offers for the word being typed. It reads the recorded
  * docs and the aliases only: nothing from the network and nothing secret from the environment.
  */
private[mediawiki4s] object Complete:

  private val ValueMark = '='
  private val MultiMark = '|'
  private val LimitMax = "max"
  private val ShortOutput = "-o"
  private val Quotes = Set('\'', '"')
  private val OptionMark = "-"
  private val WikiFlag = Options.Wiki.flag
  private val OutputFlag = Options.OutputFormat.flag
  private val BodiesFlag = Options.LongMark + Options.Trace.long + ValueMark + "bodies"
  private val RawCodeFlag = Options.PrintCode.flag + ValueMark + Options.RawCode

  /** The candidates for `current`, the word being typed, after the typed `words` (the program's own
    * name first), one per entry and each starting with `current`:
    *
    *   - after `--wiki`: the aliases; after `-o` or `--output`: the formats; after another option
    *     that takes a value: nothing (all three only before `--`);
    *   - a word starting with `-`, before `--`: the tool options;
    *   - before a command: the commands and the actions;
    *   - after `help`: the actions; after `completion`: `install`, then the shells;
    *   - after an action: `name=` for each parameter of its layout (the action, the modules the
    *     words select, the main module) not given yet and not secret, and the bare name of a flag;
    *   - `name=` and a part of a value: the parameter's enumeration values (of a multi-valued one
    *     the part after the last `|`, what precedes kept), `max` for a limit, for a parameter that
    *     would be offered by name (a single-valued one given already, the action, the token, one
    *     the pipeline sets and a secret give none); a flag, a name the docs do not know and a free
    *     value give none either.
    *
    * The tool options and their values, on either side of the command, are not words of the command
    * (an alias after `--wiki` is no parameter given); after `--` every word is one.
    */
  def candidates(
      words: Vector[String],
      typedCurrent: String,
      facts: Facts,
      aliases: Map[String, String]
  ): Vector[String] =
    val line = scan(words.drop(1).map(normalised))
    val current = normalised(typedCurrent)
    val found = line.awaiting match
      case Some(WikiFlag)                 => aliases.keys.toVector.sorted
      case Some(ShortOutput | OutputFlag) => Output.values.toVector.map(_.name)
      case Some(_)                        => Vector.empty
      case None if current.startsWith(OptionMark) && line.chained => Vector(CommandLine.ThenWord)
      case None if current.startsWith(OptionMark) && line.optionsOpen => optionNames
      case None                                                       =>
        byCommand(line.positional, current, facts)
    found.filter(_.startsWith(current)).distinct

  /** A word as the shell leaves it quoted: without its opening quote (a `'` or `"`) and its closing
    * one when there is one. A multi-valued parameter's `|` is a pipe to every shell, so the user
    * quotes it, and the candidates are the unquoted values: each stub puts back what its shell
    * needs to replace the word.
    */
  private def unquote(word: String): String =
    word.headOption.filter(Quotes.contains) match
      case Some(quote) =>
        val inner = word.drop(1)
        if inner.endsWith(quote.toString) then inner.dropRight(1) else inner
      case None => word

  /** A word as typed with its quotes left out: those around the whole word ([[unquote]]), then a
    * quote that opens right after the first `=` (around the whole value), or else one that opens
    * after the value's last `|` (around its last part): `rvprop='ids|con` and `rvprop=ids|'con`
    * read as `rvprop=ids|con`.
    */
  private def normalised(word: String): String =
    val whole = unquote(word)
    whole.indexOf(ValueMark) match
      case -1 => whole
      case at =>
        val value = whole.substring(at + 1)
        val bare =
          if value.headOption.exists(Quotes.contains) then unquote(value)
          else
            val last = value.lastIndexOf(MultiMark) + 1
            value.substring(0, last) + unquote(value.substring(last))
        whole.substring(0, at + 1) + bare

  private def optionNames: Vector[String] =
    Options.Tool.map(_.flag) :+ BodiesFlag :+ RawCodeFlag

  /** The typed words as the command line reads them; after a `--then` as at the start of a line.
    *
    * @param positional
    *   the words that are not tool options or their values, `--` left out: the command and its
    *   words, on either side of which options may stand
    * @param awaiting
    *   the option whose value is the word being typed (the last typed word is an option that takes
    *   a value), before any `--`
    * @param optionsOpen
    *   whether no `--` has ended the options
    * @param chained
    *   whether a `--then` was typed, after which a step takes no option but `--then`
    */
  private final case class Scanned(
      positional: Vector[String],
      awaiting: Option[String],
      optionsOpen: Boolean,
      chained: Boolean
  )

  /** Reads `typed` as [[CommandLine]] does: a word starting with `-` (not `-` alone) is an option
    * until `--`, which takes the next word as its value when it takes one and has no `=`; every
    * word after `--` is positional.
    */
  private def scan(typed: Vector[String]): Scanned =
    def valued(word: String): Boolean =
      !word.contains(ValueMark) && (word == ShortOutput ||
        Options.Tool.exists(o => o.value.isDefined && word == o.flag))
    // CommandLine splits the line at every --then, after a -- too.
    def ended(after: List[String], positional: Vector[String], chained: Boolean): Scanned =
      after.lastIndexOf(CommandLine.ThenWord) match
        case -1   => Scanned(positional ++ after, None, optionsOpen = false, chained)
        case last => Scanned(after.drop(last + 1).toVector, None, optionsOpen = false, true)
    @tailrec
    def go(rest: List[String], positional: Vector[String], chained: Boolean): Scanned =
      rest match
        case Nil                                => Scanned(positional, None, true, chained)
        case CommandLine.EndOfOptions :: after  => ended(after, positional, chained)
        case CommandLine.ThenWord :: after      => go(after, Vector.empty, chained = true)
        case word :: Nil if valued(word)        => Scanned(positional, Some(word), true, chained)
        case word :: _ :: after if valued(word) => go(after, positional, chained)
        case word :: after if option(word)      => go(after, positional, chained)
        case word :: after                      => go(after, positional :+ word, chained)
    go(typed.toList, Vector.empty, chained = false)

  private def option(word: String): Boolean = word.startsWith(OptionMark) && word.length > 1

  private def byCommand(
      positional: Vector[String],
      current: String,
      facts: Facts
  ): Vector[String] =
    positional.headOption.map(command => command -> positional.drop(1)) match
      case None                                         => CommandLine.Commands ++ facts.actions
      case Some((CommandLine.HelpName, Vector()))       => facts.actions
      case Some((CommandLine.HelpName, _))              => Vector.empty
      case Some((CommandLine.CompletionName, Vector())) => Vector(CommandLine.InstallName)
      case Some((CommandLine.CompletionName, Vector(CommandLine.InstallName))) =>
        Shell.names
      case Some((action, after)) if facts.action(action).isDefined =>
        parameters(action, after.map(Word.of), current, facts)
      case _ => Vector.empty

  private def parameters(
      action: String,
      before: Vector[Word],
      current: String,
      facts: Facts
  ): Vector[String] =
    ParamReader.layout(action, before, facts, allowUnknown = true).toOption.toVector.flatMap {
      (layout: Layout) =>
        val taken = before.collect { case Word.Param(name, _) => name }.toSet
        current.indexOf(ValueMark) match
          case -1 =>
            for
              owner <- layout.owners
              doc <- owner.module.parameters.filter(_.templateVars.isEmpty)
              name = owner.prefix + doc.wireName
              if offered(name, doc, taken)
              candidate <-
                if doc.kind == ParamKind.Bool then Vector(name, s"$name$ValueMark")
                else Vector(s"$name$ValueMark")
            yield candidate
          case at =>
            val name = current.substring(0, at)
            val part = current.substring(at + 1)
            layout
              .lookup(name)
              .filter(found => offered(name, found.doc, taken))
              .toVector
              .flatMap(found => values(name, part, found))
    }

  /** Whether a parameter is offered: not the action, the token, a parameter the pipeline sets, a
    * secret, or one already given that takes one value.
    */
  private def offered(
      name: String,
      doc: ParamDoc,
      taken: Set[String]
  ): Boolean =
    name != Layout.ActionName && name != ParamReader.TokenName &&
      !ParamReader.SetByTool.contains(name) &&
      !ParamReader.secret(name, Some(doc)) &&
      (doc.multi || !taken.contains(name))

  /** The `name=value` candidates for a part of a value of a parameter that is [[offered]] (so never
    * a secret's).
    */
  private def values(name: String, part: String, found: Found): Vector[String] =
    val doc = found.doc
    val kept = if doc.multi then part.substring(0, part.lastIndexOf(MultiMark) + 1) else ""
    val typed = part.stripPrefix(kept)
    val options = doc.kind match
      case ParamKind.Limit => Vector(LimitMax)
      case _               =>
        doc.enumeration.toVector.flatMap(_.values.filterNot(_.deprecated).map(_.wire))
    options.filter(_.startsWith(typed)).map(value => s"$name$ValueMark$kept$value")
