package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec

/** What a person says of single activities while one run goes on: to leave one out, to put one off
  * and take it up again, or to finish with what is counted. Its methods may be called from any
  * thread, and each answers at once whether it holds: an activity is either counted or skipped,
  * whichever came first. A `false` changed nothing.
  *
  * Only an activity whose lists are still to be read can be told so, or one that is read from the
  * wikis alone and is not counted yet: the edit history files are read for all of them at once.
  *
  * Every event of an activity is told through it, under its lock, so an event and what a person
  * said have one order. Whoever takes the events must therefore not call it while holding a lock
  * that its `tell` needs.
  */
final class RunControl:
  import RunControl.*

  private val lock = ReentrantLock()

  /** A person said something, for the groups that wait for that. */
  private val said = lock.newCondition()

  // Changed only under the lock.
  private val now = AtomicReference(
    State(Vector.empty, Map.empty, Set.empty, Vector.empty, 0, _ => ())
  )

  private def state: State = now.get

  /** Leaves the activity out of the run and ends the reading of it. */
  def skip(activity: String): Boolean = locked {
    state.places.get(activity) match
      case Some(Place.Skipped)         => true
      case Some(place) if place.isOpen =>
        skipping(activity, place)
        true
      case _ => false
  }

  /** Ends the reading of the activity, or keeps it from beginning, until it is [[resume]]d. What
    * was read of its lists is lost.
    */
  def later(activity: String): Boolean = locked {
    state.places.get(activity) match
      case Some(Place.PutOff)          => true
      case Some(place) if place.isOpen =>
        moved(activity, Place.PutOff, RunEvent.PutOff(activity))
        ended(place)
        true
      case _ => false
  }

  /** Lets an activity that was put off be read, before the others that share its wikis. */
  def resume(activity: String): Boolean = locked {
    val isPutOff = state.places.get(activity).contains(Place.PutOff)
    if isPutOff then
      moved(activity, Place.Waiting, RunEvent.Resumed(activity))
      now.set(state.copy(first = activity +: state.first.filterNot(_ == activity)))
      said.signalAll()
    isPutOff
  }

  /** Skips every activity that can still be, so that the run counts those whose lists are read and
    * makes its report; `false` when there is none.
    */
  def finish(): Boolean = locked {
    val open = for
      activity <- state.order
      place <- state.places.get(activity)
      if place.isOpen
    yield activity -> place
    open.foreach(skipping)
    open.nonEmpty
  }

  /** How many groups have only activities left that were put off. */
  private[metrics] def waitingGroups: Int = locked(state.waiting)

  /** Begins a run of `activities`, by their ids; those `apart` are counted for their retention
    * alone. Their events go to `tell`.
    */
  private[metrics] def begin(
      activities: Vector[String],
      apart: Set[String],
      tell: RunEvent => Unit
  ): Unit = locked {
    val places = activities.map(_ -> Place.Waiting).toMap
    now.set(State(activities, places, apart, Vector.empty, 0, tell))
  }

  /** Whether a person skipped so much that no activity is left to count. */
  private[metrics] def hasNothingLeft: Boolean = locked {
    val places = state.places.values.toVector
    places.contains(Place.Skipped) &&
    places.forall(place => place == Place.Skipped || place == Place.Over)
  }

  /** Tells an `event` of the activity, and with it that the activity's lists are read or that it is
    * over. One that was skipped or put off meanwhile tells nothing more: the event ends its
    * reading, also when something swallowed the interrupt.
    */
  private[metrics] def told(activity: String, event: RunEvent): Unit = locked {
    state.places.get(activity) match
      case Some(place) if !place.isCut => moved(activity, after(place, event), event)
      case _                           => throw InterruptedException()
  }

  /** What `act` gives for each of the activities `ids`, one after another as a person leaves them;
    * `None` for one that was skipped. Each is read on a thread of its own, which alone an interrupt
    * ends. While only activities are left that were put off, it waits.
    */
  private[metrics] def inTurn[A](ids: Vector[String])(act: String => A): Map[String, Option[A]] =
    @tailrec def next(left: Vector[String], done: Map[String, Option[A]]): Map[String, Option[A]] =
      nextOf(left) match
        case None     => done ++ left.map(_ -> None)
        case Some(id) =>
          // The scope ends the thread, and waits for its end, when this one is interrupted.
          ox.unsupervised(ox.forkUnsupervised(reading(id)(act)).join()) match
            // It was skipped or put off, which the next choice takes into account.
            case None  => next(left, done)
            case found => next(left.filterNot(_ == id), done.updated(id, found))
    next(ids, Map.empty)

  /** The one of `ids` to read next, waited for while all that is left was put off; `None` once
    * nothing is.
    */
  private def nextOf(ids: Vector[String]): Option[String] =
    lock.lockInterruptibly()
    try
      @tailrec def choose(): Option[String] =
        val left = ids.filterNot(isAt(_, Place.Skipped))
        val ready = left.filterNot(isAt(_, Place.PutOff))
        if left.isEmpty then None
        else if ready.nonEmpty then state.first.find(ready.contains).orElse(ready.headOption)
        else
          now.set(state.copy(waiting = state.waiting + 1))
          try said.await()
          finally now.set(state.copy(waiting = state.waiting - 1))
          choose()
      choose()
    finally lock.unlock()

  /** What `act` gives for the activity on this thread; `None` when it was skipped or put off before
    * that was told.
    */
  private def reading[A](id: String)(act: String => A): Option[A] =
    val isRead = locked {
      if isAt(id, Place.Waiting) then
        now.set(state.at(id, Place.Reading(Thread.currentThread)))
        true
      // Its lists are read, or it failed: nobody can end it now.
      else !isCut(id)
    }
    if !isRead then None
    else
      val found =
        try Some(act(id))
        catch case _: InterruptedException if locked(isCut(id)) => None
      found.filterNot(_ => locked(isCut(id)))

  private def isAt(id: String, place: Place): Boolean = state.places.get(id).contains(place)

  private def isCut(id: String): Boolean = state.places.get(id).exists(_.isCut)

  private def skipping(activity: String, place: Place): Unit =
    val event =
      if state.apart(activity) then RunEvent.CohortNotCounted(activity, Failure.Skipped.why)
      else RunEvent.NotCounted(activity, Failure.Skipped)
    moved(activity, Place.Skipped, event)
    ended(place)
    said.signalAll()

  /** The activity goes to `place`, which `event` tells; an event that cannot be told, as the run is
    * being stopped, changes nothing.
    */
  private def moved(activity: String, place: Place, event: RunEvent): Unit =
    val before = state
    now.set(state.at(activity, place))
    try state.tell(event)
    catch
      case error: Throwable =>
        now.set(before)
        throw error

  /** Ends the reading of an activity that was at `place`: under the lock, so that its thread is
    * still at that activity.
    */
  private def ended(place: Place): Unit = place match
    case Place.Reading(by) => by.interrupt()
    case _                 => ()

  private def locked[A](act: => A): A =
    lock.lock()
    try act
    finally lock.unlock()

