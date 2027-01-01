package ua.org.wikimedia.mediawiki4s.modules

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.matching.Regex

/** What reflection on the binding objects does not tell [[IdKeyCheck]]: that an object of the
  * sources reads a key, or a model, of another object without declaring its keys, and that an
  * object holds keys which no check reads. It goes by the names in the sources, comments and texts
  * left out:
  *
  *   - an object that names another's key (`PageKeys.TitleKey`, or `TitleKey` imported from it)
  *     declares a key of its path, by itself or at a place (`links[].title`);
  *   - an object or a class that names a model with `keys` declares each of them so;
  *   - what names `DeclaredKey` or another's key is a binding, a model with `keys` or one of the
  *     objects the caller checks.
  *
  * A key declared at one place counts for every place of the same path, so a model read at a second
  * place is a review's. So is a key that a method places with `.at`, and a model or a key that is
  * read through a method of another object without being named.
  */
object DeclaredKeyUses:

  /** A top-level name of a source, with the code of its class and its companion and the imports of
    * the file.
    */
  final case class Part(pkg: String, name: String, imports: String, code: String):
    def fullName: String = s"$pkg.$name"

  /** An object that holds keys: the paths by the name of the member, those it declares, and whether
    * it is a model, whose readers declare them in turn.
    */
  final case class Holder(keys: Map[String, String], declared: Set[String], isModel: Boolean)

  /** The problems of the sources below `dirs`, the generated ones left out: `checked` are the
    * objects whose keys [[IdKeyCheck.declared]] reads.
    */
  def problems(dirs: Seq[Path], checked: Seq[Class[?]]): Vector[String] =
    val own = dirs.toVector.flatMap(sources).flatMap(file => parts(Files.readString(file)))
    val core = sources(coreDir).flatMap(file => parts(Files.readString(file)))
    val instances = (own ++ core).distinctBy(_.fullName).flatMap(p => instanceOf(p).map(p -> _))
    val holders = instances.map((part, held) => part.fullName -> holderOf(held, inModel(part)))
    val unlisted = instances.collect {
      case (part, held) if inModel(part) && own.contains(part) => IdKeyCheck.unlisted(held)
    }
    problems(own, holders.toMap, checked.map(_.getName.stripSuffix("$")).toSet) ++
      unlisted.flatten.map(key => s"$key is not in the keys of its model")

  /** [[problems]] of sources that are read already. */
  def problems(
      own: Seq[Part],
      holders: Map[String, Holder],
      checked: Set[String]
  ): Vector[String] =
    own.toVector.flatMap { part =>
      val declared = holders.get(part.fullName).fold(Set.empty[String])(_.declared)
      val others = (holders - part.fullName).toVector.sortBy((name, _) => name)
      val foreign =
        for
          (name, holder) <- others
          (member, path) <- holder.keys.toVector.sorted
          if names(part, simple(name), member)
        yield path -> s"reads $member of ${simple(name)}"
      val models =
        for
          (name, holder) <- others
          if holder.isModel && word(simple(name)).findFirstIn(part.code).isDefined
          path <- holder.declared.toVector.sorted
        yield path -> s"reads the model ${simple(name)}"
      val undeclared = (foreign ++ models).collect {
        case (path, what) if !declared.exists(d => d == path || d.endsWith(s".$path")) =>
          s"${part.fullName} $what and does not declare $path"
      }
      val holds = foreign.nonEmpty || word(KeyType).findFirstIn(part.code).isDefined
      val isRead = Exempt(part.fullName) || checked(part.fullName) || holders
        .get(part.fullName)
        .exists(_.isModel)
      undeclared ++ Option.when(holds && !isRead)(
        s"${part.fullName} holds a DeclaredKey, and no check reads it: it is neither a binding nor " +
          "a model with keys"
      )
    }

  private val KeyType = "DeclaredKey"
  private val KeyObject = "ua.org.wikimedia.mediawiki4s.query.DeclaredKey"
  private val SharedKeys = "ua.org.wikimedia.mediawiki4s.model.PageKeys"

  /** The type itself, and the keys that are shared: who reads one declares it. */
  private val Exempt = Set(KeyObject, SharedKeys)

  private def coreDir: Path =
    BindingStyle.sourceDir("api/core", "src/main/scala/ua/org/wikimedia/mediawiki4s")

  private def sources(dir: Path): Vector[Path] =
    Using.resource(Files.walk(dir))(
      _.iterator.asScala
        .filter(file => file.toString.endsWith(".scala"))
        .filterNot(file => file.iterator.asScala.exists(_.toString == "generated"))
        .toVector
        .sorted
    )

  private def simple(fullName: String): String = fullName.drop(fullName.lastIndexOf('.') + 1)

  private def word(name: String): Regex = s"(?<![\\w$$])${Regex.quote(name)}(?![\\w$$])".r

  /** Whether the code names `member` of the object `owner`: qualified, imported, or imported under
    * another name.
    */
  private def names(part: Part, owner: String, member: String): Boolean =
    val of = s"${word(owner).regex}\\."
    val key = word(member).regex
    val selected = s"import [^\\n{]*?$of(?:\\{[^}]*?)?$key(?: as (\\w+))?".r
    val all = s"import [^\\n{]*?$of(?:\\{[^}]*?)?\\*".r
    val text = part.imports + part.code
    val imported = selected.findAllMatchIn(text).map(m => Option(m.group(1)).getOrElse(member)) ++
      all.findFirstIn(text).map(_ => member)
    s"$of$key".r.findFirstIn(part.code).isDefined ||
    imported.exists(word(_).findFirstIn(part.code).isDefined)

  private val Skipped =
    "(?s)\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\\n])*\"|/\\*.*?\\*/|//[^\n]*".r
  private val Package = """(?m)^package (\S+)""".r
  private val TopLevel = """(?m)^(?=[^\s})])""".r
  private val Named =
    """(?s)^(?:@\S+ )*(?:(?:private|protected)(?:\[\w+\])? |final |sealed |abstract |case |implicit |open )*(?:object|class|trait|enum) (\w+).*""".r

  /** The top-level names of a source. A file that holds one outside them (a top-level `val`) has it
    * under the name of the file's package, which is no object that a check could read.
    */
  def parts(source: String): Vector[Part] =
    val code = Skipped.replaceAllIn(source, _ => " ")
    val pkg = Package.findAllMatchIn(code).map(_.group(1)).mkString(".")
    val (imports, rest) =
      TopLevel.split(code).toVector.partition(_.startsWith("import "))
    rest
      .filterNot(text => text.startsWith("package ") || text.isBlank)
      .map {
        case text @ Named(name) => name -> text
        case text               => "package" -> text
      }
      .groupMap((name, _) => name)((_, text) => text)
      .toVector
      .sortBy((name, _) => name)
      .map((name, texts) => Part(pkg, name, imports.mkString, texts.mkString("\n")))

  private def inModel(part: Part): Boolean =
    part.pkg.split('.').contains("model") && part.fullName != SharedKeys

  /** The object of a part that names `DeclaredKey`. */
  private def instanceOf(part: Part): Option[AnyRef] =
    if word(KeyType).findFirstIn(part.code).isEmpty || part.fullName == KeyObject then None
    else
      try
        val cls = Class.forName(s"${part.fullName}$$")
        Some(cls.getField("MODULE$").get(null)) // scalafix:ok DisableSyntax.null
      catch case _: ClassNotFoundException => None

  /** The keys of an object: those it holds as members, and all it declares; a model is one whose
    * `keys` say so.
    */
  def holderOf(holder: AnyRef, inModel: Boolean): Holder =
    val found = IdKeyCheck.publicKeys(holder)
    val (listed, members) = found.partition((member, _) => member == "keys")
    val declared = if inModel then listed else found
    Holder(
      members.map((member, key) => member -> key.path).toMap,
      declared.map((_, key) => key.path).toSet,
      isModel = inModel && listed.nonEmpty
    )
