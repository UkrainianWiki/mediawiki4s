package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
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

  "newer" should "give the version's values that 1.43's lack, in the file's order" in {
    val directory = Files.createTempDirectory("scan-prop")
    val values = OracleModules.propValues(users) ++ Vector("tempexpired", "zz")
    write(directory, "query+users", usersFile(values, None))
    ScanPropValues.newer(directory)(users) shouldBe Vector("tempexpired", "zz")
  }

  it should "leave out internal values" in {
    val directory = Files.createTempDirectory("scan-prop")
    val values = OracleModules.propValues(users) ++ Vector("tempexpired", "zz")
    write(directory, "query+users", usersFile(values, Some(Vector("zz"))))
    ScanPropValues.newer(directory)(users) shouldBe Vector("tempexpired")
  }

  it should "give nothing for a missing file, or for a module without a prop parameter" in {
    val directory = Files.createTempDirectory("scan-prop")
    ScanPropValues.newer(directory)(users) shouldBe Vector.empty
    write(directory, "paraminfo", """{"path":"paraminfo","parameters":[{"name":"modules"}]}""")
    ScanPropValues.newer(directory)(module("paraminfo")) shouldBe Vector.empty
  }

  "available" should "be true only when the crawl's manifest exists" in {
    val directory = Files.createTempDirectory("scan-prop")
    ScanPropValues.available(directory) shouldBe false
    Files.createDirectories(directory.resolve("paraminfo"))
    Files.write(directory.resolve("paraminfo").resolve("scan.json"), "{}".getBytes)
    ScanPropValues.available(directory) shouldBe true
  }
