package ua.org.wikimedia.mediawiki4s.modules

import java.lang.reflect.{Method, Modifier, Type}
import java.nio.charset.StandardCharsets
import scala.util.Try
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, Fields}

/** The response side's id check: the keys that every binding reads, through its selections' fields
  * or through keys it declares for its hand-written decoders, against `id-keys.tsv`
  * (`codegen/src/main/resources/id-keys.tsv`, on the test classpath), both ways.
  *
  * A field records the kind of value it reads where it is built (`Fields.Spec.kind`: the name of an
  * id type, of a title type or of a user type, or `Namespace`), and so does a declared key
  * (`DeclaredKey.kind`), by its whole path; the table gives the kind each key holds, per module
  * path or for every module (`*`). A binding's selections are its public zero-argument methods that
  * return a `Fields`, its declared keys those that return a `DeclaredKey` or a `Vector` of them
  * (`private[mediawiki4s]` is public in the class file); a member that holds one in another way (a
  * private one, another collection, a nested object) fails, since the check could not read it. A
  * key that a binding takes from `PageKeys`, or that a model it names reads, is no member of it:
  * [[DeclaredKeyUses]] finds those in the sources, and its text says which others a review must
  * find. A field or key whose kind differs from its key's, one that reads an id-like key (`id`, or
  * a name ending in `id` or `ids`), a title-like key (`title`, or a name ending in `title`) or a
  * user-like key (`user`, or a name ending in `user`) as no kind without a line or an entry of
  * [[LeftOut]], and a line nothing reads all fail. Core and the packs each run it on their own
  * binding objects, through [[BindingStyle]]; the `*` lines are checked by core's run. What a
  * computed field or a decoder reads without a declared key, and a key made inside a method, are
  * outside it: the scalafix rule `NoHandReadId` refuses the second and the usual forms of the
  * first. That a declared key is read at all is not checked.
  */
