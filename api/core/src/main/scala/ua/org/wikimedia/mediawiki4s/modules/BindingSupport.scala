package ua.org.wikimedia.mediawiki4s.modules

import java.util.regex.Pattern

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.query.*
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.{ApiError, ModuleError, RetriesExhausted, WikiError}
import upickle.default.Reader

/** What the hand-written bindings share: the limit default, the prop parameter of a selection, the
  * prop modules of array rows, the list module of a selection, and the readers and error mapping of
  * the typed writes. Parameter names come from the module's generated metadata
  * (`{Module}Params.meta`), never from a literal.
  */
private[mediawiki4s] object BindingSupport:

  type Params = Vector[(String, ParamValue)]

  /** The module's parameter `name` (unprefixed); `IllegalStateException` naming the module when its
    * snapshot has no such parameter.
    */
  def parameter(meta: ModuleMeta, name: String): ParamMeta =
    meta.parameters
      .find(_.name == name)
      .getOrElse(throw IllegalStateException(s"${meta.path} has no parameter $name"))

  /** The wire name of the module's parameter `name` (unprefixed), as [[parameter]] finds it. */
  def wireName(meta: ModuleMeta, name: String): String = parameter(meta, name).wireName

  /** Whether `params` set the module's limit. */
  def hasLimit(meta: ModuleMeta, params: Params): Boolean =
    val limit = wireName(meta, "limit")
    params.exists((name, _) => name == limit)

  /** `params` with the module's limit at `max` appended, unless they set a limit. For a generator
    * the limit is its batch size (the pages of one request, each then read by the query's props),
    * so set a smaller limit with content props or when taking only a few rows.
    */
  def sized(meta: ModuleMeta, params: Params): Params =
    if hasLimit(meta, params) then params
    else params :+ (wireName(meta, "limit") -> Single("max"))

  /** `{prefix}slots=main` for a revision module (`revisions`, `allrevisions`,
    * `alldeletedrevisions`) when the selection asks for content and `params` name no slots, else
    * nothing. Without `{prefix}slots`, `ApiQueryRevisionsBase::extractAllSlotInfo` answers in the
    * deprecated form, the main slot's content on the revision itself with a warning, and
    * [[Revisions.content]], `texthidden` and `slots`, which read `slots.main`, would find nothing.
    */
  def mainSlot(meta: ModuleMeta, fields: Fields[?, ?], params: Params): Params =
    val slots = wireName(meta, "slots")
    if fields.values(ContentProp) && !params.exists((name, _) => name == slots) then
      Vector(slots -> Multi(Seq(MainSlotRole)))
    else Vector.empty

  /** The prop value that brings a revision's content, and the slot role it is read from. */
  private val ContentProp = "content"
  private val MainSlotRole = "main"

  /** The generator form of a module (`prop=links` as `generator=links`, or a list's): `generator`
    * with the module's name, then `params` with the limit `max` unless they set one ([[sized]]),
    * each name prefixed with `g`; built on every access. The limit is the generator's batch size:
    * set a smaller one with content props or when taking only a few rows.
    */
  def propGenerator(meta: ModuleMeta, params: => Params): GeneratorModule =
    new GeneratorModule:
      def generatorParams: Params =
        ("generator" -> Single(meta.name)) +: sized(meta, params).map((k, v) => ("g" + k) -> v)

  /** The module's prop parameter from the selection (its values sorted; none when every selected
    * field is sent by default), then `params` without a prop of their own: the selection decides.
    *
    * Each value of the selection must be one the module's `prop` takes in the generated metadata
    * (any value when that enumeration is open): another fails with `IllegalArgumentException`
    * naming the value and the module, so a field of `list=users` in `list=allusers`, or a typo in a
    * gate, fails at the first use instead of drawing a server warning. A value the snapshot lacks
    * but the wiki has (an extension's, such as a `Fields` value for an extension's prop) is
    * accepted when the caller names it in the params' own prop as well,
    * `params.param("usprop", ParamValue.Multi(Seq("exampleext")))`: that prop is not sent, the
    * selection still is.
    */
  def propParameter(meta: ModuleMeta, fields: Fields[?, ?], params: Params): Params =
    propParameter(meta, "prop", fields, params)

  /** The prop parameter of a selection, as above, for a module whose prop parameter has another
    * unprefixed name, `name` (`wbgetentities`' `props`).
    */
  def propParameter(meta: ModuleMeta, name: String, fields: Fields[?, ?], params: Params): Params =
    val prop = parameter(meta, name)
    val (own, rest) = params.partition((name, _) => name == prop.wireName)
    val values = fields.values
    if !prop.open then
      val named = own.flatMap((_, value) => valuesOf(value)).toSet
      values.toSeq.sorted.find(v => !prop.values.contains(v) && !named(v)).foreach { value =>
        throw IllegalArgumentException(
          s"${meta.path}: ${prop.wireName} has no value $value, which the selection needs; it " +
            s"takes ${prop.values.sorted.mkString(", ")}. Name a value the snapshot lacks (an " +
            s"extension's) in the params' own prop too: param(\"${prop.wireName}\", " +
            s"ParamValue.Multi(Seq(\"$value\")))"
        )
      }
    Option.when(values.nonEmpty)(prop.wireName -> Multi(values.toSeq.sorted)).toVector ++ rest

  /** The values of a multi-value parameter as it is held: a `Multi`'s values, a `Single` read as
    * MediaWiki reads it (`ParamValidator::explodeMultiValue`: `""` is none, a leading U+001F
    * separates at U+001F, any other text at `|`), none for a flag.
    */
  def valuesOf(value: ParamValue): Seq[String] = value match
    case Multi(vs)                               => vs
    case Single("") | Single(AltSeparator)       => Seq.empty
    case Single(v) if v.startsWith(AltSeparator) =>
      v.drop(AltSeparator.length).split(AltSeparator, -1).toSeq
    case Single(v)       => v.split(Pattern.quote(Separator), -1).toSeq
    case ParamValue.Flag => Seq.empty

  /** MediaWiki's separators of a multi-value: `|`, or U+001F when the value starts with it. */
  private val Separator = "|"
  private val AltSeparator = "\u001f"

  /** `params` of a module in the prop form, whose continuation the query engine owns: a
    * `{prefix}continue` that the caller set fails with `IllegalArgumentException`, since it would
    * go out with the first request of every chunk of the page set.
    */
  def propForm(meta: ModuleMeta, params: Params): Params =
    val continue = wireName(meta, "continue")
    if params.exists((name, _) => name == continue) then
      throw IllegalArgumentException(
        s"$continue is set: the query engine continues prop=${meta.name} itself; resume a query " +
          "from its pager's continuation instead"
      )
    params

  /** A prop module whose rows are the array under `key` of each page, read through `fields`; an
    * absent or `null` key is no rows. A slice is read the same way: the rows arrive whole. `params`
    * is built on every access, inside `F` when the engine reads it, and refuses a caller's
    * continuation ([[propForm]]).
    */
  class SelectedRows[Name <: String & Singleton, N <: Tuple, V <: Tuple](
      val name: Name,
      key: String,
      meta: ModuleMeta,
      fields: Fields[N, V],
      build: () => Params
  ) extends PropModule[Name, Vector[RowOf[N, V]], Vector[RowOf[N, V]]]:
    def params: Params = propForm(meta, build())
    def decode(page: ujson.Obj): Vector[RowOf[N, V]] = fields.decodeArray(page, key)
    def decodeSlice(page: ujson.Obj): Vector[RowOf[N, V]] = decode(page)

  /** A prop module whose rows are the array under `key` of each page, each read as an `A`; an
    * absent or `null` key is no rows, a slice is read the same way, and every malformed shape fails
    * naming the key ([[readRows]]). `params` is built on every access and refuses a caller's
    * continuation ([[propForm]]).
    */
  class FixedRows[Name <: String & Singleton, A: Reader](
      val name: Name,
      key: String,
      meta: ModuleMeta,
      build: () => Params
  ) extends PropModule[Name, Vector[A], Vector[A]]:
    def params: Params = propForm(meta, build())
    def decode(page: ujson.Obj): Vector[A] = readRows[A](page, key)
    def decodeSlice(page: ujson.Obj): Vector[A] = decode(page)

  /** The rows under `key` of `page`, each read as an `A`: none for an absent or `null` key; an
    * `IllegalArgumentException` that names the key for a value that is not an array, a row that is
    * not an object and a row the reader refuses (a missing or mistyped key).
    */
  def readRows[A: Reader](page: ujson.Obj, key: String): Vector[A] =
    page.value.get(key) match
      case None | Some(ujson.Null) => Vector.empty
      case Some(ujson.Arr(items))  =>
        items.iterator.zipWithIndex
          .map((item, index) => readRow[A](key, Some(index), item))
          .toVector
      case Some(other) => throw IllegalArgumentException(s"$key is not an array: ${show(other)}")

  /** `value`, found under `key`, read as an `A`: an `IllegalArgumentException` that names the key
    * for a value that is not an object and for one the reader refuses (a missing or mistyped key).
    */
  def readObject[A: Reader](key: String, value: ujson.Value): A = readRow(key, None, value)

  /** [[readObject]] of the row `index` of the array under `key`. */
  private def readRow[A: Reader](key: String, index: Option[Int], value: ujson.Value): A =
    def row: A = value match
      case obj: ujson.Obj => upickle.default.read[A](obj)
      case other          => throw KeyFailure.notAnObject(show(other))
    try KeyFailure.within(key)(index.fold(row)(KeyFailure.row(_)(row)))
    catch
      case failure: KeyFailure => throw failure
      case NonFatal(e)         =>
        // upickle wraps the reader's own failure in one whose message is only the path
        val detail = Option(e.getCause).fold(e.toString)(c => s"${e.getMessage}: $c")
        throw IllegalArgumentException(s"$key: $detail in ${show(value)}", e)

  /** The reader of a row, an object whose keys `read` takes; anything else fails as not an object.
    * (A reader of `ujson.Obj` would fail with a `ClassCastException`.)
    */
  def rowReader[A](read: ujson.Obj => A): Reader[A] =
    upickle.default.reader[ujson.Value].map {
      case row: ujson.Obj => read(row)
      case other          => throw KeyFailure.notAnObject(show(other))
    }

  /** A list module of the selection: the module's prop from `fields`, then `params` without their
    * own prop, built on every access; each item is read through `fields`. The rows are under the
    * module's name, or at the keys `below` it.
    */
  def selectedList[N <: Tuple, V <: Tuple](
      meta: ModuleMeta,
      fields: Fields[N, V],
      params: => Params,
      below: Vector[String] = Vector.empty
  ): ListModule[RowOf[N, V]] =
    ListModule.below(meta.name, below, propParameter(meta, fields, params))(item =>
      fields.decode(objectOf(item, meta.name))
    )

  /** A list module of the selection that is also a generator. The list form is [[selectedList]]'s;
    * the generator form is [[propGenerator]] of `params` without their prop: a generator yields
    * pages, not the selection's rows, and a prop value can cost a permission there too
    * (`rcprop=patrolled`). Both are built on every access.
    */
  def selectedGenerator[N <: Tuple, V <: Tuple](
      meta: ModuleMeta,
      fields: Fields[N, V],
      params: => Params,
      below: Vector[String] = Vector.empty
  ): ListModule[RowOf[N, V]] & GeneratorModule =
    val list = selectedList(meta, fields, params, below)
    val generator = propGenerator(meta, ParamsSupport.drop(params, wireName(meta, "prop")))
    new ListModule[RowOf[N, V]] with GeneratorModule:
      def name: String = list.name
      def params: Params = list.params
      def request: ApiRequest = list.request
      def decodeBatch(response: ApiResponse): Vector[RowOf[N, V]] = list.decodeBatch(response)
      def generatorParams: Params = generator.generatorParams

  /** A list of a module without a prop parameter, whose rows are all read as an `A`. */
  def fixedList[A: Reader](
      meta: ModuleMeta,
      params: => Params,
      below: Vector[String] = Vector.empty
  ): ListModule[A] =
    ListModule.below(meta.name, below, params)(readObject[A](meta.name, _))

  /** [[fixedList]] of a module that is also a generator. */
  def fixedGenerator[A: Reader](
      meta: ModuleMeta,
      params: => Params,
      below: Vector[String] = Vector.empty
  ): ListModule[A] & GeneratorModule =
    ListModule.generatorBelow(meta.name, below, params)(readObject[A](meta.name, _))

  /** The reader of a text that is one of a closed list, each value of which has its text in `wire`;
    * another text fails and is named: a later MediaWiki that writes it needs a case for it.
    */
  def closedList[A](name: String, values: Seq[A])(wire: A => String): FieldReader[A] =
    val byWire = values.map(value => wire(value) -> value).toMap
    value =>
      byWire.getOrElse(
        value.str,
        throw IllegalArgumentException(s"unknown $name ${ujson.write(value)}")
      )

  /** A text field for which MediaWiki sends `""` to mean "none" (a search hit's snippet without a
    * match): `None` for an absent, `null` or empty value; a value that is not a string fails naming
    * the field.
    */
  def optionalText(
      label: String & Singleton,
      gate: Gate,
      key: String
  ): Fields[label.type *: EmptyTuple, Option[String] *: EmptyTuple] =
    Fields.computed(label, gate) { obj =>
      obj.value.get(key) match
        case None | Some(ujson.Null) => None
        case Some(ujson.Str(text))   => Option.when(text.nonEmpty)(text)
        case Some(other)             =>
          throw IllegalArgumentException(s"key $key is not a string: ${show(other)}")
    }

  private val MaxExactDouble = 9007199254740992.0

  /** A whole number that MediaWiki sends as a JSON number or as a string of digits: an extension
    * that passes a database value on unconverted sends the string (GlobalUsage's `pageid` and `ns`,
    * CentralAuth's `editcount` of an unattached account). A JSON number is taken while it is exact
    * (up to 2 to the 53rd in size); anything else (a fraction, text, another JSON type) fails with
    * an `IllegalArgumentException` that shows the value. Pass it to a field as its reader:
    * `Fields.required[PageId]("pageid", gate)(using BindingSupport.wholeNumber.map(PageId(_)))`.
    */
  val wholeNumber: FieldReader[Long] = value =>
    val number = value match
      case ujson.Num(n) if n.isWhole && math.abs(n) <= MaxExactDouble => Some(n.toLong)
      case ujson.Str(text) if text.matches("-?[0-9]+")                => text.toLongOption
      case _                                                          => None
    number.getOrElse(throw IllegalArgumentException(s"not a whole number: ${show(value)}"))

  /** [[wholeNumber]] within the range of an `Int` (a namespace). */
  val wholeInt: FieldReader[Int] = value =>
    val number = wholeNumber.read(value)
    if number.isValidInt then number.toInt
    else
      throw IllegalArgumentException(
        s"not a whole number within the range of an Int: ${show(value)}"
      )

  /** The item of a list as an object, or an `IllegalArgumentException` naming the list. */
  def objectOf(item: ujson.Value, list: String): ujson.Obj = item match
    case obj: ujson.Obj => obj
    case other          => throw IllegalArgumentException(s"$list: not an object: ${show(other)}")

  /** An action's answer object whose keys all depend on the props asked (and, for `compare`, on the
    * sides): `compare` and `expandtemplates`, with an empty array read as an empty object; anything
    * else that is not an object fails as in [[objectOf]], naming `action`. The Wikimedia pack's
    * `AbuseLog.details` uses it too, for a field of a list's row.
    *
    * PHP has one array type for lists and maps, and `ApiResult` writes an empty array that no code
    * marked as a map as `[]`. `ApiComparePages::execute` and `ApiExpandTemplates::execute` build
    * their answer in a plain `[]` and add each key only when it applies, so `compare` with
    * `prop=rel` alone on a pair that has no previous or next revision, or `expandtemplates` with
    * `prop=ttl` alone on a text that keeps the default expiry, answers `[]`. [[objectOf]] stays
    * strict: it reads the rows of a list, which always carry keys, so `[]` there is a fault.
    */
  def answerObjectOf(value: ujson.Value, action: String): ujson.Obj = value match
    case ujson.Arr(items) if items.isEmpty => ujson.Obj()
    case other                             => objectOf(other, action)

  /** The object `key` of an action's answer (`move` of `action=move`), or an
    * `IllegalArgumentException` naming the key when it is absent or not an object.
    */
  def answerOf(response: ApiResponse, key: String): ujson.Obj =
    response.body.objOpt.flatMap(_.value.get(key)) match
      case Some(obj: ujson.Obj) => obj
      case Some(other) => throw IllegalArgumentException(s"$key: not an object: ${show(other)}")
      case None        =>
        throw IllegalArgumentException(s"the answer has no $key: ${show(response.body)}")

  /** What `read` makes of the object `key` of an action's answer ([[answerOf]]); a declared key
    * that it cannot read fails naming `key`, which is the action's name.
    */
  def readAnswer[A](response: ApiResponse, key: String)(read: ujson.Obj => A): A =
    KeyFailure.within(key)(read(answerOf(response, key)))

  /** The value of `key` in `obj`, read as an `A`; an absent or `null` key, or a value the reader
    * refuses, fails with an `IllegalArgumentException` naming `where` (the object's own key, as
    * `move`) and the key.
    */
  def requiredKey[A](obj: ujson.Obj, where: String, key: String)(using reader: FieldReader[A]): A =
    obj.value.get(key) match
      case None | Some(ujson.Null) =>
        throw IllegalArgumentException(s"$where: key $key is absent in ${show(obj)}")
      case Some(value) =>
        try reader.read(value)
        catch
          case NonFatal(e) =>
            throw IllegalArgumentException(s"$where: key $key: $e in ${show(obj)}", e)

  /** The value of `key` in `obj`, read as an `A`; `None` for an absent or `null` key. A value the
    * reader refuses fails as in [[requiredKey]], naming `where` and the key.
    */
  def optionalKey[A](obj: ujson.Obj, where: String, key: String)(using FieldReader[A]): Option[A] =
    obj.value.get(key) match
      case None | Some(ujson.Null) => None
      case Some(_)                 => Some(requiredKey[A](obj, where, key))

  /** The user of a revision, an upload, a log entry or a recent change, read from the server's
    * flags (`user`, `anon`, `temp`): `None` without a `user` (hidden from this reader, or not
    * sent); with `temp` a [[UserTarget.Temp]]; with `anon` (no account: `ApiQueryRevisionsBase`,
    * `ApiQueryImageInfo`, `ApiQueryLogEvents`, and for recent changes `VocabFields::userType`) a
    * [[UserTarget.Interwiki]] when the name holds `>` (`ExternalUserNames::isExternal`, an imported
    * author), else a [[UserTarget.Ip]]; otherwise a [[UserTarget.Name]]. A slice reads it when any
    * of the three keys is present.
    */
  def actorByFlags(
      label: String & Singleton,
      gate: Gate
  ): Fields[label.type *: EmptyTuple, Option[UserTarget.Actor] *: EmptyTuple] =
    Fields.keyed(label, gate, Vector(UserKey, AnonKey, TempKey), ActorKind)(obj =>
      userName(label, UserKey, obj).map(
        actorOf(_, anon = flagSet(obj, AnonKey), temp = flagSet(obj, TempKey))
      )
    )

  /** [[actorByFlags]] for an answer that always sends the name; a row without it fails naming the
    * field.
    */
  def requiredActorByFlags(
      label: String & Singleton,
      gate: Gate
  ): Fields[label.type *: EmptyTuple, UserTarget.Actor *: EmptyTuple] =
    Fields.keyed(label, gate, Vector(UserKey, AnonKey, TempKey), ActorKind) { obj =>
      val name = userName(label, UserKey, obj).getOrElse(
        throw new NoSuchElementException(s"field $label: key $UserKey is absent")
      )
      actorOf(name, anon = flagSet(obj, AnonKey), temp = flagSet(obj, TempKey))
    }

  /** The rule of [[actorByFlags]] for a `name` sent with the flags `anon` and `temp`
    * (`meta=userinfo` too).
    */
  def actorOf(name: String, anon: Boolean, temp: Boolean): UserTarget.Actor =
    if temp then UserTarget.Temp(UserName(name))
    else if anon then withoutAccount(name)
    else UserTarget.Name(UserName(name))

  /** The user of an answer that sends no flags but the account's id beside the name (`compare`'s
    * `fromuser` and `fromuserid`): `None` without the name; an id of 0, or none, is no account (an
    * imported author when the name holds `>`, else an IP address), any other id a
    * [[UserTarget.Name]]. A temporary account reads as a name: the answer does not tell it apart.
    */
  def actorById(
      label: String & Singleton,
      gate: Gate,
      idKey: String
  ): Fields[label.type *: EmptyTuple, Option[UserTarget.Actor] *: EmptyTuple] =
    Fields.keyed(label, gate, Vector(label, idKey), ActorKind)(obj =>
      userName(label, label, obj).map(byId(label, idKey, obj))
    )

  /** [[actorById]] for an answer that always sends the name (`usercontribs`' `user`); a row without
    * it fails naming the field.
    */
  def requiredActorById(
      label: String & Singleton,
      gate: Gate,
      idKey: String
  ): Fields[label.type *: EmptyTuple, UserTarget.Actor *: EmptyTuple] =
    Fields.keyed(label, gate, Vector(label, idKey), ActorKind)(obj =>
      byId(label, idKey, obj)(requiredName(label, obj))
    )

  /** The user of an answer that sends the name alone (AbuseFilter's log): an IP address
    * ([[UserTarget.Ip.parse]]) is a [[UserTarget.Ip]], a name holding `>` an imported author, any
    * other a [[UserTarget.Name]] (a temporary account among them). A row without it fails naming
    * the field.
    */
  def actorByAddress(
      label: String & Singleton,
      gate: Gate
  ): Fields[label.type *: EmptyTuple, UserTarget.Actor *: EmptyTuple] =
    Fields.keyed(label, gate, Vector(label), ActorKind)(obj => byText(requiredName(label, obj)))

  /** The reader of a user that an answer sends as a name alone, by the rule of [[actorByAddress]]:
    * for a `DeclaredKey` (a block's `blockedby`).
    */
  val actorText: FieldReader[UserTarget.Actor] = value => byText(value.str)

  private def byText(name: String): UserTarget.Actor =
    UserTarget.Ip
      .parse(name)
      .getOrElse(
        if name.contains(ExternalMark) then UserTarget.Interwiki(name)
        else UserTarget.Name(UserName(name))
      )

  private val ActorKind = summon[ValueKind[UserTarget.Actor]]
  private val UserKey = "user"
  private val AnonKey = "anon"
  private val TempKey = "temp"
  private val ExternalMark = '>'

  private def withoutAccount(name: String): UserTarget.Actor =
    if name.contains(ExternalMark) then UserTarget.Interwiki(name) else UserTarget.Ip(name)

  private def byId(label: String, idKey: String, obj: ujson.Obj)(name: String): UserTarget.Actor =
    val id = optionalKey[Long](obj, s"field $label", idKey)(using wholeNumber)
    if id.forall(_ == 0L) then withoutAccount(name) else UserTarget.Name(UserName(name))

  private def userName(label: String, key: String, obj: ujson.Obj): Option[String] =
    obj.value.get(key) match
      case None | Some(ujson.Null) => None
      case Some(ujson.Str(name))   => Some(name)
      case Some(other)             =>
        throw IllegalArgumentException(s"field $label: key $key: not a string: ${show(other)}")

  private def requiredName(label: String, obj: ujson.Obj): String =
    userName(label, label, obj).getOrElse(
      throw new NoSuchElementException(s"field $label: key $label is absent")
    )

  private def flagSet(obj: ujson.Obj, key: String): Boolean = flagSet(obj.value.get(key))

  /** A presence flag's value: set unless absent, `false` or `null`. */
  def flagSet(value: Option[ujson.Value]): Boolean =
    value match
      case None | Some(ujson.Null) | Some(ujson.False) => false
      case Some(_)                                     => true

  /** A field the server may omit, or send with a value that stands for none: `None` for an absent
    * or `null` key, else what `read` makes of the value (`None` for a value that means none, such
    * as an image whose address could not be built). A slice reads it only when `key` is present, as
    * `Fields.optional`'s. A failure of `read` becomes an `IllegalArgumentException` naming the
    * field and the key. The field records the kind of `A` ([[ValueKind]]), as `Fields.Define` does.
    */
  def optionalBy[A](label: String & Singleton, gate: Gate, key: String)(
      read: ujson.Value => Option[A]
  )(using kind: ValueKind[A]): Fields[label.type *: EmptyTuple, Option[A] *: EmptyTuple] =
    if Fields.Reserved(label) then
      throw IllegalArgumentException(
        s"$label is a member of every named tuple; give the field another label"
      )
    def cell(obj: ujson.Obj): Option[A] =
      obj.value.get(key) match
        case None | Some(ujson.Null) => None
        case Some(value)             =>
          try read(value)
          catch
            case NonFatal(cause) =>
              throw IllegalArgumentException(
                s"field $label: key $key: $cause",
                cause
              )
    new Fields(Vector(Fields.Spec(label, gate, cell, Vector(key), kind.name)))

  /** A text that is read as an `A` (a title, a user's name, a time) and for which MediaWiki sends
    * `""` to mean "none": `None` for an absent, `null` or empty value.
    */
  def optionalFilled[A](label: String & Singleton, gate: Gate, key: String)(using
      reader: FieldReader[A]
  )(using ValueKind[A]): Fields[label.type *: EmptyTuple, Option[A] *: EmptyTuple] =
    optionalBy[A](label, gate, key)(value =>
      Option.when(value.str.nonEmpty)(value).map(reader.read)
    )

  /** The reader of an object keyed by data, found under `key`: PHP writes one without keys as an
    * empty array ([[answerObjectOf]]), which is no entry.
    */
  def mapOf[A](key: String)(using FieldReader[A]): FieldReader[Map[String, A]] = value =>
    FieldReader.map[A].read(answerObjectOf(value, key))

  /** A presence flag of `obj`: `true` when `key` is present and neither `false` nor `null`. */
  def flagOf(obj: ujson.Obj, key: String): Boolean =
    obj.value.get(key) match
      case None | Some(ujson.Null) | Some(ujson.False) => false
      case Some(_)                                     => true

  /** The single value of the parameter `name` in `params`, if they set one. */
  def singleValue(params: Params, name: String): Option[String] =
    params.collectFirst { case (`name`, Single(value)) => value }

  /** The codes a typed write maps to its `NotAllowed` case: the action is not permitted to this
    * user or on this page.
    */
  val NotAllowedCodes: Set[String] = Set(
    "permissiondenied",
    "cantmove",
    "cantmove-anon",
    "cantmovefile",
    "immobilenamespace",
    "cantdelete",
    "cantedit",
    "protectednamespace"
  )

  /** The codes of a page or title protection, which `move` maps to its own case and the other typed
    * writes to `NotAllowed`.
    */
  val ProtectionCodes: Set[String] = Set("protectedpage", "cascadeprotected", "protectedtitle")

  /** The codes of a block of the user. */
  val BlockedCodes: Set[String] = Set("blocked", "autoblocked")

  /** A typed write's `mapError`: `api` for an `ApiError`, `rateLimited` or `readOnly` with the
    * number of attempts for retries exhausted by `ratelimited` or `readonly`; any other failure (a
    * transport failure, an `HttpError`, a `DecodeError`, a `LoginFailed`) unchanged. A mapped error
    * keeps the original as its cause.
    */
  def writeError(error: WikiError)(
      api: ApiError => ModuleError,
      rateLimited: Int => ModuleError,
      readOnly: Int => ModuleError
  ): WikiError =
    val mapped: Option[ModuleError] = error match
      case e: ApiError                                              => Some(api(e))
      case RetriesExhausted(n, ApiError("ratelimited", _, _, _, _)) => Some(rateLimited(n))
      case RetriesExhausted(n, ApiError("readonly", _, _, _, _))    => Some(readOnly(n))
      case _                                                        => None
    mapped.fold(error) { typed =>
      if Option(typed.getCause).isEmpty then typed.initCause(error): Unit
      typed
    }

  /** A value as an error message shows it. */
  private def show(value: ujson.Value): String = ApiResponse.shown(value)
