package fix

import scalafix.v1._
import scala.meta._

/** Flags a numeric literal other than -1, 0 and 1 unless it is the whole right-hand side of a val (a
  * named constant) or an argument of an enum case's parent (CONTRIBUTING.md, "Code style").
  */
class NoMagicNumber extends SyntacticRule("NoMagicNumber") {
  private val Allowed = Set("0", "1", "-1", "0L", "1L")

  private def isConstantDef(lit: Tree): Boolean = lit.parent.exists {
    case _: Defn.Val => true
    case Term.ApplyUnary(Term.Name("-"), _) => lit.parent.flatMap(_.parent).exists(_.isInstanceOf[Defn.Val])
    case _ => inEnumCase(lit)
  }

  /** A literal among the arguments of an enum case's parent, `case Usage extends ExitCode(2)`: the
    * case names it.
    */
  private def inEnumCase(tree: Tree): Boolean = tree.parent match {
    case Some(_: Defn.EnumCase) => true
    case Some(p @ (_: Term.ArgClause | _: Init)) => inEnumCase(p)
    case _ => false
  }

  override def fix(implicit doc: SyntacticDocument): Patch =
    doc.tree.collect {
      case lit @ (_: Lit.Int | _: Lit.Long | _: Lit.Double | _: Lit.Float)
          if !Allowed(lit.syntax) && !isConstantDef(lit) =>
        Patch.lint(Diagnostic("", s"Magic number ${lit.syntax}: name it as a constant", lit.pos))
    }.asPatch
}
