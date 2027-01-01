package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString

/** A table of Commons as `mw.ext.data` gives it to a module: `JCTabularContent` and `JCDataContent`
  * of the extension JsonConfig, for a table that the wiki let somebody save.
  */
private[lua] object TabularData:

  private type Entries = Vector[(Php.Key, Php)]

  /** The table in `json` with its texts in `language`, or without one with the texts in all. Its
    * columns and rows are numbered from 1. One that is no JSON is `Null`; one whose columns are not
    * described as they should be is `Null` too, and as it is without a language.
    */
  def read(json: LuaString, language: Option[String], held: Exchange.Holding): Php =
    Json.readFixing(json, held) match
      case Left(_)    => Php.Null
      case Right(all) =>
        columnsOf(all) match
          case None          => if language.isEmpty then all else Php.Null
          case Some(columns) =>
            val rows = field(all, "data")
            language match
              case Some(code) => localised(all, columns, rows, code)
              case None       => asItIs(all, columns, rows)

  private def asItIs(all: Php, columns: Vector[Column], rows: Option[Php]): Php =
    val schema = Php.Entries(
      Vector(keyOf("fields") -> numbered(columns.map(_.written)))
    )
    Php.Entries(
      entriesOf(all)
        .getOrElse(Vector.empty)
        .map: (key, value) =>
          if key == keyOf("schema") then key -> schema
          else if key == keyOf("data") then key -> rows.fold(value)(rowsOf(_, columns.size))
          else key -> value
    )

  private def localised(
      all: Php,
      columns: Vector[Column],
      rows: Option[Php],
      language: String
  ): Php =
    val codes = (language +: LanguageTable.fallbacks(language, isStrict = false)).map(keyOf)
    def told(name: String)(change: Php => Php) =
      field(all, name).map(value => keyOf(name) -> change(value))
    val described = columns.map: column =>
      made(
        "name" -> column.name,
        "type" -> Php.Text(LuaString.of(column.kind)),
        "title" -> column.title.fold(column.name)(chosen(_, codes))
      )
    val inLanguages = columns.map(_.kind == Localised)
    def cellsOf(row: Php): Php = row match
      case Php.Entries(cells) =>
        Php.Entries(
          cells.zipWithIndex.map:
            case ((key, value), n) =>
              key -> (if inLanguages.lift(n).contains(true) then chosen(value, codes) else value)
        )
      case other => other
    val texts = rows.flatMap(entriesOf).getOrElse(Vector.empty)
    val shown = Php.Entries(texts.map((key, row) => key -> cellsOf(row)))
    Php.Entries(
      told("description")(chosen(_, codes)).toVector ++
        told("license")(code => made("code" -> code)) ++
        told("sources")(identity) ++
        told("mediawikiCategories")(identity) :+
        (keyOf("schema") -> made("fields" -> numbered(described))) :+
        (keyOf("data") -> rowsOf(shown, columns.size))
    )

  /** The text of `texts` in the first of `codes` that it has, else its first one
    * (`JCUtils::pickLocalizedString`).
    */
  private def chosen(texts: Php, codes: Vector[Php.Key]): Php = texts match
    case Php.Entries(all) =>
      codes.iterator
        .flatMap(code => all.find((key, _) => key == code))
        .nextOption()
        .orElse(all.headOption)
        .fold(Php.Text(LuaString.of("")))((_, text) => text)
    case other => other

  /** The rows from 1 on, and in each its cells when there are columns. */
  private def rowsOf(rows: Php, columns: Int): Php = rows match
    case Php.Entries(all) =>
      numbered(all.map: (_, row) =>
        row match
          case Php.Entries(cells) if columns > 0 => numbered(cells.map((_, cell) => cell))
          case other                             => other)
    case other => other

  // The columns

  private final case class Column(name: Php, kind: String, title: Option[Php], written: Php)

  private val Localised = "localized"
  private val Kinds = Set("string", "boolean", "number", Localised)
  private val Name = "[\\p{L}_][\\p{L}\\p{N}_]*".r

  /** The columns of the table `all`, `None` when they are not as they should be. */
  private def columnsOf(all: Php): Option[Vector[Column]] =
    for
      schema <- field(all, "schema").flatMap(entriesOf)
      if schema.forall((key, _) => key == keyOf("fields"))
      fields <- schema.headOption.flatMap((_, value) => entriesOf(value))
      if Json.isList(fields)
      columns = fields.flatMap((_, one) => columnOf(one))
      if columns.size == fields.size && columns.map(_.name).distinct.size == columns.size
    yield columns

  private def columnOf(written: Php): Option[Column] =
    for
      all <- entriesOf(written)
      name <- field(written, "name").collect:
        case Php.Text(name) if Name.matches(name.utf8) => Php.Text(name)
      kind <- field(written, "type").collect:
        case Php.Text(kind) if Kinds(kind.utf8) => kind.utf8
      title = field(written, "title").map(sorted)
      if all.forall((key, _) => ColumnKeys(key)) && title.forall(isOfTexts)
    yield Column(
      name,
      kind,
      title,
      Php.Entries(all.map: (key, value) =>
        key -> (if key == keyOf("title") then sorted(value) else value))
    )

  private val ColumnKeys: Set[Php.Key] = Set("name", "type", "title").map(keyOf)

  private def isOfTexts(texts: Php): Boolean = texts match
    case Php.Entries(all) =>
      all.nonEmpty && all.forall:
        case (_: LuaString, Php.Text(_)) => true
        case _                           => false
    case _ => false

  /** Texts by their languages, in the order of the codes. */
  private def sorted(texts: Php): Php = texts match
    case Php.Entries(all) =>
      Php.Entries(all.sortBy:
        case (code: LuaString, _) => code.utf8
        case (number: Long, _)    => number.toString)
    case other => other

  // Values

  private def keyOf(name: String): Php.Key = LuaString.of(name)

  private def entriesOf(value: Php): Option[Entries] = value match
    case Php.Entries(all) => Some(all)
    case _                => None

  private def field(value: Php, name: String): Option[Php] =
    entriesOf(value).flatMap(_.collectFirst { case (key, one) if key == keyOf(name) => one })

  private def made(entries: (String, Php)*): Php =
    Php.Entries(entries.toVector.map((name, value) => keyOf(name) -> value))

  private def numbered(values: Vector[Php]): Php =
    Php.Entries(values.zipWithIndex.map((value, n) => (n + 1L) -> value))
