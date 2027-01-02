package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.file.Files

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.apidocs.{
  AnswerKind,
  AnswerSource,
  Layout,
  LinkCondition,
  ParamKind
}
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.session.UserInfo

/** A row that feeds a step: a line of stdin, or a JSON object (of stdin or of the step before),
  * with its number in the step's input, counted from 1.
  */
private[mediawiki4s] enum Row:
  case Line(text: String, number: Int)
  case Json(value: ujson.Value, number: Int)

  def number: Int

/** How a hole takes its value from a row. */
private[mediawiki4s] enum Fill:

  /** As the value is written, its placeholders filled. */
  case Written(template: Template)

  /** A bare parameter's: the key of the step before's rows that the link graph gives it, sent as
    * the link's condition says ([[Conditions]]).
    */
  case Linked(field: SourceField, condition: Option[LinkCondition])

  /** A page's title written alone into a user parameter: the user whose page it is, sent as the
    * condition of a user's link says ([[Conditions.userOfPage]]).
    */
  case UserPage(path: FieldPath, condition: Option[LinkCondition])

/** A placeholder of a step: the parameter it is in, whether the parameter takes several values, how
  * it is filled, and, in a parameter of several values, the place of its value among them.
  */
private[mediawiki4s] final case class Hole(param: String, multi: Boolean, fill: Fill, element: Int)

/** A parameter's own limits on its values, from paraminfo: without and with `apihighlimits`. */
private[mediawiki4s] final case class ValueLimits(low: Int, high: Int)

/** One row's value for each hole of a step, in the order of the holes. */
private[mediawiki4s] final case class Filled(values: Vector[String])

/** What one row gives a step: its units, and the values a condition of a link dropped from it while
  * it still sends others (a row that sends nothing is [[RowProblem.LeftOut]] instead).
  */
private[mediawiki4s] final case class Fills(units: Vector[Filled], leftOut: Int)

/** Why a row gives no value. */
private[mediawiki4s] enum RowProblem:

  /** The row lacks a field a hole takes. */
  case NoField(number: Int, path: FieldPath)

  /** A field a hole takes is an object or an array. */
  case NotAValue(number: Int, path: FieldPath)

  /** A line of stdin is not a JSON object, and a hole takes a field. */
  case NotJson(number: Int)

  /** More than one field of the row gives several values. */
  case ManyArrays(number: Int, paths: Vector[FieldPath])

  /** A condition of a link leaves the row out. */
  case LeftOut

/** A step of a chain: its action and words read once into a request whose parameters may hold
  * placeholders ([[Template]]), filled for each batch of rows.
  */
