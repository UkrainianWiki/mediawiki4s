package ua.org.wikimedia.mediawiki4s.wikitext.api

/** A part of an answer, which both versions of MediaWiki's JSON can be made of. */
private[api] enum Told:

  /** Written the same way in both. */
  case Plain(value: ujson.Value)

  /** A text that the old version has in an object of its own. */
  case Words(text: String)

  /** The old version has only those that are set. */
  case Flag(isSet: Boolean)

  case Rows(rows: Vector[Told])

  /** An object, or an empty list when it has nothing. The old version has the text of `content`,
    * the main one, under `*`.
    */
  case Fields(fields: Vector[(String, Told)], content: Option[(String, String)])

  /** Names with their values, in the old version a list. */
  case Pairs(pairs: Vector[(String, String)])

  def json(isOld: Boolean): ujson.Value = this match
    case Plain(value)            => value
    case Words(text)             => if isOld then ujson.Obj(Told.Main -> text) else ujson.Str(text)
    case Flag(isSet)             => if isOld then ujson.Str("") else ujson.Bool(isSet)
    case Rows(rows)              => ujson.Arr.from(rows.map(_.json(isOld)))
    case Fields(fields, content) =>
      val written = fields.collect:
        case (name, told) if !isOld || told != Flag(false) => name -> told.json(isOld)
      val main = content.map((name, text) => (if isOld then Told.Main else name) -> ujson.Str(text))
      if written.isEmpty && main.isEmpty then ujson.Arr() else ujson.Obj.from(written ++ main)
    case Pairs(pairs) =>
      if isOld then
        ujson.Arr.from(
          pairs.map((name, text) => ujson.Obj("name" -> Told.key(name), Told.Main -> text))
        )
      else ujson.Obj.from(pairs.map((name, text) => name -> ujson.Str(text)))

private[api] object Told:

  private val Main = "*"

  private val Number = "0|-?[1-9][0-9]{0,14}".r

  /** A name of a PHP array: one that is a whole number is no text there. */
  private def key(name: String): ujson.Value =
    if Number.matches(name) then ujson.Num(name.toDouble) else ujson.Str(name)

  object Fields:
    def apply(fields: Vector[(String, Told)]): Told = Told.Fields(fields, None)

  def text(text: String): Told = Plain(ujson.Str(text))
  def number(number: Long): Told = Plain(ujson.Num(number.toDouble))
  def texts(texts: Vector[String]): Told = Plain(ujson.Arr.from(texts))
