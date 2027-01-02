package fix

import scalafix.v1._
import scala.meta._

/** Flags an id, a namespace, a title or a user made from a JSON value by hand
  * (`PageId(row("pageid").num.toLong)`), which core's test `IdKeyCheck` cannot see: a key of an
  * answer is read through a field of a selection or a `DeclaredKey`, whose key and type that test
  * compares with `id-keys.tsv`. Refused are, for a type of [[Kinds]]:
  *
  *   - its constructor over a read of a JSON value or of a key (`.num`, `.str`, `requiredKey`,
  *     `wholeNumber`, …), in place, through a `map` of one or in a case that takes a number or a text
  *     out of a JSON value;
  *   - a generic read of it: `requiredKey[PageId]`, `optionalKey[PageId]`, upickle's `read[PageId]`;
  *   - a reader that upickle derives (`macroR`) in a file that imports `IdCodecs`, since its keys are
  *     the names of a class's fields;
  *   - a `DeclaredKey[…](…)` that is not the value of a `val` of an object, by itself, at a place
  *     (`.at`) or in a `Vector`: the test finds the keys that an object holds, not one made in a
  *     method.
  *
  * For whoever did something (`UserTarget.Actor`), the constructors are the forms made of a text
  * (`UserTarget.Ip(…)`; the others hold a `UserName`) and the parses (`UserTarget.parse(…)`,
  * `UserTarget.Ip.parse(…)`).
  *
  * The constructor is seen as `PageId(…)`, `id.PageId(…)`, `PageId.apply(…)` and as the function of
  * a `map` (`.map(PageId.apply)`). A reader given to a field or a key is none of these: what stands
  * in a `using` clause is left alone. The rule goes by names, so it does not see a value that was
  * read into a name or by a helper before (a `for` of several generators among them), a summoned
  * reader (`summon[Reader[PageId]]`) or a value's `transform(reader[PageId])`, and it lets a
  * method place a declared key with `.at`.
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
    "TitleText",
    "UserName"
  )

  /** The types of a generic read: [[Kinds]] and the actor, which has no constructor of its name. */
  private val ReadTypes = Kinds + "Actor"

  private val Users = "UserTarget"
  private val ActorForms = Set("Ip", "Interwiki")
  private val ActorParsers = ActorForms ++ Set(Users, "Actor")

  private val JsonReads = Set("num", "numOpt", "str", "strOpt")
  private val KeyReads = Set("requiredKey", "optionalKey", "wholeNumber", "wholeInt")
  private val GenericReads = Set("requiredKey", "optionalKey", "read")
  private val Derived = Set("macroR", "macroRW")
  private val JsonValues = Set("Num", "Str")

  private val KeyType = "DeclaredKey"
  private val Joined = Set("++", ":+", "+:")

  private val KeyMessage =
    "a DeclaredKey that IdKeyCheck cannot find: make it the value of a val of the object, by itself " +
      "or in a Vector"

  private val Message =
    "an id, namespace, title or user read by hand: declare it with DeclaredKey, so that IdKeyCheck sees it"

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

  /** The type whose constructor the tree is: one of [[Kinds]] (`PageId`, `id.PageId`,
    * `PageId.apply`), or an actor's form or parse (`UserTarget.Ip`, `UserTarget.parse`).
    */
  private def constructorOf(fun: Tree): Option[String] = fun match {
    case Term.Name(kind) if Kinds(kind) => Some(kind)
    case Term.Select(made, Term.Name("apply")) => constructorOf(made)
    case Term.Select(of, Term.Name("parse")) => nameOf(of).filter(ActorParsers)
    case Term.Select(of: Term, Term.Name(form)) if ActorForms(form) =>
      nameOf(of).filter(_ == Users)
    case Term.Select(_, Term.Name(kind)) if Kinds(kind) => Some(kind)
    case _ => None
  }

  /** Whether the tree, a key or what holds one, is the value of a `val` of an object, through
    * nothing but its own arguments, `.at` and the collections that the check reads.
    */
  private def isHeld(tree: Tree): Boolean = tree.parent match {
    case Some(call: Term.Apply) if call.fun eq tree => isHeld(call)
    case Some(at @ Term.Select(_, Term.Name("at"))) => isHeld(at)
    case Some(args: Term.ArgClause) =>
      args.parent match {
        case Some(call @ Term.Apply.After_4_6_0(Term.Name("Vector"), _)) => isHeld(call)
        case Some(joined @ Term.ApplyInfix.After_4_6_0(_, Term.Name(op), _, _)) if Joined(op) =>
          isHeld(joined)
        case _ => false
      }
    case Some(joined @ Term.ApplyInfix.After_4_6_0(_, Term.Name(op), _, _)) if Joined(op) =>
      isHeld(joined)
    case Some(value: Defn.Val) => inObject(value)
    case _ => false
  }

  private def inObject(value: Tree): Boolean = value.parent match {
    case Some(body: Template.Body) => inObject(body)
    case Some(template: Template) => template.parent.exists(_.is[Defn.Object])
    case _ => false
  }

  /** Whether `fun` of `fun(…)` or `fun[…](…)` makes a key. */
  private def makesKey(fun: Tree): Boolean = fun match {
    case Term.Name(KeyType) => true
    case Term.Select(Term.Name(KeyType), Term.Name("apply")) => true
    case Term.Select(_, Term.Name(KeyType)) => true
    case typed: Term.ApplyType => makesKey(typed.fun)
    case _ => false
  }

  override def fix(implicit doc: SyntacticDocument): Patch = {
    val withCodecs = doc.tree.collect {
      case i: Importer if i.syntax.contains("IdCodecs") => ()
    }.nonEmpty
    doc.tree.collect {
      case call @ Term.Apply.After_4_6_0(fun, args)
          if constructorOf(fun).isDefined && !isConstant(args) && !inUsing(call) &&
            (reads(args) || readAround(call, args)) =>
        flag(call)
      case call @ Term.Apply.After_4_6_0(Term.Select(receiver, Term.Name("map")), args)
          if args.values.exists(constructorOf(_).isDefined) && !inUsing(call) && reads(receiver) =>
        flag(call)
      case call: Term.Apply if makesKey(call.fun) && !isHeld(call) =>
        Patch.lint(Diagnostic("", KeyMessage, call.pos))
      case call: Term.ApplyType
          if nameOf(call.fun).exists(GenericReads) && !inUsing(call) &&
            call.argClause.collect { case Type.Name(kind) if ReadTypes(kind) => () }.nonEmpty =>
        flag(call)
      case call: Term.ApplyType if withCodecs && nameOf(call.fun).exists(Derived) => flag(call)
    }.asPatch
  }

  private def flag(tree: Tree): Patch = Patch.lint(Diagnostic("", Message, tree.pos))
}
