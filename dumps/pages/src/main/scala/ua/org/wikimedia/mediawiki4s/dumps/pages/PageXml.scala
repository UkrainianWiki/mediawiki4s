package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.{ByteArrayInputStream, SequenceInputStream}
import java.nio.charset.StandardCharsets.{US_ASCII, UTF_8}
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.NoSuchElementException
import javax.xml.stream.XMLInputFactory

import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.record.{Contributor, Sha1, Visibility}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Reads the pieces of XML that [[PagePieces]] gives. Elements that are not known are passed over
  * with all they hold. What does not read is `DumpError.Damaged`, which names the file and, where
  * it is known, the page's id, never what the file holds. Several threads may read at once, each
  * its own piece.
  */
private[pages] object PageXml:

  /** The top of a file, its first piece, which ends before the outermost element does. */
  def head(piece: Array[Byte], name: String): FileHead =
    val xml = XmlCursor.open(ByteArrayInputStream(piece), name, Factory)
    xml.root()

    @tailrec
    def site(): FileHead =
      xml.child() match
        case None             => throw xml.damaged(missing("siteinfo"))
        case Some("siteinfo") => HeadReader(xml).read()
        case Some(_)          =>
          xml.skip()
          site()
    site()

  /** The pages of any other piece that are `wanted`, each read when it is asked for, by `hasNext`
    * too. A failure comes after the pages before it, and is final: it is given again.
    *
    * Of a page not wanted no text is made; that it is damaged is told only when its XML does not
    * read or it has a second revision.
    */
  def pages(piece: Array[Byte], name: String, wanted: PageHead => Boolean): PagesOfPiece =
    pages(piece, name, wanted, Factory)

  /** As the other, with a factory of one's own. */
  def pages(
      piece: Array[Byte],
      name: String,
      wanted: PageHead => Boolean,
      factory: XMLInputFactory
  ): PagesOfPiece = PagesOfPiece(piece, name, wanted, factory)

  /** The JDK's own parser, whatever other one the class path has. It reads no document type and
    * fetches nothing. The JVM's limits for entities, stricter in newer ones, are off: they count
    * each `&lt;` of a text, though without a document type there is nothing to guard against.
    */
  def newFactory(): XMLInputFactory =
    val factory = XMLInputFactory.newDefaultFactory()
    val off = Boolean.box(false)
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, off)
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, off)
    factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, off)
    EntityLimits.filter(factory.isPropertySupported).foreach(factory.setProperty(_, NoLimit))
    factory

  private val EntityLimits = Vector(
    "jdk.xml.totalEntitySizeLimit",
    "jdk.xml.maxGeneralEntitySizeLimit",
    "jdk.xml.entityExpansionLimit",
    "jdk.xml.entityReplacementLimit"
  )

  private val NoLimit = "0"

  private val Factory = newFactory()

  /** The elements of `piece` within one outermost element, as XML must have it: a piece has none of
    * its own, but the file's last one ends the file's. The piece itself is not copied.
    */
  private[pages] def rooted(piece: Array[Byte]): SequenceInputStream =
    val end = if endsExport(piece) then Array.emptyByteArray else RootEnd
    SequenceInputStream(
      Iterator(RootStart, piece, end).map(ByteArrayInputStream(_)).asJavaEnumeration
    )

  private val RootStart = "<mediawiki>".getBytes(US_ASCII)
  private val RootEnd = "</mediawiki>".getBytes(US_ASCII)

  private def endsExport(piece: Array[Byte]): Boolean =
    val last = piece.lastIndexWhere(byte => !Character.isWhitespace(byte.toInt))
    piece.slice(last + 1 - RootEnd.length, last + 1).sameElements(RootEnd)

  private[pages] def missing(element: String): String = s"no <$element>"

/** Reads `<siteinfo>`, at whose start `xml` is. */
private final class HeadReader(xml: XmlCursor):

  /** A namespace as the file has it, the case rule only when it has one of its own. */
  private final case class Listed(id: Namespace, name: String, caseRule: Option[String])

  private final case class Site(values: Map[String, String], namespaces: Option[Vector[Listed]])

  def read(): FileHead =
    val site = xml.children(Site(Map.empty, None)) {
      case (before, element @ ("sitename" | "dbname" | "generator" | "case")) =>
        before.copy(values = before.values.updated(element, xml.text()))
      case (before, "namespaces") => before.copy(namespaces = Some(namespaces()))
      case (before, _)            =>
        xml.skip()
        before
    }
    def value(element: String): String =
      site.values.getOrElse(element, throw xml.damaged(PageXml.missing(element)))
    val general = value("case")
    FileHead(
      siteName = value("sitename"),
      database = value("dbname"),
      generator = value("generator"),
      caseRule = NamespaceInfo.Case.fromWire(general),
      namespaces = site.namespaces
        .getOrElse(throw xml.damaged(PageXml.missing("namespaces")))
        .map { listed =>
          NamespaceInfo(
            listed.id,
            listed.name,
            Namespace.CanonicalNames.get(listed.id),
            NamespaceInfo.Case.fromWire(listed.caseRule.getOrElse(general))
          )
        }
    )

  private def namespaces(): Vector[Listed] =
    xml.children(Vector.empty[Listed]) {
      case (before, "namespace") =>
        val id = xml
          .attribute("key")
          .flatMap(_.toIntOption)
          .getOrElse(throw xml.damaged("a namespace without a number"))
        val caseRule = xml.attribute("case")
        before :+ Listed(Namespace(id), xml.text(), caseRule)
      case (before, _) =>
        xml.skip()
        before
    }

