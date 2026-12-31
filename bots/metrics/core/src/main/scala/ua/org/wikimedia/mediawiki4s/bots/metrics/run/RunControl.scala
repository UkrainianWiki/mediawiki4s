package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec
import scala.util.control.NonFatal

/** What a person says of single activities while one run goes on: to leave one out, to put one off
  * and take it up again, or to finish with what is counted. Its methods may be called from any
  * thread, and each answers at once whether it holds: an activity is either counted or skipped,
  * whichever came first. A `false` changed nothing. While the run is being stopped, which its
  * `tell` says by an [[InterruptedException]], a method ends with that; of an activity counted
  * twice the one unit may then be changed and the other not, which matters to nobody, as such a run
  * makes no report.
  *
  * A run may count an activity twice, for its year and for its cohort: what a person says of it is
  * for both, and holds as long as it can for the year's, which is the one that a person sees.
  *
  * Only an activity whose lists are still to be read can be told so, or one that is read from the
  * wikis alone and is not counted yet: the edit history files of a wiki are read once, for all the
  * activities that need them.
  *
  * Every event of an activity is told through it, under its lock, so an event and what a person
  * said have one order. Whoever takes the events must therefore not call it while holding a lock
  * that its `tell` needs.
  *
  * @param soFar
  *   is given what is counted so far: nothing as the run begins, then all of it each time an
  *   activity of the year is counted or could not be. It is called from several threads at once, so
  *   one with less may come after one with more, and it must not take long, as the count waits for
  *   it.
  */
final class RunControl(soFar: CountSoFar => Unit):
  import RunControl.*

  /** One of a run that tells nobody what is counted so far. */
  def this() = this(_ => ())

  private val lock = ReentrantLock()

  /** A person said something, for the groups that wait for that. */
  private val said = lock.newCondition()

  // Changed only under the lock.
  private val now = AtomicReference(
    State(Vector.empty, Map.empty, Vector.empty, 0, _ => ())
  )

  private def state: State = now.get

  /** Leaves the activity out of the run and ends the reading of it. */
  def skip(activity: String): Boolean = locked {
    placeOf(activity) match
      case Some(Place.Skipped)         => true
      case Some(place) if place.isOpen =>
        openOf(activity).foreach(skipping)
        true
      case _ => false
  }

  /** Ends the reading of the activity, or keeps it from beginning, until it is [[resume]]d. Its
    * lists are then begun again, over the answers of the wikis that were kept.
    */
  def later(activity: String): Boolean = locked {
    placeOf(activity) match
      case Some(Place.PutOff)          => true
      case Some(place) if place.isOpen =>
        for (unit, place) <- openOf(activity) do
          moved(unit, Place.PutOff, RunEvent.PutOff(unit))
          ended(place)
        true
      case _ => false
  }

  /** Lets an activity that was put off be read, before the others that share its wikis. */
  def resume(activity: String): Boolean = locked {
    val putOff = state.unitsOf(activity).filter(isAt(_, Place.PutOff))
    putOff.foreach(unit => moved(unit, Place.Waiting, RunEvent.Resumed(unit)))
    if putOff.nonEmpty then
      now.set(state.copy(first = putOff ++ state.first.filterNot(putOff.contains)))
      said.signalAll()
    putOff.nonEmpty
  }

  /** Skips every activity that can still be, so that the run counts those whose lists are read and
    * makes its report; `false` when there is none.
    */
  def finish(): Boolean = locked {
    val open = openAmong(state.order)
    open.foreach(skipping)
    open.nonEmpty
  }

  /** Where the activity is that a person sees: the year's, or the cohort's of one that the year
    * lacks.
    */
  private def placeOf(activity: String): Option[Place] =
    state.unitsOf(activity).headOption.flatMap(state.places.get)

  /** What of the activity can still be skipped, with where it is. */
  private def openOf(activity: String): Vector[(RunUnit, Place)] =
    openAmong(state.unitsOf(activity))

  private def openAmong(units: Vector[RunUnit]): Vector[(RunUnit, Place)] =
    for
      unit <- units
      place <- state.places.get(unit)
      if place.isOpen
    yield unit -> place

  /** How many groups have only activities left that were put off. */
  private[metrics] def waitingGroups: Int = locked(state.waiting)

  /** Begins a run of `units`, whose events go to `tell`. */
  private[metrics] def begin(units: Vector[RunUnit], tell: RunEvent => Unit): Unit = locked {
    now.set(State(units, units.map(_ -> Place.Waiting).toMap, Vector.empty, 0, tell))
  }

  /** Gives what is counted so far; whatever becomes of it does nothing to the run. */
  private[metrics] def tellSoFar(of: CountSoFar): Unit =
    try soFar(of)
    catch case NonFatal(_) => ()

  /** Whether a person skipped some of `units`, and none of the others is counted or can still be.
    */
  private[metrics] def hasNothingLeft(units: Vector[RunUnit]): Boolean = locked {
    val places = units.flatMap(state.places.get)
    places.contains(Place.Skipped) &&
    places.forall(place => place == Place.Skipped || place == Place.Failed)
  }

  /** Tells an `event` of the unit, and with it that the unit's lists are read or that it is over.
    * One that was skipped or put off meanwhile tells nothing more: the event ends its reading, also
    * when something swallowed the interrupt.
    */
  private[metrics] def told(unit: RunUnit, event: RunEvent): Unit = locked {
    state.places.get(unit) match
      case Some(place) if !place.isCut => moved(unit, after(place, event), event)
      case _                           => throw InterruptedException()
  }

  /** What `act` gives for each of the `units`, one after another as a person leaves them; `None`
    * for one that was skipped. Each is read on a thread of its own, which alone an interrupt ends.
    * While only activities are left that were put off, it goes on with those `beside`, which it
    * leaves out otherwise, and then waits, or without `waits` ends. What was not come to is not in
    * what it gives.
    */
  private[metrics] def inTurn[A](
      units: Vector[RunUnit],
      beside: Vector[RunUnit],
      waits: Boolean
  )(
      act: RunUnit => A
  ): Map[RunUnit, Option[A]] =
    @tailrec def next(
        done: Map[RunUnit, Option[A]]
    ): Map[RunUnit, Option[A]] =
      val left = units.filterNot(done.contains)
      nextOf(left, beside.filterNot(done.contains), waits) match
        case None => done ++ left.filter(unit => locked(isAt(unit, Place.Skipped))).map(_ -> None)
        case Some(unit) =>
          // The scope ends the thread, and waits for its end, when this one is interrupted.
          ox.unsupervised(ox.forkUnsupervised(reading(unit)(act)).join()) match
            // It was skipped or put off, which the next choice takes into account.
            case None  => next(done)
            case found => next(done.updated(unit, found))
    next(Map.empty)

  /** The one of `units` to read next; `None` once nothing is left. While all that is left was put
    * off it is one of those `beside`; without one it `waits`, or gives `None` too.
    */
  private def nextOf(
      units: Vector[RunUnit],
      beside: Vector[RunUnit],
      waits: Boolean
  ): Option[RunUnit] =
    lock.lockInterruptibly()
    try
      @tailrec def choose(): Option[RunUnit] =
        def ready(of: Vector[RunUnit]) =
          val open = of.filterNot(unit => isAt(unit, Place.Skipped) || isAt(unit, Place.PutOff))
          state.first.find(open.contains).orElse(open.headOption)
        val next = ready(units).orElse(ready(beside))
        if units.forall(isAt(_, Place.Skipped)) then None
        else if next.nonEmpty || !waits then next
        else
          now.set(state.copy(waiting = state.waiting + 1))
          try said.await()
          finally now.set(state.copy(waiting = state.waiting - 1))
          choose()
      choose()
    finally lock.unlock()

  /** What `act` gives for the unit on this thread; `None` when it was skipped or put off before
    * that was told.
    */
  private def reading[A](unit: RunUnit)(act: RunUnit => A): Option[A] =
    val isRead = locked {
      if isAt(unit, Place.Waiting) then
        now.set(state.at(unit, Place.Reading(Thread.currentThread)))
        true
      // Its lists are read, or it failed: nobody can end it now.
      else !isCut(unit)
    }
    if !isRead then None
    else
      val found =
        try Some(act(unit))
        catch case _: InterruptedException if locked(isCut(unit)) => None
      found.filterNot(_ => locked(isCut(unit)))

  private def isAt(unit: RunUnit, place: Place): Boolean = state.places.get(unit).contains(place)

  private def isCut(unit: RunUnit): Boolean = state.places.get(unit).exists(_.isCut)

  private def skipping(unit: RunUnit, place: Place): Unit =
    val event =
      if unit.ofCohort then RunEvent.CohortNotCounted(unit.activity, Failure.Skipped.why)
      else RunEvent.NotCounted(unit.activity, Failure.Skipped)
    moved(unit, Place.Skipped, event)
    ended(place)
    said.signalAll()

  /** The unit goes to `place`, which `event` tells; an event that cannot be told, as the run is
    * being stopped, changes nothing.
    */
  private def moved(unit: RunUnit, place: Place, event: RunEvent): Unit =
    val before = state
    now.set(state.at(unit, place))
    try state.tell(event)
    catch
      case error: Throwable =>
        now.set(before)
        throw error

  /** Ends the reading of a unit that was at `place`: under the lock, so that its thread is still at
    * that unit.
    */
  private def ended(place: Place): Unit = place match
    case Place.Reading(by) => by.interrupt()
    case _                 => ()

  private def locked[A](act: => A): A =
    lock.lock()
    try act
    finally lock.unlock()

