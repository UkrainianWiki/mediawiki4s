package ua.org.wikimedia.mediawiki4s.cli.mwx

/** A word of the command line that is not a tool option. */
private[mediawiki4s] enum Word:

  /** A parameter of the request: `name=value`, or a bare `name` (`value` `None`). */
  case Param(name: String, value: Option[String])

  /** The word, the value of a secret by name (`ApiRequest.isSecret`) shown as `<redacted>`; a name
    * the docs mark sensitive is not known here, and the reader refuses it from the line.
    */
  override def toString: String = this match
    case Param(name, value) => s"Param{$name,${value.map(Redact.shown(name, _, Set.empty))}}"

private[mediawiki4s] object Word:

  private val NameEnd = '='

  /** The word as a parameter, split at its first `=`: `name=` has the value `""`, and a word
    * without `=` has none. The value is kept as it is, `=`, `|` and spaces included.
    */
  def of(text: String): Word = text.indexOf(NameEnd) match
    case -1 => Param(text, None)
    case at => Param(text.substring(0, at), Some(text.substring(at + 1)))
