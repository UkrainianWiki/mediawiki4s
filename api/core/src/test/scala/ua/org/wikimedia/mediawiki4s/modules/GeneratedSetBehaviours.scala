package ua.org.wikimedia.mediawiki4s.modules

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.util.regex.Pattern

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue, Pipeline}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{ModuleInfo, ParameterInfo, ParameterType}
import ua.org.wikimedia.mediawiki4s.testkit.ParamInfoOracle
import ua.org.wikimedia.mediawiki4s.title.{CategoryForm, FileForm, PageForm}

import scala.jdk.CollectionConverters.*

/** The round trip of a generated snapshot set: every generated class of the set, checked against
  * the snapshot it was generated from (`/{set}/manifest.json` and `/{set}/modules/{path}.json` on
  * the test classpath). A set's spec extends this class and adds the cases that name its own
  * modules.
  *
  * The generated package is the registry's own: the companions of the generated classes are read
  * from the class files beside the registry object.
  *
  * @param set
  *   the set's name, the directory of its snapshot under `snapshots/`
  * @param registry
  *   the set's generated registry
  * @param examples
  *   the set's generated examples
  * @param writeActions
  *   every action of the set whose request is a write, with the token type its `toRequest` carries;
  *   kept by hand in the set's spec, so that a snapshot refresh that changes either fails here
  */