/** What [[PageXml.pages]] gives. */
private[pages] final class PagesOfPiece private[pages] (
    piece: Array[Byte],
    name: String,
    wanted: PageHead => Boolean,
    factory: XMLInputFactory
) extends Iterator[PageText]:

  // The state of a stream.
  // scalafix:off DisableSyntax.var
  private var ready = Option.empty[PageText]
  private var over = false
  private var failure = Option.empty[Throwable]
  private var whole = Option.empty[PageId]
  // scalafix:on DisableSyntax.var

  /** The last page that has been read to its end, wanted or not; `None` when there is none yet. */
  def lastWhole: Option[PageId] = whole

  private lazy val xml =
    val opened = XmlCursor.open(PageXml.rooted(piece), name, factory)
    opened.root()
    opened

  private lazy val reader = PageReader(xml, wanted, page => whole = Some(page))

  def hasNext: Boolean =
    failure.foreach(throw _)
    if ready.isEmpty && !over then
      try find()
      catch
        case e: Throwable =>
          failure = Some(e)
          throw e
    ready.nonEmpty

  def next(): PageText =
    if !hasNext then throw NoSuchElementException(s"$name: no more pages in this piece")
    val page = ready.get
    ready = None
    page

  @tailrec
  private def find(): Unit =
    xml.child() match
      case None =>
        xml.end()
        over = true
      case Some("page") =>
        ready = reader.read()
        if ready.isEmpty then find()
      case Some(_) =>
        xml.skip()
        find()

/** Reads one `<page>` after another, at whose start `xml` is, and tells `whole` of each that it has
  * read to its end.
  */
