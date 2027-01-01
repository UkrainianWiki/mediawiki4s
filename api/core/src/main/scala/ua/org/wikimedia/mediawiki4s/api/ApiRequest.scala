package ua.org.wikimedia.mediawiki4s.api

import java.util.Locale

sealed trait ParamValue

object ParamValue:
  final case class Single(value: String) extends ParamValue

  /** Sent pipe-joined; with the U+001F separator form when any value contains `|`. */
  final case class Multi(values: Seq[String]) extends ParamValue

  /** A boolean parameter that is on. Off, and an absent optional, are expressed by omission. */
  case object Flag extends ParamValue

final case class FilePart(name: String, fileName: String, contentType: String, bytes: Array[Byte]):

  /** Names the part and its size, never its bytes. */
  override def toString: String = s"FilePart($name, $fileName, $contentType, ${bytes.length} bytes)"

final case class ApiRequest(
    action: String,
    params: Vector[(String, ParamValue)] = Vector.empty,
    files: Vector[FilePart] = Vector.empty,
    post: Boolean = false,
    write: Boolean = false,
    token: Option[String] = None
):

  /** Like a case class's text, with the value of every parameter that can hold a secret (see
    * `ApiRequest.isSecret`) shown as `<redacted>`. Equality and the parameters are unchanged.
    */
  override def toString: String =
    val shown = params.map { (name, value) =>
      s"($name,${if ApiRequest.isSecret(name) then ApiRequest.Redacted else value})"
    }
    s"ApiRequest($action,${shown.mkString("Vector(", ", ", ")")},$files,$post,$write,$token)"

  /** Replaces a parameter of the same name in place, else appends it. */
  def param(name: String, value: ParamValue): ApiRequest =
    val at = params.indexWhere((wire, _) => wire == name)
    if at >= 0 then copy(params = params.updated(at, name -> value))
    else copy(params = params :+ (name -> value))

  /** `None` omits the parameter. */
  def param(name: String, value: Option[ParamValue]): ApiRequest =
    value.fold(this)(param(name, _))

  /** `false` omits the parameter. */
  def flag(name: String, on: Boolean): ApiRequest =
    if on then param(name, ParamValue.Flag) else this

  /** Sets every key of the continuation as a single-valued parameter, but the library's own, which
    * are never sent. Only a pager reads those: a request continued by hand is not checked to be of
    * the continuation's wiki, and the place in a page set is lost.
    */
  def continued(continuation: Continuation): ApiRequest =
    continuation.sent.foldLeft(this) { case (request, (key, value)) =>
      request.param(key, ParamValue.Single(value))
    }

object ApiRequest:

  private[mediawiki4s] val Redacted = "<redacted>"

  /** Whether a parameter can hold a secret: its name, in any case, contains `token` or `password`,
    * or is `retype`.
    */
  private[mediawiki4s] def isSecret(name: String): Boolean =
    val lower = name.toLowerCase(Locale.ROOT)
    lower.contains("token") || lower.contains("password") || lower == "retype"

  def apply(action: String, params: (String, ParamValue)*): ApiRequest =
    new ApiRequest(action, params.toVector)
