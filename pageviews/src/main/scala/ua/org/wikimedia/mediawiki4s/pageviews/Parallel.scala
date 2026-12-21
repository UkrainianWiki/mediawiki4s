package ua.org.wikimedia.mediawiki4s.pageviews

import scala.annotation.tailrec

import ox.channels.ChannelClosedException

/** What failed in a parallel stage of an ox flow: ox hands it on wrapped, once for each stage after
  * it. The reason is thrown as it was.
  */
private[pageviews] object Parallel:

  def unwrapped[A](body: => A): A =
    try body
    catch case e: ChannelClosedException.Error => throw reasonOf(e)

  @tailrec
  private def reasonOf(error: Throwable): Throwable = error match
    case ChannelClosedException.Error(reason) => reasonOf(reason)
    case other                                => other