private final class PageReader(
    xml: XmlCursor,
    wanted: PageHead => Boolean,
    whole: PageId => Unit
):

  import PageReader.*

  /** The page, when it is wanted. */
  def read(): Option[PageText] =
    val head = readHead(Map.empty, None)
    val page =
      if wanted(head) then Some(readRevision(head))
      else
        xml.skip()
        None
    xml.children(()) {
      case (_, "revision") => throw xml.damaged(OlderRevisions)
      case (_, _)          => xml.skip()
    }
    xml.after(head.id)
    whole(head.id)
    page

  /** Reads the children of the page up to its revision, at whose start it ends. */
  @tailrec
  private def readHead(values: Map[String, String], redirect: Option[PageTitle]): PageHead =
    xml.child() match
      case Some("revision") =>
        val id = readId(values)
        val namespace = value(values, "ns").toIntOption.getOrElse(throw unreadable("ns"))
        PageHead(id, Namespace(namespace), PageTitle(value(values, "title")), redirect)
      case Some(element @ ("title" | "ns" | "id")) =>
        readHead(values.updated(element, xml.text()), redirect)
      case Some("redirect") =>
        val target = xml.attribute("title").map(PageTitle(_))
        xml.skip()
        readHead(values, target)
      case Some(_) =>
        xml.skip()
        readHead(values, redirect)
      case None =>
        readId(values): Unit
        throw xml.damaged(PageXml.missing("revision"))

  /** The page's id, which every failure names from here on. */
  private def readId(values: Map[String, String]): PageId =
    val id = PageId(number(values, "id"))
    xml.within(id)
    id

  private def readRevision(head: PageHead): PageText =
    val parts = xml.children(NoParts) {
      case (before, element @ ("id" | "parentid" | "timestamp" | "model")) =>
        before.having(element, xml.text())
      case (before, "comment") =>
        val hidden = isHidden
        before.having("comment", xml.text()).copy(commentHidden = hidden)
      case (before, "contributor") => before.copy(contributor = Some(readContributor()))
      case (before, "minor")       =>
        xml.skip()
        before.copy(minor = true)
      case (before, "text")    => before.copy(content = Some(readContent()))
      case (before, "content") => before.copy(slots = before.slots :+ readSlot())
      case (before, _)         =>
        xml.skip()
        before
    }
    val content = parts.content.getOrElse(throw xml.damaged(PageXml.missing("text")))
    val contributor =
      parts.contributor.getOrElse(throw xml.damaged(PageXml.missing("contributor")))
    PageText(
      id = head.id,
      namespace = head.namespace,
      title = head.title,
      redirect = head.redirect,
      revision = RevisionId(number(parts.values, "id")),
      parent = Option
        .when(parts.values.contains("parentid"))(number(parts.values, "parentid"))
        .filter(_ != 0)
        .map(RevisionId(_)),
      time = time(value(parts.values, "timestamp")),
      contributor = contributor,
      comment = parts.values.get("comment").filter(_.nonEmpty && !parts.commentHidden),
      minor = parts.minor,
      model = value(parts.values, "model"),
      text = content.text,
      bytes = content.bytes,
      sha1 = content.sha1,
      slots = parts.slots,
      visibility = Visibility(
        contentHidden = content.hidden,
        commentHidden = parts.commentHidden,
        contributorHidden = contributor == Contributor.Hidden
      )
    )

  private def readSlot(): SlotText =
    val parts = xml.children(NoParts) {
      case (before, element @ ("role" | "model")) => before.having(element, xml.text())
      case (before, "text")                       => before.copy(content = Some(readContent()))
      case (before, _)                            =>
        xml.skip()
        before
    }
    val content = parts.content.getOrElse(throw xml.damaged(PageXml.missing("text")))
    val role = value(parts.values, "role")
    val model = value(parts.values, "model")
    SlotText(role, model, content.text, content.bytes, content.sha1, content.hidden)

  /** Reads a `<text>`. */
  private def readContent(): Content =
    val hidden = isHidden
    val length = xml
      .attribute("bytes")
      .map(_.toLongOption.getOrElse(throw xml.damaged("the length of a text does not read")))
    val sha1 = xml
      .attribute("sha1")
      .filter(_.nonEmpty)
      .map(Sha1.fromBase36(_).getOrElse(throw xml.damaged("the SHA-1 of a text does not read")))
    val isStub = StubMarks.exists(xml.attribute(_).isDefined)
    val text = xml.text()
    if text.isEmpty && isStub then throw xml.damaged(Stubs)
    Content(text, length.getOrElse(text.getBytes(UTF_8).length.toLong), sha1, hidden)

  private def readContributor(): Contributor =
    val hidden = isHidden
    val values = xml.children(Map.empty[String, String]) {
      case (before, element @ ("username" | "id" | "ip")) => before.updated(element, xml.text())
      case (before, _)                                    =>
        xml.skip()
        before
    }
    if hidden then Contributor.Hidden
    else
      values
        .get("ip")
        .map(Contributor.Ip(_))
        .orElse(values.get("username").map(named(_, number(values, "id"))))
        .getOrElse(throw xml.damaged("a <contributor> without a name"))

  /** Whoever is given with a name; the id is 0 for somebody without an account on the wiki. */
  private def named(name: String, id: Long): Contributor =
    if name.contains(ImportMark) then Contributor.Unregistered(name)
    else if id != 0 then Contributor.Named(UserId(id), UserName(name))
    else
      UserTarget.Ip
        .parse(name)
        .fold(Contributor.Unregistered(name))(ip => Contributor.Ip(ip.address))

  private def isHidden: Boolean = xml.attribute("deleted").isDefined

  private def value(values: Map[String, String], element: String): String =
    values.getOrElse(element, throw xml.damaged(PageXml.missing(element)))

  private def number(values: Map[String, String], element: String): Long =
    value(values, element).toLongOption.getOrElse(throw unreadable(element))

  private def time(text: String): Instant =
    try Instant.parse(text)
    catch case _: DateTimeParseException => throw unreadable("timestamp")

  private def unreadable(element: String) = xml.damaged(s"a <$element> that does not read")

private object PageReader:

  /** Stands in the name of an imported author, between the other wiki's prefix and the name there;
    * no account's name has it.
    */
  private val ImportMark = '>'

  /** The attributes of a `<text>` that tell where the wiki keeps it. MediaWiki's
    * `XmlDumpWriter::writeSlot` writes them only in a file of stubs, and `TextPassDumper`, which
    * puts the texts into one, takes them out.
    */
  private val StubMarks = Vector("id", "location")

  private val OlderRevisions =
    "a second revision: the file holds older revisions too, and only one with the newest alone reads"

  private val Stubs =
    "only where a text is kept: the file is one of stubs, which holds no texts"

  /** What a `<text>` holds. */
  private final case class Content(text: String, bytes: Long, sha1: Option[Sha1], hidden: Boolean)

  /** What has been read of a revision, or of a slot beside its main one. */
  private final case class Parts(
      values: Map[String, String],
      contributor: Option[Contributor],
      commentHidden: Boolean,
      minor: Boolean,
      content: Option[Content],
      slots: Vector[SlotText]
  ):
    def having(element: String, text: String): Parts = copy(values = values.updated(element, text))

  private val NoParts = Parts(Map.empty, None, false, false, None, Vector.empty)
