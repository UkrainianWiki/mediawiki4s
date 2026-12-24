package ua.org.wikimedia.mediawiki4s.bots

import ua.org.wikimedia.mediawiki4s.*

/** The only way the bot prints an error: the class and a code, never a message, body, data or
  * cause, which can repeat what the bot sent or received (page text, an edit summary). A code the
  * server supplied is printed only when it is a plain identifier ([[code]]).
  */
object SafeError:

  /** An error of a bot's own that has a code to print beside its class. The code is never a name,
    * an address or a text of an answer: whoever writes the class sees to that, since [[code]] takes
    * any plain identifier, and an account's name can be one.
    */
  trait Coded:
    def code: String

  /** What a code that is not a plain identifier is printed as. */
  val Withheld: String = "withheld"

  private val Plain = "[A-Za-z0-9_.:-]{1,64}".r

  /** `raw` when it is a plain identifier (letters, digits, `_`, `.`, `:` or `-`, at most 64), else
    * [[Withheld]]: a code is the server's, and a server or a proxy could put what it was sent
    * there.
    */
  def code(raw: String): String = if Plain.matches(raw) then raw else Withheld

  def describe(error: Throwable): String =
    error match
      case ApiError(c, _, _, _, _)   => s"ApiError(${code(c)})"
      case HttpError(status, _, _)   => s"HttpError($status)"
      case _: DecodeError            => "DecodeError"
      case RetriesExhausted(n, last) => s"RetriesExhausted($n, ${describe(last)})"
      case LoginFailed(result, _)    => s"LoginFailed(${code(result)})"
      case module: ModuleError       => name(module) + codeOf(module).fold("")(c => s"($c)")
      case own: Coded                => s"${name(error)}(${code(own.code)})"
      case other                     => name(other)

  private def name(error: Throwable): String = error.getClass.getSimpleName

  /** A `code` field of the error; else, for an `Other(error)` case, the wrapped error's code (an
    * `ApiError`'s) or its own safe description.
    */
  private def codeOf(error: ModuleError): Option[String] =
    error match
      case product: Product =>
        val fields = product.productElementNames.zip(product.productIterator).toVector
        fields
          .collectFirst { case ("code", c: String) => code(c) }
          .orElse(fields.collectFirst {
            case ("error", ApiError(c, _, _, _, _)) => code(c)
            case ("error", wrapped: WikiError)      => describe(wrapped)
          })
      case _ => None
