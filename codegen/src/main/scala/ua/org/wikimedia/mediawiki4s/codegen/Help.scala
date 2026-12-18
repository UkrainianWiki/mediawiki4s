package ua.org.wikimedia.mediawiki4s.codegen

import java.net.{URI, URLDecoder}
import java.nio.charset.StandardCharsets
import java.util.Locale

import scala.annotation.tailrec
import scala.util.Try
import scala.util.matching.Regex

/** One message of the help as `helpformat=raw` gives it: its key and its parameters, kept as the
  * wiki sends them, so that the text of another language can be built from them later.
  */
final case class HelpMessage(key: String, params: ujson.Value)

/** A text of the help in English wikitext (`helpformat=wikitext`, `uselang=en`) and the raw
  * messages it was rendered from.
  */
final case class HelpEntry(text: String, messages: Vector[HelpMessage])

/** An example of a module: its query string and what it does. When the examples of the two replies
  * do not pair by position, one example stands for every example of its query in either reply: the
  * texts of that query joined by a blank line, with all of its raw messages.
  */
final case class HelpExample(query: String, description: HelpEntry)

/** The help of one parameter.
  *
  * @param description
  *   the parameter's own text without the texts of its values; `None` when it has none
  * @param info
  *   the notes the help adds below the description, by the item's name (`singlepageonly`, ...), in
  *   the wiki's order
  * @param values
  *   each value that has a text of its own and that the module file records, in the order of the
  *   parameter's type list; empty when the texts could not be told apart (the whole text is then
  *   the description)
  */
