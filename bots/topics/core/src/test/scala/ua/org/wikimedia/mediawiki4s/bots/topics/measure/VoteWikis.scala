package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.time.LocalDate

/** A made-up main wiki and its references. A topic is the category "Topic", of item 1, with the
  * subcategory "Sub"; "Other" is beside it. Each reference files the articles of the items given:
  * `under` in "Sub", `beside` in "Other".
  */
object VoteWikis:

  val Day: LocalDate = LocalDate.of(2026, 12, 1)

  private val Tree = Vector(Filed("Topic", Some(1)), Filed("Sub", Some(2)), Filed("Other", Some(3)))
  private val Links = Vector("Topic" -> "Sub")

  /** A wiki with an article for each item of `items`, in that order. */
  def main(items: Long*): FiledGraph =
    FiledGraph(
      "uk.example",
      Day,
      Tree,
      Links,
      items.toVector.map(item => FiledArticle(Some(item), Vector("Topic")))
    )

  def reference(
      wiki: String,
      day: LocalDate,
      under: Vector[Long],
      beside: Vector[Long]
  ): FiledGraph =
    FiledGraph(
      wiki,
      day,
      Tree,
      Links,
      under.map(item => FiledArticle(Some(item), Vector("Sub"))) ++
        beside.map(item => FiledArticle(Some(item), Vector("Other")))
    )
