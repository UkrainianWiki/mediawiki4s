package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.Paths

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** `sum-params.tsv` against core's recording: every recorded group has a sum or a left-out line,
  * every error the probe could not get past has a reason, and every line still matches something.
  * The two lists below are kept by hand (`codegen/CONTRIBUTING.md`, step 1).
  */
class SumParamsSpec extends AnyFlatSpec with Matchers:

  import SumParamsSpec.*

  private lazy val core: SnapshotSet =
    Snapshot.read(Paths.get(getClass.getResource("/core/set.json").toURI).getParent)

  private lazy val table: SumParams = SumParams.load()

  private lazy val recorded: Vector[ModuleGroups] = core.groups.toVector.flatMap(_.modules)

  /** The model of each generated module of core, with its recorded groups, as the generator builds
    * it.
    */
  private lazy val models: Vector[ApiModule] =
    val (open, ids, titles) = (OpenEnums.load(), IdParams.load(), TitleParams.load())
    core.modules
      .filter(ApiModel.isGenerated)
      .map(m =>
        ApiModel
          .module(m, open, ids, titles, core.help.get(m.path))
          .copy(groups = recorded.find(_.path == m.path))
      )

  /** The groups each module of core is known to have: those recorded, and those the table's `php`
    * lines give where the probe could not find them.
    */
  private lazy val known: Vector[ModuleGroups] =
    val php = table.lines.collect { case l: SumLine.Php =>
      l.module -> RecordedGroup(l.check, l.members.sorted, l.trigger)
    }
    (recorded.map(_.path) ++ php.map((path, _) => path)).distinct.map { path =>
      val own = recorded.find(_.path == path).toVector.flatMap(_.groups)
      ModuleGroups(path, own ++ php.collect { case (`path`, g) => g }, Vector.empty)
    }

  private def show(module: String, g: RecordedGroup): String =
    s"$module ${g.check.toString.toLowerCase} ${g.members.mkString(",")}" +
      g.trigger.fold("")(t => s"<$t")

  private def sameGroup(module: String, g: RecordedGroup)(l: SumLine.LeftOut): Boolean =
    l.module == module && l.check == g.check && l.members.sorted == g.members &&
      l.trigger == g.trigger

  "sum-params.tsv" should "give every known group but a least set a sum or a left-out line" in {
    val covered = for
      m <- models
      sum <- Sums.resolve(m, table)
      group <- sum.covers
    yield m.path -> group
    val leftOut = table.lines.collect { case l: SumLine.LeftOut => l }
    val open = for
      module <- known
      g <- module.groups
      if g.check != GroupCheck.Least
      if !covered.contains(module.path -> g) && !leftOut.exists(sameGroup(module.path, g))
    yield show(module.path, g)
    open shouldBe empty
  }

  it should "leave out no group twice, nor one that a sum covers" in {
    val covered = for
      m <- models
      sum <- Sums.resolve(m, table)
      group <- sum.covers
    yield m.path -> group
    val both = for
      module <- known
      g <- module.groups
      matching = table.lines.collect {
        case l: SumLine.LeftOut if sameGroup(module.path, g)(l) => l
      }
      if matching.size > 1 || matching.nonEmpty && covered.contains(module.path -> g)
    yield show(module.path, g)
    both shouldBe empty
  }

  it should "have no left-out line that matches no known group" in {
    val stale = table.lines.collect {
      case l: SumLine.LeftOut
          if !known
            .exists(m => m.path == l.module && m.groups.exists(g => sameGroup(m.path, g)(l))) =>
        s"line ${l.number}: ${l.module}"
    }
    stale shouldBe empty
  }

  it should "have no php line for a group the recording now has" in {
    val recordedNow = table.lines.collect {
      case l: SumLine.Php
          if recorded.exists(m =>
            m.path == l.module && m.groups.exists(g =>
              g.check == l.check && g.members == l.members.sorted && g.trigger == l.trigger
            )
          ) =>
        s"line ${l.number}: ${l.module}"
    }
    recordedNow shouldBe empty
  }

  it should "name only modules of core" in {
    val paths = core.modules.map(_.path).toSet
    table.lines.filterNot(l => paths(l.module)).map(l => s"line ${l.number}: ${l.module}") shouldBe
      empty
  }

  it should "resolve for every module of core" in {
    noException should be thrownBy models.foreach(m => Sums.resolve(m, table))
  }

  "Unreached" should "give every error the probe could not get past a class" in {
    val entries = (for
      module <- recorded
      u <- module.unreached
    yield module.path -> u.code).distinct
    val listed = Unreached.map((path, code, _) => path -> code)
    (entries.filterNot(listed.contains), listed.filterNot(entries.contains)) shouldBe
      (Vector.empty, Vector.empty)
  }

  it should "use every class it keeps" in {
    UnreachedClass.values.filterNot(c => Unreached.exists((_, _, used) => used == c)) shouldBe
      empty
  }

  "The help" should "mention an exclusion only of a recorded group, a php line or a value" in {
    val groups =
      for
        m <- recorded
        g <- m.groups
        name <- g.members ++ g.trigger
      yield m.path -> name
    val php = table.lines
      .collect { case l: SumLine.Php => l }
      .flatMap(l => (l.members ++ l.trigger).map(l.module -> _))
    val values = ValueConflicts.map((path, name, _) => path -> name)
    val mentions = for
      (path, help) <- core.help.toVector.sortBy((path, _) => path)
      (name, param) <- help.parameters
      text <- param.description.map(_.text)
      if text.contains(Exclusion)
    yield path -> name
    (
      mentions.filterNot(m => groups.contains(m) || php.contains(m) || values.contains(m)),
      values.filterNot(mentions.contains)
    ) shouldBe (Vector.empty, Vector.empty)
  }

