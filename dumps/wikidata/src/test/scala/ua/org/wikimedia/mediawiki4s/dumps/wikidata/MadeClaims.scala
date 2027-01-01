package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import ua.org.wikimedia.mediawiki4s.item.Calendar

import MadeItems.item

/** Made-up statements as Wikidata's dump writes them, for the claims of an item of [[MadeItems]].
  */
object MadeClaims:

  /** The item `number` with these statements by their properties, and pages on these wikis. */
  def withClaims(
      number: Int,
      claims: Seq[(Int, Seq[String])],
      sites: Seq[String] = Vector.empty
  ): String =
    val all = claims.map((property, some) => s""""P$property":${some.mkString("[", ",", "]")}""")
    item(
      s"Q$number",
      Map("uk" -> s"Зразок $number"),
      sites.map(_ -> s"Сторінка $number").toMap,
      all.mkString(",")
    )

  /** A statement whose value is in `snak`, with what stands after its rank in `more`. */
  def statement(snak: String, rank: String = "normal", more: String = ""): String =
    s"""{"mainsnak":$snak,"type":"statement","id":"q1$$made-up","rank":"$rank"$more}"""

  /** A statement whose value is an item. */
  def link(value: Int, rank: String = "normal", more: String = ""): String =
    statement(entity(s""""entity-type":"item","numeric-id":$value,"id":"Q$value""""), rank, more)

  /** The value that is an entity with these fields. */
  def entity(fields: String): String =
    s"""{"snaktype":"value","property":"P1","datavalue":{"value":{$fields},""" +
      """"type":"wikibase-entityid"},"datatype":"wikibase-item"}"""

  /** "Unknown value" (`somevalue`) or "no value" (`novalue`). */
  def without(kind: String, datatype: String = "wikibase-item"): String =
    s"""{"snaktype":"$kind","property":"P1","datatype":"$datatype"}"""

  /** The value that is a date, its slashes escaped as in the dump, with `more` fields of its value.
    */
  def time(
      written: String,
      precision: Int,
      calendar: Calendar = Calendar.Gregorian,
      more: String = ""
  ): String =
    timeOf(
      s"""{"time":"$written","timezone":0,"before":0,"after":0,"precision":$precision,""" +
        s""""calendarmodel":"${calendar.model.replace("/", "\\/")}"$more}"""
    )

  /** A snak for a date with `value` as what it says. */
  def timeOf(value: String): String =
    s"""{"snaktype":"value","property":"P1","datavalue":{"value":$value,"type":"time"},""" +
      """"datatype":"time"}"""

  /** What stands after the rank of a statement whose circumstances (P1480) are told. */
  val Uncertain: String =
    s""","qualifiers":{"P1":[${text("x")}],"P1480":[${entity(""""id":"Q5727902"""")}]}"""

  def text(value: String): String =
    s"""{"snaktype":"value","property":"P1","datavalue":{"value":${ujson.write(value)},""" +
      """"type":"string"},"datatype":"string"}"""
