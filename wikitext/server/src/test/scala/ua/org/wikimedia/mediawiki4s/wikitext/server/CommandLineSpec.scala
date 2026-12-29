package ua.org.wikimedia.mediawiki4s.wikitext.server

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class CommandLineSpec extends AnyFlatSpec with Matchers:

  private def read(args: String*): Command = CommandLine.parse(args.toVector) match
    case Right(command) => command
    case Left(stop)     => fail(stop.text)

  private def refused(args: String*): String = CommandLine.parse(args.toVector) match
    case Right(command) => fail(command.toString)
    case Left(stop)     =>
      stop.helpWanted shouldBe false
      stop.text

  "The command line" should "listen for this computer alone by default" in:
    val command = read("--wiki", "uk.wikipedia.org")
    command.wiki shouldBe "uk.wikipedia.org"
    val server = command.server
    (server.address, server.port) shouldBe ("127.0.0.1", 8100)
    server.hosts shouldBe Set("127.0.0.1", "localhost")
    server.origins shouldBe Origins.Only(Set.empty)
    server.atOnce should be > 0
    command.asksWiki shouldBe false
    read("--wiki", "uk.wikipedia.org", "--ask-wiki").asksWiki shouldBe true

  it should "take the sites that are allowed, one by one or all" in:
    val sites = Vector("https://uk.wikipedia.org", "http://localhost:5173")
    val args = "--wiki" +: "uk.wikipedia.org" +: sites.flatMap(Vector("--allow-origin", _))
    read(args*).server.origins shouldBe Origins.Only(sites.toSet)
    read("--wiki", "uk.wikipedia.org", "--allow-origin", "*").server.origins shouldBe Origins.All

  it should "read a site as a browser writes it" in:
    val sites = Vector("https://UK.wikipedia.org", "https://a.example.org:443", "http://b.org:80")
    val args = "--wiki" +: "uk.wikipedia.org" +: sites.flatMap(Vector("--allow-origin", _))
    read(args*).server.origins shouldBe
      Origins.Only(Set("https://uk.wikipedia.org", "https://a.example.org", "http://b.org"))

  it should "add the names by which the server is called" in:
    val command =
      read("--wiki", "x.example.org", "--listen", "192.0.2.1", "--host", "Render.example")
    command.server.hosts shouldBe Set("127.0.0.1", "localhost", "192.0.2.1", "render.example")

  it should "refuse what cannot be" in:
    refused() should include("--wiki")
    refused("--wiki", "https://uk.wikipedia.org") should include("--wiki")
    refused("--wiki", "x.org", "--port", "70000") should include("--port")
    refused("--wiki", "x.org", "--at-once", "0") should include("--at-once")
    refused("--wiki", "x.org", "--allow-origin", "https://a.org/") should include("--allow-origin")

  it should "tell when its help was asked for" in:
    CommandLine.parse(Vector("--help")).left.map(_.helpWanted) shouldBe Left(true)

  "A started server" should "tell its address, and ask the wiki nothing by itself" in:
    val command = read("--wiki", "wiki.example.org", "--port", "0")
    val server = Main.start(command, _ => ())
    try server.address.toString should fullyMatch regex "http://127\\.0\\.0\\.1:\\d+/w/api\\.php"
    finally server.stop()
