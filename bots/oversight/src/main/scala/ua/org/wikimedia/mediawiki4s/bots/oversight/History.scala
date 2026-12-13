package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError

/** Whether a revision carries a sensitive string (`Unknown`: its text could not be read). */
enum Carry:
  case Yes, No, Unknown

object History:

  /** Decides, for each revision of one page, whether it carries a string of `matcher`. `revs` is
    * oldest first; the first is the base (the last revision before the window, or the page's
    * first). The full text is read only at the base, after a revision that could not be read, and
    * where the diff to the previous revision cannot be seen or touches a word of a pattern in its
    * changed lines or in the unchanged lines shown around them (a line put inside, or taken from
    * between, the parts of a string split over lines changes no line that holds a word of it).
    */
  def carriers[F[_]](revs: Vector[Rev], matcher: Matcher, reader: SiteReader[F])(using
      m: MonadError[F]
  ): F[Map[Long, Carry]] =
    if revs.isEmpty then m.unit(Map.empty)
    else
      def carryOf(id: Long): F[Carry] =
        m.map(reader.content(Vector(id))) { texts =>
          texts.get(id).flatten match
            case Some(text) => if matcher.matches(text) then Carry.Yes else Carry.No
            case None       => Carry.Unknown
        }

      def step(prev: Rev, next: Rev, state: Carry): F[Carry] =
        if state == Carry.Unknown then carryOf(next.revId)
        else
          m.flatMap(reader.diff(prev.revId, next.revId)) {
            case Some(d) if !matcher.fragmentHit(d.removed ++ d.added ++ d.context) =>
              m.unit(state)
            case _ => carryOf(next.revId)
          }

      val first = revs.head
      val start = m.map(carryOf(first.revId))(c => (Map(first.revId -> c), c))
      val done = revs.zip(revs.tail).foldLeft(start) { case (acc, (prev, next)) =>
        m.flatMap(acc) { case (seen, state) =>
          m.map(step(prev, next, state))(c => (seen.updated(next.revId, c), c))
        }
      }
      m.map(done)(_._1)