abstract class GeneratedSetBehaviours(
    set: String,
    registry: ModuleSet,
    examples: Vector[ParamsExample],
    writeActions: Map[String, Option[String]]
) extends AnyFlatSpec
    with Matchers:

  import GeneratedSetBehaviours.{
    parametersOf,
    options,
    titleForm,
    FileTitleForm,
    CategoryTitleForm,
    FormClasses
  }

  private val snapshot = SetSnapshot(set)
  private val generatedPaths = snapshot.generatedPaths

  /** The registry object's name, such as `ModuleRegistry`. */
  private val registryName = registry.getClass.getSimpleName.stripSuffix("$")

  /** The wire name of a parameter; a template variable takes the value `main`. */
  private def wireName(i: ModuleInfo, p: ParameterInfo): String =
    i.prefix + p.name.replaceAll("\\{[^}]*\\}", "main")

  private def uploads(i: ModuleInfo): List[ParameterInfo] =
    parametersOf(i).filter(_.`type` == ParameterType.Named("upload"))

  /** An enumeration with no option outside `internalvalues` is never sent. */
  private def silent(p: ParameterInfo): Boolean = p.`type` match
    case ParameterType.OneOf(options) => options.forall(p.internalvalues.contains)
    case _                            => false

  private def expected(path: String, p: ParameterInfo): ParamValue =
    val one = p.`type` match
      case ParameterType.Named("boolean")                           => None
      case _ if titleForm(path, p.name).contains(FileTitleForm)     => Some("File:x")
      case _ if titleForm(path, p.name).contains(CategoryTitleForm) => Some("Category:x")
      case ParameterType.Named("integer" | "limit")                 => Some("7")
      case ParameterType.Named("namespace")                         => Some("0")
      case ParameterType.Named("timestamp")                         => Some("2026-01-02T03:04:05Z")
      case _                                                        => Some("x")
    one match
      case None    => Flag
      case Some(v) => if p.multi then Multi(Seq(v)) else Single(v)

  private val sessionActions = Pipeline.SessionActions

  /** The token type the metadata keeps: that of the parameter named `token`, else the first by
    * index that has one.
    */
  private def tokenType(i: ModuleInfo): Option[String] =
    i.parameters
      .find(p => p.name == "token" && p.tokentype.isDefined)
      .orElse(i.parameters.sortBy(_.index).find(_.tokentype.isDefined))
      .flatMap(_.tokentype)

  registryName should "list exactly the snapshot's generated modules" in {
    registry.modules.map(_.path) shouldBe generatedPaths.sorted
    examples.map(_.path) shouldBe generatedPaths.sorted
  }

  it should "agree with the snapshot on every flag" in {
    generatedPaths.foreach { path =>
      val m = registry.get(path).get
      val i = snapshot.info(path)
      withClue(path) {
        (
          m.name,
          m.prefix,
          m.generator,
          m.mustBePosted,
          m.readRights,
          m.writeRights,
          m.deprecated
        ) shouldBe
          (i.name, i.prefix, i.generator, i.mustbeposted, i.readrights, i.writerights, i.deprecated)
        m.tokenType shouldBe tokenType(i)
        m.parameters.map(_.wireName) shouldBe parametersOf(i).map(p => i.prefix + p.name)
        m.sensitiveNames shouldBe i.parameters.filter(_.sensitive).map(p => i.prefix + p.name).toSet
      }
    }
  }

  it should "keep the type name, values and openness of every parameter" in {
    generatedPaths.foreach { path =>
      val m = registry.get(path).get
      val i = snapshot.info(path)
      parametersOf(i).foreach { p =>
        val meta = m.parameters.find(_.wireName == i.prefix + p.name).get
        withClue(s"$path ${meta.wireName}") {
          meta.typeName shouldBe (p.`type` match
            case ParameterType.OneOf(_) => "enum"
            case ParameterType.Named(n) => n)
          meta.values shouldBe options(p).toVector
        }
      }
    }
    GeneratedSetBehaviours.openMismatches(registry.modules, snapshot.info) shouldBe empty
  }

  it should "derive write and token of an action's request from the snapshot, never for a session action" in {
    val actions = generatedPaths.filter(p => registry.get(p).get.group == ModuleGroup.Action)
    // A set may have no action (the Wikisource set), but none that the snapshot has is passed over.
    actions shouldBe generatedPaths.filter(snapshot.info(_).group.contains("action"))
    actions.foreach { path =>
      val m = registry.get(path).get
      val i = snapshot.info(path)
      val session = sessionActions(m.name)
      val request = m.request(Vector.empty)
      withClue(path) {
        request.write shouldBe (i.writerights && !session)
        request.token.isDefined shouldBe
          (!session && i.parameters.exists(p => i.prefix + p.name == "token") &&
            tokenType(i).isDefined)
      }
    }
  }

  it should "make exactly the hand-kept actions writes, each with its token type" in {
    val writes = examples.flatMap { example =>
      example.request().filter(_.write).map(r => example.path -> r.token)
    }
    writes.toMap shouldBe writeActions
    writes.size shouldBe writeActions.size
  }

  /** The generated companions of the set, read from the class files of the registry's package, with
    * their metadata and the number of arguments their widest `apply` takes.
    */
  private lazy val companions: Vector[(ModuleMeta, Int)] =
    val registryClass = registry.getClass
    val pkg = registryClass.getPackageName
    val file = registryClass.getName.stripPrefix(s"$pkg.") + ".class"
    val dir = Path.of(registryClass.getResource(file).toURI).getParent
    val stream = Files.list(dir)
    val names =
      try stream.iterator().asScala.map(_.getFileName.toString).toVector
      finally stream.close()
    names.filter(_.matches("[A-Za-z0-9]+Params\\$\\.class")).sorted.map { file =>
      val cls = Class.forName(s"$pkg.${file.stripSuffix(".class")}")
      // A static field: reflection reads it with no receiver.
      val companion = cls.getField("MODULE$").get(null) // scalafix:ok DisableSyntax.null
      val meta = cls.getMethod("meta").invoke(companion).asInstanceOf[ModuleMeta]
      // A title argument's evidence (`using form: PageForm[A]`) is a parameter of the method too.
      val width = cls.getMethods
        .filter(_.getName == "apply")
        .map(_.getParameterTypes.count(t => !FormClasses(t)))
        .max
      meta -> width
    }

  /** A required parameter that is an argument of `apply` unless the session fills it. */
  private def argumentKind(p: ParamMeta): Boolean =
    p.required && !p.templated && !Set("boolean", "limit", "upload")(p.typeName)

  /** The generator keeps its own copy of `Pipeline.SessionActions` (`ApiModel.SessionActions` in
    * `codegen`, which does not depend on `core`): it gives the token of a session action no
    * session-filled role, so a required one is an argument of `apply`, while the required token of
    * any other action is left out of `apply` for the session to fill. A name the two sets do not
    * share shows here as an `apply` of the wrong width.
    */
  "a session action" should "be exactly the actions whose required token parameter apply takes" in {
    companions.size shouldBe registry.modules.size
    val tokened = companions.filter { (m, _) =>
      m.group == ModuleGroup.Action &&
      snapshot
        .info(m.path)
        .parameters
        .exists(p => m.prefix + p.name == "token" && p.tokentype.isDefined)
    }
    tokened.map((module, _) => module.path) should contain allElementsOf writeActions.collect {
      case (path, Some(_)) => path
    }
    tokened.foreach { (m, width) =>
      val token = m.parameters.find(_.wireName == "token").get
      withClue(m.path) {
        // an optional token is a setter either way: only a required one shows the role
        token.required shouldBe true
        // an `only` sum is one argument in place of its members
        val sums = examples.find(_.path == m.path).toVector.flatMap(_.sums).filter(_.only)
        val members = sums.flatMap(_.members).toSet
        val arguments =
          m.parameters.count(p => argumentKind(p) && !members(p.wireName)) + sums.size
        width shouldBe (if sessionActions(m.name) then arguments else arguments - 1)
      }
    }
  }

  /** Redaction and the forced POST of the pipeline go by parameter name (`ApiRequest.isSecret`),
    * the snapshot marks secrets with `sensitive`. This test fails the build on a snapshot refresh
    * after which MediaWiki marks a parameter sensitive under a name the pipeline's rule does not
    * cover: the rule is widened before the refresh lands.
    */
  "a sensitive parameter" should "be a secret to the pipeline, also under the generator prefix" in {
    val sensitive = registry.modules.flatMap { m =>
      m.parameters.filter(_.sensitive).map { p =>
        withClue(s"${m.path} ${p.wireName}") {
          ApiRequest.isSecret(p.wireName) shouldBe true
          if m.generator then ApiRequest.isSecret("g" + p.wireName) shouldBe true
        }
        p.wireName
      }
    }
    sensitive.toSet shouldBe generatedPaths.flatMap { path =>
      val i = snapshot.info(path)
      i.parameters.filter(_.sensitive).map(i.prefix + _.name)
    }.toSet
  }

  it should "make the request of an action module a POST, as must a module that must be posted" in {
    val byPath = examples.map(e => e.path -> e).toMap
    val actions = registry.modules.filter(_.group == ModuleGroup.Action)
    actions.foreach { m =>
      val request = byPath(m.path).request().get
      if m.mustBePosted || m.parameters.exists(_.sensitive) then
        withClue(m.path)(request.post shouldBe true)
    }
  }

  "every generated Params class" should "send each parameter under its wire name with the sample's value" in {
    examples.foreach { example =>
      val i = snapshot.info(example.path)
      val ps = parametersOf(i)
      val up = uploads(i)
      val quiet = ps.filter(silent)
      val built = example.params() +: example.extra.map(_())
      val sent = built.flatten
      val members = example.sums.flatMap(_.members).toSet
      withClue(example.path) {
        sent.map((name, _) => name).toSet shouldBe
          (ps.toSet -- up -- quiet).map(wireName(i, _)) -- example.uncased
        built.foreach { one =>
          one.map((name, _) => name).distinct shouldBe one.map((name, _) => name)
        }
        example.files().toSet shouldBe up.map(wireName(i, _)).toSet
        val byName = (ps.toSet -- up -- quiet).map(p => wireName(i, p) -> p).toMap
        // a member's value is its case's, which the sum's own example checks
        sent.filterNot((name, _) => members(name)).foreach { (name, value) =>
          val p = byName(name)
          withClue(name) {
            p.`type` match
              case ParameterType.OneOf(_) =>
                val picked = value match
                  case Single(v) if !p.multi    => Seq(v)
                  case Multi(Seq(v)) if p.multi => Seq(v)
                  case other                    => fail(s"unexpected $other")
                options(p) should contain allElementsOf picked
              case _ => value shouldBe expected(example.path, p)
          }
        }
      }
    }
  }

  it should "send only the last case when a sum's setter is called twice" in {
    examples.flatMap(_.sums).foreach { sum =>
      withClue(s"${sum.path} ${sum.setter}") {
        val members = sum.members.toSet
        sum.twice().filter((name, _) => members(name)).toSet shouldBe sum.second.toSet
      }
    }
  }

  it should "report, per enumeration, exactly the values the metadata has" in {
    examples.foreach { example =>
      val m = registry.get(example.path).get
      withClue(example.path) {
        example.enums() shouldBe m.parameters
          .filter(_.typeName == "enum")
          .map(p => p.wireName -> p.values)
      }
    }
    val recorded = generatedPaths.flatMap(path => parametersOf(snapshot.info(path)))
    examples.flatMap(_.enums()).exists((_, values) => values.nonEmpty) shouldBe
      recorded.exists(options(_).nonEmpty)
  }

  it should "build the request of an action module, and none for another group" in {
    examples.foreach { example =>
      val m = registry.get(example.path).get
      withClue(example.path) {
        if m.group == ModuleGroup.Action then
          val sent = example.request().get
          val expectedRequest = m.request(example.params())
          (sent.action, sent.params, sent.post, sent.write, sent.token) shouldBe
            (
              expectedRequest.action,
              expectedRequest.params,
              expectedRequest.post,
              expectedRequest.write,
              expectedRequest.token
            )
          sent.files.map(_.name) shouldBe example.files()
        else example.request() shouldBe None
      }
    }
    examples.count(_.request().isDefined) shouldBe
      registry.modules.count(_.group == ModuleGroup.Action)
  }

  /** The oracle gets `main` beside each module when the set records `main`, as `core` does. */
  it should "pass the oracle against the snapshot" in {
    val main = if snapshot.paths.contains("main") then Seq(snapshot.info("main")) else Seq.empty
    examples.foreach { example =>
      val action = if example.path == "main" then "query" else example.path.takeWhile(_ != '+')
      withClue(example.path) {
        ParamInfoOracle.violations(
          action,
          example.params(),
          main :+ snapshot.info(example.path)
        ) shouldBe empty
      }
    }
  }

  it should "have a help file for every module of the set when the set has help" in {
    if snapshot.hasHelp then
      snapshot.paths.foreach(p => withClue(p)(snapshot.help(p)("path").str shouldBe p))
  }

