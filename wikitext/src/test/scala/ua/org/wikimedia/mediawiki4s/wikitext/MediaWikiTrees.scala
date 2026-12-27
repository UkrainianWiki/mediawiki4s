package ua.org.wikimedia.mediawiki4s.wikitext

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** The lines that `scripts/wikitext-truth.sh trees` writes, and the trees of the parser beside
  * them.
  */
object MediaWikiTrees:

  /** A text and MediaWiki's tree of it, read for `reading`, in the form of [[TreeJson]]. */
  final case class Case(id: String, text: String, tree: ujson.Value, reading: Reading):

    /** The parser's tree of the text. Links are still text, as in MediaWiki's tree. */
    def ours: ujson.Value =
      TreeJson.of(text, TreeReader.read(text, Span(0, text.length), syntax, reading))

    def differs: Boolean = ours != tree

    /** The text and both trees, each cut to `most` characters. */
    def shown(most: Int): String =
      s"$id: ${ujson.write(ujson.Str(text)).take(most)}\n" +
        s"  MediaWiki ${ujson.write(tree).take(most)}\n  ours      ${ujson.write(ours).take(most)}"

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  def read(line: String): Case =
    val json = ujson.read(line)
    val reading =
      if json.obj.contains("transcluded") then Reading.Transcluded else Reading.Viewed
    Case(json("id").str, json("text").str, json("tree"), reading)

  /** Runs `work` on a stack that takes the trees of any page. */
  def onBigStack[A](work: => A): A = SmallStack.sized(BigStack)(work)

  private val BigStack = 1L << 28
