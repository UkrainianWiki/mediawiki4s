package ua.org.wikimedia.mediawiki4s.examples

/** The README's snippet of reading wikitext. Compiled, never run. */
object Wikitext:

  def read(): Unit =
    import org.sweble.wikitext.parser.nodes.WtInternalLink
    import ua.org.wikimedia.mediawiki4s.wikitext.TemplateParser

    val text = "{{Information|description=An example|author=[[User:ExampleUser|Example]]}}"
    val author = TemplateParser.parseOne(text, "information").flatMap(_.getParamOpt("author"))
    val links = author.toVector.flatMap { value =>
      TemplateParser.collectNodes(TemplateParser.parsePage(value)) { case link: WtInternalLink =>
        TemplateParser.getText(link.getTarget)
      }
    }
    println(links) // Vector(User:ExampleUser)
