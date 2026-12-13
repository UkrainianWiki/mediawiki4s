package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.{ApiCall, PagedCall}
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, ListModule, PropModule}

import java.lang.reflect.{Method, Modifier}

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
      classOf[PropModule[?, ?]],
      classOf[PagedCall[?]],
      classOf[GeneratorModule]
    )

  /** Methods that return one of those but are not entry points, and may keep a default argument. */
  private val NotEntryPoints: Set[String] = Set("toRecord", "toRecordWithContent")

  def simpleName(cls: Class[?]): String = cls.getSimpleName.stripSuffix("$")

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
          params.getMethod("meta").invoke(params.getField("MODULE$").get(null)) match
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
