package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.modules.CoreSnapshot
import ua.org.wikimedia.mediawiki4s.oracle.OracleModule
import ua.org.wikimedia.mediawiki4s.oracle.OracleModules

class ScanPropValuesSpec extends AnyFlatSpec with Matchers:

  private def module(path: String): OracleModule = OracleModules.all.find(_.path == path).get

  private def quoted(values: Vector[String]): String =
    values.map(value => s""""$value"""").mkString("[", ",", "]")

  private def write(directory: Path, path: String, content: String): Unit =
    val modules = directory.resolve("paraminfo").resolve("modules")
    Files.createDirectories(modules)
    Files.write(modules.resolve(s"$path.json"), content.getBytes(StandardCharsets.UTF_8))

  private def usersFile(values: Vector[String], internal: Option[Vector[String]]): String =
    val extra = internal.fold("")(names => s""","internalvalues":${quoted(names)}""")
    s"""{"path":"query+users","parameters":[{"name":"prop","type":${quoted(values)}$extra}]}"""

  private val users = module("query+users")
  private val siteInfo = module("query+siteinfo")

  /** 1.47's values of the module's prop parameter, as its snapshot records them. */
  private def snapshotValues(path: String): Vector[String] =
    CoreSnapshot
      .info(path)
      .parameters
      .find(_.name == "prop")
      .fold(Vector.empty[String])(prop =>
        prop.`type`.values.filterNot(prop.internalvalues.contains).toVector
      )

  private def propFile(path: String, values: Vector[String]): String =
    s"""{"path":"$path","parameters":[{"name":"prop","type":${quoted(values)}}]}"""

  private def manifest(directory: Path): Unit =
    Files.createDirectories(directory.resolve("paraminfo"))
    Files.write(directory.resolve("paraminfo").resolve("scan.json"), "{}".getBytes)

  "newer" should "give the version's values that 1.47's lack, in the file's order" in {
    val directory = Files.createTempDirectory("scan-prop")
    val values = OracleModules.propValues(users) ++ Vector("newerprop", "zz")
    write(directory, "query+users", usersFile(values, None))
    ScanPropValues.newer(directory)(users) shouldBe Vector("newerprop", "zz")
  }

  it should "leave out internal values" in {
    val directory = Files.createTempDirectory("scan-prop")
    val values = OracleModules.propValues(users) ++ Vector("newerprop", "zz")
    write(directory, "query+users", usersFile(values, Some(Vector("zz"))))
    ScanPropValues.newer(directory)(users) shouldBe Vector("newerprop")
  }

  it should "give nothing for a missing file, or for a module without a prop parameter" in {
    val directory = Files.createTempDirectory("scan-prop")
    ScanPropValues.newer(directory)(users) shouldBe Vector.empty
    write(directory, "paraminfo", """{"path":"paraminfo","parameters":[{"name":"modules"}]}""")
    ScanPropValues.newer(directory)(module("paraminfo")) shouldBe Vector.empty
  }

  it should "give a fixed row's values that 1.47's snapshot lacks" in {
    val directory = Files.createTempDirectory("scan-prop")
    val values = snapshotValues(siteInfo.path) ++ Vector("newerinfo", "newerlist")
    snapshotValues(siteInfo.path) should not be empty
    write(directory, siteInfo.path, propFile(siteInfo.path, values))
    ScanPropValues.newer(directory)(siteInfo) shouldBe Vector("newerinfo", "newerlist")
  }

  it should "measure against the 1.47 snapshot, whose siteinfo values a 1.48 crawl lists too" in {
    // sbom is a siteinfo value 1.47 added: a version listing it has no newer value for it
    snapshotValues(siteInfo.path) should contain("sbom")
    val directory = Files.createTempDirectory("scan-prop")
    write(directory, siteInfo.path, propFile(siteInfo.path, snapshotValues(siteInfo.path)))
    ScanPropValues.newer(directory)(siteInfo) shouldBe Vector.empty
  }

  it should "give none for a module whose 1.47 snapshot has no prop parameter" in {
    val directory = Files.createTempDirectory("scan-prop")
    write(directory, "paraminfo", propFile("paraminfo", Vector("modules", "zz")))
    ScanPropValues.newer(directory)(module("paraminfo")) shouldBe Vector.empty
  }

  "read" should "give every module's newer values once, by path" in {
    val directory = Files.createTempDirectory("scan-prop")
    manifest(directory)
    write(
      directory,
      siteInfo.path,
      propFile(siteInfo.path, snapshotValues(siteInfo.path) :+ "newerinfo")
    )
    val read = ScanPropValues.read(directory, Vector(siteInfo, users))
    read shouldBe Some(Map(siteInfo.path -> Vector("newerinfo"), users.path -> Vector.empty))
  }

  it should "give none without the crawl's manifest" in {
    val directory = Files.createTempDirectory("scan-prop")
    write(directory, siteInfo.path, propFile(siteInfo.path, Vector("newerinfo")))
    ScanPropValues.read(directory, Vector(siteInfo)) shouldBe None
  }

  it should "give none, never throw, when a module file is malformed" in {
    val directory = Files.createTempDirectory("scan-prop")
    manifest(directory)
    write(directory, siteInfo.path, "{not json")
    ScanPropValues.read(directory, Vector(siteInfo, users)) shouldBe None
  }

  "available" should "be true only when the crawl's manifest exists" in {
    val directory = Files.createTempDirectory("scan-prop")
    ScanPropValues.available(directory) shouldBe false
    Files.createDirectories(directory.resolve("paraminfo"))
    Files.write(directory.resolve("paraminfo").resolve("scan.json"), "{}".getBytes)
    ScanPropValues.available(directory) shouldBe true
  }