object IdKeyCheck:

  /** A line of id-keys.tsv. */
  final case class Line(module: String, path: String, kind: String)

  /** A selection field of a binding, or a key it declares: the binding's module path, the field's
    * label or the declaring member's name, the key it reads (a declared key's whole path) and the
    * kind it records.
    */
  final case class Keyed(module: String, label: String, key: String, kind: Option[String])

  private val AnyModule = "*"
  private val FieldCount = 3

  /** The lines of a table, comments and blank lines skipped; a line that is not three tab-separated
    * fields fails naming its number.
    */
  def read(text: String): Vector[Line] =
    text.split("\n", -1).toVector.map(_.stripSuffix("\r")).zipWithIndex.collect {
      case (line, index) if line.nonEmpty && !line.startsWith("#") && !line.isBlank =>
        line.split("\t", -1).toVector match
          case Vector(module, path, kind) => Line(module, path, kind)
          case parts                      =>
            throw IllegalArgumentException(
              s"id-keys.tsv line ${index + 1}: expected $FieldCount tab-separated fields, " +
                s"found ${parts.size}: $line"
            )
    }

  private val Resource = "/id-keys.tsv"

  /** The repository's table. */
  lazy val lines: Vector[Line] =
    val found = Option(getClass.getResourceAsStream(Resource))
    require(found.isDefined, s"$Resource is not on the test classpath")
    val stream = found.get
    try read(new String(stream.readAllBytes(), StandardCharsets.UTF_8))
    finally stream.close()

  /** The selection fields and the declared keys of the binding objects, each object's module path
    * from its params class (an object without one fails, naming it, rather than being passed over).
    */
  def fields(objects: Seq[Class[?]]): Vector[Keyed] =
    objects.toVector.flatMap { cls =>
      val meta = BindingStyle
        .metaOf(cls)
        .getOrElse(
          throw IllegalStateException(s"${cls.getName}: a binding object without a params class")
        )
      val binding = cls.getField("MODULE$").get(null) // scalafix:ok DisableSyntax.null
      keyed(meta.path, binding) ++ declared(meta.path, binding)
    }

  /** The keys that `binding` declares: every [[query.DeclaredKey]] that a public zero-argument
    * method of it gives, by itself or in a `Vector`. A key it holds so that this walk does not find
    * it (a private member, another collection, a nested object) fails, naming the member.
    */
  def declared(module: String, binding: AnyRef): Vector[Keyed] =
    val cls = binding.getClass
    val walked = cls.getMethods.toVector.filter(isWalked).sortBy(_.getName)
    val own = holders(cls).filterNot(walked.map(_.getName).toSet)
    (own.map(name => s"${cls.getName}: $name") ++ nestedHolders(cls)).headOption.foreach { where =>
      throw IllegalStateException(
        s"$module: $where holds a DeclaredKey that the check cannot read: declare it as a " +
          "private[mediawiki4s] member of the binding object, by itself or in a Vector"
      )
    }
    publicKeys(binding).map((member, key) => Keyed(module, member, key.path, key.kind))

  /** The keys that the public zero-argument methods of an object give, by themselves or in a
    * `Vector`, each with the method's name.
    */
  private[modules] def publicKeys(holder: AnyRef): Vector[(String, DeclaredKey[?])] =
    for
      method <- holder.getClass.getMethods.toVector.filter(isWalked).sortBy(_.getName)
      key <- keysOf(method.invoke(holder))
    yield method.getName -> key

  /** The members of a model's companion that are a key and are not in its `keys`, which the
    * bindings that read the model declare.
    */
  def unlisted(model: AnyRef): Vector[String] =
    val cls = model.getClass
    val listed =
      Try(cls.getMethod("keys")).toOption.fold(Vector.empty)(m => keysOf(m.invoke(model)))
    val held = cls.getDeclaredFields.toVector.flatMap { field =>
      field.setAccessible(true)
      keysOf(field.get(model))
    }
    held
      .filterNot(key => listed.exists(_.path == key.path))
      .map(key => s"${cls.getName} ${key.path}")

  private def keysOf(value: Any): Vector[DeclaredKey[?]] = value match
    case key: DeclaredKey[?] => Vector(key)
    case several: Vector[?]  => several.collect { case key: DeclaredKey[?] => key }
    case _                   => Vector.empty

  private val KeyType = classOf[DeclaredKey[?]].getName

  private def isWalked(method: Method): Boolean =
    val returned = method.getReturnType
    method.getParameterCount == 0 && !Modifier.isStatic(method.getModifiers) && !method.isBridge &&
    !method.isSynthetic && (returned == classOf[DeclaredKey[?]] || returned == classOf[Vector[?]])

  /** The names of the members of a class, whatever their access, that hold keys by their type. */
  private def holders(cls: Class[?]): Vector[String] =
    val methods = cls.getDeclaredMethods.toVector.collect {
      case m if m.getParameterCount == 0 && holdsKeys(m.getGenericReturnType) => m.getName
    }
    val fields = cls.getDeclaredFields.toVector.collect {
      case f if holdsKeys(f.getGenericType) => f.getName
    }
    (methods ++ fields).distinct

  private def holdsKeys(tpe: Type): Boolean = tpe.getTypeName.contains(KeyType)

  /** The holders of the objects nested in a class, at any depth. */
  private def nestedHolders(cls: Class[?]): Vector[String] =
    val outer = Try(Class.forName(cls.getName.stripSuffix("$"), true, cls.getClassLoader)).toOption
    val inner = (outer.toVector :+ cls).flatMap(_.getDeclaredClasses).distinct.filterNot(_ == cls)
    inner.flatMap(c => holders(c).map(name => s"${c.getName}: $name") ++ nestedHolders(c))

  /** Every field of the public zero-argument methods of `binding` that return a `Fields` (its
    * selections; one taking arguments or a private one is not walked), each once: a computed field,
    * which names no key, is left out. A field that reads several keys (a user read from its name
    * and flags or id, `BindingSupport.actorByFlags`) is given by the first when it has a kind,
    * which is that key's, and left out when it has none. Each other id-like key of it must be read
    * by a field of one key of the same module, which the table then checks: it fails naming the
    * field otherwise.
    */
  def keyed(module: String, binding: AnyRef): Vector[Keyed] =
    val specs = binding.getClass.getMethods.toVector
      .filter(m =>
        m.getParameterCount == 0 && !Modifier.isStatic(m.getModifiers) && !m.isBridge &&
          !m.isSynthetic && classOf[Fields[?, ?]].isAssignableFrom(m.getReturnType)
      )
      .sortBy(_.getName)
      .flatMap { method =>
        method.invoke(binding) match
          case fields: Fields[?, ?] => fields.specs
          case _                    => Vector.empty
      }
    severalKeys(module, specs)
    specs.flatMap { spec =>
      spec.keys match
        case Vector(key)                       => Some(Keyed(module, spec.label, key, spec.kind))
        case first +: _ if spec.kind.isDefined => Some(Keyed(module, spec.label, first, spec.kind))
        case _                                 => None
    }.distinct

  /** Fails for a field of several keys one of whose id-like keys, the first of a field with a kind
    * left out, no field of one key among `specs` reads.
    */
  def severalKeys(module: String, specs: Seq[Fields.Spec]): Unit =
    val single = specs.collect { case spec if spec.keys.size == 1 => spec.keys.head }.toSet
    specs.filter(_.keys.size > 1).foreach { spec =>
      val keys = spec.keys.mkString(", ")
      val beside = if spec.kind.isDefined then spec.keys.drop(1) else spec.keys
      beside.filter(key => idLike(key) && !single(key)).foreach { key =>
        throw IllegalStateException(
          s"$module: ${spec.label} reads several keys ($keys), and no field of one key reads $key"
        )
      }
    }

  /** The kind the table gives `key` of `module`: the module's own line, else the `*` line. */
  def kindOf(lines: Seq[Line], module: String, key: String): Option[String] =
    lines
      .find(l => l.module == module && l.path == key)
      .orElse(lines.find(l => l.module == AnyModule && l.path == key))
      .map(_.kind)

  private def idLike(key: String): Boolean =
    key.endsWith("id") || key.endsWith("ids")

  /** A key named `title` or ending in it (`fromtitle`, `redirecttitle`). */
  private def titleLike(key: String): Boolean = key.endsWith("title")

  /** A key named `user` or ending in it (`fromuser`). */
  private def userLike(key: String): Boolean = key.endsWith("user")

  /** Each field whose kind is not its key's, and each id-, title- or user-like key read as no kind
    * that no line gives a kind and `leftOut` (module, key, reason) does not hold.
    */
  def mismatches(
      fields: Seq[Keyed],
      lines: Seq[Line],
      leftOut: Seq[(String, String, String)]
  ): Vector[String] =
    val held = leftOut.map((module, key, _) => (module, key)).toSet
    fields.toVector.flatMap { f =>
      val expected = kindOf(lines, f.module, f.key)
      def shown(kind: Option[String], none: String) = kind.getOrElse(none)
      if f.kind != expected then
        Some(
          s"${f.module}: ${f.label} reads ${f.key} as ${shown(f.kind, "no id")}, " +
            s"id-keys.tsv says ${shown(expected, "nothing")}"
        )
      else if f.kind.isEmpty && idLike(f.key) && !held((f.module, f.key)) then
        Some(
          s"${f.module}: ${f.label} reads ${f.key}, which looks like an id, as a plain value; " +
            "give it a line of id-keys.tsv or an entry of IdKeyCheck.LeftOut with its reason"
        )
      else if f.kind.isEmpty && titleLike(f.key) && !held((f.module, f.key)) then
        Some(
          s"${f.module}: ${f.label} reads ${f.key}, which looks like a title, as a plain " +
            "value; give it a line of id-keys.tsv (PageTitle or another title kind) or an entry " +
            "of IdKeyCheck.LeftOut with its reason"
        )
      else if f.kind.isEmpty && userLike(f.key) && !held((f.module, f.key)) then
        Some(
          s"${f.module}: ${f.label} reads ${f.key}, which looks like a user, as a plain " +
            "value; give it a line of id-keys.tsv (UserName or Actor) or an entry of " +
            "IdKeyCheck.LeftOut with its reason"
        )
      else None
    }.distinct

  /** The lines of `modules`, and with `wildcards` the `*` lines, that no field or declared key
    * reads.
    */
  def unused(
      fields: Seq[Keyed],
      lines: Seq[Line],
      modules: Set[String],
      wildcards: Boolean
  ): Vector[String] =
    unused(fields, lines, modules, wildcards, ReadOutside)

  /** As [[unused]], leaving out the lines of `readOutside`: (module, path, where it is read). */
  def unused(
      fields: Seq[Keyed],
      lines: Seq[Line],
      modules: Set[String],
      wildcards: Boolean,
      readOutside: Seq[(String, String, String)]
  ): Vector[String] =
    val outside = readOutside.map((module, path, _) => (module, path)).toSet
    lines.toVector
      .filter(l => modules(l.module) || (wildcards && l.module == AnyModule))
      .filterNot(l => outside((l.module, l.path)))
      .filterNot { l =>
        fields.exists(f =>
          f.key == l.path && (l.module == AnyModule || f.module == l.module) &&
            kindOf(lines, f.module, f.key).contains(l.kind)
        )
      }
      .map(l => s"${l.module}\t${l.path}\t${l.kind}: no field reads it")

  /** The entries of `leftOut` of a module in `modules` that no field reads as no kind. */
  def staleLeftOut(
      fields: Seq[Keyed],
      leftOut: Seq[(String, String, String)],
      modules: Set[String]
  ): Vector[String] =
    leftOut.toVector.collect {
      case (module, key, reason)
          if modules(module) &&
            !fields.exists(f => f.module == module && f.key == key && f.kind.isEmpty) =>
        s"$module $key ($reason): no field reads it"
    }

  /** The id-, title- and user-like keys read as plain values, with the reason (the kinds the opaque
    * ids leave out, as `NameFilesSpec`'s `LeftOut` does on the request side).
    */
  val LeftOut: Vector[(String, String, String)] =
    Vector(
      ("wbgetentities", "id", "a Wikibase entity id, a string"),
      ("query+info", "displaytitle", "HTML the page shows as its title, not a title"),
      ("query+search", "sectiontitle", "a section heading, not a page's title"),
      ("parse", "displaytitle", "HTML the page shows as its title, not a title"),
      ("parse", "subtitle", "HTML of the line under the title, not a title")
    )

  /** The entries of `readOutside` that no line of `lines` has. */
  def staleReadOutside(
      lines: Seq[Line],
      readOutside: Seq[(String, String, String)]
  ): Vector[String] =
    val held = lines.map(l => (l.module, l.path)).toSet
    readOutside.toVector.collect {
      case (module, path, _) if !held((module, path)) => s"$module $path: no line of id-keys.tsv"
    }

  /** The lines of id-keys.tsv that no binding reads, for the answers of modules that have none yet
    * and for the revisions of the lists whose binding reads them by the caller's own selection
    * (`Revisions`' fields): only `apidocs`' link graph (`mwx`'s chains) reads them: (module, path,
    * why).
    */
  val ReadOutside: Vector[(String, String, String)] = Vector(
    ("query+allcategories", "category", "no binding yet: apidocs' link graph (mwx's chains)"),
    (
      "query+alldeletedrevisions",
      "revisions[].user",
      "the caller's Revisions fields: apidocs' link graph (mwx's chains)"
    ),
    ("query+allfileusages", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+allimages", "name", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+allimages", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+allimages", "user", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+alllinks", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    (
      "query+allrevisions",
      "revisions[].user",
      "the caller's Revisions fields: apidocs' link graph (mwx's chains)"
    ),
    ("query+alltransclusions", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+blocks", "by", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+blocks", "user", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+deletedrevs", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+exturlusage", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+filearchive", "name", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+filearchive", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+filearchive", "user", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+geosearch", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+imageusage", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+iwbacklinks", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+langbacklinks", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+mostviewed", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+pageswithprop", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+prefixsearch", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+protectedtitles", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+protectedtitles", "user", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+querypage", "results[].title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+random", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+watchlist", "title", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+watchlist", "user", "no binding yet: apidocs' link graph (mwx's chains)"),
    ("query+watchlistraw", "title", "no binding yet: apidocs' link graph (mwx's chains)")
  )