object SumParamsSpec:

  /** What a parameter's help says of a parameter it excludes. */
  private val Exclusion = "Cannot be used together with"

  /** Why the probe could not get past an error. */
  enum UnreachedClass(val reason: String):
    case NoSuchRow extends UnreachedClass("the probe's values name nothing the wiki has")
    case CheckedValues extends UnreachedClass("the action's own check of the values")
    case NoSample
        extends UnreachedClass(
          "a parameter the probe has no sample for: a password, an upload, a value list " +
            "recorded without values"
        )
    case AccountState extends UnreachedClass("the account's state")
    case NotReadable extends UnreachedClass("an answer the probe cannot read")
    case SwitchedOff extends UnreachedClass("switched off in the stock wiki")

  import UnreachedClass.*

  /** Each module and code of `groups.json`'s `unreached`, with why. */
  val Unreached: Vector[(String, String, UnreachedClass)] = Vector(
    ("acquiretempusername", "tempuserdisabled", AccountState),
    ("block", "missingparam", NoSample),
    ("block", "nosuchblockid", NoSuchRow),
    ("block", "nosuchuser", NoSuchRow),
    ("block", "nosuchuserid", NoSuchRow),
    ("changeauthenticationdata", "notloggedin", AccountState),
    ("changecontentmodel", "changecontentmodel-missingtitle", NoSuchRow),
    ("changecontentmodel", "nosuchpageid", NoSuchRow),
    ("clientlogin", "badurl_loginreturnurl", CheckedValues),
    ("clientlogin", "missingparam", NoSample),
    ("compare", "missingtitle", NoSuchRow),
    ("compare", "nosuchrevid", NoSuchRow),
    ("createaccount", "badurl_createreturnurl", CheckedValues),
    ("createaccount", "missingparam", NoSample),
    ("cspreport", "cspreport-wrongformat", NotReadable),
    ("delete", "missingtitle", NoSuchRow),
    ("delete", "nosuchpageid", NoSuchRow),
    ("edit", "articleexists", CheckedValues),
    ("edit", "nosuchpageid", NoSuchRow),
    ("emailuser", "emailnotarget", CheckedValues),
    ("expandtemplates", "nosuchrevid", NoSuchRow),
    ("filerevert", "missingtitle", NoSuchRow),
    ("help", "badmodule", NotReadable),
    ("help", "not-json", NotReadable),
    ("import", "nofile", NoSample),
    ("linkaccount", "notloggedin", AccountState),
    ("managetags", "tags-activate-not-found", CheckedValues),
    ("mergehistory", "mergehistory-fail-self-merge", CheckedValues),
    ("mergehistory", "nosuchpageid", NoSuchRow),
    ("move", "nosuchpageid", NoSuchRow),
    ("move", "selfmove", CheckedValues),
    ("opensearch", "warnings", NotReadable),
    ("options", "nochanges", CheckedValues),
    ("parse", "invalidsection", NoSuchRow),
    ("patrol", "nosuchrcid", NoSuchRow),
    ("patrol", "nosuchrevid", NoSuchRow),
    ("protect", "nosuchpageid", NoSuchRow),
    ("protect", "protect-invalidaction", CheckedValues),
    ("query+allimages", "invalidsha1hash", CheckedValues),
    ("query+backlinks", "nosuchpageid", NoSuchRow),
    ("query+blocks", "param_ip", CheckedValues),
    ("query+categorymembers", "invalidcategory", CheckedValues),
    ("query+categorymembers", "nosuchpageid", NoSuchRow),
    // `user` and `excludeuser` exclude each other here too, but list=deletedrevs is deprecated
    // and says so in free text, which the probe does not read as a group.
    ("query+deletedrevs", "badparams", CheckedValues),
    ("query+embeddedin", "nosuchpageid", NoSuchRow),
    ("query+filearchive", "invalidsha1hash", CheckedValues),
    ("query+imageusage", "bad_image_title", CheckedValues),
    ("query+imageusage", "nosuchpageid", NoSuchRow),
    ("query+stashimageinfo", "uploadstash-bad-path-bad-format", CheckedValues),
    ("query+usercontribs", "invalidiprange", CheckedValues),
    ("removeauthenticationdata", "notloggedin", AccountState),
    ("resetpassword", "passwordreset-invalidemail", CheckedValues),
    ("resetpassword", "passwordreset-nodata", CheckedValues),
    ("revisiondelete", "badparams", CheckedValues),
    ("rollback", "alreadyrolled", CheckedValues),
    ("rollback", "nosuchpageid", NoSuchRow),
    ("rsd", "not-json", NotReadable),
    ("setpagelanguage", "pagelang-disabled", SwitchedOff),
    ("stashedit", "missingtext", NoSuchRow),
    ("stashedit", "nosuchrevid", NoSuchRow),
    ("unblock", "cantunblock", NoSuchRow),
    ("unblock", "nosuchblockid", NoSuchRow),
    ("unblock", "nosuchuserid", NoSuchRow),
    ("undelete", "undelete-no-results", NoSuchRow),
    ("unlinkaccount", "notloggedin", AccountState),
    ("upload", "invalid-file-key", NoSample),
    ("upload", "missingresult", NoSample),
    ("userrights", "nosuchuser", NoSuchRow),
    ("validatepassword", "missingparam", NoSample)
  )

  /** Help that says a parameter cannot be used with another where the two conflict on a value, not
    * as a group: each with the place MediaWiki checks it.
    */
  val ValueConflicts: Vector[(String, String, String)] = Vector(
    (
      "query+allimages",
      "filterbots",
      "only with a filter other than all, ApiQueryAllImages.php:187"
    ),
    ("query+allimages", "user", "only with filterbots=all, ApiQueryAllImages.php:187")
  )
