package ua.org.wikimedia.mediawiki4s.oracle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Container
import ua.org.wikimedia.mediawiki4s.modules.{
  LogEventsParams,
  RevisionsParams,
  SiteInfoParams,
  UsersParams
}

/** The observer against the disposable wiki: one seeding, a few modules, the three readers. */
class ObserverContainerSpec extends AnyFlatSpec with Matchers:

  /** The read rights of the `suppress` group the oversighter's reader must hold. */
  private val SuppressReadRights =
    Set("hideuser", "viewsuppressed", "suppressionlog", "deletedhistory", "deletedtext")

  private lazy val seeded = OracleContainer.seed()
  private lazy val readers = OracleContainer.readers()
  private lazy val observer = Observer(readers)

  private def module(path: String): OracleModule =
    OracleModules.all.find(_.path == path).getOrElse(fail(s"no module $path"))

  private def observe(path: String): Observation =
    val started = System.nanoTime
    val observation = observer.observe(module(path), seeded)
    val millis = (System.nanoTime - started) / 1_000_000
    info(
      s"$path: ${observation.answers.size} answers, ${observation.refusals.size} refusals " +
        s"in $millis ms"
    )
    observation

  private lazy val revisions = observe(RevisionsParams.meta.path)

  private def isUnit(shape: Shape): Boolean = shape match
    case Shape.Unit(_) => true
    case _             => false

  /** A revision row of an answer with the state of its page, if the run seeded the page. */
  private final case class Row(row: ujson.Obj, page: Option[StateId])

  private def revisionRows(answer: Answer): Vector[Row] =
    for
      page <- KeyPath.at(answer.body, KeyPath.parse("query.pages[]"))
      revisions <- page.obj.get("revisions").toVector
      row <- revisions.arr.toVector.collect { case row: ujson.Obj => row }
    yield Row(row, seeded.stateOf(page.obj))

  /** The page of a state: its only target. */
  private def page(state: StateId): String = seeded.targets.get(state) match
    case Some(Vector(title)) => title
    case other               => fail(s"not one target of ${state.name}: $other")

  /** The row of the page's hidden revision (`userhidden`) in the reader's answer of the `user`
    * unit, which sends `rvprop=user` alone: the row carries no `revid`, so the page tells it.
    */
  private def hiddenRow(reader: Reader, state: StateId): ujson.Obj =
    val title = page(state)
    revisions.answers
      .find(answer => answer.reader == reader && answer.shape == Shape.Unit("user"))
      .toVector
      .flatMap(answer => KeyPath.at(answer.body, KeyPath.parse("query.pages[]")))
      .filter(_.obj.get("title").contains(ujson.Str(title)))
      .flatMap(_.obj.get("revisions").toVector.flatMap(_.arr))
      .collect {
        case row: ujson.Obj if row.value.get("userhidden").contains(ujson.True) => row
      } match
      case Vector(row) => row
      case other       => fail(s"not one hidden row of ${state.name} for $reader: $other")

  "Observer" should "give the oversighter's reader the suppress group's read rights" taggedAs
    Container in {
      val rights = readers(Reader.Suppressor).session.userInfo.rights
      SuppressReadRights.filterNot(rights.contains) shouldBe empty
    }

  it should "answer every shape of revisions for every reader" taggedAs Container in {
    revisions.refusals.foreach(refusal =>
      info(s"refused: ${refusal.reader} ${refusal.shape} ${refusal.code}")
    )
    Reader.values.foreach { reader =>
      val shapes = revisions.answers.filter(_.reader == reader).map(_.shape)
      withClue(s"$reader: ") {
        shapes.exists(isUnit) shouldBe true
        shapes should contain(Shape.AllValues)
        shapes.exists {
          case Shape.PropValue(_) => true
          case _                  => false
        } shouldBe true
        shapes should contain(Shape.Baseline)
        shapes.exists {
          case Shape.Example(_) => true
          case _                => false
        } shouldBe true
      }
    }
  }

  it should "keep only seeded rows, and some, in every unit's answer" taggedAs Container in {
    val units = revisions.answers.filter(answer => isUnit(answer.shape))
    units should not be empty
    units.foreach { answer =>
      withClue(s"${answer.reader} ${answer.shape}: ") {
        val rows = revisionRows(answer)
        rows should not be empty
        rows.filter(row => seeded.stateOf(row.row).orElse(row.page).isEmpty) shouldBe empty
      }
    }
  }

  it should "hide a hidden revision's user from the anonymous reader only" taggedAs Container in {
    hiddenRow(Reader.Anonymous, Catalogue.UserHidden).value.contains("user") shouldBe false
    hiddenRow(Reader.Sysop, Catalogue.UserHidden).value.contains("user") shouldBe true
    hiddenRow(Reader.Suppressor, Catalogue.UserHidden).value.contains("user") shouldBe true
  }

  it should "show a suppressed revision's user to the oversighter only" taggedAs Container in {
    hiddenRow(Reader.Sysop, Catalogue.Suppressed).value.contains("user") shouldBe false
    hiddenRow(Reader.Suppressor, Catalogue.Suppressed).value.contains("user") shouldBe true
  }

  it should "answer every reader for a list, a lookup and a call" taggedAs Container in {
    Vector(LogEventsParams.meta.path, UsersParams.meta.path, SiteInfoParams.meta.path).foreach {
      path =>
        val observation = observe(path)
        observation.answers.map(_.reader).distinct should contain theSameElementsAs Reader.values
    }
  }
