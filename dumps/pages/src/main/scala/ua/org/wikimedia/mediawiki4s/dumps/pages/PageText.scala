package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.{
  Contributor,
  PageRecord,
  RevisionRecord,
  Sha1,
  Visibility
}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleCodec, TitleError}

/** What stands before a page's text, by which a reader can leave the page out.
  *
  * @param redirect
  *   the page that this one leads to, when it is a redirect
  */
final case class PageHead(
    id: PageId,
    namespace: Namespace,
    title: PageTitle,
    redirect: Option[PageTitle]
)

/** A page with its newest revision, as the file gives them.
  *
  * @param redirect
  *   the page that this one leads to, when it is a redirect
  * @param parent
  *   the revision before, `None` for a page's first, for which the file has none or 0
  * @param contributor
  *   a temporary account is `Contributor.Named`, since the file does not tell it from another
  * @param comment
  *   `None` when there is none or it is hidden, which `visibility` tells
  * @param model
  *   the content model of `text`: `wikitext`, `Scribunto`, `css` and others
  * @param text
  *   the main text; `""` when the page is empty, its text hidden, which `visibility` tells, or not
  *   there, which [[textMissing]] tells
  * @param bytes
  *   the size that the wiki gives the text, also a hidden one. For most models that is the length
  *   of `text` in UTF-8, but not for all: Wikisource's `proofread-page` and `proofread-index` and
  *   Commons' `wikibase-mediainfo` differ, and so do a few `wikitext` pages
  * @param sha1
  *   that of `text`, as the file gives it, not checked against the text; `None` for an empty page
  *   and in files that do not give it on the text itself: the revision's own `<sha1>` element is
  *   passed over
  * @param slots
  *   the other texts of the revision, such as the structured data of a file of Commons
  * @param visibility
  *   its `contentHidden` is of `text` alone; [[SlotText.hidden]] tells of each other one
  */
final case class PageText(
    id: PageId,
    namespace: Namespace,
    title: PageTitle,
    redirect: Option[PageTitle],
    revision: RevisionId,
    parent: Option[RevisionId],
    time: Instant,
    contributor: Contributor,
    comment: Option[String],
    minor: Boolean,
    model: String,
    text: String,
    bytes: Long,
    sha1: Option[Sha1],
    slots: Vector[SlotText],
    visibility: Visibility
):

  /** Whether the wiki has a text here that it could not give when the file was written: the file
    * has its size, mostly its SHA-1 too, but `text` is `""`, though the page is not empty.
    * MediaWiki's `XmlDumpWriter::writeSlot` writes so when it cannot load a text. A hidden text is
    * not missing. A text of which the file has a SHA-1 but neither its size nor the text itself
    * reads as empty.
    *
    * That `bytes` is another number than the length of `text` does not mean this: some content
    * models count otherwise.
    */
  def textMissing: Boolean = SlotText.isMissing(text, bytes, visibility.contentHidden)

  /** The page and its revision as the records that every source gives, the titles read by `codec`;
    * `Left` when it refuses one of them. The page's length is `bytes`, and the revision's that of
    * all slots together, as in MediaWiki's own tables; a revision with several slots has no SHA-1
    * here, since the wiki's is one of them all. The content of a hidden text is `None`, and so is
    * that of one the wiki could not give ([[textMissing]]); an empty page's is `""`.
    */
  def toRecords(codec: TitleCodec): Either[TitleError, (PageRecord, RevisionRecord)] =
    for
      own <- codec.read(title.value)
      target <- redirect.fold[Either[TitleError, Option[Title]]](Right(None)) { to =>
        codec.read(to.value).map(Some(_))
      }
    yield (pageRecord(own, target), revisionRecord)

  private def pageRecord(own: Title, target: Option[Title]): PageRecord =
    PageRecord(
      pageId = id,
      title = own,
      redirect = Some(target.isDefined),
      redirectTarget = target,
      latestRevId = Some(revision),
      length = Some(bytes),
      contentModel = Some(model)
    )

  private def revisionRecord: RevisionRecord =
    RevisionRecord(
      revId = revision,
      pageId = Some(id),
      parentId = parent,
      timestamp = time,
      contributor = Some(contributor),
      comment = comment,
      minor = Some(minor),
      bytes = Some(bytes + slots.map(_.bytes).sum),
      sha1 = sha1.filter(_ => slots.isEmpty),
      content = Option.when(!visibility.contentHidden && !textMissing)(text),
      contentModel = Some(model),
      visibility = visibility
    )

/** A text of a revision beside its main one.
  *
  * @param role
  *   what it is for: `mediainfo` for a file's structured data
  * @param model
  *   its content model, such as `wikibase-mediainfo`
  * @param text
  *   as the file gives it, the structured data as JSON; `""` when hidden or [[textMissing]]
  * @param bytes
  *   the size that the wiki gives it, for structured data another number than the length of `text`
  * @param sha1
  *   as in [[PageText]]
  * @param hidden
  *   whether an administrator has hidden it
  */
final case class SlotText(
    role: String,
    model: String,
    text: String,
    bytes: Long,
    sha1: Option[Sha1],
    hidden: Boolean
):

  /** Whether the wiki could not give this text, as [[PageText.textMissing]] tells of the main one.
    */
  def textMissing: Boolean = SlotText.isMissing(text, bytes, hidden)

object SlotText:

  /** The one rule for the main text and the others. */
  private[pages] def isMissing(text: String, bytes: Long, hidden: Boolean): Boolean =
    text.isEmpty && bytes > 0 && !hidden
