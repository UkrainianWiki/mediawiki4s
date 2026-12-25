package ua.org.wikimedia.mediawiki4s.json

import ua.org.wikimedia.mediawiki4s.id.*
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.user.UserName
import upickle.default.{ReadWriter, readwriter}

/** The upickle codecs of `model`'s ids, of `title.Namespace`, of the title types and of
  * `user.UserName`, which `model` keeps out of its own companions so that it depends on no JSON
  * library. Each id is read and written as the number it is. Bring them in with
  * `import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given` wherever upickle reads or writes an
  * id, a case class's reader (`macroR`) included.
  */
object IdCodecs:

  /** A user name as its text, every underscore read as a space. */
  given ReadWriter[UserName] = readwriter[String].bimap[UserName](_.value, UserName(_))

  /** A page id as its number. */
  given ReadWriter[PageId] = readwriter[Long].bimap[PageId](_.value, PageId(_))

  /** A revision id as its number. */
  given ReadWriter[RevisionId] = readwriter[Long].bimap[RevisionId](_.value, RevisionId(_))

  /** A user id as its number. */
  given ReadWriter[UserId] = readwriter[Long].bimap[UserId](_.value, UserId(_))

  /** A global user id as its number. */
  given ReadWriter[GlobalUserId] = readwriter[Long].bimap[GlobalUserId](_.value, GlobalUserId(_))

  /** A log id as its number. */
  given ReadWriter[LogId] = readwriter[Long].bimap[LogId](_.value, LogId(_))

  /** A recent change id as its number. */
  given ReadWriter[RecentChangeId] =
    readwriter[Long].bimap[RecentChangeId](_.value, RecentChangeId(_))

  /** A block id as its number. */
  given ReadWriter[BlockId] = readwriter[Long].bimap[BlockId](_.value, BlockId(_))

  /** An AbuseFilter log id as its number. */
  given ReadWriter[AbuseLogId] = readwriter[Long].bimap[AbuseLogId](_.value, AbuseLogId(_))

  /** An AbuseFilter filter id as its number. */
  given ReadWriter[AbuseFilterId] = readwriter[Long].bimap[AbuseFilterId](_.value, AbuseFilterId(_))

  /** A deleted file id as its number. */
  given ReadWriter[FileArchiveId] = readwriter[Long].bimap[FileArchiveId](_.value, FileArchiveId(_))

  /** A namespace as its number. */
  given ReadWriter[Namespace] = readwriter[Int].bimap[Namespace](_.value, Namespace(_))

  /** A page's title as its text, every underscore read as a space. */
  given ReadWriter[PageTitle] = readwriter[String].bimap[PageTitle](_.value, PageTitle(_))

  /** A file's title as its text; read from any prefix the wiki writes (a localised one included)
    * into the canonical `File:`, for answers whose namespace is the file namespace by the module.
    */
  given ReadWriter[FileTitle] =
    readwriter[String].bimap[FileTitle](_.value, text => fileTitle(PageTitle(text)))

  /** A category's title as its text, read into the canonical `Category:` as [[FileTitle]]'s is. */
  given ReadWriter[CategoryTitle] =
    readwriter[String].bimap[CategoryTitle](_.value, text => categoryTitle(PageTitle(text)))

  /** A file's name as its text. */
  given ReadWriter[FileName] = readwriter[String].bimap[FileName](_.value, FileName(_))

  /** A category's name as its text. */
  given ReadWriter[CategoryName] = readwriter[String].bimap[CategoryName](_.value, CategoryName(_))

  /** A title's text without its namespace, as its text. */
  given ReadWriter[TitleText] = readwriter[String].bimap[TitleText](_.value, TitleText(_))

  // A key read as a file's or a category's title holds only titles of that namespace, which is
  // given here, so `asFile` and `asCategory` are always `Some`: the fallback is never taken.
  private def fileTitle(title: PageTitle): FileTitle =
    title.asFile(Namespace.File).getOrElse(File(title.value))

  private def categoryTitle(title: PageTitle): CategoryTitle =
    title.asCategory(Namespace.Category).getOrElse(Category(title.value))
