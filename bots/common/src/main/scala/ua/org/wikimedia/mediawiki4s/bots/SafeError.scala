package ua.org.wikimedia.mediawiki4s.bots

import ua.org.wikimedia.mediawiki4s.*

/** The only way the bot prints an error: the class and a code, never a message, body, data or
  * cause, which can repeat what the bot sent or received (page text, an edit summary).
  */
object SafeError:

  def describe(error: Throwable): String =
    error match
      case ApiError(code, _, _, _, _) => s"ApiError($code)"
      case HttpError(status, _, _)    => s"HttpError($status)"
      case _: DecodeError             => "DecodeError"
      case RetriesExhausted(n, last)  => s"RetriesExhausted($n, ${describe(last)})"
      case LoginFailed(result, _)     => s"LoginFailed($result)"
      case module: ModuleError        => name(module) + codeOf(module).fold("")(c => s"($c)")
      case other                      => name(other)

  private def name(error: Throwable): String = error.getClass.getSimpleName

  /** A `code` field of the error; else, for an `Other(error)` case, the wrapped error's code (an
    * `ApiError`'s) or its own safe description.
    */
  private def codeOf(error: ModuleError): Option[String] =
    error match
      case product: Product =>
        val fields = product.productElementNames.zip(product.productIterator).toVector
        fields
          .collectFirst { case ("code", code: String) => code }
          .orElse(fields.collectFirst {
            case ("error", ApiError(code, _, _, _, _)) => code
            case ("error", wrapped: WikiError)         => describe(wrapped)
          })
      case _ => None
