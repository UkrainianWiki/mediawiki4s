package ua.org.wikimedia.mediawiki4s.apidocs

import java.time.format.DateTimeFormatter
import java.time.{Instant, LocalDateTime, ZoneOffset}

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.modules.{
  Compare,
  DiffTo,
  PageSelection,
  ParamsSupport,
  UserFilter
}
import ua.org.wikimedia.mediawiki4s.title.PageRef

import Snippet.{Value, idImport, idText, identifier, literal}

/** The case of a sum (`ModuleDoc.sums`) that a request's parameters send, written as code: an own
  * case as `{Class}.{Enum}.{Case}(…)`, a shared one as `PageRef.Id(PageId(7))`, `DiffTo.Prev` or
  * `Compare.Side.Title(…)`, its fields in the order the case sends them, an optional one as
  * `Some(…)` or `None`.
  */
private[apidocs] object SumSnippet:

  /** The encoding of a timestamp that names a deleted revision or an old file version. */
  private val ArchiveEncoding = "yyyyMMddHHmmss"
  private val ArchiveFormat = DateTimeFormatter.ofPattern("uuuuMMddHHmmss")
  private val InstantKind = "Instant"
  private val PageRefType = "PageRef"
  private val CompareSideType = "Compare.Side"
  private val PageSelectionType = "PageSelection"

  /** The case of a `PageSelection` that sends each of its members. */
  private val PageSelectionCases: Map[String, String] =
    Map("titles" -> "Titles", "pageids" -> "Ids", "revids" -> "Revisions")

  /** `Compare.Relative`, the type of a compare side's relative revision, whose cases are named as
    * those of the generated enumeration of `torelative`.
    */
  private val CompareRelative = "Compare.Relative"

  /** The imports of the shared sums, by the type the docs resource names. */
  private val SharedImports: Map[String, String] = Map(
    PageRefType -> classOf[PageRef[?]].getName,
    "DiffTo" -> classOf[DiffTo].getName,
    CompareSideType -> Compare.getClass.getName.stripSuffix("$"),
    "UserFilter" -> classOf[UserFilter[?]].getName,
    PageSelectionType -> classOf[PageSelection].getName
  )

  /** The wire names (without a generator's prefix) that the cases of `sum` send. */
  def members(sum: SumDoc): Vector[String] = sum.cases.flatMap(_.sends).flatMap(wiresOf).distinct

  private def wiresOf(send: SendDoc): Vector[String] = send match
    case SendDoc.Field(wire, _, _, _, _) => Vector(wire)
    case SendDoc.Fixed(wire, _)          => Vector(wire)
    case SendDoc.Flag(wire)              => Vector(wire)
    case SendDoc.Nested(_, members)      => members

  /** The one case of `sum` that sends exactly `sent` (its members the request sends, by wire name
    * without a prefix, with their wire values); `None` when no case or more than one does, or when
    * a field's value is not of its kind.
    */
  def value(cls: String, module: ModuleDoc, sum: SumDoc, sent: Map[String, String]): Option[Value] =
    sum.cases.flatMap(caseValue(cls, module, sum.typeName, _, sent)) match
      case Vector(one) => Some(one)
      case _           => None

  private def caseValue(
      cls: String,
      module: ModuleDoc,
      typeName: String,
      sumCase: CaseDoc,
      sent: Map[String, String]
  ): Option[Value] =
    val wires = sumCase.sends.flatMap(wiresOf).toSet
    // Each send gives `None` when the request does not send it so, else its argument, if any.
    val sends: Vector[Option[Option[Value]]] = sumCase.sends.map {
      case SendDoc.Fixed(wire, fixed) => Option.when(sent.get(wire).contains(fixed))(None)
      case SendDoc.Flag(wire)         => Option.when(sent.get(wire).contains(""))(None)
      case SendDoc.Field(wire, _, optional, kind, encoding) =>
        val made = for
          doc <- module.parameter(wire)
          text <- sent.get(wire)
          value <- fieldValue(cls, typeName, doc, kind, encoding, text)
        yield value
        if optional then
          if sent.contains(wire) then made.map(v => Some(Value(s"Some(${v.text})", v.imports)))
          else Some(Some(Value("None", Set.empty)))
        else made.map(Some(_))
      case SendDoc.Nested(nested, members) =>
        nestedValue(cls, module, nested, members, sent).map(Some(_))
    }
    Option
      .when(sent.keySet.subsetOf(wires) && sends.forall(_.isDefined)) {
        val args = sends.flatten.flatten
        val name = s"$typeName.${identifier(sumCase.name)}"
        val text = if args.isEmpty then name else args.map(_.text).mkString(s"$name(", ", ", ")")
        Value(text, args.flatMap(_.imports).toSet ++ SharedImports.get(typeName))
      }

  /** A shared sum held by a case, by its one member the request sends: a `PageRef`'s id member as
    * `PageRef.Id`, its title member as `PageRef.Title`; a `PageSelection`'s member as its case.
    */
  private def nestedValue(
      cls: String,
      module: ModuleDoc,
      nested: String,
      members: Vector[String],
      sent: Map[String, String]
  ): Option[Value] =
    members.filter(sent.contains) match
      case Vector(wire) if nested == PageRefType =>
        for
          doc <- module.parameter(wire)
          text <- sent.get(wire)
          value <- Snippet.one(cls, doc, text)
          form <- doc.idType match
            case Some(IdType.PageId)             => Some("Id")
            case None if doc.titleForm.isDefined => Some("Title")
            case _                               => None
        yield Value(
          s"$PageRefType.$form(${value.text})",
          value.imports ++ SharedImports.get(nested)
        )
      case Vector(wire) if nested == PageSelectionType =>
        for
          doc <- module.parameter(wire)
          text <- sent.get(wire)
          form <- PageSelectionCases.get(wire)
          value <- fieldValue(cls, nested, doc, None, None, text)
        yield Value(
          s"$PageSelectionType.$form(${value.text})",
          value.imports ++ SharedImports.get(nested)
        )
      case _ => None

  /** A field's value: of the parameter's own kind when `kind` is `None` (a compare side's
    * enumeration as `Compare.Relative`), else of that kind (an instant, in `encoding` when given,
    * or an id); a multi-value as `Seq(…)`.
    */
  private def fieldValue(
      cls: String,
      typeName: String,
      doc: ParamDoc,
      kind: Option[String],
      encoding: Option[String],
      wire: String
  ): Option[Value] =
    val values = kind match
      case None if typeName == CompareSideType && doc.kind == ParamKind.Enumeration =>
        doc.enumeration
          .flatMap(_.values.find(_.wire == wire))
          .map(v => Vector(Value(s"$CompareRelative.${identifier(v.caseName)}", Set.empty)))
      case None if doc.multi => Snippet.manyOf(cls, doc, wire)
      case None              => Snippet.one(cls, doc, wire).map(Vector(_))
      case Some(k)           =>
        val texts = if doc.multi then Wire.split(wire) else Vector(wire)
        val made = texts.map(kindValue(k, encoding, _))
        Option.when(made.forall(_.isDefined))(made.flatten)
    values.map { made =>
      if doc.multi then
        Value(made.map(_.text).mkString("Seq(", ", ", ")"), made.flatMap(_.imports).toSet)
      else made.head
    }

  private def kindValue(kind: String, encoding: Option[String], wire: String): Option[Value] =
    def instant(at: Instant) =
      Value(s"Instant.parse(${literal(ParamsSupport.instant(at))})", Set(classOf[Instant].getName))
    (kind, encoding) match
      case (InstantKind, Some(ArchiveEncoding)) =>
        Try(LocalDateTime.parse(wire, ArchiveFormat).toInstant(ZoneOffset.UTC)).toOption
          .filter(at => ArchiveFormat.format(at.atOffset(ZoneOffset.UTC)) == wire)
          .map(instant)
      case (InstantKind, None) =>
        Try(Instant.parse(wire)).toOption.filter(ParamsSupport.instant(_) == wire).map(instant)
      case (id, None) =>
        for
          idType <- IdType.values.find(_.toString == id)
          n <- wire.toLongOption.filter(_.toString == wire)
        yield Value(idText(idType, n), Set(idImport(idType)))
      case _ => None
