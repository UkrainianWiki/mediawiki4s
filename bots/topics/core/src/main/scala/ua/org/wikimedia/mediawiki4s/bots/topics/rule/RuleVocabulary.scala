package ua.org.wikimedia.mediawiki4s.bots.topics.rule

/** The words a rule is written in: the prefixes a rule has without declaring them, those of the
  * dumps of the category graph and of Wikidata, and the variables that mean the link.
  */
private[topics] object RuleVocabulary:

  val Wd: String = "http://www.wikidata.org/entity/"
  val Wdt: String = "http://www.wikidata.org/prop/direct/"
  val Schema: String = "http://schema.org/"
  val MediaWiki: String = "https://www.mediawiki.org/ontology#"
  val Rdfs: String = "http://www.w3.org/2000/01/rdf-schema#"

  val Prefixes: Vector[(String, String)] = Vector(
    "wd" -> Wd,
    "wdt" -> Wdt,
    "schema" -> Schema,
    "mediawiki" -> MediaWiki,
    "rdfs" -> Rdfs
  )

  val Child: String = "child"
  val Parent: String = "parent"
  val Topic: String = "topic"

  /** `iri` as a rule writes it: prefixed where a prefix is given, else in angle brackets. */
  def shortened(iri: String): String =
    Prefixes
      .collectFirst {
        case (prefix, start) if iri.startsWith(start) => s"$prefix:${iri.stripPrefix(start)}"
      }
      .getOrElse(s"<$iri>")

  /** The prefixed name `word` as a whole IRI in angle brackets. */
  def whole(word: String): Option[String] =
    Prefixes.collectFirst {
      case (prefix, start) if word.startsWith(s"$prefix:") =>
        s"<$start${word.stripPrefix(s"$prefix:")}>"
    }
