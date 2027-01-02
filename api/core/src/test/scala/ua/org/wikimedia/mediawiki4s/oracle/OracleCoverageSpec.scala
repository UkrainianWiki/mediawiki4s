package ua.org.wikimedia.mediawiki4s.oracle

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.modules.BindingStyle
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.modules.CoreSnapshot
import ua.org.wikimedia.mediawiki4s.modules.ParamsSupport
import ua.org.wikimedia.mediawiki4s.modules.Revisions
import ua.org.wikimedia.mediawiki4s.query.Gate

class OracleCoverageSpec extends AnyFlatSpec with Matchers:
  import OracleCoverageSpec.*

  "OracleModules" should "cover every typed core read binding" in {
    OracleModules.all.map(_.path).toSet shouldBe typedCorePaths -- OracleModules.Writes
  }

  it should "name 31 modules, in path order" in {
    OracleModules.all.size shouldBe ReadModules
    OracleModules.all.map(_.path) shouldBe OracleModules.all.map(_.path).sorted
  }

  it should "name as writes typed bindings only" in {
    OracleModules.Writes.subsetOf(typedCorePaths) shouldBe true
  }

  it should "give every selection at least one unit and a prop parameter the snapshot knows" in {
    for module <- OracleModules.all if selectedPaths(module.path) do
      val units = module.units(seeded)
      withClue(module.path) {
        units should not be empty
        val wire = module.propParameter.getOrElse(fail("no prop parameter"))
        CoreSnapshot.info(module.path).parameters.map(_.name) should contain(
          wire.stripPrefix(CoreSnapshot.info(module.path).prefix)
        )
        val values = OracleModules.propValues(module)
        values should not be empty
        for unit <- units if unit.withAllValues do
          unit.gate match
            case Some(Gate.AnyOf(props)) => values should contain allElementsOf props
            case Some(Gate.AllOf(props)) => values should contain allElementsOf props
            case Some(Gate.Parts(parts)) => values should contain allElementsOf parts.flatten
            case Some(Gate.Always)       => ()
            case None                    => fail(s"${unit.label} has no gate")
      }
  }

  it should "give a fixed row one unit labelled row and no prop parameter" in {
    for module <- OracleModules.all if !selectedPaths(module.path) do
      withClue(module.path) {
        val main = module.units(seeded).filter(_.withAllValues)
        main.map(_.label) shouldBe Vector(Claims.Row)
        main.map(_.gate) shouldBe Vector(None)
        module.propParameter shouldBe None
        OracleModules.propValues(module) shouldBe empty
      }
  }

  it should "give every module at least one unit with a request" in {
    for module <- OracleModules.all do
      withClue(module.path) {
        val units = module.units(seeded)
        units should not be empty
        for unit <- units do
          unit.module shouldBe module.path
          unit.request.params should not be empty
      }
  }

  it should "claim every field of every selection of a selection module" in {
    for typed <- bindings if selectedPaths(typed.path) do
      val module = byPath(typed.path)
      val claimed =
        module.units(seeded).filter(_.withAllValues).map(unit => unit.label -> unit.gate).toSet
      val fields =
        Claims.selections(SharedSelections.getOrElse(typed.path, typed.binding), Set.empty)
      withClue(typed.path) {
        fields.map(single => Claims.label(single) -> Some(Claims.gate(single))).toSet shouldBe
          claimed
      }
  }

  it should "probe the other entry points each through a unit of its own" in {
    val entryPoints = for
      module <- OracleModules.all
      unit <- module.units(seeded) if !unit.withAllValues
    yield (module.path, unit.label, unit.gate)
    entryPoints shouldBe Vector(
      ("query+allusers", OracleModules.Active, None),
      ("query+backlinks", OracleModules.ThroughRedirects, None),
      ("query+categoryinfo", OracleModules.ByNames, None),
      ("query+search", OracleModules.Answers, None)
    )
    def sent(path: String, label: String, name: String) =
      byPath(path).units(seeded).find(_.label == label).flatMap(_.request.params.toMap.get(name))
    sent("query+allusers", OracleModules.Active, "auactiveusers") shouldBe defined
    sent("query+backlinks", OracleModules.ThroughRedirects, "blredirect") shouldBe defined
    sent("query+categoryinfo", OracleModules.ByNames, "titles").map(BindingValues.of) shouldBe
      Some(Seq(FullCategory.replace(":O", ":o")))
    sent("query+search", OracleModules.Answers, "srsearch").map(BindingValues.of) shouldBe
      Some(Seq(Prefix))
  }

  it should "compare the ordinary page, the hidden revisions and a side given as a text" in {
    val compare = byPath("compare").units(seeded)
    val forms = compare.map(unit => unit.request.params.map { case (name, _) => name }.toSet)
    val sides = Vector(
      Set("fromrev", "torev"),
      Set("fromslots", "fromtext-main", "fromcontentmodel-main", "torev"),
      Set("toslots", "totext-main", "tocontentmodel-main", "fromrev")
    )
    for side <- sides do withClue(side)(forms.exists(side.subsetOf) shouldBe true)
    def pairs = compare.flatMap { unit =>
      val sent = unit.request.params.toMap
      for
        from <- sent.get("fromrev").map(BindingValues.of)
        to <- sent.get("torev").map(BindingValues.of)
      yield (from, to)
    }.distinct
    pairs shouldBe Vector(
      (Seq("11"), Seq("12")),
      (Seq("21"), Seq("23")),
      (Seq("23"), Seq("21")),
      (Seq("25"), Seq("26")),
      (Seq("26"), Seq("25")),
      (Seq("31"), Seq("33")),
      (Seq("33"), Seq("31")),
      (Seq("12"), Seq("11"))
    )
    compare.map(_.label).distinct.size * ComparedForms shouldBe compare.size
  }

  it should "name every form of a unit, and give each label its own request in each form" in {
    for module <- OracleModules.all do
      withClue(module.path) {
        val units = module.units(seeded)
        units.map(unit => (unit.label, unit.form)).distinct.size shouldBe units.size
        units.groupBy(_.form).foreach { (_, inForm) =>
          inForm.map(_.label).distinct.size shouldBe inForm.size
        }
      }
    byPath("compare").units(seeded).map(_.form).distinct should contain allOf (
      Shape.MainForm,
      OracleModules.ReversedForm,
      OracleModules.TextFromForm,
      OracleModules.TextToForm,
      OracleModules.comparedForm(Catalogue.TextHidden, Catalogue.Suppressed)
    )
  }

  it should "parse a page, a text, and a revision whose text is hidden or suppressed" in {
    val parse = byPath("parse").units(seeded)
    parse.exists(_.request.params.toMap.contains("page")) shouldBe true
    parse.flatMap(_.request.params.toMap.get("oldid")).map(BindingValues.of).distinct shouldBe
      Vector(Seq("25"), Seq("26"))
    parse.flatMap(_.request.params.toMap.get("title")).map(BindingValues.of).distinct shouldBe
      Vector(Seq(s"${Prefix}Missing"))
  }

  it should "describe the main module, a generator, a prop module and a module without read rights" in {
    byPath("paraminfo")
      .units(seeded)
      .flatMap(_.request.params.toMap.get("modules"))
      .map(
        BindingValues.of
      ) shouldBe Vector(Seq("main", "query+revisions", "query+info", "login"))
  }

  it should "look up the accounts and the names without one, but list the accounts only" in {
    def sent(path: String, name: String) =
      byPath(path).units(seeded).head.request.params.toMap.get(name).map(BindingValues.of)
    sent("query+users", "ususers") shouldBe Some(SeededUsers.sorted)
    SeededUsers should contain allOf (MissingUser, InvalidUser)
    sent("query+allusers", "auprefix") shouldBe Some(Seq(Editor))
  }

  it should "give an AllValues request exactly to the selection modules" in {
    for module <- OracleModules.all do
      withClue(module.path) {
        for reader <- Reader.values do
          module.allValues(seeded, reader).isDefined shouldBe selectedPaths(module.path)
      }
  }

  it should "send every prop value but the excluded ones in the AllValues request" in {
    val module = byPath("query+revisions")
    val request = module.allValues(seeded, Reader.Sysop).getOrElse(fail("no AllValues request"))
    val wire = module.propParameter.getOrElse(fail("no prop parameter"))
    request.params.toMap.get(wire) shouldBe
      Some(Multi(OracleModules.propValues(module).filterNot(module.excludedValues)))
    OracleModules.propValues(module) should contain allOf ("content", "ids", "user")
    request.params.toMap.get("rvslots") shouldBe Some(Multi(Seq("main")))
  }

  it should "leave out of the anonymous AllValues request the values only a logged-in reader asks" in {
    for path <- Seq("query+recentchanges", "query+usercontribs") do
      val module = byPath(path)
      val wire = module.propParameter.getOrElse(fail("no prop parameter"))
      def values(reader: Reader) =
        module
          .allValues(seeded, reader)
          .flatMap(_.params.toMap.get(wire))
          .map(BindingValues.of)
          .getOrElse(fail(s"$path: no AllValues request"))
      withClue(path) {
        module.restrictedValues shouldBe Set("patrolled")
        values(Reader.Anonymous) should not contain "patrolled"
        values(Reader.Sysop) should contain("patrolled")
        values(Reader.Suppressor) should contain("patrolled")
        values(Reader.Anonymous) shouldBe
          OracleModules.propValues(module).filterNot(module.restrictedValues)
      }
  }

  it should "leave out of every reader's AllValues request the values refused over several pages" in {
    val module = byPath("query+info")
    val wire = module.propParameter.getOrElse(fail("no prop parameter"))
    module.excludedValues shouldBe Set("preloadcontent", "editintro")
    for reader <- Reader.values do
      withClue(reader) {
        val values = module
          .allValues(seeded, reader)
          .flatMap(_.params.toMap.get(wire))
          .map(BindingValues.of)
          .getOrElse(fail("no AllValues request"))
        values should contain noneOf ("preloadcontent", "editintro")
        values should contain("protection")
      }
  }

  it should "leave parsetree out of the AllValues request of a module that sends slots" in {
    for path <- Seq("query+revisions", "query+allrevisions", "query+alldeletedrevisions") do
      val module = byPath(path)
      val wire = module.propParameter.getOrElse(fail("no prop parameter"))
      withClue(path) {
        module.excludedValues shouldBe Set("parsetree")
        for reader <- Reader.values do
          val request = module.allValues(seeded, reader).getOrElse(fail("no AllValues request"))
          request.params.map { case (name, _) => name }.exists(_.endsWith("slots")) shouldBe true
          request.params.toMap.get(wire).map(BindingValues.of).getOrElse(Seq.empty) should
            not contain "parsetree"
      }
  }

  it should "name the identity values of the modules whose rows need them" in {
    OracleModules.all
      .filter(_.identityValues.nonEmpty)
      .map(module => module.path -> module.identityValues)
      .toMap shouldBe Map(
      "query+alldeletedrevisions" -> Set("ids"),
      "query+allredirects" -> Set("title"),
      "query+allrevisions" -> Set("ids"),
      "query+logevents" -> Set("ids"),
      "query+recentchanges" -> Set("ids", "loginfo"),
      "query+redirects" -> Set("title"),
      "query+revisions" -> Set("ids"),
      "query+usercontribs" -> Set("ids")
    )
    for module <- OracleModules.all do
      withClue(module.path) {
        OracleModules.propValues(module) should contain allElementsOf module.identityValues
      }
  }

  it should "exclude no value a selection of its binding needs" in {
    for module <- OracleModules.all; unit <- module.units(seeded) do
      unit.gate match
        case Some(Gate.AnyOf(props)) =>
          withClue(s"${module.path} ${unit.label}") {
            props.filterNot(module.excludedValues) should not be empty
          }
        case Some(Gate.AllOf(props)) =>
          withClue(s"${module.path} ${unit.label}") {
            props.filter(module.excludedValues) shouldBe empty
          }
        case Some(Gate.Parts(parts)) =>
          withClue(s"${module.path} ${unit.label}") {
            parts.filter(_.forall(module.excludedValues)) shouldBe empty
          }
        case _ => ()
  }

  it should "restrict no value the module's snapshot lacks" in {
    for module <- OracleModules.all do
      withClue(module.path) {
        OracleModules.propValues(module) should contain allElementsOf module.restrictedValues
      }
  }

  it should "ask a prop module about the seeded pages, as the query engine does" in {
    val unit = byPath("query+info").units(seeded).head
    unit.request.action shouldBe "query"
    unit.request.params.toMap.get("prop") shouldBe Some(Multi(Seq("info")))
    unit.request.params.toMap.get("titles") shouldBe Some(Multi(SeededTitles.sorted))
    byPath("query+info").baseline(seeded).map(_.params) shouldBe
      Some(Vector("titles" -> Multi(SeededTitles.sorted)))
  }

  it should "ask revisions about every seeded revision, hidden ones included" in {
    val unit = byPath("query+revisions").units(seeded).head
    unit.request.params.toMap.get("revids") shouldBe
      Some(Multi(SeededRevisions.sorted.map(_.toString)))
  }

  it should "read the lists of every run's rows back to the seeding's start only" in {
    val bounds = Map(
      "query+logevents" -> "leend",
      "query+recentchanges" -> "rcend",
      "query+allrevisions" -> "arvend",
      "query+usercontribs" -> "ucend",
      "query+alldeletedrevisions" -> "adrend"
    )
    val since = Some(Single(ParamsSupport.instant(seeded.since)))
    for (path, end) <- bounds do
      val module = byPath(path)
      withClue(path) {
        for unit <- module.units(seeded) if unit.form == Shape.MainForm do
          unit.request.params.toMap.get(end) shouldBe since
        for reader <- Reader.values do
          module.allValues(seeded, reader).flatMap(_.params.toMap.get(end)) shouldBe since
      }
  }

  it should "read the run's deleted revisions by its prefix in the other form" in {
    val byPrefix =
      byPath("query+alldeletedrevisions")
        .units(seeded)
        .filter(_.form == OracleModules.RunPrefixForm)
    byPrefix should not be empty
    byPrefix.map(_.request.params.toMap.get("adrprefix")).distinct shouldBe
      Vector(Some(Single(seeded.prefix)))
  }

  it should "give a list or a call no baseline" in {
    for module <- OracleModules.all if !module.path.startsWith("query+") do
      withClue(module.path)(module.baseline(seeded) shouldBe None)
    byPath("query+logevents").baseline(seeded) shouldBe None
  }

  it should "name the maps of siteinfo, userinfo, imageinfo, pageprops, paraminfo and parse, and no other's" in {
    byPath("query+siteinfo").maps shouldBe Set(KeyPath.parse("query.namespaces"))
    byPath("query+userinfo").maps.map(_.show) shouldBe
      Set("query.userinfo.ratelimits", "query.userinfo.ratelimits{}")
    byPath("query+imageinfo").maps.map(_.show) shouldBe Set(
      "query.pages[].imageinfo[].extmetadata",
      "query.pages[].imageinfo[].thumburls"
    )
    byPath("query+pageprops").maps.map(_.show) shouldBe Set("query.pages[].pageprops")
    byPath("paraminfo").maps.map(_.show) shouldBe Set(
      "paraminfo.modules[].parameters[].submodules",
      "paraminfo.modules[].parameters[].templatevars",
      "paraminfo.modules[].templatedparameters[].submodules",
      "paraminfo.modules[].templatedparameters[].templatevars"
    )
    byPath("parse").maps.map(_.show) shouldBe
      Set("parse.properties", "parse.indicators", "parse.jsconfigvars")
    val mapped = Set(
      "query+siteinfo",
      "query+userinfo",
      "query+imageinfo",
      "query+pageprops",
      "paraminfo",
      "parse"
    )
    OracleModules.all.filterNot(module => mapped(module.path)).filter(_.maps.nonEmpty) shouldBe
      empty
  }

  it should "select the run's rows where the module can" in {
    def sent(path: String, name: String) =
      byPath(path).units(seeded).head.request.params.toMap.get(name)
    sent("query+usercontribs", "ucuser").map(BindingValues.of) shouldBe Some(Seq(Editor))
    sent("query+alldeletedrevisions", "adruser").map(BindingValues.of) shouldBe Some(Seq(Editor))
    sent("query+allusers", "auprefix").map(BindingValues.of) shouldBe Some(Seq(Editor))
    sent("query+allpages", "apprefix").map(BindingValues.of) shouldBe Some(Seq(Prefix))
    sent("query+allredirects", "arprefix").map(BindingValues.of) shouldBe Some(Seq(Prefix))
    sent("query+users", "ususers").map(BindingValues.of) shouldBe Some(SeededUsers.sorted)
    sent("query+categorymembers", "cmtitle").map(BindingValues.of) shouldBe Some(Seq(FullCategory))
    sent("compare", "fromrev").map(BindingValues.of) shouldBe Some(Seq("11"))
    sent("compare", "torev").map(BindingValues.of) shouldBe Some(Seq("12"))
  }

  "OracleRefusals" should "expect no unaligned pair and no shadow's refusal" in {
    OracleRefusals.entries.filter(entry => OracleRefusals.neverExpected(entry.code)) shouldBe empty
  }

  it should "expect each refusal once, of a module the oracle asks" in {
    OracleRefusals.entries.distinct shouldBe OracleRefusals.entries
    OracleRefusals.entries
      .map(_.module)
      .toSet
      .subsetOf(OracleModules.all.map(_.path).toSet) shouldBe
      true
  }

  "Examples.of" should "read query+revisions' four examples" in {
    Examples.of("query+revisions").size shouldBe RevisionsExamples
  }

  it should "decode percent and plus" in {
    Examples.of("query+revisions") match
      case (index, params) +: _ =>
        index shouldBe 0
        params should contain("titles" -> "API|Main Page")
      case other => fail(s"no examples: $other")
    Examples.of("parse").flatMap { case (_, params) => params } should contain(
      "summary" -> "Some [[link]]"
    )
  }

  "Examples.request" should "carry the seeded titles instead of the example's" in {
    val module = byPath("query+revisions")
    Examples.of("query+revisions") match
      case (_, params) +: _ =>
        val request = Examples.request(module, seeded, params).getOrElse(fail("no request"))
        request.action shouldBe "query"
        request.params.toMap.get("titles") shouldBe Some(Multi(SeededTitles.sorted))
        request.params.toMap.get("rvslots").map(BindingValues.of) shouldBe Some(Seq("*"))
        request.params.toMap.keySet should not contain "action"
      case other => fail(s"no examples: $other")
  }

  it should "give an example that names one page the page in the module's state" in {
    def titlesOf(path: String): Vector[(Int, Option[ParamValue])] =
      Examples.of(path).map { case (index, params) =>
        index -> Examples
          .request(byPath(path), seeded, params)
          .flatMap(_.params.toMap.get("titles"))
      }
    titlesOf("query+revisions") shouldBe Vector(
      0 -> Some(Multi(SeededTitles.sorted)),
      1 -> Some(Multi(Seq(Ordinary))),
      2 -> Some(Multi(Seq(Ordinary))),
      3 -> Some(Multi(Seq(Ordinary)))
    )
    titlesOf("query+info").toMap.get(0) shouldBe Some(Some(Multi(Seq(Ordinary))))
    titlesOf("query+imageinfo").toMap.get(0) shouldBe Some(Some(Multi(Seq(FileTwoVersions))))
    for path <- LinkingFamily do
      withClue(path)(titlesOf(path).toMap.get(0) shouldBe Some(Some(Multi(Seq(Linking)))))
    titlesOf("query+categoryinfo").toMap.get(0) shouldBe Some(Some(Multi(SeededTitles.sorted)))
  }

  it should "name each module's example page by its state" in {
    for module <- OracleModules.all do
      val expected =
        if module.path == "query+imageinfo" then FileTwoVersions
        else if LinkingFamily(module.path) then Linking
        else Ordinary
      withClue(module.path)(module.exampleTarget(seeded) shouldBe expected)
  }

  it should "give an example that names one revision the ordinary page's current revision" in {
    val example = Vector("action" -> "query", "prop" -> "revisions", "revids" -> "5")
    val request =
      Examples.request(byPath("query+revisions"), seeded, example).getOrElse(fail("no request"))
    request.params.toMap.get("revids") shouldBe Some(Multi(Seq("12")))
    request.params.toMap.keySet should not contain "titles"
  }

  it should "read every module's rows where its binding reads them" in {
    OracleModules.all.map(module => module.path -> module.rows.map(_.show)).toMap shouldBe Rows
  }

  it should "give a list module's generator form its target with the generator prefix" in {
    val module = byPath("query+allpages")
    val generated = Examples.of("query+allpages").collect {
      case (_, params) if params.contains("generator" -> "allpages") => params
    }
    generated should not be empty
    for params <- generated do
      val request = Examples.request(module, seeded, params).getOrElse(fail("no request"))
      request.params.toMap.get("gapprefix").map(BindingValues.of) shouldBe Some(Seq(Prefix))
      request.params.toMap.keySet should not contain "gapfrom"
      request.params.toMap.keySet should not contain "apprefix"
  }

  it should "skip an example that names no target of a module that needs a page set" in {
    val example = Vector("action" -> "query", "prop" -> "revisions", "rvprop" -> "ids")
    Examples.request(byPath("query+revisions"), seeded, example) shouldBe None
  }

  it should "send as it is an example that names no target of a module without a page set" in {
    val request = Examples.of("query+logevents") match
      case (_, params) +: _ => Examples.request(byPath("query+logevents"), seeded, params)
      case other            => fail(s"no examples: $other")
    request.map(_.params.toMap.keySet) shouldBe Some(Set("list"))
  }

  it should "give every MediaWiki example of the 27 a request" in {
    for module <- OracleModules.all; (index, params) <- Examples.of(module.path) do
      withClue(s"${module.path}#$index") {
        Examples.request(module, seeded, params) shouldBe defined
      }
  }