private object RunControl:

  /** Where an activity is. */
  private enum Place:
    case Waiting, PutOff, Listed, Over, Skipped

    /** It is read by this thread. */
    case Reading(by: Thread)

    /** Whether a person can still skip it. */
    def isOpen: Boolean = this match
      case Waiting | PutOff | Reading(_) => true
      case Listed | Over | Skipped       => false

    /** Whether what is being read of it is for nothing. */
    def isCut: Boolean = this match
      case Waiting | PutOff | Skipped => true
      case Listed | Over | Reading(_) => false

  /** Where an activity at `place` is once `event` of it is told. */
  private def after(place: Place, event: RunEvent): Place = event match
    case RunEvent.ListsRead(_, _) | RunEvent.CohortListsRead(_) => Place.Listed
    case RunEvent.Counted(_, _, _) | RunEvent.CohortCounted(_) | RunEvent.NotCounted(_, _) |
        RunEvent.CohortNotCounted(_, _) =>
      Place.Over
    case _ => place

  /** The activities in their `order`, those `apart` for their retention alone and those that go
    * `first`; `waiting` groups wait for a person.
    */
  private final case class State(
      order: Vector[String],
      places: Map[String, Place],
      apart: Set[String],
      first: Vector[String],
      waiting: Int,
      tell: RunEvent => Unit
  ):
    def at(activity: String, place: Place): State = copy(places = places.updated(activity, place))
