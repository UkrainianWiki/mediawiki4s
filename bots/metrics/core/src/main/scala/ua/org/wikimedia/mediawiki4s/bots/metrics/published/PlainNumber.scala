package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** A number as the bot itself writes it into a file or an answer: `-1234.50`, without an exponent.
  * What comes back may have been changed by anybody, so it has an end: a number such as
  * `1e999999999` is short, and yet no computer can write it out.
  */
object PlainNumber:

  private val Written = """-?[0-9]{1,40}(?:\.[0-9]{1,40})?""".r

  /** `None` for anything else, also for a number of more than 40 digits on a side of its point. */
  def read(text: String): Option[BigDecimal] =
    Option.when(Written.matches(text))(BigDecimal(text))
