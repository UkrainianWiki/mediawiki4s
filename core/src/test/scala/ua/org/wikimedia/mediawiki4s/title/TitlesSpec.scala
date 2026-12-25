package ua.org.wikimedia.mediawiki4s.title

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given

class TitlesSpec extends AnyFlatSpec with Matchers:

  private def page[A](a: A)(using form: PageForm[A]): PageTitle = form.title(a)
  private def fileName[A](a: A)(using form: FileForm[A]): FileName = form.name(a)
  private def fileTitle[A](a: A)(using form: FileForm[A]): FileTitle = form.title(a)
  private def categoryName[A](a: A)(using form: CategoryForm[A]): CategoryName = form.name(a)
  private def categoryTitle[A](a: A)(using form: CategoryForm[A]): CategoryTitle = form.title(a)
  private def pages[A](as: A*)(using form: PageForm[A]): Seq[PageTitle] = as.map(form.title)

  "PageTitle" should "read an underscore as a space and fold nothing else" in {
    PageTitle("Main_Page") shouldBe PageTitle("Main Page")
    PageTitle("Main_Page").hashCode shouldBe PageTitle("Main Page").hashCode
    PageTitle("Main_Page").value shouldBe "Main Page"
    PageTitle("main Page") should not be PageTitle("Main Page")
    Map(PageTitle("Main_Page") -> 1).get(PageTitle("Main Page")) shouldBe Some(1)
    TitleText("A_b") shouldBe TitleText("A b")
    FileName("A_b.jpg") shouldBe FileName("A b.jpg")
    CategoryName("Example_files") shouldBe CategoryName("Example files")
  }

  "TitleText, FileName and CategoryName" should "be map keys whatever the underscores" in {
    Map(TitleText("Main_Page") -> 1).get(TitleText("Main Page")) shouldBe Some(1)
    Map(FileName("A_b.jpg") -> 1).get(FileName("A b.jpg")) shouldBe Some(1)
    Map(CategoryName("Example_files") -> 1).get(CategoryName("Example files")) shouldBe Some(1)
  }

  "TitleText.inMain" should "be the title of the main namespace's page, which has no prefix" in {
    TitleText("Main_Page").inMain shouldBe PageTitle("Main Page")
    TitleText("Star Wars: X").inMain shouldBe PageTitle("Star Wars: X")
  }

  "File and Category" should "hold the canonical prefix" in {
    File("Example.jpg").value shouldBe "File:Example.jpg"
    Category("Example_files").value shouldBe "Category:Example files"
    (File("Example.jpg"): PageTitle) shouldBe PageTitle("File:Example.jpg")
    PageTitle("File:Example.jpg") shouldBe File("Example.jpg")
    FileName("Example.jpg").title shouldBe File("Example.jpg")
    File("Example.jpg").name shouldBe FileName("Example.jpg")
    CategoryName("Example files").title shouldBe Category("Example files")
    Category("Example files").name shouldBe CategoryName("Example files")
  }

  "asFile and asCategory" should "narrow only in their namespace, at the first colon" in {
    PageTitle("Файл:Приклад.jpg").asFile(Namespace.File) shouldBe Some(File("Приклад.jpg"))
    PageTitle("File:A:b.jpg").asFile(Namespace.File) shouldBe Some(File("A:b.jpg"))
    PageTitle("Star Wars: X").asFile(Namespace.Main) shouldBe None
    PageTitle("Категорія:Приклад").asCategory(Namespace.Category) shouldBe
      Some(Category("Приклад"))
    PageTitle("Категорія:Приклад").asCategory(Namespace.File) shouldBe None
  }

  "the forms" should "send the form a parameter needs" in {
    page(PageTitle("Main Page")) shouldBe PageTitle("Main Page")
    page(FileName("Example.jpg")) shouldBe File("Example.jpg")
    page(File("Example.jpg")) shouldBe File("Example.jpg")
    page(CategoryName("Example files")) shouldBe Category("Example files")
    fileName(File("Example.jpg")) shouldBe FileName("Example.jpg")
    fileName(FileName("Example.jpg")) shouldBe FileName("Example.jpg")
    fileTitle(FileName("Example.jpg")) shouldBe File("Example.jpg")
    categoryName(Category("Example files")) shouldBe CategoryName("Example files")
    categoryTitle(CategoryName("Example files")) shouldBe Category("Example files")
    pages(PageTitle("Main Page"), File("Example.jpg")) shouldBe
      Seq(PageTitle("Main Page"), PageTitle("File:Example.jpg"))
  }

  they should "refuse what does not convert exactly" in {
    typeCheckErrors("""page("Example")""") should not be empty
    typeCheckErrors("""fileName(PageTitle("File:Example.jpg"))""") should not be empty
    typeCheckErrors("""categoryName(File("Example.jpg"))""") should not be empty
    typeCheckErrors("""page(TitleText("Example"))""") should not be empty
  }

  "equality" should "compare a title only with a title of its family" in {
    typeCheckErrors("""PageTitle("Example") == "Example"""") should not be empty
    typeCheckErrors("""PageTitle("Example") == TitleText("Example")""") should not be empty
    typeCheckErrors("""FileName("Example.jpg") == File("Example.jpg")""") should not be empty
  }

  "IdCodecs" should "read a fixed-namespace title in the canonical form" in {
    upickle.default.read[CategoryTitle](""""Категорія:Приклад"""") shouldBe Category("Приклад")
    upickle.default.read[FileTitle](""""Файл:Приклад.jpg"""") shouldBe File("Приклад.jpg")
    upickle.default.read[PageTitle](""""Main_Page"""") shouldBe PageTitle("Main Page")
    upickle.default.write(PageTitle("Main Page")) shouldBe """"Main Page""""
    upickle.default.read[FileName](""""A_b.jpg"""") shouldBe FileName("A b.jpg")
    upickle.default.read[TitleText](""""A_b"""") shouldBe TitleText("A b")
    upickle.default.read[CategoryName](""""A_b"""") shouldBe CategoryName("A b")
  }

  "Title" should "name the user of a user page and its subpages" in {
    import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
    Title(Namespace.UserTalk, TitleText("192.0.2.5/Archive")).user shouldBe
      Some(UserTarget.Ip("192.0.2.5"))
    Title(Namespace.User, TitleText("Example_User/Sandbox")).user shouldBe
      Some(UserTarget.Name(UserName("Example User")))
    Title(Namespace.Main, TitleText("Example")).user shouldBe None
  }

  it should "give a page's talk page and a talk page's subject" in {
    Title(Namespace.User, TitleText("Example")).talk shouldBe
      Some(Title(Namespace.UserTalk, TitleText("Example")))
    Title(Namespace.Main, TitleText("Example")).talk shouldBe
      Some(Title(Namespace.Talk, TitleText("Example")))
    Title(Namespace.Talk, TitleText("Example")).talk shouldBe None
    Title(Namespace.Special, TitleText("Log")).talk shouldBe None
    Title(Namespace.Main, TitleText("Example"), None, Some("w")).talk shouldBe None
    Title(Namespace.UserTalk, TitleText("Example")).subject shouldBe
      Title(Namespace.User, TitleText("Example"))
    Title(Namespace.File, TitleText("Example.jpg"), Some("x")).subject shouldBe
      Title(Namespace.File, TitleText("Example.jpg"))
  }

  "UserName" should "give its user page and talk page" in {
    import ua.org.wikimedia.mediawiki4s.user.UserName
    UserName("Example_User").page shouldBe PageTitle("User:Example User")
    UserName("Example_User").talkPage shouldBe PageTitle("User talk:Example User")
  }
