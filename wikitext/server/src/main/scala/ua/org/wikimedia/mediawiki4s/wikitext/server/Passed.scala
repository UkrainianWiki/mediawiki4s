package ua.org.wikimedia.mediawiki4s.wikitext.server

import ua.org.wikimedia.mediawiki4s.api.ApiRequest

import HttpQuestion.Params

/** What of a request decides whether a wiki may be sent it. */
private[server] object Passed:

  val Unsupported: String = "mediawiki4s-unsupported"

  /** The last of the parameters called `name`, which is the one that counts. */
  def last(params: Params, name: String): Option[String] =
    params.findLast((key, _) => key == name).map((_, value) => value)

  /** Whether the answer is asked for as JSON, the one form in which it can be read here. */
  def isJson(params: Params): Boolean =
    last(params, "format").contains("json") && last(params, "callback").isEmpty

  /** The first name of a parameter that may hold a secret, as `core` tells it. */
  def secret(params: Params): Option[String] =
    params.collectFirst { case (name, _) if ApiRequest.isSecret(name) => name }

  /** Whether PHP reads every name as it stands here. It drops spaces before a name, cuts it at a
    * NUL and changes others, so that a wiki would find a parameter that was not seen here.
    */
  def hasPlainNames(params: Params): Boolean =
    params.forall((name, _) => name.nonEmpty && name.forall(isPlain))

  private def isPlain(char: Char): Boolean =
    char < '\u0080' && char.isLetterOrDigit || char == '_' || char == '-'

  private val Separator = "\u001f"

  /** The values of a parameter that takes several. */
  def values(text: String): Vector[String] =
    val separator = if text.startsWith(Separator) then '\u001f' else '|'
    text.stripPrefix(Separator).split(separator).toVector.filter(_.nonEmpty)

  /** One text of `values`, which reads as them. */
  def joined(values: Vector[String]): String =
    if values.exists(_.contains('|')) then values.map(Separator + _).mkString
    else values.mkString("|")
