package fix

import scalafix.v1._
import scala.meta._

/** Flags an id, a namespace or a title made from a JSON value by hand
  * (`PageId(row("pageid").num.toLong)`), which core's test `IdKeyCheck` cannot see: a key of an
  * answer is read through a field of a selection or a `DeclaredKey`, whose key and type that test
  * compares with `id-keys.tsv`. Refused are, for a type of [[Kinds]]:
  *
  *   - its constructor over a read of a JSON value or of a key (`.num`, `.str`, `requiredKey`,
  *     `wholeNumber`, …), in place, through a `map` of one or in a case that takes a number or a text
  *     out of a JSON value;
  *   - a generic read of it: `requiredKey[PageId]`, `optionalKey[PageId]`, upickle's `read[PageId]`;
  *   - a reader that upickle derives (`macroR`) in a file that imports `IdCodecs`, since its keys are
  *     the names of a class's fields.
  *
  * A reader given to a field or a key is none of these: what stands in a `using` clause is left
  * alone. The rule goes by names, so a value that was read into a name or by a helper before is not
  * seen.
  */
class NoHandReadId extends SyntacticRule("NoHandReadId") {

  /** The names of core's `query.ValueKind.Names`. */
  private val Kinds = Set(
    "PageId",
    "RevisionId",
    "UserId",
    "GlobalUserId",
    "LogId",
    "RecentChangeId",
    "BlockId",
    "AbuseLogId",
    "AbuseFilterId",
    "FileArchiveId",
    "Namespace",
    "PageTitle",
    "FileTitle",
    "CategoryTitle",
    "FileName",
    "CategoryName",
    "TitleText"
  )

  private val JsonReads = Set("num", "numOpt", "str", "strOpt")
  private val KeyReads = Set("requiredKey", "optionalKey", "wholeNumber", "wholeInt")
  private val GenericReads = Set("requiredKey", "optionalKey", "read")
  private val Derived = Set("macroR", "macroRW")
  private val JsonValues = Set("Num", "Str")

  private val Message =
    "an id, namespace or title read by hand: declare it with DeclaredKey, so that IdKeyCheck sees it"

  /** Whether the tree reads a JSON value or a key of one. */
  private def reads(tree: Tree): Boolean = tree.collect {
    case Term.Select(_, Term.Name(name)) if JsonReads(name) => ()
    case Term.Name(name) if KeyReads(name) => ()
  }.nonEmpty

  private def names(tree: Tree): Set[String] =
    tree.collect { case name: Term.Name => name.value }.toSet

  /** The names that a pattern binds inside `ujson.Num(…)` or `ujson.Str(…)`. */
  private def fromJson(pattern: Tree): Set[String] = pattern.collect {
    case p: Pat.Extract if isJsonValue(p.fun) =>
      p.collect { case v: Pat.Var => v.name.value }
  }.flatten.toSet

  private def isJsonValue(fun: Term): Boolean = fun match {
    case Term.Name(name) => JsonValues(name)
    case Term.Select(_, Term.Name(name)) => JsonValues(name)
    case _ => false
  }

  /** Whether `made`, the arguments of a constructor, take what something around `tree` read: the
    * receiver or the body of a `map`, or a case's pattern.
    */
  private def readAround(tree: Tree, made: Tree): Boolean = tree.parent match {
    case Some(c: Case) if fromJson(c.pat).exists(names(made)) => true
    case Some(call @ Term.Apply.After_4_6_0(Term.Select(receiver, Term.Name("map")), args))
        if !(receiver eq tree) && (reads(receiver) || reads(args)) =>
      true
    case Some(_: Defn | _: Template) | None => false
    case Some(parent) => readAround(parent, made)
  }

  private def inUsing(tree: Tree): Boolean = tree.parent match {
    case Some(args: Term.ArgClause) if args.mod.exists(_.is[Mod.Using]) => true
    case Some(parent) => inUsing(parent)
    case None => false
  }

  private def isConstant(args: Term.ArgClause): Boolean = args.values.forall(_.is[Lit])

  private def nameOf(fun: Term): Option[String] = fun match {
    case Term.Name(name) => Some(name)
    case Term.Select(_, Term.Name(name)) => Some(name)
    case _ => None
  }

  override def fix(implicit doc: SyntacticDocument): Patch = {
    val withCodecs = doc.tree.collect {
      case i: Importer if i.syntax.contains("IdCodecs") => ()
    }.nonEmpty
    doc.tree.collect {
      case call @ Term.Apply.After_4_6_0(Term.Name(kind), args)
          if Kinds(kind) && !isConstant(args) && !inUsing(call) &&
            (reads(args) || readAround(call, args)) =>
        flag(call)
      case call: Term.ApplyType
          if nameOf(call.fun).exists(GenericReads) && !inUsing(call) &&
            call.argClause.collect { case Type.Name(kind) if Kinds(kind) => () }.nonEmpty =>
        flag(call)
      case call: Term.ApplyType if withCodecs && nameOf(call.fun).exists(Derived) => flag(call)
    }.asPatch
  }

  private def flag(tree: Tree): Patch = Patch.lint(Diagnostic("", Message, tree.pos))
}
