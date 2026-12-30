package ua.org.wikimedia.mediawiki4s.cli

/** An error in how a tool was started or called (an option, a parameter, the environment, the
  * console). Its `message` is a fixed text of the tool's, never a secret value, so it may be
  * printed as it is; `getMessage` is the message alone and [[render]] adds the suggestions.
  */
final case class UsageError(message: String, suggestions: Vector[String])
    extends IllegalArgumentException(message):

  /** The message, then `, did you mean x, y?` when there are suggestions. */
  def render: String =
    if suggestions.isEmpty then message
    else s"$message, did you mean ${suggestions.mkString(", ")}?"

object UsageError:

  /** A usage error with nothing to suggest. */
  def apply(message: String): UsageError = UsageError(message, Vector.empty)
