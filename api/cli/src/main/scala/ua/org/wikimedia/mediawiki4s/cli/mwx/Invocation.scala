package ua.org.wikimedia.mediawiki4s.cli.mwx

import scala.runtime.ScalaRunTime

import ua.org.wikimedia.mediawiki4s.cli.Shell

/** What the command line asks for, beside its options. */
private[mediawiki4s] enum Command:

  /** A request of an action, with its parameter words. */
  case Action(name: String, words: Vector[Word])

  /** A chain of reads: `first`, then each of `rest`, a step fed by the rows of the one before it
    * (`--then`).
    */
  case Chain(first: Action, rest: Vector[Action])

  /** A replay of a query string; `None` reads it from stdin. */
  case Request(query: Option[String])

  /** The account the session is, its groups, rights and limits. */
  case WhoAmI

  /** Help: the root help without words, else the help of an action and its words. */
  case Help(words: Vector[String])

  /** The recorded examples of a module. */
  case Examples(path: String)

  /** Writes the completion stub of a shell. */
  case CompletionInstall(shell: Shell)

  /** The completion callback: the candidates for the word at `index` of `words`. */
  case Complete(shell: Shell, index: Int, words: Vector[String])

  /** As a case class's text, but the value of a secret by name, in a query string or a word, shown
    * as `<redacted>`; a command that holds one is written with braces, so ScalaTest's prettifier
    * prints this text and not the raw fields.
    */
  override def toString: String = this match
    case Request(query)                => s"Request{${query.map(Redact.query)}}"
    case Help(words)                   => s"Help{${words.map(Redact.word)}}"
    case Complete(shell, index, words) => s"Complete{$shell,$index,${words.map(Redact.word)}}"
    case WhoAmI                        => productPrefix
    case other                         => ScalaRunTime._toString(other)

/** A parsed command line. */
private[mediawiki4s] final case class Invocation(options: Options, command: Command)
