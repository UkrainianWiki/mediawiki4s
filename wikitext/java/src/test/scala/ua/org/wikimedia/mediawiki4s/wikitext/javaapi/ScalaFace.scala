package ua.org.wikimedia.mediawiki4s.wikitext.javaapi

import scala.quoted.*

/** What a Scala type offers, as the compiler sees it: a class file does not tell a member that is
  * `private[wikitext]` from a public one.
  */
object ScalaFace:

  /** A method or a field with its number of parameters, as `set/2`. */
  final case class Member(name: String, isPublic: Boolean)

  /** What is written in the class or object `A` and in the classes and traits of ours that it
    * extends, but not what the compiler adds to them.
    */
  inline def members[A]: List[Member] = ${ membersOf[A] }

  /** The names of the cases of the enumeration `A`. */
  inline def cases[A]: List[String] = ${ casesOf[A] }

  private def membersOf[A: Type](using Quotes): Expr[List[Member]] =
    import quotes.reflect.*
    val ours = TypeRepr.of[A].baseClasses.filter(_.fullName.startsWith("ua.org.wikimedia."))
    val written = ours
      .flatMap(it => it.declaredMethods ++ it.declaredFields)
      .filterNot: member =>
        Vector(Flags.Synthetic, Flags.Artifact, Flags.Private).exists(member.flags.is) ||
          member.isClassConstructor || member.name.contains("$") || member.flags.is(Flags.Module)
    Expr.ofList(written.distinct.map: member =>
      val parameters = member.paramSymss.filterNot(_.exists(_.isType)).map(_.size).sum
      val isPublic = member.privateWithin.isEmpty && !member.flags.is(Flags.Protected)
      '{ Member(${ Expr(s"${member.name}/$parameters") }, ${ Expr(isPublic) }) })

  private def casesOf[A: Type](using Quotes): Expr[List[String]] =
    import quotes.reflect.*
    Expr(TypeRepr.of[A].typeSymbol.children.map(_.name))
