package ua.org.wikimedia.mediawiki4s.cli.mwx

import ua.org.wikimedia.mediawiki4s.cli.Shell

/** What the command line asks for, beside its options. */
enum Command:

  /** A request of an action, with its parameter words. */
  case Action(name: String, words: Vector[Word])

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

/** A parsed command line. */
final case class Invocation(options: Options, command: Command)
