package ua.org.wikimedia.mediawiki4s.wikitext

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, SiteInfo, TitleCodec}

/** `CompareLinks {truth.jsonl}`: compares the pages that the parser's links name with those that
  * `scripts/wikitext-truth.sh links` recorded, as sets: prints each text that differs, then how
  * many do, and exits 1 when any does, or when the file holds no text.
  */
object CompareLinks:

  /** The page that `Truth.php` reads the texts on. */
  private val Page = "Project:Zz sample"

  /** A page as MediaWiki records a link to it. */
  private final case class Linked(namespace: Int, title: String, interwiki: String):
    override def toString: String = s"[$namespace ${ujson.write(ujson.Str(title))} $interwiki]"

  private final case class Difference(id: String, missed: Set[Linked], extra: Set[Linked]):
    override def toString: String =
      s"$id: missed ${missed.mkString(" ")}; extra ${extra.mkString(" ")}"

  def main(args: Array[String]): Unit = args.toVector match
    case Vector(file) =>
      val (texts, differing) = MediaWikiTrees.onBigStack(compare(Path.of(file)))
      differing.foreach(println)
      val nothing = if texts == 0 then ", so nothing was compared" else ""
      println( // scalafix:ok DisableSyntax.println
        s"$file: $texts texts, ${differing.size} differ$nothing"
      )
      if texts == 0 || differing.nonEmpty then sys.exit(1)
    case _ => sys.error("usage: CompareLinks {truth.jsonl}")

  private def compare(file: Path): (Int, Vector[Difference]) =
    Using.resource(Files.lines(file, UTF_8)): stream =>
      val lines = stream.iterator().asScala
      // The first line tells the site; a file without it holds no text either.
      lines
        .nextOption()
        .fold((0, Vector.empty[Difference])): first =>
          compareTexts(lines, site(ujson.read(first)("site")))

  private def compareTexts(
      lines: Iterator[String],
      syntax: WikiSyntax
  ): (Int, Vector[Difference]) =
    lines.foldLeft((0, Vector.empty[Difference])):
      case ((texts, differing), line) =>
        val json = ujson.read(line)
        val theirs = json("links").arr.iterator
          .map(link => Linked(link(0).num.toInt, link(1).str, link(2).str))
          .toSet
        val ours = linked(json("text").str, syntax)
        val difference = Option.when(ours != theirs)(
          Difference(json("id").str, theirs.diff(ours), ours.diff(theirs))
        )
        (texts + 1, differing ++ difference)

  private def linked(text: String, syntax: WikiSyntax): Set[Linked] =
    val page = Wikitext.parse(text, syntax)
    page.links
      .flatMap(link => named(Siblings.readFrom(page.kept(link.target)), syntax.titles))
      .toSet

  /** The page that `target` names, as MediaWiki records it; none for a place in the page itself. */
  private def named(target: String, titles: TitleCodec): Option[Linked] =
    val written = Escapes.percentDecoded(target).dropWhile(_ == ' ')
    // The parser does not know the page that a relative link starts from; here it is [[Page]],
    // which has subpages and nothing above it.
    if written.startsWith("../") then None
    else
      // As MediaWiki does: `/a/` on a page is its subpage `a`, and `/` the one without a name.
      val whole =
        if written.startsWith("/") then
          s"$Page/${written.drop(1).reverse.dropWhile(_ == '/').reverse.trim}"
        else written
      LinkTarget
        .titleOf(LinkTarget.decoded(whole), titles)
        .map: title =>
          // A link to `Media:` is recorded as one to the file.
          val namespace = if title.ns == Namespace.Media then Namespace.File else title.ns
          Linked(namespace.value, title.text.value, title.interwiki.getOrElse(""))

  private def site(json: ujson.Value): WikiSyntax =
    val namespaces = json("namespaces").arr.toVector.map: namespace =>
      NamespaceInfo(
        Namespace(namespace(0).num.toInt),
        namespace(1).str,
        Some(namespace(2).str).filter(_.nonEmpty),
        if namespace(3).bool then NamespaceInfo.Case.FirstLetter
        else NamespaceInfo.Case.CaseSensitive,
        subpages = false,
        content = false
      )
    val aliases = json("aliases").arr.toVector.map(alias =>
      SiteInfo.NamespaceAlias(Namespace(alias(1).num.toInt), alias(0).str)
    )
    val interwiki = json("interwiki").arr.toVector.map(prefix =>
      SiteInfo.Interwiki(prefix.str, url = "", local = false, language = None)
    )
    val titles = TitleCodec(namespaces, aliases, interwiki)
    val protocols = json("protocols").arr.toVector.map(_.str)
    WikiSyntax.of(titles, WikiSyntax.wikimedia(titles).words.copy(protocols = protocols))
