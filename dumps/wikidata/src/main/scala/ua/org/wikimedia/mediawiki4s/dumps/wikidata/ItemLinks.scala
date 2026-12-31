package ua.org.wikimedia.mediawiki4s.dumps.wikidata

object ItemLinks:

  /** How many statements for an item as the value are no links, by the reason.
    *
    * @param deprecated
    *   of the deprecated rank, whatever they say
    * @param unknown
    *   "unknown value", and `noValue` "no value"
    * @param otherEntities
    *   values that are properties, lexemes or other entities than items
    */
  final case class LeftOut(
      deprecated: Long = 0,
      unknown: Long = 0,
      noValue: Long = 0,
      otherEntities: Long = 0
  )