private[mediawiki4s] final case class StepTemplate(
    action: String,
    built: Built,
    holes: Vector[Hole],
    facts: Facts,
    samples: Vector[String],
    limits: Map[String, ValueLimits]
):

  /** One request per row: a hole is in a parameter of one value. */
  def perRow: Boolean = holes.exists(!_.multi)

  /** How many rows' units a request of the step holds within `limit` values a parameter: one when a
    * hole is in a parameter of one value; else, in each parameter with holes, what the limit (or
    * the parameter's own lower one, [[ValueLimits]]) leaves beside its literal values, shared by
    * its holes (at least one).
    */
  def capacity(limit: Int): Int =
    if perRow then 1
    else
      val byParam = holes.groupBy(_.param).toVector.map { (name, inside) =>
        val elements = built.params.collectFirst { case (`name`, ParamValue.Multi(all)) =>
          all.size
        }
        val literals = elements.getOrElse(inside.size) - inside.size
        val own = limits.get(name).fold(limit) { values =>
          limit.min(if limit >= UserInfo.HighMultiValueLimit then values.high else values.low)
        }
        (own - literals) / inside.size
      }
      byParam.minOption.getOrElse(limit).max(1)

  /** The step takes stdin's lines as they are (`{}`). */
  def wholeLines: Boolean = templates.exists(_.whole)

  private def templates: Vector[Template] = holes.collect { hole =>
    hole.fill match
      case Fill.Written(template) => template
  }

  /** The holes whose values a condition judges, each with its place. */
  private def judged: Vector[(Fill.Linked | Fill.UserPage, Int)] =
    holes.zipWithIndex.collect {
      case (Hole(_, _, fill: Fill.Linked, _), index)   => fill -> index
      case (Hole(_, _, fill: Fill.UserPage, _), index) => fill -> index
    }

  /** The step takes written fields of JSON rows. */
  private def takesFields: Boolean = templates.exists(_.fields.nonEmpty) ||
    holes.exists(_.fill.isInstanceOf[Fill.UserPage])

  /** The values of `row` for the holes: one [[Filled]] for each value of the one field that gives
    * several (an array path), the other fields' values repeated beside each. Holes that take the
    * same field take the same element's value, and an element that one of them leaves out is left
    * out for all. A row that sends nothing (a field with an empty array, or a bare parameter it
    * gives nothing) is left out ([[RowProblem.LeftOut]]).
    */
  def fill(row: Row): Either[RowProblem, Fills] = row match
    case Row.Line(text, number) =>
      if judged.nonEmpty || templates.exists(_.fields.nonEmpty) then
        Left(RowProblem.NotJson(number))
      else Right(Fills(Vector(Filled(templates.map(_.render(Map.empty, text)))), 0))
    case Row.Json(value, number) =>
      val paths = templates.flatMap(_.fields).distinct
      val read = paths.map(path => path -> FieldPath.read(path, value))
      for
        named <- read
          .collectFirst {
            case (path, FieldValue.Missing)   => RowProblem.NoField(number, path)
            case (path, FieldValue.NotAValue) => RowProblem.NotAValue(number, path)
          }
          .toLeft(read.collect { case (path, FieldValue.Values(values)) =>
            Column(Source.Named(path), path, values.map(Some(_)))
          })
        judged <- judged.foldLeft[Either[RowProblem, Vector[Column]]](Right(Vector.empty)) {
          case (sofar, (fill, index)) =>
            for
              done <- sofar
              (path, values) <- judgedValues(fill, value, number)
              // A hole that leaves out every value leaves out the row, whatever the next ones read.
              _ <- Either.cond(values.exists(_.isDefined), (), RowProblem.LeftOut)
            yield done :+ Column(Source.Bare(index), path, values)
        }
        fills <- units(named ++ judged, number)
      yield fills

  private def judgedValues(
      fill: Fill.Linked | Fill.UserPage,
      row: ujson.Value,
      number: Int
  ): Either[RowProblem, Judged] = fill match
    case bare: Fill.Linked   => linkedValues(bare, row)
    case page: Fill.UserPage => usersOfPages(page, row, number)

  /** The users whose pages the titles at the written path are, each by the `ns` beside it; a row
    * without the field is a problem, as for every written field.
    */
  private def usersOfPages(
      fill: Fill.UserPage,
      row: ujson.Value,
      number: Int
  ): Either[RowProblem, Judged] =
    FieldPath.read(fill.path, row) match
      case FieldValue.Missing        => Left(RowProblem.NoField(number, fill.path))
      case FieldValue.NotAValue      => Left(RowProblem.NotAValue(number, fill.path))
      case FieldValue.Values(titles) =>
        val namespaces = namespacesOf(fill.path, row, titles.size)
        Right(fill.path -> titles.zip(namespaces).map { (title, ns) =>
          sentBy(Conditions.userOfPage(fill.condition, title, ns))
        })

  /** The `ns` beside each of the `size` values of `path`. */
  private def namespacesOf(path: FieldPath, row: ujson.Value, size: Int): Vector[Option[Int]] =
    FieldPath.read(StepTemplate.besideNs(path), row) match
      case FieldValue.Values(found) if found.size == size => found.map(_.toIntOption)
      case _                                              => Vector.fill(size)(None)

  /** The values a bare parameter takes from `row`: those of the first of its field's paths the row
    * has, each as its link's condition says (by the `ns` beside it); the row is left out when it
    * has none of them, or when the condition leaves out every value.
    */
  private def linkedValues(
      fill: Fill.Linked,
      row: ujson.Value
  ): Either[RowProblem, Judged] =
    if Conditions.isUser(fill.field.field.key.kind) then linkedUsers(fill, row)
    else linkedOthers(fill, row)

  /** The users of [[linkedValues]]: each object that may hold one is read by itself, the `temp`
    * beside its own user, so a hidden user (no key) drops its revision and not the page's others. A
    * name that `list=users` calls `invalid` is no user's, and is dropped too. A user is a text:
    * `list=watchlist` read for the ids alone sends the id under `user` too.
    */
  private def linkedUsers(fill: Fill.Linked, row: ujson.Value): Either[RowProblem, Judged] =
    val found =
      for
        path <- fill.field.paths.iterator
        name <- path.segments.lastOption.map(_.name)
        holders = FieldPath.holders(path, row)
        if holders.exists(_.value.contains(name))
      yield (path, name, holders)
    found.nextOption().toRight(RowProblem.LeftOut).map { (path, name, holders) =>
      path -> holders.map { holder =>
        for
          value <- holder.value.get(name).flatMap(_.strOpt)
          if !BindingSupport.flagOf(holder, StepTemplate.Invalid)
          temp = BindingSupport.flagOf(holder, StepTemplate.Temp)
          user <- sentOf(fill, value, Conditions.Beside(None, temp))
        yield user
      }
    }

  private def sentOf(
      fill: Fill.Linked,
      value: String,
      beside: Conditions.Beside
  ): Option[String] =
    sentBy(Conditions(fill.condition, fill.field.field.key.kind, value, beside))

  private def sentBy(outcome: Conditions.Outcome): Option[String] =
    outcome match
      case Conditions.Outcome.Send(text) => Some(text)
      case Conditions.Outcome.LeftOut    => None

  private def linkedOthers(fill: Fill.Linked, row: ujson.Value): Either[RowProblem, Judged] =
    fill.field.paths.iterator
      .map(path => path -> FieldPath.read(path, row))
      .collectFirst { case (path, FieldValue.Values(values)) => path -> values }
      .toRight(RowProblem.LeftOut)
      .map { (path, values) =>
        path -> values
          .zip(namespacesOf(path, row, values.size))
          .map((value, ns) => sentOf(fill, value, Conditions.Beside(ns, temp = false)))
      }

  /** The units of a row's columns, and how many elements of its arrays were left out. */
  private def units(columns: Vector[Column], number: Int): Either[RowProblem, Fills] =
    val fields = columns.map(_.path).distinct.map { path =>
      val inside = columns.filter(_.path == path)
      val size = inside.map(_.values.size).max
      val elements = Vector.tabulate(size) { place =>
        val found = inside.flatMap(c => c.values.lift(place).flatten.map(c.source -> _))
        Option.when(found.size == inside.size)(found.toMap)
      }
      Elements(path, elements.flatten, elements.count(_.isEmpty))
    }
    val (single, many) = fields.partition(_.sent.size == 1)
    val repeated = single.flatMap(_.sent).flatten.toMap
    if fields.exists(_.sent.isEmpty) then Left(RowProblem.LeftOut)
    else
      val units = many match
        case Vector()      => Right(Vector(filled(repeated)))
        case Vector(field) => Right(field.sent.map(values => filled(repeated ++ values)))
        case several       => Left(RowProblem.ManyArrays(number, several.map(_.path)))
      units.map(Fills(_, fields.map(_.leftOut).sum))

  private def filled(chosen: Map[Source, String]): Filled =
    val named = chosen.collect { case (Source.Named(path), value) => path -> value }
    Filled(holes.zipWithIndex.map { (hole, index) =>
      hole.fill match
        case Fill.Written(template) => template.render(named, "")
        case _                      => chosen(Source.Bare(index))
    })

  /** The request of `units`: a hole of a parameter of several values takes every unit's value, each
    * once, in order, beside the parameter's other values; a hole of one value takes the first
    * unit's.
    */
  def request(units: Vector[Filled]): ApiRequest =
    val params = built.params.map { (name, value) =>
      val inside = holes.zipWithIndex.collect {
        case (hole, index) if hole.param == name => hole -> index
      }
      value match
        case ParamValue.Multi(elements) if inside.nonEmpty =>
          val at = inside.map((hole, index) => hole.element -> index).toMap
          val expanded = elements.toVector.zipWithIndex.flatMap { (element, place) =>
            at.get(place).fold(Vector(element))(index => units.map(_.values(index)))
          }
          name -> ParamValue.Multi(expanded.distinct)
        case ParamValue.Single(_) if inside.nonEmpty =>
          val index = inside.map((_, index) => index).head
          name -> ParamValue.Single(units.headOption.fold("")(_.values(index)))
        case other => name -> other
    }
    Requests.build(action, built.copy(params = params), facts)

