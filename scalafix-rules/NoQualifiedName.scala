package fix

import scalafix.v1._
import scala.meta._

/** Flags a fully qualified name in code (CONTRIBUTING.md, "Code style"): a name that starts from a
  * root package (`java`, `javax`, `scala`, `ua`) outside an import, package or export clause, such as
  * `java.util.concurrent.atomic.AtomicInteger(0)` or `@scala.annotation.nowarn`. The type is
  * imported instead, under an alias when two names clash. A name written from `_root_` is left
  * alone: that is the form a clash with a local name needs (the generated enums use it). Strings and
  * comments are not code, so they are never flagged.
  */
class NoQualifiedName extends SyntacticRule("NoQualifiedName") {
  private val Roots = Set("java", "javax", "scala", "ua")

  /** Inside an import or export clause, or the name of a package clause, where a full name is the
    * point. A package clause's body is code: only its `ref` counts.
    */
  private def inClause(tree: Tree): Boolean = tree.parent match {
    case Some(_: Import | _: Importer | _: Export) => true
    case Some(p: Pkg) => p.ref eq tree
    case Some(p) => inClause(p)
    case None => false
  }

  /** The root name of a selection chain: `java` in `java.util.Locale`. */
  private def isRoot(name: Term.Name): Boolean = Roots(name.value) && (name.parent match {
    case Some(s: Term.Select) => s.qual eq name
    case Some(s: Type.Select) => s.qual eq name
    case _ => false
  })

  override def fix(implicit doc: SyntacticDocument): Patch =
    doc.tree.collect {
      case name: Term.Name if isRoot(name) && !inClause(name) =>
        Patch.lint(
          Diagnostic(
            "",
            s"a fully qualified name from `${name.value}`: import it (under an alias when names clash)",
            name.pos
          )
        )
    }.asPatch
}