object OracleCoverageSpec:

  val ReadModules = 31

  /** The forms of `compare`: the ordinary page and the same reversed, three pairs of states in both
    * orders, a text on either side.
    */
  val ComparedForms = 10
  val RevisionsExamples = 4

  private val ModulesPackage = "ua.org.wikimedia.mediawiki4s.modules"
  private val Typed = Set("fixed", "selected")
  private val Selected = "selected"

  private lazy val files = BindingStyle.bindingFiles(
    BindingStyle.sourceDir("api/core", "src/main/scala/ua/org/wikimedia/mediawiki4s/modules")
  )
  private lazy val tiers = BindingStyle.statedTiers(files)

  /** A typed core binding: its module's path, its object and its stated tier. */
  final case class TypedBinding(path: String, binding: AnyRef, tier: String)

  /** Every binding file of `core`'s modules with a typed tier (`fixed` or `selected`), each with
    * its module: a binding of the legal tier `raw` is no typed binding and is left out, as
    * `Coverage` leaves it out; a binding without a tier line fails (`BindingStyleSpec` pins the
    * lines).
    */
  private lazy val typed: Vector[TypedBinding] =
    BindingStyle.bindingObjects(files, ModulesPackage).flatMap { cls =>
      val name = BindingStyle.simpleName(cls)
      val tier = tiers.getOrElse(name, throw IllegalStateException(s"$name states no tier"))
      Option.when(Typed(tier)) {
        val meta =
          BindingStyle.metaOf(cls).getOrElse(throw IllegalStateException(s"$name has no module"))
        TypedBinding(meta.path, cls.getField("MODULE$").get(cls), tier)
      }
    }

  lazy val typedCorePaths: Set[String] = typed.map(_.path).toSet

  lazy val selectedPaths: Set[String] = typed.filter(_.tier == Selected).map(_.path).toSet

  lazy val bindings: Vector[TypedBinding] = typed

  /** The bindings whose rows another binding's selections read. */
  private val SharedSelections: Map[String, AnyRef] = Map(
    "query+allrevisions" -> Revisions,
    "query+alldeletedrevisions" -> Revisions
  )

  def byPath(path: String): OracleModule =
    OracleModules.all.find(_.path == path).getOrElse(throw IllegalStateException(s"no $path"))

  val Run = "1"

  /** When the made-up seeding started. */
  val Started: Instant = Instant.parse("2026-12-17T10:00:00Z")
  val Prefix = s"Oracle $Run/"
  val Editor = "ExampleOracle"
  val FullCategory = s"Category:${Prefix}Full"
  val Ordinary = s"${Prefix}Ordinary"
  val Linking = s"${Prefix}Linking"
  val FileTwoVersions = s"File:Oracle $Run-Two versions.png"

  /** The prop modules whose rows the linking page holds. */
  val LinkingFamily: Set[String] = Set(
    "query+links",
    "query+templates",
    "query+images",
    "query+categories",
    "query+langlinks"
  )

  /** Where each module's rows sit. */
  val Rows: Map[String, Option[String]] = Map(
    "compare" -> None,
    "expandtemplates" -> None,
    "paraminfo" -> None,
    "parse" -> None,
    "query+alldeletedrevisions" -> Some("query.alldeletedrevisions[].revisions[]"),
    "query+allpages" -> Some("query.allpages[]"),
    "query+allredirects" -> Some("query.allredirects[]"),
    "query+allrevisions" -> Some("query.allrevisions[].revisions[]"),
    "query+allusers" -> Some("query.allusers[]"),
    "query+backlinks" -> Some("query.backlinks[]"),
    "query+categories" -> Some("query.pages[].categories[]"),
    "query+categoryinfo" -> Some("query.pages[]"),
    "query+categorymembers" -> Some("query.categorymembers[]"),
    "query+embeddedin" -> Some("query.embeddedin[]"),
    "query+imageinfo" -> Some("query.pages[]"),
    "query+images" -> Some("query.pages[].images[]"),
    "query+info" -> Some("query.pages[]"),
    "query+langlinks" -> Some("query.pages[].langlinks[]"),
    "query+redirects" -> Some("query.pages[].redirects[]"),
    "query+links" -> Some("query.pages[].links[]"),
    "query+logevents" -> Some("query.logevents[]"),
    "query+pageprops" -> Some("query.pages[]"),
    "query+recentchanges" -> Some("query.recentchanges[]"),
    "query+revisions" -> Some("query.pages[].revisions[]"),
    "query+search" -> Some("query.search[]"),
    "query+filerepoinfo" -> None,
    "query+siteinfo" -> None,
    "query+templates" -> Some("query.pages[].templates[]"),
    "query+usercontribs" -> Some("query.usercontribs[]"),
    "query+userinfo" -> None,
    "query+users" -> Some("query.users[]")
  )

  private val pages: Vector[(String, StateId)] = Vector(
    Ordinary -> Catalogue.OrdinaryPage,
    s"Talk:${Prefix}Ordinary" -> Catalogue.OtherNamespace,
    s"Template:${Prefix}Template" -> Catalogue.OtherNamespace,
    FullCategory -> Catalogue.FullCategory,
    Linking -> Catalogue.Linking,
    FileTwoVersions -> Catalogue.FileTwoVersions,
    s"${Prefix}User hidden" -> Catalogue.UserHidden,
    s"${Prefix}Comment hidden" -> Catalogue.CommentHidden,
    s"${Prefix}Missing" -> Catalogue.Missing
  )
  private val revisions: Vector[(Long, StateId)] = Vector(
    11L -> Catalogue.OrdinaryPage,
    12L -> Catalogue.OrdinaryPage,
    21L -> Catalogue.UserHidden,
    22L -> Catalogue.OrdinaryPage,
    23L -> Catalogue.CommentHidden,
    24L -> Catalogue.OrdinaryPage,
    25L -> Catalogue.TextHidden,
    26L -> Catalogue.Suppressed,
    31L -> Catalogue.DeletedPage,
    32L -> Catalogue.DeletedPage,
    33L -> Catalogue.DeletedTextHidden
  )
  val MissingUser = s"Oracle $Run nobody"
  val InvalidUser = s"Oracle $Run <invalid>"
  private val users: Vector[(String, StateId)] = Vector(
    Editor -> Catalogue.Editor,
    s"${Editor}Blocked" -> Catalogue.Blocked,
    s"${Editor}Hidden" -> Catalogue.HiddenUser,
    MissingUser -> Catalogue.MissingUser,
    InvalidUser -> Catalogue.InvalidUser
  )

  val SeededTitles: Vector[String] = pages.map { case (title, _) => title }
  val SeededRevisions: Vector[Long] = revisions.map { case (id, _) => id }
  val SeededUsers: Vector[String] = users.map { case (name, _) => name }

  /** A seeding as a run would record it, made up: no wiki. */
  val seeded: Seeded = Seeded(
    Run,
    Prefix,
    pages.toMap,
    revisions.toMap,
    Map(31L -> Catalogue.DeletedPage),
    Map.empty,
    users.toMap,
    (pages ++ users).groupMap { case (_, state) => state } { case (target, _) => target },
    Started
  )

/** The values of a parameter as the wire would carry them. */
object BindingValues:
  def of(value: ParamValue): Seq[String] = BindingSupport.valuesOf(value)
