package fix

import scalafix.v1._
import scala.meta._

/** Flags a flatMap whose lambda ends in another flatMap, `x.flatMap(a => y.flatMap(b => ...))` or
  * sttp's `m.flatMap(x)(a => m.flatMap(y)(b => ...))`: three steps or more, which read better as a
  * for-comprehension (CONTRIBUTING.md, "Code style"). A flatMap ending in a map is two steps and
  * not flagged. Type arguments and case lambdas do not hide a call (`xs.flatMap[Int](...)`,
  * `xs.flatMap { case x => ... }`).
  */
class NestedFlatMap extends SyntacticRule("NestedFlatMap") {
  private val Binds = Set("flatMap")

  /** The bodies of a lambda argument: one for `x => ...`, one per case for `{ case x => ... }`. */
  private def lambdaBodies(arg: Tree): List[Term] = arg match {
    case Term.Function.After_4_6_0(_, body) => List(body)
    case Term.Block(List(f: Term.Function)) => List(f.body)
    case pf: Term.PartialFunction => pf.cases.map(_.body)
    case Term.Block(List(pf: Term.PartialFunction)) => pf.cases.map(_.body)
    case _ => Nil
  }

  private def resultExpr(t: Term): Term = t match {
    case Term.Block(stats) if stats.nonEmpty =>
      stats.last match { case e: Term => resultExpr(e); case _ => t }
    case _ => t
  }

  /** The callee without its type arguments: `xs.flatMap[Int]` is `xs.flatMap`. */
  private def untyped(t: Term): Term = t match {
    case applied: Term.ApplyType => untyped(applied.fun)
    case _ => t
  }

  private def isBindName(t: Term): Boolean = untyped(t) match {
    case Term.Select(_, Term.Name(n)) => Binds(n)
    case _ => false
  }

  private def isBindCall(t: Term): Boolean = t match {
    case Term.Apply.After_4_6_0(fun, _) if isBindName(fun) => true
    case Term.Apply.After_4_6_0(inner: Term.Apply, _) => isBindCall(inner)
    case _ => false
  }

  override def fix(implicit doc: SyntacticDocument): Patch =
    doc.tree.collect {
      case outer @ Term.Apply.After_4_6_0(fun, argClause) if isFlatMap(fun) =>
        argClause.values.flatMap(lambdaBodies).collectFirst {
          case body if isBindCall(resultExpr(body)) =>
            Patch.lint(Diagnostic("", "Nested flatMap: write a for-comprehension", outer.pos))
        }.getOrElse(Patch.empty)
    }.asPatch

  private def isFlatMap(fun: Term): Boolean = isBindName(fun) || (fun match {
    case Term.Apply.After_4_6_0(inner, _) => isBindName(inner)
    case _ => false
  })
}
