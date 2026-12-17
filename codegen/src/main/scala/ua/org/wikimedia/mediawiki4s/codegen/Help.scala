package ua.org.wikimedia.mediawiki4s.codegen

/** One message of the help as `helpformat=raw` gives it: its key and its parameters, kept as the
  * wiki sends them, so that the text of another language can be built from them later.
  */
final case class HelpMessage(key: String, params: ujson.Value)

/** A text of the help in English wikitext (`helpformat=wikitext`, `uselang=en`) and the raw
  * messages it was rendered from.
  */
final case class HelpEntry(text: String, messages: Vector[HelpMessage])

/** An example of a module: its query string and what it does. */
final case class HelpExample(query: String, description: HelpEntry)

/** The help of one parameter.
  *
  * @param description
  *   the parameter's own text without the texts of its values; `None` when it has none
  * @param info
  *   the notes the help adds below the description (`singlepageonly`, ...), in the wiki's order
  * @param values
  *   each value that has a text of its own, in the order of the parameter's type list; empty when
  *   the texts could not be told apart (the whole text is then the description)
  */
final case class ParamHelp(
    description: Option[HelpEntry],
    info: Vector[HelpEntry],
    values: Vector[(String, HelpEntry)]
)

/** The help of one module, as `snapshots/{set}/help/{path}.json` keeps it.
  *
  * @param parameters
  *   by unprefixed name, in the module file's order: the parameters, then the templated ones
  */
final case class ModuleHelp(
    path: String,
    licenseTag: Option[String],
    licenseLink: Option[String],
    helpUrls: Vector[String],
    description: Option[HelpEntry],
    examples: Vector[HelpExample],
    parameters: Vector[(String, ParamHelp)]
)

/** Turns the two help replies of a module into its help, and the help into its file and back.
  *
  * The wikitext reply joins the texts of a list of messages by a blank line, and the lines of the
  * values' messages (`;<span ...>{value}</span>:{text}`) by a line break, as one block after the
  * other messages. A text is split into its messages only where the split is certain: a parameter
  * without value messages when it has as many paragraphs as messages; a parameter with value
  * messages when the plain messages are as many as the paragraphs before the last, every line of
  * the last is a value's line and the lines name exactly the values of the raw messages, each a
  * value of the parameter's type list. Anything else keeps the whole text, with all its messages,
  * and is listed as unpaired: `{path}:{param}` for a parameter (its description or info texts),
  * `{path}` for the module's description or examples. Nothing is ever paired by guess.
  */