final case class ParamHelp(
    description: Option[HelpEntry],
    info: Vector[(String, HelpEntry)],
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
  * other messages. A text is split into its messages only where the split is certain:
  *
  *   - a text of one message, without value messages, is that message's whole text, whatever its
  *     paragraphs;
  *   - a text of several messages without value messages pairs when it has as many paragraphs as
  *     messages;
  *   - a parameter with value messages pairs when no plain message follows the first value message,
  *     the plain text before the value block pairs with the plain messages, the block's first
  *     paragraph starts with a value's line, and the values' lines name exactly the values of the
  *     raw messages, each a value of the parameter's type list. With one plain message the block
  *     starts at the first paragraph that starts with a value's line, and every paragraph before it
  *     is that message's text; with several, the block is all the paragraphs after as many as there
  *     are plain messages. In the block a paragraph that starts with a value's line holds only
  *     values' lines; any other paragraph holds none and continues the text of the value before it,
  *     which is then its line's text, a blank line and the continuation, as the reply has them.
  *
  * Anything else keeps the whole text, with all its messages, and is listed as unpaired:
  * `{path}:{param}` for a parameter (its description or info texts), `{path}` for the module's
  * description or examples. Nothing is ever paired by guess.
  *
  * A value's text is kept only for a value of the type list the module file records
  * (`fromReply(reply, written)`): a parameter recorded as a plain string (`enumsAsString`) keeps
  * none, and when its texts do not pair it keeps only its plain messages, without text, so that no
  * value of it reaches the help file.
  */
object Help:

  private val Paragraph = "\n\n"
  private val LineBreak = "\n"
  private val ValueLine = ";<span[^>]*>(.+?)</span>:(.*)".r

  /** One module's help from its two replies, and what could not be paired: `{path}` for its
    * description or examples, `{path}:{param}` for a parameter. A value keeps its text only when
    * `written`, the module object as the set writes it, lists the value in the parameter's type.
    */
  def fromReply(reply: HelpReply, written: ujson.Value): (ModuleHelp, Vector[String]) =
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
    val parameters = parametersOf(path, raw, text, recordedValues(written))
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

  /** Whether a text pairs with its messages: one message is the whole text, whatever its
    * paragraphs; more must be as many as the text's paragraphs.
    */
  private def agrees(count: Int, text: String): Boolean =
    if count == 0 then text.isEmpty else count == 1 || paragraphs(text).size == count

  private def entry(messages: Vector[RawMessage], text: String): Option[HelpEntry] =
    Option.when(messages.nonEmpty || text.nonEmpty)(HelpEntry(text, messages.map(_.message)))

  /** A text without value messages, and whether its paragraphs pair with its messages. */
  private def plain(messages: Vector[RawMessage], text: String): (Option[HelpEntry], Boolean) =
    (entry(messages, text), agrees(messages.size, text))

  private def examplesOf(raw: ujson.Value, text: ujson.Value): (Vector[HelpExample], Boolean) =
    val raws = raw.obj.get("examples").map(_.arr.toVector).getOrElse(Vector.empty)
    val texts = text.obj.get("examples").map(_.arr.toVector).getOrElse(Vector.empty)
    def query(example: ujson.Value) = example("query").str
    def messages(example: ujson.Value) =
      messagesOf(example.obj.get("description")).map(_.message)
    def description(example: ujson.Value) = stringOf(example.obj.get("description"))
    val paired = raws.size == texts.size && raws.map(query) == texts.map(query)
    val examples =
      if paired then
        raws.zip(texts).map((r, t) => HelpExample(query(t), HelpEntry(description(t), messages(r))))
      else
        // One example per query, in the order the queries first appear (the wikitext reply's,
        // then the raw one's): every text and every raw message is kept, none is paired by place.
        (texts.map(query) ++ raws.map(query)).distinct.map { q =>
          HelpExample(
            q,
            HelpEntry(
              texts.filter(query(_) == q).map(description).mkString(Paragraph),
              raws.filter(query(_) == q).flatMap(messages)
            )
          )
        }
    (examples, paired)

  private def listOf(module: ujson.Value): Vector[ujson.Value] =
    Vector("parameters", "templatedparameters").flatMap(key =>
      module.obj.get(key).map(_.arr.toVector).getOrElse(Vector.empty)
    )

  /** The values each parameter of a module object records in its type list, by name (none for a
    * parameter whose type is not a list).
    */
  private def recordedValues(module: ujson.Value): Map[String, Vector[String]] =
    listOf(module).map(p => p("name").str -> typeValues(p)).toMap

  private def parametersOf(
      path: String,
      raw: ujson.Value,
      text: ujson.Value,
      recorded: Map[String, Vector[String]]
  ): Vector[Paired] =
    val raws = listOf(raw)
    val texts = listOf(text)
    def names(list: Vector[ujson.Value]) = list.map(_("name").str)
    if names(raws) != names(texts) then
      throw IllegalArgumentException(
        s"help of ${Shown.quoted(path)}: the raw and wikitext replies list other parameters " +
          s"(${Shown.list(names(raws))} against ${Shown.list(names(texts))})"
      )
    raws.zip(texts).map((r, t) => parameterOf(path, r, t, recorded))

  private def parameterOf(
      path: String,
      raw: ujson.Value,
      text: ujson.Value,
      recorded: Map[String, Vector[String]]
  ): Paired =
    val name = raw("name").str
    val messages = messagesOf(raw.obj.get("description"))
    val whole = stringOf(text.obj.get("description"))
    val (info, infoPaired) = infoOf(path, name, raw, text)
    val kept = recorded.getOrElse(name, Vector.empty)
    val (description, values, paired) =
      if messages.forall(_.forValue.isEmpty) then
        val (description, paired) = plain(messages, whole)
        (description, Vector.empty, paired)
      else
        withValues(messages, whole, typeValues(raw)) match
          case Some((description, values)) =>
            (description, values.filter((value, _) => kept.contains(value)), true)
          case None if messages.flatMap(_.forValue).forall(kept.contains) =>
            (entry(messages, whole), Vector.empty, false)
          case None =>
            // The whole text holds values the module file does not record: none of it is kept.
            (entry(messages.filter(_.forValue.isEmpty), ""), Vector.empty, false)
    Paired(name, ParamHelp(description, info, values), paired && infoPaired)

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
    val (before, block) =
      if plainMessages.size == 1 then parts.splitAt(parts.indexWhere(startsWithValue))
      else parts.splitAt(plainMessages.size)
    val plainPaired =
      if plainMessages.size == 1 then before.nonEmpty else before.size == plainMessages.size
    for
      named <- valueBlock(block)
      names = named.map((name, _) => name)
      if forValues.size == valueMessages.size && // every message after the first value's is one
        plainPaired &&
        names.distinct.size == names.size &&
        forValues.distinct.size == forValues.size &&
        names.toSet == forValues.toSet &&
        forValues.forall(types.contains)
    yield
      val texts = named.toMap
      val byValue = valueMessages.flatMap(m => m.forValue.map(_ -> m.message)).toMap
      val values = types.collect {
        case value if byValue.contains(value) =>
          value -> HelpEntry(texts(value), Vector(byValue(value)))
      }
      (entry(plainMessages, before.mkString(Paragraph)), values)

  /** Whether a paragraph's first line is a value's line. */
  private def startsWithValue(part: String): Boolean =
    part.split(LineBreak, -1).headOption.exists(ValueLine.matches)

  /** Each value a block of value lines names, with its text, in the block's order: a paragraph that
    * starts with a value's line must hold only values' lines, and any other paragraph, which must
    * hold none and not be blank, continues the text of the value before it after a blank line.
    * `None` for an empty block, one that starts with a continuation, or a paragraph that mixes
    * values' lines with other lines.
    */
  private def valueBlock(block: Vector[String]): Option[Vector[(String, String)]] =
    val start: Option[Vector[(String, String)]] = Option.when(block.nonEmpty)(Vector.empty)
    block.foldLeft(start) { (named, part) =>
      val lines = part.split(LineBreak, -1).toVector
      val values = lines.collect { case ValueLine(name, line) => name -> line }
      named.flatMap { sofar =>
        if values.size == lines.size then Some(sofar ++ values)
        else if values.isEmpty && !part.isBlank then
          sofar.lastOption.map((name, text) => sofar.init :+ (name -> s"$text$Paragraph$part"))
        else None
      }
    }

  /** The info items of a parameter by name, paired by position, and whether every item's text pairs
    * with its messages (`agrees`). Two replies whose items differ in names or in order are refused:
    * an item is never given a text of another name; so is an item without a name, by the help file,
    * the parameter and the item's place in its reply.
    */
  private def infoOf(
      path: String,
      param: String,
      raw: ujson.Value,
      text: ujson.Value
  ): (Vector[(String, HelpEntry)], Boolean) =
    val raws = raw.obj.get("info").map(_.arr.toVector).getOrElse(Vector.empty)
    val texts = text.obj.get("info").map(_.arr.toVector).getOrElse(Vector.empty)
    def names(items: Vector[ujson.Value], side: String) = items.zipWithIndex.map { (item, index) =>
      item.objOpt.flatMap(_.get("name")).flatMap(_.strOpt).getOrElse {
        throw IllegalArgumentException(
          s"help/${Shown(path)}.json: parameter ${Shown.quoted(param)}: info item $index of the " +
            s"$side reply has no name"
        )
      }
    }
    val rawNames = names(raws, "raw")
    val textNames = names(texts, "wikitext")
    if rawNames != textNames then
      throw IllegalArgumentException(
        s"help of ${Shown.quoted(path)}: parameter ${Shown.quoted(param)}: the raw and wikitext " +
          s"replies give other info items (${Shown.list(rawNames)} against " +
          s"${Shown.list(textNames)})"
      )
    val items = raws.zip(texts).zip(rawNames).map { case ((r, t), name) =>
      (name, messagesOf(r.obj.get("text")), stringOf(t.obj.get("text")))
    }
    (
      items.map((name, messages, string) => name -> HelpEntry(string, messages.map(_.message))),
      items.forall((_, messages, string) => agrees(messages.size, string))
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
        Some(
          "info" -> ujson.Arr.from(help.info.map { (name, text) =>
            ujson.Obj("name" -> name, "text" -> entryJson(text))
          })
        ),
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
          info = p("info").arr.toVector.map(i => i("name").str -> entryFrom(i("text"))),
          values = p("values").arr.toVector.map(v => v("value").str -> entryFrom(v("text")))
        )
      }
    )

