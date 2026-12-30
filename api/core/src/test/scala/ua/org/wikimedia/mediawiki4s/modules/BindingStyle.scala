package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.{ApiCall, PagedCall}
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, ListModule, PropModule}

import java.lang.reflect.{Method, Modifier}
import java.nio.file.{Files, Path, Paths}
import scala.jdk.CollectionConverters.*
import scala.util.matching.Regex

/** The style check of the bindings, by reflection on the binding objects, so that the core bindings
  * and each extension pack's bindings run the same one: `BindingStyleSpec` for the core ones, a
  * pack's own spec with its own objects.
  *
  * A binding object is a class `{Name}$` (as `Class.forName("pkg.Name$")` finds it); its params
  * class is `{Name}Params$` in the same package, and its entry points are the public methods that
  * return a call, a module or a pager call (not `toRecord`).
  */
object BindingStyle:

  /** A binding entry point: its key, `Object.method(ParameterType, ...)` with simple type names (a
    * variadic parameter is `Seq`), and the module's metadata when the object has a params class.
    */
  final case class EntryPoint(key: String, objectName: String, method: Method)

  private val ReturnTypes: Seq[Class[?]] =
    Seq(
      classOf[ApiCall[?]],
      classOf[ListModule[?]],
      classOf[PropModule[?, ?, ?]],
      classOf[PagedCall[?]],
      classOf[GeneratorModule]
    )

  /** Methods that return one of those but are not entry points, and may keep a default argument. */
  private val NotEntryPoints: Set[String] = Set("toRecord", "toRecordWithContent")

  def simpleName(cls: Class[?]): String = cls.getSimpleName.stripSuffix("$")

  /** The folder `relative` of the project folder `project`, whether sbt runs from the repository
    * root or from that folder; `IllegalStateException` naming it when neither has it.
    */
  def sourceDir(project: String, relative: String): Path =
    val dir = Paths.get(sys.props("user.dir"))
    Seq(dir.resolve(project).resolve(relative), dir.resolve(relative))
      .find(Files.isDirectory(_))
      .getOrElse(
        throw IllegalStateException(
          s"no folder $relative under the working directory or its $project folder"
        )
      )

  private val Export = """^export generated\.[A-Za-z]+Params$""".r

  /** The binding files of a folder: the `.scala` files directly in it that export a generated
    * class, sorted.
    */
  def bindingFiles(dir: Path): Vector[Path] =
    val stream = Files.list(dir)
    val files =
      try stream.iterator.asScala.filter(_.toString.endsWith(".scala")).toVector.sorted
      finally stream.close()
    files.filter(f => Files.readAllLines(f).asScala.exists(Export.matches))

  /** A line that states the tier and nothing else: the tier word, optionally the model in
    * parentheses, and a full stop.
    */
  val TierLine: Regex =
    """^\s*(?:/\*\*|\*) Response tier: (fixed|selected)(?: \([^)]*\))?\.(?: \*/)?$""".r

  /** The tier each file states, by the file's name without `.scala`: the tiers of its tier lines
    * joined with ` and `, so a file that states none maps to the empty string and one that states
    * two shows both.
    */
  def statedTiers(files: Seq[Path]): Map[String, String] =
    files.map { file =>
      val tiers = Files.readAllLines(file).asScala.collect { case TierLine(tier) => tier }
      file.getFileName.toString.stripSuffix(".scala") -> tiers.mkString(" and ")
    }.toMap

  /** The binding object of each file, `{pkg}.{Name}$`. */
  def bindingObjects(files: Seq[Path], pkg: String): Vector[Class[?]] =
    files.toVector.map { file =>
      Class.forName(s"$pkg.${file.getFileName.toString.stripSuffix(".scala")}$$")
    }

  private def methods(cls: Class[?]): Vector[Method] =
    cls.getDeclaredMethods.toVector
      .filter(m => Modifier.isPublic(m.getModifiers) && !m.isSynthetic && !m.isBridge)
      .filterNot(_.getName.contains("$"))
      .sortBy(m => (m.getName, m.getParameterTypes.map(simpleName).mkString(",")))

  /** The entry points of the binding objects. */
  def entryPoints(objects: Seq[Class[?]]): Vector[EntryPoint] =
    objects.toVector.flatMap { cls =>
      val name = simpleName(cls)
      methods(cls)
        .filter(m => ReturnTypes.exists(_.isAssignableFrom(m.getReturnType)))
        .filterNot(m => NotEntryPoints(m.getName))
        .map { m =>
          val types = m.getParameterTypes.map(simpleName).mkString(", ")
          EntryPoint(s"$name.${m.getName}($types)", name, m)
        }
    }

  /** The module of a binding object: the `meta` of its params class, if it has one. */
  def metaOf(cls: Class[?]): Option[ModuleMeta] =
    val base = cls.getName.stripSuffix("$")
    val pkg = base.take(base.lastIndexOf('.') + 1)
    val name = base.drop(pkg.length) + "Params$"
    // `export generated.{Name}Params` leaves the class in the sub-package `generated`
    Seq(pkg + name, pkg + "generated." + name).iterator
      .flatMap { candidate =>
        try
          val params = Class.forName(candidate, true, cls.getClassLoader)
          // A static field: reflection reads it with no receiver.
          val companion = params.getField("MODULE$").get(null) // scalafix:ok DisableSyntax.null
          params.getMethod("meta").invoke(companion) match
            case meta: ModuleMeta => Some(meta)
            case _                => None
        catch case _: ReflectiveOperationException => None
      }
      .nextOption()

  /** The methods of the binding objects that have a default argument (`name$default$n`), except
    * those of `toRecord` and the like: overloads instead.
    */
  def defaultArguments(objects: Seq[Class[?]]): Vector[String] =
    for
      cls <- objects.toVector
      method <- cls.getDeclaredMethods.toVector.map(_.getName).distinct.sorted
      if method.contains("$default$") && !NotEntryPoints(method.takeWhile(_ != '$'))
    yield s"${simpleName(cls)}.$method"
