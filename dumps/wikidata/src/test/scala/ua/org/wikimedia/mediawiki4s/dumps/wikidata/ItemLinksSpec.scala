package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.IOException
import java.nio.file.{FileAlreadyExistsException, Files, Path}
import java.time.LocalDate

import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary

import ItemLinks.{About, LeftOut, Progress}
import MadeClaims.*
import MadeItems.{dump, id, property}
import ZstdTesting.zstd

class ItemLinksSpec extends AnyFlatSpec with Matchers:

  private val Day = LocalDate.of(2026, 1, 2)
  private val Name = "wikidata-20260102-all.json"

  private def listed(folder: Path): Set[String] =
    Using.resource(Files.list(folder))(_.iterator.asScala.map(_.getFileName.toString).toSet)

  private def make(
      root: Path,
      bytes: Array[Byte],
      told: Progress => Unit = _ => (),
      together: Int = 100,
      name: String = Name
  ): (Path, About) =
    val from = Files.write(root.resolve(name), bytes)
    val folder = root.resolve("links")
    folder -> ItemLinks.make(ItemDump(from), folder, 2, told, together)

  private def pairs(
      links: ItemLinks,
      property: String,
      others: Boolean = false
  ): Vector[(Int, Int)] =
    val found = Vector.newBuilder[(Int, Int)]
    links.of(id(property), others)((item, value) => found += ((item, value)))
    found.result()

  /** 2,000 items in no order, each with some links, and the links that they should have. */
  private val random = Random(2)
  private val claims: Map[Int, Vector[(Int, Vector[(Int, String)])]] =
    random
      .shuffle((1 to 2000).toVector)
      .map: number =>
        number -> Vector(31, 279, 361, 1000)
          .filter(_ => random.nextBoolean())
          .map(
            _ -> Vector
              .fill(1 + random.nextInt(3))(
                (1 + random.nextInt(9000), if random.nextInt(4) == 0 then "preferred" else "normal")
              )
              .distinctBy(_(0))
          )
      .toMap

  private def sitesOf(number: Int): Vector[String] =
    Vector("ukwiki" -> 2, "zh_min_nanwiki" -> 3, "enwikiquote" -> 700)
      .collect { case (site, every) if number % every == 0 => site }

  private val lines = claims.toVector.map: (number, some) =>
    withClaims(
      number,
      some.map((property, values) => property -> values.map((value, rank) => link(value, rank))),
      sitesOf(number)
    )

  private def expected(property: Int, isBest: Boolean): Vector[(Int, Int)] =
    val found =
      for
        (item, some) <- claims.toVector
        (of, values) <- some
        if of == property
        best = if values.exists(_(1) == "preferred") then "preferred" else "normal"
        (value, rank) <- values
        if (rank == best) == isBest
      yield item -> value
    found.sorted

  private val whole = dump(lines :+ property("P31", "wikibase-item"))

  "The links of a dump" should "come out by property, sorted, however many runs they take" in {
    for together <- Vector(40, 1000, 1000000) do
      temporary: root =>
        val (folder, about) = make(root, whole, together = together)
        val links = ItemLinks.open(folder)
        links.about shouldBe about
        links.properties shouldBe Vector("P31", "P279", "P361", "P1000").map(id)
        for property <- links.properties do
          val number = property.value.drop(1).toInt
          for others <- Vector(false, true) do
            val all = expected(number, !others)
            pairs(links, property.value, others) shouldBe all
            links.count(property, others) shouldBe all.size
        about.dump shouldBe Day
        about.entities shouldBe 2001
        about.isWhole shouldBe true
        about.leftOut shouldBe LeftOut()
        about.best shouldBe links.properties.map(links.count(_)).sum
        about.others shouldBe links.properties.map(links.count(_, others = true)).sum
        links.check()
        listed(root) shouldBe Set(Name, "links")
  }

  "The items of a wiki" should "be those with a page there" in {
    temporary: root =>
      val links = ItemLinks.open(make(root, whole)(0))
      links.sites shouldBe Vector("enwikiquote", "ukwiki", "zh_min_nanwiki")
      for site <- links.sites do
        val items = links.itemsOn(site)
        val all = (1 to 2000).filter(sitesOf(_).contains(site))
        items.size shouldBe all.size
        (0 to 2001).filter(items.contains) shouldBe all
      links.itemsOn("ukwiki").contains(-31) shouldBe false
      links.itemsOn("dewiki").size shouldBe 0
      links.itemsOn("dewiki").contains(2) shouldBe false
  }

  "A property without links" should "have none, and an item be no property" in {
    temporary: root =>
      val links = ItemLinks.open(make(root, whole)(0))
      links.count(id("P5")) shouldBe 0
      pairs(links, "P5") shouldBe Vector.empty
      an[IllegalArgumentException] should be thrownBy links.count(id("Q5"))
      an[IllegalArgumentException] should be thrownBy pairs(links, "Q5")
  }

  "A failure of the caller" should "stay what it is" in {
    temporary: root =>
      val links = ItemLinks.open(make(root, whole)(0))
      val mine = IOException("no room")
      the[IOException] thrownBy links.of(id("P31"))((_, _) =>
        throw mine
      ) should be theSameInstanceAs
        mine
  }

  "Links of a property's page" should "not be among those of the items" in {
    val claims = s""""claims":{"P31":[${link(5)}]}"""
    val line = property("P7", "string").replace(""""claims":{}""", claims)
    temporary: root =>
      val (folder, about) =
        make(root, dump(Vector(line, withClaims(7, Vector(31 -> Seq(link(6)))))))
      pairs(ItemLinks.open(folder), "P31") shouldBe Vector((7, 6))
      about.entities shouldBe 2
  }

  "What is left out" should "be counted for the whole dump" in {
    val claims = Vector(31 -> Seq(link(5, "deprecated"), statement(without("novalue"))))
    temporary: root =>
      val (_, about) = make(root, dump((1 to 3000).map(withClaims(_, claims))))
      about.leftOut shouldBe LeftOut(deprecated = 3000, noValue = 3000)
      about.best shouldBe 0
  }

  "An item that the dump has twice" should "have the links of its first line" in {
    // Far enough from one another to be read in other parts of the file, and near
    val first = withClaims(5000, Vector(31 -> Seq(link(1))), Vector("ukwiki"))
    val second = withClaims(5000, Vector(31 -> Seq(link(2)), 279 -> Seq(link(3))), Vector("dewiki"))
    val far =
      Vector.tabulate(4000)(n => withClaims(n + 1, Vector(18 -> Seq(statement(text("x" * 1000))))))
    for between <- Vector(Vector.empty, far) do
      temporary: root =>
        val (folder, about) = make(root, dump((first +: between) :+ second))
        val links = ItemLinks.open(folder)
        about.entities shouldBe between.size + 1
        links.properties shouldBe Vector(id("P31"))
        pairs(links, "P31") shouldBe Vector((5000, 1))
        links.sites shouldBe Vector("ukwiki")
  }

  "A dump that is cut short" should "give what is there of it, and say so" in {
    temporary: root =>
      val (folder, about) = make(root, zstd(whole).dropRight(2000), name = s"$Name.zst")
      about.isWhole shouldBe false
      ItemLinks.open(folder).about.isWhole shouldBe false
  }

  "How far it is" should "be told" in {
    temporary: root =>
      val told = Vector.newBuilder[Progress]
      val (_, about) = make(root, whole, told += _)
      told.result() shouldBe Vector(
        Progress.Reading(whole.length, whole.length, 2001, about.best + about.others, 0),
        Progress.Joining
      )
  }

  "A folder that is there" should "not be written over" in {
    temporary: root =>
      Files.writeString(Files.createDirectory(root.resolve("links")).resolve("mine"), "mine"): Unit
      a[FileAlreadyExistsException] should be thrownBy make(root, whole, _ => fail("it reads"))
      listed(root) shouldBe Set(Name, "links")
      listed(root.resolve("links")) shouldBe Set("mine")
  }

  "Nothing" should "be left when it is interrupted or fails" in {
    val stages = Vector[Progress => Boolean](_ == Progress.Joining, _ != Progress.Joining)
    for stage <- stages do
      temporary: root =>
        an[InterruptedException] should be thrownBy
          make(root, whole, told => if stage(told) then Thread.currentThread.interrupt())
        Thread.interrupted() shouldBe false
        listed(root) shouldBe Set(Name)
    val broken = Vector(
      lines(0).replace(""""rank":"normal"""", """"rank":"no"""") -> "in JSON",
      withClaims(1, Vector(31 -> Seq(link(5))), Vector("../x")) -> "wiki",
      withClaims(1, Vector.empty).replace(""""claims":{},""", "") -> "in JSON",
      "x" -> "no entity"
    )
    for (line, what) <- broken do
      temporary: root =>
        val failure = the[DumpError.Damaged] thrownBy make(root, dump(lines :+ line))
        failure.what should startWith(s"$Name: ")
        failure.what should include(what)
        // The bracket is the first line
        failure.what should endWith(s", line ${lines.size + 2}")
        listed(root) shouldBe Set(Name)
    temporary: root =>
      a[DumpError.NoFile] should be thrownBy
        ItemLinks.make(ItemDump(root.resolve(Name)), root.resolve("links"), 2, _ => ())
      listed(root) shouldBe Set.empty
  }

  "A damaged folder" should "be told when it is opened, read or checked" in {
    temporary: root =>
      val (folder, _) = make(root, whole)
      val files = listed(folder)
      files should have size (4 + 3 + 1)
      for name <- files do
        val file = folder.resolve(name)
        val bytes = Files.readAllBytes(file)
        withClue(s"$name: "):
          Files.write(file, bytes.dropRight(1)): Unit
          a[DumpError.Damaged] should be thrownBy ItemLinks.open(folder)
          for at <- (0 until bytes.length by 1 + bytes.length / 15) :+ (bytes.length - 1) do
            Files.write(file, bytes.updated(at, (bytes(at) ^ 4).toByte)): Unit
            withClue(s"at $at: "):
              a[DumpError.Damaged] should be thrownBy:
                val links = ItemLinks.open(folder)
                for
                  property <- links.properties
                  others <- Vector(false, true)
                do pairs(links, property.value, others)
                links.sites.foreach(links.itemsOn(_).size)
              a[DumpError.Damaged] should be thrownBy ItemLinks.open(folder).check()
          Files.delete(file)
          a[DumpError.NoFile] should be thrownBy ItemLinks.open(folder)
          Files.write(file, bytes): Unit
      ItemLinks.open(folder).check()
      a[DumpError.NoFile] should be thrownBy ItemLinks.open(root.resolve("none"))
  }