/** What a recording leaves out of the help: examples that name an account of a person, the text of
  * a module under a licence the project cannot carry, and a licence link to the recording machine.
  *
  * An example is dropped when a parameter of type `user` of its own module names an account (the
  * module object as the set writes it names them, `{prefix}{name}`; parameters of another module in
  * the same query, a submodule with a prefix of its own, are not read so), or when any value of its
  * query or its description names one through a user page or a link to one: `User:{name}`,
  * `User talk:{name}`, an account's special page with the name as its subpage
  * (`Special:Contributions/{name}`, `Contribs`, `DeletedContributions`, `EmailUser`, `Block`,
  * `Unblock`, `CentralAuth`, `UserRights`, `ListFiles`; `Log/{name}` or `Log/{type}/{name}`, a
  * subpage that is exactly one of `LogTypes` being a type, and outside a wiki link one that is a
  * type up to a space, a `?` or trailing punctuation, a link that starts with an interwiki or
  * language prefix, `[[w:Special:Log/…]]`, being a wiki link too) or as its `target` or `user`
  * parameter (`Special:Contributions?target={name}`, `&target=`, `wpTarget`,
  * `Special:Log?user={name}`, before or after the page in one address), or any unnamed or numbered
  * argument of a template that links to an account (`{{user|{name}}}`, `{{u|…}}`, `{{ping|…}}`,
  * ..., `subst:` or `safesubst:` before it; one holding a nested template call fails closed). The
  * namespace is read in any case, a space also written `_`, `+`, a Unicode space (a non-breaking
  * one too) or percent-encoded, bidi marks dropped, the text read again with its HTML comments
  * dropped (an unclosed one to the end) and with their markers alone dropped, and after up to three
  * rounds of decoding its entities (the HTML5 names of the characters a name or a link is told by
  * too, `&colon;`, `&sol;`, `&lowbar;`, `&ensp;`) and its runs of well-formed percent escapes (a
  * malformed `%` elsewhere notwithstanding), the name ending at `|`, `]`, `/`, `#`, `&` or the end.
  * A named reference neither decoder knows in a wiki link's target, a template call, a URL or an
  * example's query fails closed. An account is accepted when it is a placeholder or a documentation
  * address. Any other text of the help that names an account so is found by `accountLink`, and the
  * recording refuses it rather than edit it. A licence link on a loopback host (the container's own
  * page) is not kept. A value text of a parameter recorded as a string (`enumsAsString`) is dropped
  * by `Help.fromReply(reply, written)`, not here.
  */
