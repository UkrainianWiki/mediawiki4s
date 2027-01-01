package ua.org.wikimedia.mediawiki4s.bots.topics.list

import ua.org.wikimedia.mediawiki4s.record.Rating

/** What a list says of an article by the ratings of this wiki's projects.
  *
  * @param quality
  *   what the project of the topic says, else the best that any project does
  * @param importance
  *   what the project of the topic says: that of others is not for this topic
  */
private[topics] final case class Grades(quality: Option[String], importance: Option[String])

private[topics] object Grades:

  def of(ratings: Vector[Rating], project: Option[String]): Grades =
    val own = project.flatMap(Rating.of(ratings, _))
    Grades(
      own.flatMap(_.quality).orElse(Rating.bestQuality(ratings)).map(_.word),
      own.flatMap(_.importance).map(_.word)
    )