object Help:

  private val Paragraph = "\n\n"
  private val LineBreak = "\n"
  private val ValueLine = ";<span[^>]*>(.+?)</span>:(.*)".r

  /** One module's help from its two replies, and what could not be paired: `{path}` for its
    * description or examples, `{path}:{param}` for a parameter.
    */
  def fromReply(reply: HelpReply): (ModuleHelp, Vector[String]) =
    val raw = reply.raw
    val text = reply.wikitext
    val path = raw("path").str
    if text.obj.get("path") != Some(ujson.Str(path)) then
      throw IllegalArgumentException(
        s"help of ${Shown.quoted(path)}: the wikitext reply is of another module"
      )
    val (description, descriptionPaired) =
      plain(messagesOf(raw.obj.get("description")), stringOf(text.obj.get("description")))
    val (examples, examplesPaired) = examplesOf(raw, text)
    val parameters = parametersOf(path, raw, text)
    val unpaired =
      Option.when(!descriptionPaired || !examplesPaired)(path).toVector ++
        parameters.collect { case Paired(name, _, false) => s"$path:$name" }
    val help = ModuleHelp(
      path = path,
      licenseTag = raw.obj.get("licensetag").map(_.str),
      licenseLink = raw.obj.get("licenselink").map(_.str),
      helpUrls = raw.obj.get("helpurls").map(_.arr.toVector.map(_.str)).getOrElse(Vector.empty),
      description = description,
      examples = examples,
      parameters = parameters.map(p => p.name -> p.help)
    )
    (help, unpaired)

  /** A parameter's help and whether all its texts were paired with their messages. */
  private final case class Paired(name: String, help: ParamHelp, paired: Boolean)

  /** A raw message, with the value it is the text of. */
  private final case class RawMessage(message: HelpMessage, forValue: Option[String])

  private def messageOf(value: ujson.Value): RawMessage =
    RawMessage(
      HelpMessage(value("key").str, ujson.copy(value.obj.getOrElse("params", ujson.Arr()))),
      value.obj.get("forvalue").map(_.str)
    )

  /** The messages of a raw `description` or `text`: a list of messages, or one message. */
  private def messagesOf(value: Option[ujson.Value]): Vector[RawMessage] = value match
    case Some(list: ujson.Arr) => list.value.toVector.map(messageOf)
    case Some(one: ujson.Obj)  => Vector(messageOf(one))
    case _                     => Vector.empty

  private def stringOf(value: Option[ujson.Value]): String = value.map(_.str).getOrElse("")

  /** The paragraphs of a text: as many as the messages it was joined from, when none holds a blank
    * line of its own.
    */
  private def paragraphs(text: String): Vector[String] = text.split(Paragraph, -1).toVector

  /** Whether a text holds as many paragraphs as there are messages. */
  private def agrees(count: Int, text: String): Boolean =
    if count == 0 then text.isEmpty else paragraphs(text).size == count

  private def entry(messages: Vector[RawMessage], text: String): Option[HelpEntry] =
    Option.when(messages.nonEmpty || text.nonEmpty)(HelpEntry(text, messages.map(_.message)))

  /** A text without value messages, and whether its paragraphs pair with its messages. */
  private def plain(messages: Vector[RawMessage], text: String): (Option[HelpEntry], Boolean) =
    (entry(messages, text), agrees(messages.size, text))

  private def examplesOf(raw: ujson.Value, text: ujson.Value): (Vector[HelpExample], Boolean) =
    val raws = raw.obj.get("examples").map(_.arr.toVector).getOrElse(Vector.empty)
    val texts = text.obj.get("examples").map(_.arr.toVector).getOrElse(Vector.empty)
    val paired = raws.size == texts.size &&
      raws.zip(texts).forall((r, t) => r("query").str == t("query").str)
    val examples =
      if paired then
        raws.zip(texts).map { (r, t) =>
          HelpExample(
            t("query").str,
            HelpEntry(
              stringOf(t.obj.get("description")),
              messagesOf(r.obj.get("description")).map(_.message)
            )
          )
        }
      else
        texts.map(t =>
          HelpExample(t("query").str, HelpEntry(stringOf(t.obj.get("description")), Vector.empty))
        )
    (examples, paired)

  private def listOf(module: ujson.Value): Vector[ujson.Value] =
    Vector("parameters", "templatedparameters").flatMap(key =>
      module.obj.get(key).map(_.arr.toVector).getOrElse(Vector.empty)
    )

  private def parametersOf(path: String, raw: ujson.Value, text: ujson.Value): Vector[Paired] =
    val raws = listOf(raw)
    val texts = listOf(text)
    def names(list: Vector[ujson.Value]) = list.map(_("name").str)
    if names(raws) != names(texts) then
      throw IllegalArgumentException(
        s"help of ${Shown.quoted(path)}: the raw and wikitext replies list other parameters " +
          s"(${Shown.list(names(raws))} against ${Shown.list(names(texts))})"
      )
    raws.zip(texts).map(parameterOf)

  private def parameterOf(raw: ujson.Value, text: ujson.Value): Paired =
    val messages = messagesOf(raw.obj.get("description"))
    val whole = stringOf(text.obj.get("description"))
    val (info, infoPaired) = infoOf(raw, text)
    val (description, values, paired) =
      if messages.forall(_.forValue.isEmpty) then
        val (description, paired) = plain(messages, whole)
        (description, Vector.empty, paired)
      else
        withValues(messages, whole, typeValues(raw)) match
          case Some((description, values)) => (description, values, true)
          case None                        => (entry(messages, whole), Vector.empty, false)
    Paired(raw("name").str, ParamHelp(description, info, values), paired && infoPaired)

  private def typeValues(raw: ujson.Value): Vector[String] = raw.obj.get("type") match
    case Some(list: ujson.Arr) => list.value.toVector.collect { case ujson.Str(v) => v }
    case _                     => Vector.empty

  /** The plain text and each value's text, in the order of the type list, when they pair. */
  private def withValues(
      messages: Vector[RawMessage],
      whole: String,
      types: Vector[String]
  ): Option[(Option[HelpEntry], Vector[(String, HelpEntry)])] =
    val (plainMessages, valueMessages) = messages.span(_.forValue.isEmpty)
    val forValues = valueMessages.flatMap(_.forValue)
    val parts = paragraphs(whole)
    val lines = parts.lastOption.toVector.flatMap(_.split(LineBreak, -1).toVector)
    val named = lines.collect { case ValueLine(name, line) => name -> line }
    val pairs =
      forValues.size == valueMessages.size && // every message after the first value's is one
        parts.size == plainMessages.size + 1 &&
        named.size == lines.size &&
        named.map((name, _) => name).distinct.size == named.size &&
        forValues.distinct.size == forValues.size &&
        named.map((name, _) => name).toSet == forValues.toSet &&
        forValues.forall(types.contains)
    Option.when(pairs) {
      val texts = named.toMap
      val byValue = valueMessages.flatMap(m => m.forValue.map(_ -> m.message)).toMap
      val values = types.collect {
        case value if byValue.contains(value) =>
          value -> HelpEntry(texts(value), Vector(byValue(value)))
      }
      (entry(plainMessages, parts.dropRight(1).mkString(Paragraph)), values)
    }

  /** The info texts of a parameter by position, or all of them as one when the replies differ. */
  private def infoOf(raw: ujson.Value, text: ujson.Value): (Vector[HelpEntry], Boolean) =
    val raws = raw.obj.get("info").map(_.arr.toVector).getOrElse(Vector.empty)
    val texts = text.obj.get("info").map(_.arr.toVector).getOrElse(Vector.empty)
    def name(item: ujson.Value) = item.obj.get("name").map(_.str)
    val items = raws.map(r => messagesOf(r.obj.get("text")))
    val strings = texts.map(t => stringOf(t.obj.get("text")))
    if raws.size == texts.size && raws.map(name) == texts.map(name) then
      val entries = items.zip(strings).map((m, t) => HelpEntry(t, m.map(_.message)))
      (entries, items.zip(strings).forall((m, t) => agrees(m.size, t)))
    else
      (
        entry(items.flatten, strings.mkString(Paragraph)).toVector,
        false
      )

  private def messageJson(message: HelpMessage): ujson.Value =
    ujson.Obj("key" -> message.key, "params" -> ujson.copy(message.params))

  private def entryJson(entry: HelpEntry): ujson.Value =
    ujson.Obj(
      "messages" -> ujson.Arr.from(entry.messages.map(messageJson)),
      "text" -> entry.text
    )

  private def optional(key: String, value: Option[ujson.Value]): Option[(String, ujson.Value)] =
    value.map(key -> _)

  private def parameterJson(name: String, help: ParamHelp): ujson.Value =
    ujson.Obj.from(
      Vector(
        Some("info" -> ujson.Arr.from(help.info.map(entryJson))),
        Some("name" -> ujson.Str(name)),
        Some(
          "values" -> ujson.Arr.from(help.values.map { (value, text) =>
            ujson.Obj("text" -> entryJson(text), "value" -> value)
          })
        ),
        optional("description", help.description.map(entryJson))
      ).flatten
    )

  /** The file's object; `render` sorts its keys. */
  def toJson(help: ModuleHelp): ujson.Obj =
    ujson.Obj.from(
      Vector(
        optional("description", help.description.map(entryJson)),
        Some(
          "examples" -> ujson.Arr.from(help.examples.map { example =>
            ujson.Obj("description" -> entryJson(example.description), "query" -> example.query)
          })
        ),
        Some("helpurls" -> ujson.Arr.from(help.helpUrls.map(ujson.Str(_)))),
        optional("licenselink", help.licenseLink.map(ujson.Str(_))),
        optional("licensetag", help.licenseTag.map(ujson.Str(_))),
        Some(
          "parameters" -> ujson.Arr.from(help.parameters.map((name, p) => parameterJson(name, p)))
        ),
        Some("path" -> ujson.Str(help.path))
      ).flatten
    )

  private def entryFrom(json: ujson.Value): HelpEntry =
    HelpEntry(
      json("text").str,
      json("messages").arr.toVector.map(m => HelpMessage(m("key").str, ujson.copy(m("params"))))
    )

  /** The help a file holds; a missing or wrong key fails. */
  def fromJson(json: ujson.Value): ModuleHelp =
    ModuleHelp(
      path = json("path").str,
      licenseTag = json.obj.get("licensetag").map(_.str),
      licenseLink = json.obj.get("licenselink").map(_.str),
      helpUrls = json("helpurls").arr.toVector.map(_.str),
      description = json.obj.get("description").map(entryFrom),
      examples = json("examples").arr.toVector.map(e =>
        HelpExample(e("query").str, entryFrom(e("description")))
      ),
      parameters = json("parameters").arr.toVector.map { p =>
        p("name").str -> ParamHelp(
          description = p.obj.get("description").map(entryFrom),
          info = p("info").arr.toVector.map(entryFrom),
          values = p("values").arr.toVector.map(v => v("value").str -> entryFrom(v("text")))
        )
      }
    )
