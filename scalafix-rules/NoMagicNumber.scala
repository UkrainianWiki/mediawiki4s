package fix

import scalafix.v1._
import scala.meta._

/** Flags a numeric literal other than -1, 0 and 1 unless a name says what it is (CONTRIBUTING.md,
  * "Code style"): it is the whole right-hand side of a `val`, it is anywhere in the right-hand side
  * of a capitalised `val` (a named constant: `val MaxAge: Long = 400L * 24 * 60 * 60`,
  * `val Patience = 10.minutes`), or it is an argument of an enum case's parent
  * (`case Usage extends ExitCode(2)`).
  */
class NoMagicNumber extends SyntacticRule("NoMagicNumber") {
  /** -1, 0 and 1 by value, in any of the four literal types (`-1L`, `0.0`, `1f`). */
  private def allowed(lit: Tree): Boolean =
    scala.util
      .Try(BigDecimal(lit.syntax.replace("_", "").replaceAll("[lLdDfF]$", "")))
      .toOption
      .exists(v => v == BigDecimal(-1) || v == BigDecimal(0) || v == BigDecimal(1))

  private def isNamed(lit: Tree): Boolean = lit.parent.exists {
    case _: Defn.Val => true
    case Term.ApplyUnary(Term.Name("-"), _) => lit.parent.flatMap(_.parent).exists(_.isInstanceOf[Defn.Val])
    case _ => inEnumCase(lit)
  } || inNamedConstant(lit)

  /** A literal among the arguments of an enum case's parent: the case names it. */
  private def inEnumCase(tree: Tree): Boolean = tree.parent match {
    case Some(_: Defn.EnumCase) => true
    case Some(p @ (_: Term.ArgClause | _: Init)) => inEnumCase(p)
    case _ => false
  }

  /** A literal inside the right-hand side of a `val` whose one name starts with a capital letter. */
  private def inNamedConstant(tree: Tree): Boolean = tree.parent match {
    case Some(v: Defn.Val) =>
      v.pats match {
        case List(Pat.Var(Term.Name(name))) => name.headOption.exists(_.isUpper)
        case _ => false
      }
    case Some(_: Defn.Def | _: Template) => false
    case Some(p) => inNamedConstant(p)
    case None => false
  }

  override def fix(implicit doc: SyntacticDocument): Patch =
    doc.tree.collect {
      case lit @ (_: Lit.Int | _: Lit.Long | _: Lit.Double | _: Lit.Float)
          if !allowed(lit) && !isNamed(lit) =>
        Patch.lint(Diagnostic("", s"Magic number ${lit.syntax}: name it as a constant", lit.pos))
    }.asPatch
}
