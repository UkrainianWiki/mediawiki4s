package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.Files

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class GroupsSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val temp = TempDirs()
  override def afterAll(): Unit = temp.deleteAll()

  private val file = GroupsFile(
    "1.47",
    Vector(
      ModuleGroups(
        "parse",
        Vector(
          RecordedGroup(GroupCheck.Max, Vector("title", "page"), None),
          RecordedGroup(GroupCheck.Only, Vector("b", "a"), None)
        ),
        Vector(Unreached("optional", "nosuchrevid", "apierror-nosuchrevid"))
      ),
      ModuleGroups(
        "block",
        Vector(RecordedGroup(GroupCheck.Conflict, Vector("reblock", "newblock"), Some("id"))),
        Vector.empty
      ),
      ModuleGroups("query+example", Vector.empty, Vector.empty)
    )
  )

  "Groups.render" should "give the same text whatever the order of modules, groups and members" in {
    val shuffled = file.copy(modules =
      file.modules.reverse.map(m =>
        m.copy(groups = m.groups.reverse.map(g => g.copy(members = g.members.reverse)))
      )
    )
    Groups.render(shuffled) shouldBe Groups.render(file)
    Groups.render(file) shouldBe Groups.render(file)
  }

  it should "write the modules sorted by path, the groups by check, then members" in {
    val sorted = Groups.sorted(file)
    sorted.modules.map(_.path) shouldBe Vector("block", "parse", "query+example")
    sorted.modules(1).groups shouldBe Vector(
      RecordedGroup(GroupCheck.Only, Vector("a", "b"), None),
      RecordedGroup(GroupCheck.Max, Vector("page", "title"), None)
    )
    sorted.modules.head.groups.head.members shouldBe Vector("newblock", "reblock")
  }

  it should "write a module with no group and nothing unreached as an empty object" in {
    ujson.read(Groups.render(file))("modules")("query+example") shouldBe ujson.Obj()
  }

  "Groups.read" should "give back what was rendered" in {
    val dir = temp.create("groups")
    Files.writeString(dir.resolve(Groups.FileName), Groups.render(file), StandardCharsets.UTF_8)
    Groups.read(dir) shouldBe Some(Groups.sorted(file))
  }

  it should "be None for a set without the file" in {
    Groups.read(temp.create("no-groups")) shouldBe None
  }
