package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

/** Writes a quantity as `QuantityFormatter.php` does, without its unit. */
private[wikidata] object QuantityText:

  final case class Bounds(lower: BigDecimal, upper: BigDecimal)

  /** `written` is `amount` with all its digits; `number` writes one in the wiki's language. */
  def of(
      amount: BigDecimal,
      written: String,
      bounds: Option[Bounds],
      number: String => String
  ): String =
    bounds match
      case None         => number(written)
      case Some(bounds) =>
        val margin = (bounds.upper - amount).max(amount - bounds.lower)
        s"${number(short(amount))}±${number(short(margin))}"

  /** Without zeros at the end of a fraction. */
  private def short(number: BigDecimal): String =
    val value = number.bigDecimal.stripTrailingZeros
    (if value.scale < 0 then value.setScale(0) else value).toPlainString
