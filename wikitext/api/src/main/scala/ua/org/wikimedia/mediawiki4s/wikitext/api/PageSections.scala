package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.wikitext.{Blanks, Node, WikiSyntax, Wikitext}

/** Cuts sections out of texts (`Parser::extractSections`). */
private[api] object PageSections:

  /** The section `index` of `text`, `T-1` for one that is counted as in a template; `0` is what
    * stands before the first. `None` when there is none.
    */
  def of(text: String, index: String, syntax: WikiSyntax): Option[String] =
    val number = index.stripPrefix(InTemplate).toIntOption
    if text.isEmpty then Option.when(number.contains(0))("")
    else
      val document =
        if index.startsWith(InTemplate) then Wikitext.parseTranscluded(text, syntax)
        else Wikitext.parse(text, syntax)
      val headings = document.nodesWithoutLinks.collect:
        case heading: Node.Heading if heading.number.isDefined => heading
      def cut(start: Int, end: Option[Node.Heading]) =
        val part = text.substring(start, end.fold(text.length)(_.span.start))
        part.stripSuffix(Blanks.trailing(part))
      number.flatMap: wanted =>
        if wanted == 0 then Some(cut(0, headings.headOption))
        else
          headings
            .dropWhile(_.number != number)
            .headOption
            .map: heading =>
              val after = headings.dropWhile(_ != heading).drop(1)
              cut(heading.span.start, after.find(_.level <= heading.level))

  private val InTemplate = "T-"
