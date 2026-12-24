package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.regex.Pattern

import scala.jdk.CollectionConverters.*

import org.apache.jena.datatypes.xsd.XSDDatatype
import org.apache.jena.graph.Node
import org.apache.jena.sparql.core.{TriplePath, Var}
import org.apache.jena.sparql.path.{Path as JenaPath, *}
import org.apache.jena.sparql.syntax.*
import ua.org.wikimedia.mediawiki4s.bots.topics.Property
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId

/** Reads Jena's syntax tree of a pattern into [[Clause]]s: triples, and filters
  * ([[ExpressionReader]]); every other element is refused.
  */
private[rule] final class PatternReader(source: RuleSource):

  private val expressions = ExpressionReader(source, this)

  /** The longest part of a literal that a message holds. */
  private val LongestWord = 40

  /** A `?` after the step of a path, which no variable begins with. */
  private val Optionally = Pattern.compile("[\\w)]\\?(?!\\w)")

  /** A sign after a closing parenthesis, the path on which it stands being a longer one. */
  private def afterGroup(sign: String): Pattern = Pattern.compile("\\)\\s*" + Pattern.quote(sign))

  /** The clauses of `group`, `depth` `EXISTS` around it. */
  def group(group: ElementGroup, depth: Int): Either[Fault, Vector[Clause]] =
    each(group.getElements.asScala.toVector)(element(_, depth)).map(_.flatten)

  private def element(element: Element, depth: Int): Either[Fault, Vector[Clause]] =
    element match
      case block: ElementPathBlock => each(block.getPattern.getList.asScala.toVector)(triple)
      case filter: ElementFilter   =>
        expressions.test(filter.getExpr, depth).map(test => Vector(Clause.Filter(test)))
      case other => Left(refused(other))

  /** Why `element` is not part of the language, by its class. */
  def refused(element: Element): Fault =
    def word(name: String): Fault =
      Fault(source.first(name), s"`$name` is not part of a rule's language")
    element match
      case _: ElementOptional   => word("OPTIONAL")
      case _: ElementUnion      => word("UNION")
      case _: ElementMinus      => word("MINUS")
      case _: ElementBind       => word("BIND")
      case _: ElementData       => word("VALUES")
      case _: ElementService    => word("SERVICE")
      case _: ElementSubQuery   => word("SELECT")
      case _: ElementNamedGraph => word("GRAPH")
      case _: ElementGroup      => Fault(None, "a group `{` stands only after `EXISTS`")
      case other                =>
        Fault(None, s"`${other.getClass.getSimpleName}` is not part of a rule's language")

  private def triple(found: TriplePath): Either[Fault, Clause] =
    for
      subject <- term(found.getSubject)
      path <- if found.isTriple then predicate(found.getPredicate) else this.path(found.getPath)
      value <- term(found.getObject)
    yield Clause.Triple(subject, path, value)

  /** A variable, a `wd:` item, a plain text or a whole number. */
  def term(node: Node): Either[Fault, Term] =
    if node.isVariable then variable(node).map(Term.Variable(_))
    else if node.isURI then item(node.getURI)
    else if node.isLiteral then literal(node)
    else Left(Fault(None, "a blank node is not part of a rule's language"))

  private def variable(node: Node): Either[Fault, String] =
    if Var.isNamedVar(node) then Right(node.getName)
    else Left(Fault(None, "a blank node is not part of a rule's language"))

  private def item(iri: String): Either[Fault, Term] =
    val id =
      if iri.startsWith(RuleVocabulary.Wd) then ItemId.parse(iri.stripPrefix(RuleVocabulary.Wd))
      else None
    id.map(Term.Item(_)).toRight {
      val word = RuleVocabulary.shortened(iri)
      Fault(source.first(word), s"`$word` is not a `wd:` item")
    }

  private def literal(node: Node): Either[Fault, Term] =
    val value = node.getLiteralLexicalForm
    val datatype = node.getLiteralDatatypeURI
    if node.getLiteralLanguage.nonEmpty then
      Left(Fault(source.first("@" + node.getLiteralLanguage), "a text has no language"))
    else if datatype == XSDDatatype.XSDstring.getURI then Right(Term.Text(value))
    else
      val number =
        if datatype == XSDDatatype.XSDinteger.getURI then
          value.toLongOption.filter(_.toString == value)
        else None
      number
        .map(Term.Number(_))
        .toRight(
          {
            val word = value.take(LongestWord)
            Fault(source.only(word), s"`$word` is neither a plain text nor a whole number")
          }
        )

  private def predicate(node: Node): Either[Fault, Path] =
    if node.isVariable then
      val name = s"?${node.getName}"
      Left(Fault(source.only(name), s"`$name` stands where a predicate is written"))
    else known(node.getURI).map(Path.Step(_))

  private def known(iri: String): Either[Fault, Predicate] =
    val word = RuleVocabulary.shortened(iri)
    def unknown(why: String): Fault = Fault(source.first(word), s"`$word` $why")
    if iri == RuleVocabulary.MediaWiki + "isInCategory" then Right(Predicate.InCategory)
    else if iri == RuleVocabulary.MediaWiki + "pages" then Right(Predicate.Pages)
    else if iri == RuleVocabulary.MediaWiki + "subcategories" then Right(Predicate.Subcategories)
    else if iri == RuleVocabulary.Rdfs + "label" then Right(Predicate.Label)
    else if iri == RuleVocabulary.Schema + "about" then Right(Predicate.About)
    else if iri.startsWith(RuleVocabulary.Wdt) then
      Property
        .parse(iri.stripPrefix(RuleVocabulary.Wdt))
        .filter(Property.Rules.contains)
        .map(Predicate.Direct(_))
        .toRight(unknown("is not a property a rule may use"))
    else Left(unknown("is not a predicate of a rule"))

  private def path(found: JenaPath): Either[Fault, Path] =
    found match
      case link: P_Link    => predicate(link.getNode)
      case sequence: P_Seq =>
        for
          a <- path(sequence.getLeft)
          b <- path(sequence.getRight)
        yield Path.Then(a, b)
      case alternative: P_Alt =>
        for
          a <- path(alternative.getLeft)
          b <- path(alternative.getRight)
        yield Path.Or(a, b)
      case repeat: P_ZeroOrMore1 => repeated(repeat.getSubPath, "*", 0)
      case repeat: P_OneOrMore1  => repeated(repeat.getSubPath, "+", 1)
      case _: P_Inverse          => Left(sign("^"))
      case _: P_ZeroOrOne        =>
        Left(Fault(source.onlyOf(Optionally), "`?` is not part of a rule's paths"))
      case _: P_NegPropSet => Left(sign("!"))
      case _               => Left(Fault(None, "this path is not part of a rule's language"))

  private def sign(word: String): Fault =
    Fault(source.only(word), s"`$word` is not part of a rule's paths")

  private def repeated(step: JenaPath, word: String, least: Int): Either[Fault, Path] =
    step match
      case link: P_Link =>
        known(link.getNode.getURI).flatMap {
          case property: Predicate.Direct => Right(Path.Repeat(property, least))
          case _ => Left(Fault(source.only(word), s"`$word` stands on a `wdt:` property only"))
        }
      case _ =>
        Left(Fault(source.onlyOf(afterGroup(word)), s"`$word` stands on one property only"))