private[metrics] object RunControl:

  /** Where a unit is. */
  private enum Place:
    case Waiting, PutOff, Listed, Counted, Failed, Skipped

    /** It is read by this thread. */
    case Reading(by: Thread)

    /** Whether a person can still skip it. */
    def isOpen: Boolean = this match
      case Waiting | PutOff | Reading(_)       => true
      case Listed | Counted | Failed | Skipped => false

    /** Whether what is being read of it is for nothing. */
    def isCut: Boolean = this match
      case Waiting | PutOff | Skipped             => true
      case Listed | Counted | Failed | Reading(_) => false

  /** Where a unit at `place` is once `event` of it is told. */
  private def after(place: Place, event: RunEvent): Place = event match
    case RunEvent.ListsRead(_, _) | RunEvent.CohortListsRead(_)      => Place.Listed
    case RunEvent.Counted(_, _, _) | RunEvent.CohortCounted(_)       => Place.Counted
    case RunEvent.NotCounted(_, _) | RunEvent.CohortNotCounted(_, _) => Place.Failed
    case _                                                           => place

  /** What there is to count in its `order`, and what of it goes `first`; `waiting` groups wait for
    * a person.
    */
  private final case class State(
      order: Vector[RunUnit],
      places: Map[RunUnit, Place],
      first: Vector[RunUnit],
      waiting: Int,
      tell: RunEvent => Unit
  ):
    def at(unit: RunUnit, place: Place): State = copy(places = places.updated(unit, place))

    /** What is counted of the activity, that of the year first. */
    def unitsOf(activity: String): Vector[RunUnit] =
      Vector(RunUnit.ofYear(activity), RunUnit.ofCohort(activity)).filter(places.contains)
