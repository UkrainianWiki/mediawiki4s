package ua.org.wikimedia.mediawiki4s.dumps.categories

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.record.Rating

/** Ratings made up for a spec, by the ids of the articles. */
object MadeRatings:

  def apply(
      wiki: String,
      date: LocalDate,
      names: RatingNames,
      byArticle: Map[Long, Vector[Rating]]
  ): ArticleRatings = ArticleRatings(wiki, date, names, Vector.empty, byArticle)
