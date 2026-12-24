package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable.ArrayBuffer

import ua.org.wikimedia.mediawiki4s.bots.popular.publish.{
  CardFile,
  CardUploaded,
  ListSaved,
  Publishing
}

/** Publishing without a wiki, as `account`: it records each call, answers a page's save as `lists`
  * scripts it (`Saved` otherwise), reads the files of `existing` as on Commons, and answers a
  * file's upload as `uploads` scripts it (`Uploaded` otherwise).
  */
final class FakePublishing(
    val account: Option[String],
    lists: Map[String, ListSaved],
    existing: Set[String],
    uploads: Map[String, CardUploaded]
) extends Publishing:
  private val made = ArrayBuffer.empty[FakePublishing.Call]

  /** The calls made, in order. */
  def calls: Vector[FakePublishing.Call] = made.toVector

  def saveList(page: String, list: String, summary: String): ListSaved =
    made += FakePublishing.Call.SaveList(page, list, summary)
    lists.getOrElse(page, ListSaved.Saved)

  def cardsExisting(names: Vector[String]): Set[String] =
    made += FakePublishing.Call.Existing(names)
    existing.intersect(names.toSet)

  def uploadCard(file: CardFile, svg: Array[Byte], replace: Boolean): CardUploaded =
    made += FakePublishing.Call.Upload(file, String(svg, UTF_8), replace)
    uploads.getOrElse(file.name, CardUploaded.Uploaded)

object FakePublishing:

  /** The account of the fake's publications. */
  val Account: String = "ExampleBot"

  /** A call to the port, with what it was given. */
  enum Call:
    case SaveList(page: String, list: String, summary: String)
    case Existing(names: Vector[String])
    case Upload(file: CardFile, svg: String, replace: Boolean)

  /** Publishing as [[Account]] where every save and upload goes through and no file exists. */
  def apply(): FakePublishing = new FakePublishing(Some(Account), Map.empty, Set.empty, Map.empty)
