package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import ua.org.wikimedia.mediawiki4s.bots.popular.{CardOptions, MobileFlag, Options}

/** The settings a person changed on an ended count, `None` for one left as it was: the next count
  * takes them over.
  */
private[ui] final case class Chosen(flag: Option[MobileFlag], cards: Option[CardOptions]):

  /** `options` of a new count with the changed settings, a card's rows no more than its list's. */
  def in(options: Options): Options =
    val drawn = options.cards.map(own =>
      cards.fold(own)(kept =>
        own.copy(barWidth = kept.barWidth, rows = RunForm.rowsWithin(kept.rows, options.selection))
      )
    )
    options.copy(flag = flag.getOrElse(options.flag), cards = drawn)

  /** With what changed from `before` to `after`. */
  def changed(before: Options, after: Options): Chosen =
    Chosen(
      if after.flag == before.flag then flag else Some(after.flag),
      if after.cards == before.cards then cards else after.cards
    )

private[ui] object Chosen:
  val Nothing: Chosen = Chosen(None, None)