/** Where a value of a row comes from: a field a placeholder names, or a bare parameter's hole. */
private enum Source:
  case Named(path: FieldPath)
  case Bare(hole: Int)

/** The field that a judged hole read, and what is sent of each of its values: none for a value that
  * the condition leaves out.
  */
private type Judged = (FieldPath, Vector[Option[String]])

/** What a source takes of each value at `path`, in the row's order. */
private final case class Column(source: Source, path: FieldPath, values: Vector[Option[String]])

/** The elements of a field that every source reading it sends, and how many are left out. */
private final case class Elements(path: FieldPath, sent: Vector[Map[Source, String]], leftOut: Int)

private[mediawiki4s] object StepTemplate:

  /** What a bare parameter's word is read with, so that its value is a hole; no word can hold it.
    */
  private val BareMark = "\u0000"

  private val Ns = "ns"
  private val Title = "title"
  private val Temp = "temp"
  private val Invalid = "invalid"

  /** The names that a user's key has in a row: beside the parameter's own name, a bare user
    * parameter takes a key of these.
    */
  private val UserNames = Set("user", "name")
  private val Plural = "s"

  /** The `ns` beside the value of `path`: in the same object, or in each element of its array. */
  private[mwx] def besideNs(path: FieldPath): FieldPath =
    FieldPath(path.segments.dropRight(1) :+ FieldPath.Segment(Ns, each = false))

  /** Paraminfo's types of free text, whose braces are always sent as written. */
  private val FreeText = Set("text", "raw", "password")

  /** The step of `action` and its words, read as a single read's are ([[ParamReader.read]]), with a
    * hole for each value that holds a placeholder, but in a parameter of free text and in a secret.
    * A step that takes both the whole line (`{}`) and a field is refused.
    */
  def of(
      action: String,
      words: Vector[Word],
      facts: Facts,
      env: Map[String, String],
      unknown: Boolean
  ): Either[UsageError, StepTemplate] = of(action, words, facts, env, unknown, None)

  /** As the other `of`, for a step after one whose rows hold `source`'s keys (`None` for the first
    * step): a bare word of a parameter that is not a flag is a hole the link graph fills
    * ([[Fill.Linked]]); a `{field}` the source knows is checked against the parameter's links.
    */
  def of(
      action: String,
      words: Vector[Word],
      facts: Facts,
      env: Map[String, String],
      unknown: Boolean,
      source: Option[RowSource]
  ): Either[UsageError, StepTemplate] =
    for
      layout <- ParamReader.layout(action, words, facts, unknown)
      marked = source.fold(words)(_ => words.map(bare(_, layout)))
      built <- ParamReader.read(action, marked, facts, env, Files.readAllBytes, unknown)
      holes <- holesOf(built, layout, source.getOrElse(RowSource.Unknown), facts)
      step = StepTemplate(
        action,
        unescaped(built, holes, layout),
        holes,
        facts,
        holes.map(sample(_, layout)),
        limitsOf(holes, layout)
      )
      _ <- Either.cond(
        !(step.wholeLines && step.takesFields),
        (),
        UsageError("{} takes stdin's lines as they are, {field} a field of JSON lines: use one")
      )
    yield step

  /** `built` with each value that holds no placeholder as its template gives it (`\{` a brace), but
    * in a parameter of free text and in a secret, which are sent as written.
    */
  private def unescaped(built: Built, holes: Vector[Hole], layout: Layout): Built =
    def plain(text: String) = Template.parse(text).render(Map.empty, "")
    val params = built.params.map { (name, value) =>
      val places = holes.filter(_.param == name).map(_.element).toSet
      if built.secrets(name) || freeText(name, layout) then name -> value
      else
        value match
          case ParamValue.Single(text) if places.isEmpty => name -> ParamValue.Single(plain(text))
          case ParamValue.Multi(elements)                =>
            name -> ParamValue.Multi(elements.toVector.zipWithIndex.map { (element, place) =>
              if places(place) then element else plain(element)
            })
          case other => name -> other
    }
    built.copy(params = params)

  private val SampleId = "1"
  private val SampleText = "Example"
  private val SampleTimestamp = "2001-01-01T00:00:00Z"
  private val SampleExpiry = "infinite"

  /** The value `--check` and `--explain` fill a hole with: one of its parameter's kind (the first
    * of an enumeration's values), in its written value.
    */
  /** The own limits on values of the parameters with holes that paraminfo gives both of. */
  private def limitsOf(holes: Vector[Hole], layout: Layout): Map[String, ValueLimits] =
    holes
      .map(_.param)
      .distinct
      .flatMap(name =>
        layout
          .lookup(name)
          .map(_.doc)
          .flatMap(doc => doc.lowLimit.zip(doc.highLimit))
          .map((low, high) => name -> ValueLimits(low, high))
      )
      .toMap

  private def sample(hole: Hole, layout: Layout): String =
    val base = layout.lookup(hole.param).map(_.doc).fold(SampleId) { doc =>
      doc.kind match
        case ParamKind.Enumeration =>
          doc.enumeration.flatMap(_.values.headOption).fold(SampleText)(_.wire)
        case ParamKind.Text(_)   => SampleText
        case ParamKind.Timestamp => SampleTimestamp
        case ParamKind.Expiry    => SampleExpiry
        case _                   => SampleId
    }
    hole.fill match
      case Fill.Written(template) =>
        template.render(template.fields.map(_ -> base).toMap, base)
      case _ => base

  /** A bare word of a known parameter that is not a flag, marked as a bare parameter's. */
  private def bare(word: Word, layout: Layout): Word = word match
    case Word.Param(name, None)
        if layout.lookup(name).exists(found => found.doc.kind != ParamKind.Bool) =>
      Word.Param(name, Some(BareMark))
    case other => other

  private def holesOf(
      built: Built,
      layout: Layout,
      source: RowSource,
      facts: Facts
  ): Either[UsageError, Vector[Hole]] =
    val found =
      for
        (name, value) <- built.params
          .filterNot((name, _) => built.secrets(name) || freeText(name, layout))
        (text, place) <- elementsOf(value)
        multi = value.isInstanceOf[ParamValue.Multi]
        hole <-
          if text == BareMark then
            Vector(linkOf(name, layout, source, facts).map(Hole(name, multi, _, place)))
          else
            val template = Template.parse(text)
            Vector(
              checked(name, template, layout, source, facts)
                .map(fill => Hole(name, multi, fill, place))
            ).filterNot(_ => template.plain)
      yield hole
    found.foldLeft[Either[UsageError, Vector[Hole]]](Right(Vector.empty)) { (sofar, hole) =>
      for
        done <- sofar
        one <- hole
      yield done :+ one
    }

  /** The values of a parameter, each with its place among them. */
  private def elementsOf(value: ParamValue): Vector[(String, Int)] = value match
    case ParamValue.Single(text)    => Vector(text -> 0)
    case ParamValue.Multi(elements) => elements.toVector.zipWithIndex
    case ParamValue.Flag            => Vector.empty

  /** The links to the parameter of this wire name, by its owner in `layout`. */
  private def linksTo(name: String, layout: Layout, facts: Facts) =
    layout
      .ownerOf(name)
      .toVector
      .flatMap(owner => facts.links.fedBy(owner.module.path, owner.local(name)))

  /** Whether a key of the step before's rows names a thing of another wiki. */
  private def otherWiki(field: SourceField, facts: Facts): Boolean = field.field.source match
    case AnswerSource.Module(module) => facts.links.otherWiki(module, field.field.key.path)
    case AnswerSource.Shared         => false

  /** What a key holds, as messages and help say it. */
  private[mwx] def kindName(kind: AnswerKind): String = kind match
    case AnswerKind.Id(idType) => idType.toString
    case AnswerKind.UserName   => "user's name"
    case AnswerKind.Actor      => "user"
    case other                 => other.toString

  /** A written value's fields against what the step before's rows hold: a field of another wiki is
    * refused; a value that is one field the source knows must be of a kind linked to the parameter,
    * when the parameter has links, but that a page's title fills a user's as the user whose page it
    * is ([[userPage]]); a path no key names is taken on trust.
    */
  private def checked(
      name: String,
      template: Template,
      layout: Layout,
      source: RowSource,
      facts: Facts
  ): Either[UsageError, Fill] =
    val written = Fill.Written(template)
    val known = template.fields.flatMap(path => source.at(path).map(path -> _))
    known.find((_, field) => otherWiki(field, facts)) match
      case Some((path, _)) =>
        Left(
          UsageError(s"{$path} names a thing of another wiki: it fills no parameter of this one")
        )
      case None =>
        (template.parts, known) match
          case (Vector(Part.Field(path)), Vector((_, field))) =>
            val kind = field.field.key.kind
            val links = linksTo(name, layout, facts)
            val user = links.find(_.from.key.kind == AnswerKind.Actor)
            if links.isEmpty || links.exists(_.from.key.kind == kind) then Right(written)
            else
              user.filter(_ => kind == AnswerKind.PageTitle) match
                case Some(link) => userPage(name, path, link.condition)
                case None       =>
                  Left(UsageError(s"{$path} cannot fill $name: it holds a ${kindName(kind)}"))
          case _ => Right(written)

  /** A page's title at `path` for a user parameter. A row's `ns` is that of its `title`, if the
    * module sends one (`list=proofreadpagesinindex` does not, so each of its rows is left out); a
    * title of another name (`redirecttitle`) never has one and is refused here, since a user's page
    * could not be told.
    */
  private def userPage(
      name: String,
      path: FieldPath,
      condition: Option[LinkCondition]
  ): Either[UsageError, Fill] =
    Either.cond(
      path.segments.lastOption.exists(_.name == Title),
      Fill.UserPage(path, condition),
      UsageError(
        s"{$path} cannot fill $name: it holds a PageTitle with no ns beside it, so a user's page " +
          "cannot be told from another"
      )
    )

  /** The key of the step before's rows a bare parameter takes: among those linked to it (by kind,
    * but those of another wiki), the one named like it (its module's prefix and a final `s` left
    * out: `revids` takes `revid`, `cmtitle` `title`; a user parameter takes `user` or `name`), else
    * the one key of a module's own; none, or several, is refused with the candidates. A key nested
    * in the module's answer (`backlinks`' `redirlinks[].title`) is no candidate beside one of its
    * kind that is not. A link by a title's text (`RequestNamespace`) is refused, since the docs do
    * not give its namespace.
    */
  private def linkOf(
      name: String,
      layout: Layout,
      source: RowSource,
      facts: Facts
  ): Either[UsageError, Fill] =
    val links = linksTo(name, layout, facts)
    val linked = source.fields
      .filterNot(otherWiki(_, facts))
      .flatMap(field =>
        links.find(_.from.key.kind == field.field.key.kind).map(link => field -> link.condition)
      )
    val direct = linked.collect { case (field, _) if !nested(field) => field.field.key.kind }.toSet
    val candidates =
      linked.filterNot((field, _) => nested(field) && direct(field.field.key.kind))
    val stem = layout
      .ownerOf(name)
      .fold(name)(owner => owner.local(name).stripPrefix(owner.module.prefix))
      .stripSuffix(Plural)
    val named = candidates.filter { (field, _) =>
      val last = lastName(field.field.key.path)
      last == stem || (Conditions.isUser(field.field.key.kind) && UserNames(last))
    }
    val own = candidates.filter((field, _) => field.field.source != AnswerSource.Shared)
    val chosen = named match
      case Vector(one) => Some(one)
      case Vector()    => own.headOption.filter(_ => own.size == 1)
      case _           => None
    def shown(field: SourceField) = s"{${field.paths.head}}"
    chosen match
      case Some((field, Some(LinkCondition.RequestNamespace))) =>
        Left(
          UsageError(
            s"a bare $name would take ${shown(field)} as a title's text, whose namespace the docs " +
              s"do not give: write the field, as $name=${shown(field)}"
          )
        )
      case Some((field, condition))   => Right(Fill.Linked(field, condition))
      case None if candidates.isEmpty =>
        Left(
          UsageError(s"no field of the step before's rows fills $name: write one, as $name={field}")
        )
      case None =>
        Left(
          UsageError(
            s"$name could take ${candidates.map((field, _) => shown(field)).mkString(", ")}: " +
              s"write one, as $name=${candidates.headOption
                  .fold("{field}")((field, _) => shown(field))}"
          )
        )

  /** Whether the docs name the key inside another one. */
  private def nested(field: SourceField): Boolean =
    FieldPath.parse(field.field.key.path).exists(_.segments.size > 1)

  /** The last name of a key's path, without its `[]`. */
  private def lastName(path: String): String =
    FieldPath.parse(path).flatMap(_.segments.lastOption).fold(path)(_.name)

  private def freeText(name: String, layout: Layout): Boolean =
    layout
      .lookup(name)
      .exists(found =>
        found.doc.kind match
          case ParamKind.Text(typeName) => FreeText(typeName)
          case _                        => false
      )
