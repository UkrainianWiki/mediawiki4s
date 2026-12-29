package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import java.lang.StringBuilder as Written

import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences

/** The text that HTML shows (`RemexStripTagHandler`). */
private[wikitext] object PlainText:

  /** The text of `html` without its tags, a blank in the place of those that begin a line. */
  def of(html: String): String =
    val out = Written()
    def tag(name: String): Unit = if Blocks(name) then out.append(' '): Unit
    HtmlTokens(
      html,
      new HtmlTokens.Reader:
        def text(text: String): Unit = out.append(CharacterReferences.decoded(text)): Unit
        def comment(text: String): Unit = ()
        def start(name: String, attributes: Vector[Attribute]): Unit = tag(name)
        def end(name: String): Unit = tag(name)
        def style(attributes: Vector[Attribute], text: String): Unit = ()
    ).read()
    out.toString

  private val Blocks: Set[String] =
    ("address article aside blockquote br canvas dd div dl dt fieldset figcaption figure footer " +
      "form h1 h2 h3 h4 h5 h6 header hgroup hr li main nav noscript ol output p pre section table " +
      "td tfoot th tr ul video").split(' ').toSet
