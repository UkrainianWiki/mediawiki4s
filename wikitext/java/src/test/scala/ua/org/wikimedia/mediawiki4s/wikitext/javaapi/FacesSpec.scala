package ua.org.wikimedia.mediawiki4s.wikitext.javaapi

import java.lang.reflect.{
  AnnotatedArrayType,
  AnnotatedParameterizedType,
  AnnotatedType,
  AnnotatedWildcardType,
  Executable,
  Member as JavaMember,
  Modifier
}
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.jspecify.annotations.Nullable
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext as own
import ua.org.wikimedia.mediawiki4s.wikitext.{CategoryLink, Document, TemplateCall}

/** The face for Java has what the Scala one has, but for what `left-out.txt` lists with a reason,
  * and shows no type of Scala.
  */
class FacesSpec extends AnyFlatSpec with Matchers:

  /** A Scala class, what it offers, and the class that stands for it. */
  private final case class Pair(name: String, members: List[ScalaFace.Member], java: Class[?])

  private val pairs = Vector(
    Pair("Document", ScalaFace.members[Document], classOf[Page]),
    Pair("TemplateCall", ScalaFace.members[TemplateCall], classOf[Template]),
    Pair("Edit", ScalaFace.members[own.Edit], classOf[Edit]),
    Pair(
      "EditRefusedException",
      ScalaFace.members[own.EditRefusedException],
      classOf[EditRefusedException]
    ),
    Pair("CategoryLink", ScalaFace.members[CategoryLink], classOf[Category]),
    Pair("Span", ScalaFace.members[own.Span], classOf[Span]),
    Pair("Part", ScalaFace.members[own.Part], classOf[Node.Part]),
    Pair("Argument", ScalaFace.members[own.Argument], classOf[Node.Argument]),
    // The wiki has the syntax, which is the last parameter in Scala.
    Pair("Wikitext", ScalaFace.members[own.Wikitext.type].map(withoutLast), classOf[Wiki]),
    Pair("Node", ScalaFace.members[own.Node], classOf[Node]),
    Pair("Node.Text", ScalaFace.members[own.Node.Text], classOf[Node.Text]),
    Pair("Node.Comment", ScalaFace.members[own.Node.Comment], classOf[Node.Comment]),
    Pair("Node.Ignored", ScalaFace.members[own.Node.Ignored], classOf[Node.Ignored]),
    Pair("Node.Template", ScalaFace.members[own.Node.Template], classOf[Node.Call]),
    Pair("Node.Parameter", ScalaFace.members[own.Node.Parameter], classOf[Node.Parameter]),
    Pair("Node.Extension", ScalaFace.members[own.Node.Extension], classOf[Node.Extension]),
    Pair("Node.Heading", ScalaFace.members[own.Node.Heading], classOf[Node.Heading]),
    Pair("Node.Link", ScalaFace.members[own.Node.Link], classOf[Node.Link]),
    Pair("Table", ScalaFace.members[own.Table], classOf[Table]),
    Pair("TableRow", ScalaFace.members[own.TableRow], classOf[TableRow]),
    Pair("TableCell", ScalaFace.members[own.TableCell], classOf[TableCell]),
    Pair("TableGrid", ScalaFace.members[own.TableGrid], classOf[TableGrid]),
    Pair("GridPlace", ScalaFace.members[own.GridPlace], classOf[TableGrid.Place]),
    Pair("TableRecord", ScalaFace.members[own.TableRecord], classOf[TableRecord]),
    Pair("WikiList", ScalaFace.members[own.WikiList], classOf[WikiList]),
    Pair("ListItem", ScalaFace.members[own.ListItem], classOf[ListItem]),
    Pair("WebLink", ScalaFace.members[own.WebLink], classOf[WebLink]),
    Pair("HtmlTag", ScalaFace.members[own.HtmlTag], classOf[HtmlTag]),
    Pair("Emphasis", ScalaFace.members[own.Emphasis], classOf[Emphasis])
  )

  private def withoutLast(member: ScalaFace.Member): ScalaFace.Member =
    member.parameters.lastOption shouldBe Some("WikiSyntax")
    member.copy(parameters = member.parameters.dropRight(1))

  /** What Java lacks on purpose, `Document.tables()`, with the reason. */
  private lazy val leftOut: Map[String, String] =
    Using
      .resource(getClass.getResourceAsStream("left-out.txt"))(in =>
        String(in.readAllBytes(), UTF_8)
      )
      .linesIterator
      .map(_.split("\t", 2))
      .collect { case Array(member, reason) => member -> reason }
      .toMap

  /** The types of Java that stand for one of Scala of another name. */
  private val Same = Map("Collection" -> "Iterable", "int" -> "Int")

  private def signature(method: Executable): String =
    method.getParameterTypes
      .map(it => Same.getOrElse(it.getSimpleName, it.getSimpleName))
      .mkString(s"${method.getName}(", ",", ")")

  private def methods(face: Class[?]): Set[String] = face.getMethods.map(signature).toSet

  "each public member of the Scala classes" should "be in Java too, or be left out for a reason" in {
    val missing =
      for
        pair <- pairs
        member <- pair.members
        if member.isPublic && !methods(pair.java)(member.signature)
      yield s"${pair.name}.${member.signature}"
    withClue("neither in Java nor in left-out.txt: "):
      missing.filterNot(leftOut.contains) shouldBe empty
    withClue("in left-out.txt without need: "):
      leftOut.keySet.diff(missing.toSet) shouldBe empty
    leftOut.values.filter(_.isBlank) shouldBe empty
  }

  "the kinds of nodes" should "be the same" in {
    val ours = classOf[Node].getPermittedSubclasses.map(_.getSimpleName).toSet
    ours shouldBe ScalaFace
      .cases[own.Node]
      .map(name => if name == "Template" then "Call" else name)
      .toSet
  }

  "Swallowed" should "have the same values" in {
    Swallowed.values.map(value => value -> value.own.toString.toUpperCase).toVector shouldBe
      ScalaFace.cases[own.Swallowed].map(_.toUpperCase).map(name => Swallowed.valueOf(name) -> name)
  }

  "the reasons of a refusal" should "be the same" in {
    own.EditRefusal.values.map(reason => EditRefusal.of(reason).name).toVector shouldBe
      ScalaFace.cases[own.EditRefusal].map(FacesSpec.constant)
    EditRefusal.values.map(_.name).toVector shouldBe
      ScalaFace.cases[own.EditRefusal].map(FacesSpec.constant)
  }

  "the kinds of lists and the lacks of a grid" should "be the same" in {
    own.ListKind.values.map(ListKind.of(_).name).toVector shouldBe
      ScalaFace.cases[own.ListKind].map(FacesSpec.constant)
    own.TableGrid.Lack.values.map(TableGrid.Lack.of(_).name).toVector shouldBe
      ScalaFace.cases[own.TableGrid.Lack].map(FacesSpec.constant)
    ListKind.values.length shouldBe own.ListKind.values.length
    TableGrid.Lack.values.length shouldBe own.TableGrid.Lack.values.length
  }

  private def isShown(member: JavaMember): Boolean =
    !member.isSynthetic &&
      (Modifier.isPublic(member.getModifiers) || Modifier.isProtected(member.getModifiers))

  /** The classes that a program may name. */
  private lazy val shown: Vector[Class[?]] =
    val root = Path.of(classOf[Wiki].getProtectionDomain.getCodeSource.getLocation.toURI)
    Using
      .resource(Files.walk(root))(_.iterator.asScala.map(root.relativize(_).toString).toVector)
      .filter(file => file.endsWith(".class") && !file.contains("-info"))
      .map(file => Class.forName(file.stripSuffix(".class").replace('/', '.')))
      .filter(it => Modifier.isPublic(it.getModifiers) || Modifier.isProtected(it.getModifiers))

  private def signatures(face: Class[?]): Vector[String] =
    val executables = face.getMethods.toVector ++ face.getDeclaredMethods ++
      face.getDeclaredConstructors
    (face.getGenericSuperclass +: face.getGenericInterfaces.toVector).map(String.valueOf) ++
      executables.filter(isShown).map(_.toGenericString) ++
      face.getDeclaredFields.filter(isShown).map(_.toGenericString)

  private val Foreign =
    """\bscala\.|\bua\.org\.wikimedia\.mediawiki4s\.(?!wikitext\.javaapi\.)""".r.unanchored

  "every public signature" should "have no type of Scala and none of the other modules" in {
    shown should contain allOf (classOf[Wiki], classOf[Wiki.Builder], classOf[Node.Link])
    val foreign = shown.flatMap(signatures).filter(Foreign.findFirstIn(_).isDefined)
    foreign.distinct shouldBe empty
  }

  /** Where a program sees the class `it`, itself or as a part of another. */
  private def isPublic(it: Class[?]): Boolean =
    Modifier.isPublic(it.getModifiers) && Option(it.getEnclosingClass).forall(isPublic)

  "a class that a program may name" should "extend only such ones" in {
    val hidden =
      for
        face <- shown
        above <- Option(face.getSuperclass).toVector ++ face.getInterfaces
        if !isPublic(above)
      yield s"${face.getName} extends ${above.getName}"
    hidden shouldBe empty
  }

  /** Whether `null` may stand somewhere in `it`, as its annotations tell. */
  private def mayBeNull(it: AnnotatedType): Boolean =
    val within = it match
      case it: AnnotatedParameterizedType => it.getAnnotatedActualTypeArguments.toVector
      case it: AnnotatedArrayType         => Vector(it.getAnnotatedGenericComponentType)
      case it: AnnotatedWildcardType      =>
        it.getAnnotatedLowerBounds.toVector ++ it.getAnnotatedUpperBounds
      case _ => Vector.empty
    it.isAnnotationPresent(classOf[Nullable]) || within.exists(mayBeNull)

  "a program" should "never be given null" in {
    // The annotation is seen: only `equals` takes null.
    val equals = classOf[Template].getMethod("equals", classOf[Object])
    mayBeNull(equals.getAnnotatedParameterTypes.head) shouldBe true
    val answers =
      for
        face <- shown
        method <- face.getMethods.toVector ++ face.getDeclaredMethods
        if isShown(method) && mayBeNull(method.getAnnotatedReturnType)
      yield s"$method"
    val taken =
      for
        face <- shown
        method <- face.getMethods.toVector ++ face.getDeclaredConstructors
        if isShown(method) && method.getAnnotatedParameterTypes.exists(mayBeNull)
      yield method.getName
    answers.distinct shouldBe empty
    taken.distinct shouldBe Vector("equals")
    shown
      .flatMap(_.getDeclaredFields)
      .filter(isShown)
      .map(_.getAnnotatedType)
      .filter(mayBeNull) shouldBe
      empty
  }

  "every public signature" should "be marked as never null, for Kotlin" in {
    val name = "/ua/org/wikimedia/mediawiki4s/wikitext/javaapi/package-info.class"
    val bytes = Using.resource(classOf[Wiki].getResourceAsStream(name))(_.readAllBytes())
    String(bytes, ISO_8859_1) should include("Lorg/jspecify/annotations/NullMarked;")
  }

private object FacesSpec:

  /** The name of a Scala case as Java writes a constant: `NotATemplate` is `NOT_A_TEMPLATE`. */
  def constant(name: String): String = name.replaceAll("(?<!^)(?=[A-Z])", "_").toUpperCase