object HelpFilter:

  /** Accounts the help may name: made-up ones. */
  val PlaceholderAccounts: Set[String] =
    Set("Example", "ExampleUser", "Alice", "Bob", "FooBot", "WikiSysop")

  /** The licences (SPDX ids, as the wiki gives them) under which the help text may be kept, alone
    * or in an expression (`compatibleLicence`).
    */
  val CompatibleLicences: Set[String] = Set(
    "GPL-2.0-or-later",
    "GPL-3.0-or-later",
    "GPL-2.0+",
    "GPL-3.0+",
    "LGPL-2.1-or-later",
    "MIT",
    "Apache-2.0",
    "BSD-2-Clause",
    "BSD-3-Clause",
    "ISC",
    "WTFPL",
    "CC0-1.0",
    "Unlicense"
  )

  /** Whether the help text may be kept under a licence tag: an id of `CompatibleLicences`, or an
    * SPDX expression over ids: `A OR B` when either is compatible, `A AND B` when both are,
    * parentheses grouping (`AND` binds before `OR`), and `A WITH {exception}` read as `A`, so only
    * when `A` is compatible (`WITH` only after an id, never after a group). The operators are read
    * in any case, and an operand is an SPDX id (`LicenceIdPattern`). A tag that is no well-formed
    * expression is not compatible.
    */
  def compatibleLicence(tag: String): Boolean =
    val tokens = LicenceToken.findAllIn(tag).toVector
    orExpression(tokens, 0).exists(p => p.next == tokens.size && p.compatible)

  private val LicenceToken = "[()]|[^\\s()]+".r
  private val OrOperator = "OR"
  private val AndOperator = "AND"
  private val WithOperator = "WITH"
  private val Open = "("
  private val Close = ")"

  /** `WITH` and its exception's id. */
  private val WithLength = 2

  /** What an expression read from `tokens` gives and the index of the token after it. */
  private final case class Parsed(compatible: Boolean, next: Int)

  private def isOperator(token: String): Boolean =
    Vector(OrOperator, AndOperator, WithOperator).exists(_.equalsIgnoreCase(token))

  /** An SPDX id: a licence or exception id of letters, digits, `-` and `.`, a licence's `+` after
    * it, or `DocumentRef-{id}:LicenseRef-{id}`.
    */
  private val LicenceIdPattern = "(?:DocumentRef-[A-Za-z0-9.-]+:)?[A-Za-z0-9.-]+\\+?".r

  private def isLicenceId(token: String): Boolean =
    LicenceIdPattern.matches(token) && !isOperator(token)

  private def orExpression(tokens: Vector[String], at: Int): Option[Parsed] =
    chain(tokens, at, OrOperator, andExpression, _ || _)

  private def andExpression(tokens: Vector[String], at: Int): Option[Parsed] =
    chain(tokens, at, AndOperator, withExpression, _ && _)

  /** Operands joined by one operator, left to right. */
  private def chain(
      tokens: Vector[String],
      at: Int,
      operator: String,
      operand: (Vector[String], Int) => Option[Parsed],
      combine: (Boolean, Boolean) => Boolean
  ): Option[Parsed] =
    @tailrec def more(done: Parsed): Option[Parsed] =
      if tokens.lift(done.next).exists(_.equalsIgnoreCase(operator)) then
        operand(tokens, done.next + 1) match
          case Some(next) => more(Parsed(combine(done.compatible, next.compatible), next.next))
          case None       => None
      else Some(done)
    operand(tokens, at).flatMap(more)

  private def withExpression(tokens: Vector[String], at: Int): Option[Parsed] =
    licenceAtom(tokens, at).flatMap { base =>
      if !tokens.lift(base.next).exists(_.equalsIgnoreCase(WithOperator)) then Some(base)
      else if tokens.lift(at).contains(Open) then None
      else
        Option.when(tokens.lift(base.next + 1).exists(isLicenceId))(
          base.copy(next = base.next + WithLength)
        )
    }

  private def licenceAtom(tokens: Vector[String], at: Int): Option[Parsed] =
    tokens.lift(at) match
      case Some(Open) =>
        orExpression(tokens, at + 1)
          .filter(inner => tokens.lift(inner.next).contains(Close))
          .map(inner => inner.copy(next = inner.next + 1))
      case Some(id) if isLicenceId(id) => Some(Parsed(CompatibleLicences.contains(id), at + 1))
      case _                           => None

  /** The `paraminfo` type of a parameter that names an account. */
  val UserType: String = "user"
  private val Loopback = "localhost"
  private val LoopbackSuffix = ".localhost"
  private val LoopbackIpv4 = "127."
  private val LoopbackIpv6 = Set("::1", "[::1]", "0:0:0:0:0:0:0:1", "[0:0:0:0:0:0:0:1]")

  /** A space as a title reads it, failing closed: white space, any Unicode space (a non-breaking
    * one too), the Mongolian vowel separator, the zero-width space and the word joiner.
    */
  private val Space = "[\\s\\p{Z}\u180e\u200b\u2060]"

  /** The HTML5 named references (MediaWiki decodes them in a link target) that give a character a
    * name or a link is told by: `:`, `/`, `_`, `?`, `=`, `&`, `#`, `|`, `%`, `+`, a space of
    * `Space` or a bidi mark. `HelpText.decodeEntities` knows the others it decodes.
    */
  private val FilterEntities = Map(
    "colon" -> ":",
    "sol" -> "/",
    "lowbar" -> "_",
    "UnderBar" -> "_",
    "quest" -> "?",
    "equals" -> "=",
    "num" -> "#",
    "amp" -> "&",
    "AMP" -> "&",
    "verbar" -> "|",
    "vert" -> "|",
    "VerticalLine" -> "|",
    "percnt" -> "%",
    "plus" -> "+",
    "Tab" -> "\t",
    "NewLine" -> "\n",
    "nbsp" -> "\u00a0",
    "NonBreakingSpace" -> "\u00a0",
    "ensp" -> "\u2002",
    "emsp" -> "\u2003",
    "emsp13" -> "\u2004",
    "emsp14" -> "\u2005",
    "numsp" -> "\u2007",
    "puncsp" -> "\u2008",
    "thinsp" -> "\u2009",
    "ThinSpace" -> "\u2009",
    "hairsp" -> "\u200a",
    "VeryThinSpace" -> "\u200a",
    "MediumSpace" -> "\u205f",
    "ThickSpace" -> "\u205f\u200a",
    "ZeroWidthSpace" -> "\u200b",
    "NegativeMediumSpace" -> "\u200b",
    "NegativeThickSpace" -> "\u200b",
    "NegativeThinSpace" -> "\u200b",
    "NegativeVeryThinSpace" -> "\u200b",
    "NoBreak" -> "\u2060",
    "lrm" -> "\u200e",
    "rlm" -> "\u200f"
  )

  /** A comment's marker. */
  private val CommentMarker = "<!--|-->".r

  /** The opening of a wiki link (`[[`), before a page name and any spaces or colons. */
  private val LinkOpening = "[["

  /** Where an address in prose or a bare URL ends: a space or a query. */
  private val AddressEnd = "[\\s?]".r
  private val Query = "?"

  /** Punctuation that ends a sentence or a bracket after an address. */
  private val TrailingPunctuation = "[.,;:!)'\"]+\\z".r

  /** A named character reference, its name as the one group. */
  private val NamedEntity = "&([A-Za-z][A-Za-z0-9]*);".r

  /** The places where MediaWiki reads a reference as part of a title or an address: a wiki link's
    * target, a template call and a URL. A name neither `FilterEntities` nor
    * `HelpText.decodeEntities` knows there makes the text fail closed.
    */
  private val EntityPlaces = Vector(
    "\\[\\[([^\\]|\\n]*)",
    "\\{\\{([^{}]*)",
    "(?i)((?:https?:)?//[^\\s\\[\\]<>\"|{}]*)"
  ).map(_.r)

  /** The bidi marks MediaWiki strips from a title (U+200E, U+200F, U+202A to U+202E). */
  private val BidiMarks = "[\u200e\u200f\u202a-\u202e]".r

  /** How many times a text is decoded (entities, percent escapes) to find a name encoded twice. */
  private val DecodeRounds = 3

  /** How many times a name is decoded at most before it is read (`resolved`). */
  private val NameRounds = 8

  /** A character reference, numeric or named, which a name may hold (`resolved` decodes it). */
  private val Reference = "&(?:#[0-9]+|#[xX][0-9A-Fa-f]+|[A-Za-z][A-Za-z0-9]*);"

  /** An IPv4 or IPv6 address with a range's suffix, read whole as a name. */
  private val AddressRange =
    "(?:[0-9]{1,3}(?:\\.[0-9]{1,3}){3}|[0-9A-Fa-f]*:[0-9A-Fa-f:]+)/[0-9]{1,3}(?![0-9])"

  /** A name: an address range (`AddressRange`), or up to `|`, `]`, `/`, `#`, a `&` that starts no
    * character reference, a line break, a character no title holds (`[`, `{`, `}`, `<`, `>`) or the
    * end.
    */
  private val Name = s"($AddressRange|(?:[^|\\]/#&\\n\\[{}<>]|$Reference)*)"

  /** The special pages that name an account as their subpage (`Special:Log` aside, `LogPage`) or as
    * their `target` or `user` parameter, aliases included.
    */
  private val SubpagePages =
    "(?:contributions|contribs|deletedcontributions|emailuser|block|unblock|centralauth|" +
      "userrights|listfiles)"
  private val AccountPages = s"(?:$SubpagePages|log)(?![\\p{L}\\p{N}])"

  /** A special page, its name to follow. */
  private val SpecialPrefix = s"(?<![\\p{L}\\p{N}])special$Space*:$Space*"

  /** An account's special page (`AccountPages`). */
  private val AccountPage = s"$SpecialPrefix$AccountPages"

  /** A space as `LogPage` reads it in a text whose `_` and `+` are not yet spaces. */
  private val RawSpace = "[\\s\\p{Z}\u180e\u200b\u2060_+]"

  /** `Special:Log/` with its subpage, slashes included, as the one group (`logUser`). */
  private val LogPage =
    (s"(?iu)(?<![\\p{L}\\p{N}])special$RawSpace*:${RawSpace}*log(?![\\p{L}\\p{N}])$RawSpace*/" +
      s"((?:[^|\\]#&\\n\\[{}<>]|$Reference)*)").r

  /** The log types `Special:Log/{type}` takes as a type rather than an account, compared exactly as
    * `SpecialLog::parseParams` compares them (`*` and `all` too; in 1.47 through `resolveLogType`,
    * whose hook lets an extension rewrite the type): MediaWiki 1.47's, from the core snapshot's
    * `letype` (1.43's and `interwiki`, which core took over from the Interwiki extension), and
    * those of the extensions the Wikimedia wikis run. A type not listed reads as an account, which
    * fails closed.
    */
  val LogTypes: Set[String] = Set(
    "*",
    "all",
    "block",
    "contentmodel",
    "create",
    "delete",
    "import",
    "interwiki",
    "managetags",
    "merge",
    "move",
    "newusers",
    "patrol",
    "protect",
    "renameuser",
    "rights",
    "suppress",
    "tag",
    "upload",
    "abusefilter",
    "gblblock",
    "gblrename",
    "gblrights",
    "globalauth",
    "massmessage",
    "newsletter",
    "notifytranslators",
    "pagetranslation",
    "thanks",
    "timedmediahandler"
  )

  /** The parameters of an account's special page that name the account. */
  private val AccountParameter = "(?:(?:wp)?target|user)"

  /** What may lie between a special page and its `target` parameter in one address. */
  private val SameAddress = "[^#\\n|\\]\\[<>{}]*?"

  /** Templates that link to an account named by an unnamed argument (`{{user|…}}`). */
  private val AccountTemplates =
    s"(?:u|user[0-9]?|user$Space*links?|user$Space*tools|user-multi|ping|reply$Space*to|re)"

  /** The ways a text names an account, after `_` and `+` became spaces, each with the name as its
    * one group: a user page or its talk page, and an account's special page with the name as its
    * subpage or as its `target` (`wpTarget`) parameter, before or after the page in one address.
    */
  private val AccountLinks = Vector(
    s"(?iu)(?<![\\p{L}\\p{N}])user(?:$Space+talk)?$Space*:$Name",
    s"(?iu)$SpecialPrefix$SubpagePages$Space*/$Name",
    s"(?iu)$AccountPage$Space*(?:/$SameAddress)?[?&](?:$SameAddress&)?$AccountParameter=$Name",
    s"(?iu)(?<![\\p{L}\\p{N}])$AccountParameter=$Name(?=$SameAddress$AccountPage)"
  ).map(_.r)

  /** A template of `AccountTemplates`, `subst:` or `safesubst:` allowed before it, with its
    * arguments up to the first brace as the first group and a nested template call that follows
    * them, if any, as the second.
    */
  private val AccountTemplate =
    (s"(?iu)\\{\\{$Space*(?:(?:safe)?subst$Space*:$Space*)?(?:template$Space*:$Space*)?" +
      s"$AccountTemplates$Space*\\|([^{}]*)(\\{\\{)?").r

  /** The group of `AccountTemplate` that holds a nested template call. */
  private val NestedCall = 2

  /** A log subpage's segments as `SpecialLog::parseParams` splits them: the type and the rest. */
  private val LogSegments = 2

  /** A numbered argument's name (`2=`), which an unnamed one stands for. */
  private val ArgumentNumber = s"^$Space*[0-9]+$Space*=".r

  /** A name's part of an argument (`Name`). */
  private val NamePart = s"^$Name".r

  /** A run of well-formed percent escapes. */
  private val PercentEscapes = "(?:%[0-9A-Fa-f]{2})+".r
  private val MultiSeparator = "|"
  private val UnitSeparator = '\u001f'
  private val LicenceMark = "licence"
  private val OctetMax = 255
  private val NetworkOctets = 3
  private val GroupDigits = 4
  private val Hex = 16
  private val Ipv4Pattern =
    "(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(?:/(\\d{1,2}))?".r
  private val Ipv6Pattern = "([0-9a-fA-F:]+)(?:/(\\d{1,3}))?".r

  /** The IPv4 networks of RFC 5737, each a /24: the first three octets. */
  private val Ipv4Networks = Set(Vector(192, 0, 2), Vector(198, 51, 100), Vector(203, 0, 113))

  /** The bits of an RFC 5737 network and of an IPv4 address. */
  private val Ipv4NetworkBits = 24
  private val Ipv4Bits = 32

  /** The first two groups of the IPv6 network of RFC 3849, `2001:db8::/32`. */
  private val Ipv6Network = Vector(0x2001, 0x0db8)

  /** The bits of the RFC 3849 network and of an IPv6 address. */
  private val Ipv6NetworkBits = 32
  private val Ipv6Bits = 128

  /** Whether a range's suffix (`null` when the pattern has none) keeps it inside a network of
    * `network` bits.
    */
  private def inside(suffix: String, network: Int, bits: Int): Boolean =
    Option(suffix).forall(n => n.toInt >= network && n.toInt <= bits)

  /** Whether a value is an address of RFC 5737 or RFC 3849 (`192.0.2.1`, `2001:db8::1`), or a range
    * that lies inside one of their blocks (`198.51.100.0/24` or longer, `2001:db8::/32` or longer).
    */
  def isDocumentationAddress(value: String): Boolean = value match
    case Ipv4Pattern(a, b, c, d, suffix) =>
      val octets = Vector(a, b, c, d).map(_.toInt)
      octets.forall(_ <= OctetMax) && Ipv4Networks.contains(octets.take(NetworkOctets)) &&
      inside(suffix, Ipv4NetworkBits, Ipv4Bits)
    case Ipv6Pattern(address, suffix) if address.contains(":") =>
      val groups = address.split(":", -1).toVector.take(Ipv6Network.size)
      groups.size == Ipv6Network.size &&
      groups.forall(g => g.nonEmpty && g.length <= GroupDigits) &&
      groups.map(g => Integer.parseInt(g, Hex)) == Ipv6Network &&
      inside(suffix, Ipv6NetworkBits, Ipv6Bits)
    case _ => false

  private def acceptable(account: String): Boolean =
    PlaceholderAccounts.contains(account) || isDocumentationAddress(account)

  /** A name as MediaWiki stores it: spaces (Unicode ones too) collapsed and trimmed, its first
    * letter in upper case.
    */
  private def canonical(name: String): String =
    val trimmed = name.replaceAll(s"$Space+", " ").trim
    if trimmed.isEmpty then trimmed
    else
      val first = trimmed.codePointAt(0)
      new String(Character.toChars(Character.toUpperCase(first))) +
        trimmed.substring(Character.charCount(first))

  /** Whether a text names an account outside the placeholders (`AccountLinks`, `AccountTemplate`).
    * The text is read as it is and as every text that up to `DecodeRounds` rounds of decoding give
    * (its entities, `&amp;` and `&nbsp;` too, and every run of well-formed percent escapes, so a
    * malformed `%` elsewhere in it does not keep the decoded form from being read), each with its
    * bidi marks dropped, as MediaWiki drops them from a title.
    */
  def namesAccount(text: String): Boolean =
    forms(text).exists { form =>
      val spaced = form.replace('_', ' ').replace('+', ' ')
      unknownEntityIn(form) || nestedAccountTemplate(spaced) ||
      (names(spaced).map(name => cut(resolved(name))) ++ logUsers(form))
        .map(canonical)
        .exists(name => name.nonEmpty && !acceptable(name))
    }

  /** The names a text gives through `AccountLinks` and every unnamed or numbered argument of an
    * `AccountTemplate` (a named one read whole, which fails closed).
    */
  private def names(text: String): Iterator[String] =
    val linked = AccountLinks.iterator.flatMap(_.findAllMatchIn(text).map(_.group(1)))
    val templated = AccountTemplate.findAllMatchIn(text).flatMap { m =>
      m.group(1).split("\\|", -1).iterator.map { argument =>
        val unnumbered = ArgumentNumber.replaceFirstIn(argument, "")
        NamePart.findFirstMatchIn(unnumbered).fold("")(_.group(1))
      }
    }
    linked ++ templated

  /** The accounts of the `LogPage`s of a text (read before `_` and `+` become spaces, so
    * `Special:Log/block_x` is not cut at a space it does not hold). Inside a wiki link the subpage
    * runs to its end; elsewhere (prose, a bare URL) an address that, cut at a space or `?` and
    * without trailing punctuation, is a log type alone, or a subpage of spaces alone or of spaces
    * and a query, names no account, and any other is read whole (`logUser`), which fails closed.
    * The subpage is `resolved` first.
    */
  private def logUsers(text: String): Iterator[String] =
    LogPage.findAllMatchIn(text).map { m =>
      val subpage = resolved(m.group(1))
      val end = AddressEnd.findFirstMatchIn(subpage).fold(subpage.length)(_.start)
      val address = TrailingPunctuation.replaceFirstIn(subpage.substring(0, end), "")
      val rest = subpage.dropWhile(_.isWhitespace)
      val nameless = rest.isEmpty || rest.startsWith(Query)
      val inProse = !opensLink(text, m.start)
      val user =
        if inProse && (nameless || LogTypes(address)) then "" else logUser(subpage)
      user.replace('_', ' ').replace('+', ' ')
    }

  /** Whether a wiki link opens before `at`, over any spaces (`RawSpace`: `_`, `+` and a Unicode
    * space too) and colons and any interwiki or language prefixes, each before a colon (`[[w:`,
    * `[[:w:en:`, `[[w:_`), read backward from `at` without copying the text before it.
    */
  private def opensLink(text: String, at: Int): Boolean =
    @tailrec def skip(i: Int, over: Char => Boolean): Int =
      if i > 0 && over(text.charAt(i - 1)) then skip(i - 1, over) else i
    @tailrec def opens(end: Int): Boolean =
      val start = skip(end, c => c == ':' || c.isWhitespace || rawSpace(c))
      val from = start - LinkOpening.length
      if from >= 0 && text.startsWith(LinkOpening, from) then true
      else if (start until end).exists(text.charAt(_) == ':') then
        val prefix = skip(start, prefixChar)
        prefix < start && opens(prefix)
      else false
    opens(at)

  /** One character of `RawSpace`. */
  private val RawSpaceChar = RawSpace.r

  private def rawSpace(c: Char): Boolean = RawSpaceChar.matches(c.toString)

  /** A character of an interwiki or language prefix (`w`, `en`, `zh-min-nan`, `foundationsite`). */
  private def prefixChar(c: Char): Boolean = c.isLetterOrDigit || c == '-' || c == '_' || c == '.'

  /** A name with its references and escapes decoded, `NameRounds` times at most, bidi marks
    * dropped; as it is when it does not settle, or when a named reference neither decoder knows is
    * left in it, both of which fail closed (such a name is never a placeholder).
    */
  private def resolved(name: String): String =
    def once(t: String) = BidiMarks.replaceAllIn(decodeAllEntities(decodeEscapes(t)), "")
    val rounds = Iterator.iterate(name)(once).take(NameRounds + 1).toVector
    val settled = rounds.zip(rounds.drop(1)).collectFirst { case (a, b) if a == b => a }
    settled.filterNot(unknownEntity).getOrElse(name)

  /** A decoded name up to where a name ends (`NamePart`), `_` and `+` as spaces. */
  private def cut(name: String): String =
    NamePart.findFirstMatchIn(name).fold("")(_.group(1)).replace('_', ' ').replace('+', ' ')

  /** The account of `Special:Log/{subpage}`, as `SpecialLog::parseParams` reads it: after a type of
    * `LogTypes`, the rest; with an empty first segment, the second; else the whole subpage.
    */
  private def logUser(subpage: String): String =
    subpage.split("/", LogSegments).toVector match
      case Vector(first, rest) if first.nonEmpty && LogTypes(first) => rest
      case Vector(first) if LogTypes(first)                         => ""
      case Vector("", rest)                                         => rest
      case _                                                        => subpage

  /** Whether an `AccountTemplate` holds a nested template call, whose arguments are not read. */
  private def nestedAccountTemplate(text: String): Boolean =
    AccountTemplate.findAllMatchIn(text).exists(m => Option(m.group(NestedCall)).nonEmpty)

  /** Whether a text holds a named reference neither decoder knows in one of `EntityPlaces`. */
  private def unknownEntityIn(text: String): Boolean =
    EntityPlaces.exists(_.findAllMatchIn(text).exists(m => unknownEntity(m.group(1))))

  /** Whether a text holds a named reference neither `FilterEntities` nor `HelpText` knows. */
  private def unknownEntity(text: String): Boolean =
    NamedEntity.findAllMatchIn(text).exists { m =>
      !FilterEntities.contains(m.group(1)) && HelpText.decodeEntities(m.matched) == m.matched
    }

  /** The text with the references of `FilterEntities` and those `HelpText` knows decoded. */
  private def decodeAllEntities(text: String): String =
    HelpText.decodeEntities(
      NamedEntity.replaceAllIn(
        text,
        m => Regex.quoteReplacement(FilterEntities.getOrElse(m.group(1), m.matched))
      )
    )

  /** The text and what up to `DecodeRounds` rounds of decoding make of it, bidi marks dropped: its
    * escapes and its references decoded, its comments dropped as MediaWiki's preprocessor drops
    * them (an unclosed one to the end), and its comment markers alone dropped, which fails closed.
    */
  private def forms(text: String): Set[String] =
    def unmarked(t: String) = BidiMarks.replaceAllIn(t, "")
    (1 to DecodeRounds).foldLeft(Set(unmarked(text))) { (found, _) =>
      found ++ found.flatMap(t =>
        Set(
          decodeEscapes(t),
          decodeAllEntities(t),
          HelpText.withoutComments(t, unclosedToEnd = true),
          CommentMarker.replaceAllIn(t, "")
        ).map(unmarked)
      )
    }

  /** The text with each run of well-formed percent escapes decoded as UTF-8, the rest as it is. */
  private def decodeEscapes(text: String): String =
    PercentEscapes.replaceAllIn(text, m => Regex.quoteReplacement(decode(m.matched)))

  /** The strings of a JSON value with their locations (`/key/index/...`). */
  private def strings(value: ujson.Value, at: String): Vector[(String, String)] = value match
    case ujson.Str(text)  => Vector(at -> text)
    case ujson.Arr(items) =>
      items.toVector.zipWithIndex.flatMap((item, index) => strings(item, s"$at/$index"))
    case ujson.Obj(fields) =>
      fields.toVector.sortBy((key, _) => key).flatMap((key, item) => strings(item, s"$at/$key"))
    case _ => Vector.empty

  /** The location in the help file (a JSON pointer, `/parameters/0/description/text`) of the first
    * text that names an account outside the placeholders (`namesAccount`); `None` when none does.
    * The location never holds the name.
    */
  def accountLink(help: ModuleHelp): Option[String] =
    strings(Help.toJson(help), "").collectFirst { case (at, text) if namesAccount(text) => at }

  /** The examples of a help (their indexes) that the recording drops for naming an account: in a
    * parameter of type `user` (`userParameters`, prefixed names) or through `namesAccountIn`.
    * `Snapshot.read` refuses a help file that holds one, by its place.
    */
  def examplesNamingAccounts(help: ModuleHelp, userParameters: Set[String]): Vector[Int] =
    help.examples.zipWithIndex.collect {
      case (example, index) if namesAccountThrough(example, userParameters) => index
    }

  private def namesAccountThrough(example: HelpExample, users: Set[String]): Boolean =
    !accountsOf(example.query, users).exists(_.forall(acceptable)) || namesAccountIn(example)

  private def namesAccountIn(example: HelpExample): Boolean =
    val texts = Vector(example.query, example.description.text) ++
      example.description.messages.flatMap(m => strings(m.params, "").map((_, t) => t))
    texts.exists(namesAccount) || example.query.split("&").exists(namesAccount) ||
    forms(example.query).exists(unknownEntity)

  private def loopbackHost(link: String): Boolean =
    Try(URI(link)).toOption.flatMap(u => Option(u.getHost)).exists { raw =>
      val host = raw.toLowerCase(Locale.ROOT)
      host == Loopback || host.endsWith(LoopbackSuffix) || host.startsWith(LoopbackIpv4) ||
      LoopbackIpv6.contains(host)
    }

  private def withoutLoopbackLink(help: ModuleHelp): ModuleHelp =
    help.copy(licenseLink = help.licenseLink.filterNot(loopbackHost))

  private def decode(text: String): String = URLDecoder.decode(text, StandardCharsets.UTF_8)

  /** The accounts a query names in the given parameters, or `None` when it cannot be read. */
  private def accountsOf(query: String, names: Set[String]): Option[Vector[String]] =
    Try {
      query
        .split("&")
        .toVector
        .filter(_.nonEmpty)
        .flatMap { pair =>
          val at = pair.indexOf('=')
          val (name, value) = if at < 0 then (pair, "") else (pair.take(at), pair.drop(at + 1))
          Option.when(names.contains(decode(name)))(decode(value))
        }
        .flatMap { value =>
          if value.startsWith(UnitSeparator.toString) then
            value.split(UnitSeparator).toVector.drop(1)
          else value.split(MultiSeparator.head).toVector
        }
        .filter(_.nonEmpty)
    }.toOption

  private def userParameters(module: ujson.Obj): Set[String] =
    val prefix = module.value.get("prefix").collect { case ujson.Str(p) => p }.getOrElse("")
    module.value
      .get("parameters")
      .map(_.arr.toVector)
      .getOrElse(Vector.empty)
      .filter(_.obj.get("type").contains(ujson.Str(UserType)))
      .map(p => prefix + p("name").str)
      .toSet

  /** The kept help, and what was dropped: `{path}#{index}` for an example, `{path}#licence` for the
    * text of a module under another licence. A query that cannot be read counts as naming an
    * unknown account.
    */
  def apply(
      module: ujson.Obj,
      recorded: ModuleHelp,
      config: SetConfig
  ): (ModuleHelp, Vector[String]) =
    val help = withoutLoopbackLink(recorded)
    if !help.licenseTag.exists(compatibleLicence) then
      val urls = help.copy(
        description = None,
        examples = Vector.empty,
        parameters = Vector.empty
      )
      (urls, Vector(s"${help.path}#$LicenceMark"))
    else
      val users = userParameters(module)
      val checked = help.examples.zipWithIndex.map { (example, index) =>
        val id = s"${help.path}#$index"
        val keep = !config.excludedExamples.contains(id) && !namesAccountThrough(example, users)
        (example, id, keep)
      }
      val kept = checked.collect { case (example, _, true) => example }
      val dropped = checked.collect { case (_, id, false) => id }
      (help.copy(examples = kept), dropped)
