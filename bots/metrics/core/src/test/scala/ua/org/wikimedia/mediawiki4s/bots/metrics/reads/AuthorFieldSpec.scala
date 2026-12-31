package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.AccountName

class AuthorFieldSpec extends AnyFlatSpec with Matchers:

  private val Example = Some("ExampleUser")

  /** A file page whose author parameter, the pipe and the name included, is `author`. */
  private def page(author: String): String =
    Vector(
      "== {{int:filedesc}} ==",
      "{{Information",
      "|description={{en|1=An example, by [[User:DescribedUser]]}}",
      author,
      "|source={{own}} [[User:SourceUser|Source]]",
      "}}",
      "[[User:FooterUser]]",
      "[[Category:Example files]]"
    ).mkString("\n")

  /** The account of a link by the names of two languages, as a wiki would tell it. */
  private def userOf(target: String): Option[String] =
    val Link = """(?iu)\s*:?(?:(?:uk|de|w|commons):)*\s*(?:user|користувач)\s*:([^/#]*).*""".r
    target match
      case Link(name) => AccountName.normal(name)
      case _          => None

  private def in(wikitext: String): Option[String] = AuthorField.account(wikitext)(userOf)

  private def of(author: String): Option[String] = in(page(author))

  "AuthorField" should "give the account of a user link" in {
    of("|author=[[User:ExampleUser|Example]]") shouldBe Example
    of("|author=[[User:ExampleUser]]") shouldBe Example
    of("| Author = Photo by [[ user : exampleUser#Works | Example ]], 2025") shouldBe Example
    of("|author=[[User:Example_User]]") shouldBe Some("Example User")
  }

  it should "give the account of a user template" in {
    of("|Author = {{U|ExampleUser}}") shouldBe Example
    of("|author={{user|1=ExampleUser}}") shouldBe Example
    of("|author={{Template:U|ExampleUser}}") shouldBe Example
    of("|author={{ template : User_at_project |ExampleUser|wikipedia|uk}}") shouldBe Example
    of("|author={{user at project|ExampleUser|wikipedia|uk}}") shouldBe Example
    of("|author={{User_at_project\n| ExampleUser\n| wikipedia | uk }}") shouldBe Example
  }

  it should "read the characters that a name has as codes" in {
    val two = Some("Example User")
    for link <- Vector(
        "User:Example%20User",
        "User%3AExample_User",
        "User&#58;Example User",
        "User&colon;Example&#x20;User",
        "User:Example%26%2332%3BUser",
        ":uk:%D0%9A%D0%BE%D1%80%D0%B8%D1%81%D1%82%D1%83%D0%B2%D0%B0%D1%87:Example%20User/Photos"
      )
    do withClue(link)(of(s"|author=[[$link|E]]") shouldBe two)
    of("|author={{U|Example&nbsp;User}}") shouldBe two
    of("|author={{User|Example%20User}}") shouldBe two
    of("|author={{User&#58;Example User/Credit}}") shouldBe two
    of("|author=[[User:AT%26T]] {{U|OtherUser}}") shouldBe Some("AT&T")
    of("|author=[[User:100%]]") shouldBe Some("100%")
  }

  it should "give the account whose user page is transcluded as a credit" in {
    of("|author={{User:ExampleUser/author}}") shouldBe Example
    of("|author={{User:ExampleUser/Credit}}") shouldBe Example
    of("|author={{ user:exampleUser/Credit | year = 2025 }}") shouldBe Example
    of("|author={{Користувач:ExampleUser/Credit}}") shouldBe Example
    of("|author={{User}} {{U}} {{Template:User}}") shouldBe None
  }

  it should "give the account of a link to another wiki and to a subpage" in {
    of("|author=[[:uk:Користувач:ExampleUser/Photos]]") shouldBe Example
  }

  it should "give the first account, whatever is before it" in {
    of(
      "|author=[[Example article]] {{Unknown|author}} {{en|1=[[User:ExampleUser]]}} {{U|OtherUser}}"
    ) shouldBe Example
  }

  it should "read the author's text up to the next pipe or the end, as the page shows it" in {
    of("|author=Example | [[User:ExampleUser]]") shouldBe None
    of("|author=[[User:ExampleUser|Example]] | [[User:OtherUser]]") shouldBe Example
    in("{{Information|author={{U|ExampleUser}}}}") shouldBe Example
    in("{{Information|author=Example}} {{U|ExampleUser}}") shouldBe None
  }

  it should "not be led astray by a bracket that closes nothing" in {
    in("{{Information|description=An example]]|author=[[User:ExampleUser]]}}") shouldBe Example
    in("{{Information|description=[[An example]]]]|author=[[User:ExampleUser]]}}") shouldBe Example
  }

  it should "read past the comments in names and arguments" in {
    of("|<!-- who -->author=[[User:ExampleUser]]") shouldBe Example
    of("|author<!-- who -->=[[User:ExampleUser]]") shouldBe Example
    of("|author={{U|<!-- who -->ExampleUser}}") shouldBe Example
    of("|author={{User:ExampleUser<!-- who -->/Credit}}") shouldBe Example
    of("|author=Someone<ref>[[User:<!-- who -->ExampleUser]]</ref>") shouldBe Example
  }

  it should "take no markup in a user template's argument for a name" in {
    of("|author={{U|[[User:ExampleUser]]}}") shouldBe Example
    of("|author={{user at project|[[User:ExampleUser|E]]|wikipedia|de}}") shouldBe Example
    of("|author={{U|ExampleUser {{flag|x}}}}") shouldBe Example
    of("|author={{U|<br>}}") shouldBe None
  }

  it should "give the argument that the wiki would show" in {
    of("|author={{U|lang=de|ExampleUser}}") shouldBe Example
    of("|author={{U|OtherUser|1=ExampleUser}}") shouldBe Example
    of("|author=<nowiki>[[User:OtherUser]]</nowiki> [[User:ExampleUser]]") shouldBe Example
    of("|author=Someone<ref>[[User:ExampleUser]]</ref>") shouldBe Example
  }

  it should "read a page however deep its templates are" in {
    val depth = 20000
    of("|author=[[User:ExampleUser]]" + "{{a|" * depth + "}}" * depth) shouldBe Example
  }

  it should "give none for a template that is never closed, which the wiki shows as text" in {
    in("{{information|author=[[User:ExampleUser]]") shouldBe None
    in("{{information|author=[[User:ExampleUser") shouldBe None
    // The first [[ is open, so the }} ends nothing.
    in("{{Information|description=[[An example|author=[[User:ExampleUser]]}}") shouldBe None
  }

  it should "give none for an author that the wiki shows as it is written" in {
    of("|author=<nowiki>[[User:ExampleUser]] {{U|ExampleUser}}</nowiki>") shouldBe None
    of("|author=[[User:ExampleUser") shouldBe None
    of("|author=[[User:ExampleUser\t]]") shouldBe None
  }

  it should "read on after a tag that is never closed, which the wiki shows as text" in {
    in("{{Information|description=An <ref>example|author=[[User:ExampleUser]]}}") shouldBe Example
    of("|author=An <nowiki>example [[User:ExampleUser]]") shouldBe Example
  }

  it should "find the template inside another one, and not another of a longer name" in {
    in("{{Box|{{ Information <!-- x -->\n|author={{U|ExampleUser}}}}}}") shouldBe
      Example
    in("{{Information field|author={{U|ExampleUser}}}}") shouldBe None
  }

  it should "ask of no target after the first that is an account" in {
    val asked = Vector.newBuilder[String]
    val text = page("|author=[[Example article]] [[User:ExampleUser]] [[:de:Benutzer:Other]]")
    AuthorField.account(text) { target =>
      asked += target
      userOf(target)
    } shouldBe Example
    asked.result() shouldBe Vector("Example article", "User:ExampleUser")
  }

  it should "ask of a target without the blanks around it" in {
    val asked = Vector.newBuilder[String]
    val text = page("|author={{\nUser:Example_User/Credit\n|year=2025}} [[ User:OtherUser ]]")
    AuthorField.account(text) { target =>
      asked += target
      None
    } shouldBe None
    asked.result() shouldBe Vector("User:Example_User/Credit", "User:OtherUser")
  }

  it should "give none for an author who is no account" in {
    of("|author=Example Author") shouldBe None
    of("|author=") shouldBe None
    of("|author={{Unknown|author}}") shouldBe None
    of("|author=[[Example article|User:ExampleUser]]") shouldBe None
    of("|author=[[Category:User:ExampleUser]]") shouldBe None
    of("|author=[[User:]] {{U| }}") shouldBe None
    of("|author=<!-- [[User:ExampleUser]] --> Example") shouldBe None
  }

  it should "give none without the template or the parameter" in {
    in("") shouldBe None
    in("author=[[User:ExampleUser]]") shouldBe None
    in("{{Artwork|author=[[User:ExampleUser]]}}") shouldBe None
    of("|other=[[User:ExampleUser]]") shouldBe None
    in(
      "{{Information|description={{Quote|author=[[User:ExampleUser]]}}|source=x}}"
    ) shouldBe None
  }