object GeneratedSetBehaviours:

  private[modules] def parametersOf(i: ModuleInfo): List[ParameterInfo] =
    i.parameters ++ i.templatedparameters

  /** The values of an enumeration that can be sent: its options without `internalvalues`. */
  private[modules] def options(p: ParameterInfo): List[String] = p.`type` match
    case ParameterType.OneOf(os) => os.filterNot(p.internalvalues.contains)
    case _                       => Nil

  /** The classes of a title argument's evidence. */
  private[modules] val FormClasses: Set[Class[?]] =
    Set(classOf[PageForm[?]], classOf[FileForm[?]], classOf[CategoryForm[?]])

  /** The forms of `title-params.tsv` whose sample (`FileName("x")`, `CategoryName("x")`) is sent as
    * its prefixed title.
    */
  private[modules] val FileTitleForm = "file-title"
  private[modules] val CategoryTitleForm = "category-title"

  /** The title form `title-params.tsv` (on the test classpath) gives a parameter: its module's
    * line, else the `*` line.
    */
  private[modules] def titleForm(path: String, name: String): Option[String] =
    titleLines.get(path -> name).orElse(titleLines.get(AnyModule -> name))

  private val AnyModule = "*"

  private lazy val titleLines: Map[(String, String), String] =
    val found = Option(getClass.getResourceAsStream("/title-params.tsv"))
    require(found.isDefined, "title-params.tsv is not on the test classpath")
    val stream = found.get
    val text =
      try new String(stream.readAllBytes(), StandardCharsets.UTF_8)
      finally stream.close()
    text.linesIterator
      .filter(line => !line.isBlank && !line.startsWith("#"))
      .map(_.split("\t", -1).toVector)
      .map {
        case Vector(module, parameter, form) => (module, parameter) -> form
        case other => throw IllegalArgumentException(s"title-params.tsv: not three fields: $other")
      }
      .toMap

  /** The lines of the generator's `open-enums.tsv` (on the test classpath), each a pair of anchored
    * globs on the module path and the unprefixed parameter name: `*` any run of characters, `?` one
    * character, anything else itself, as the generator reads them.
    */
  private lazy val openLines: Vector[(Pattern, Pattern)] =
    val found = Option(getClass.getResourceAsStream("/open-enums.tsv"))
    require(found.isDefined, "open-enums.tsv is not on the test classpath")
    val stream = found.get
    val text =
      try new String(stream.readAllBytes(), StandardCharsets.UTF_8)
      finally stream.close()
    def glob(text: String): Pattern =
      Pattern.compile(
        text.map {
          case '*' => ".*"
          case '?' => "."
          case c   => Pattern.quote(c.toString)
        }.mkString,
        Pattern.DOTALL
      )
    text.linesIterator
      .filter(line => !line.isBlank && !line.startsWith("#"))
      .map(_.split("\t", -1).toVector)
      .map {
        case Vector(_, module, parameter) => glob(module) -> glob(parameter)
        case other => throw IllegalArgumentException(s"open-enums.tsv: not three fields: $other")
      }
      .toVector

  /** Whether the generator must make this parameter's enumeration open: a line of `open-enums.tsv`
    * matches it, it selects submodules, or it has no value left to send. A parameter that is not an
    * enumeration is never open.
    */
  private def opens(path: String, p: ParameterInfo): Boolean = p.`type` match
    case ParameterType.OneOf(_) =>
      openLines.exists((m, n) => m.matcher(path).matches && n.matcher(p.name).matches) ||
      p.submodules.nonEmpty || options(p).isEmpty
    case _ => false

  /** The parameters of the modules whose `ParamMeta.open` differs from what the snapshot (`info`)
    * and `open-enums.tsv` give, as `{path} {wireName}: generated {open|closed}, the rule gives
    * {open|closed}`, in module and parameter order.
    */
  def openMismatches(modules: Seq[ModuleMeta], info: String => ModuleInfo): Vector[String] =
    def word(open: Boolean) = if open then "open" else "closed"
    for
      m <- modules.toVector
      i = info(m.path)
      p <- parametersOf(i)
      rule = opens(m.path, p)
      meta <- m.parameters.find(_.wireName == i.prefix + p.name)
      if meta.open != rule
    yield s"${m.path} ${meta.wireName}: generated ${word(meta.open)}, the rule gives ${word(rule)}"
