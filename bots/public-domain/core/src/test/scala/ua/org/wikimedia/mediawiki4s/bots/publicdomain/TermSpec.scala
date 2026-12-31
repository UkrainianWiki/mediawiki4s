package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikibase.model.TimePrecision

/** The rules of Article 31 on made-up people, for the list of 2027. */
class TermSpec extends AnyFlatSpec with Matchers:

  private val Year = 2027
  private val Link = "https://example.org/source"

  private def item(number: Int): EntityId = EntityId.parse(s"Q$number").get

  private val Id = item(101)
  private val Other = item(102)

  private def died(year: Int, precision: Int = TimePrecision.Year): DeathDate =
    DeathDate(year, precision)

  private def author(
      dates: Vector[DeathDate],
      sources: Vector[Source] = Vector.empty,
      occupations: Vector[String] = Vector.empty
  ): Person =
    Person(
      item = Id,
      labels = Map("uk" -> "Приклад Автор"),
      description = None,
      names = Vector("Приклад Автор"),
      article = None,
      wikisource = None,
      born = None,
      died = dates,
      occupations =
        occupations.map(id => Named(EntityId.parse(id).get, label = None, article = None)),
      works = Vector.empty,
      commonsCategory = None,
      commonsCreator = None,
      esu = None,
      vue = None,
      sitelinks = 0,
      views = 0L,
      sources = sources
    )

  private def wikisource(year: Int): Source =
    Source.WikisourceAuthor(PageTitle("Автор:Приклад"), Some(year))

  private def hint(year: Int): Source = Source.WikipediaHint(PageTitle("Приклад"), year)

  private def verdict(person: Person, decisions: Decision*): Verdict =
    Term.verdict(person, decisions.toVector, Year)

  private def review(reasons: Reason*): Status = Status.Review(reasons.toVector)

  "a list" should "list an author who died in 1956" in {
    verdict(author(Vector(died(1956)))) shouldBe
      Verdict(Some(2027), Some(Basis.Death(1956)), Status.Listed, Vector.empty)
  }

  it should "list an author who died in 1937 and was rehabilitated in 1956" in {
    verdict(author(Vector(died(1937)), Vector(wikisource(1956)))) shouldBe
      Verdict(Some(2027), Some(Basis.Rehabilitation(1956)), Status.Listed, Vector.empty)
  }

  it should "leave out an author rehabilitated after death in a later year" in {
    val later = verdict(author(Vector(died(1956))), Decision.Rehabilitated(Id, 1960, Link))
    later.status shouldBe Status.OtherYear(2031)
    later.basis shouldBe Some(Basis.Rehabilitation(1960))
  }

  it should "apply the death rule to one rehabilitated in life" in {
    verdict(author(Vector(died(1956)), Vector(wikisource(1955)))) shouldBe
      Verdict(
        Some(2027),
        Some(Basis.Death(1956)),
        Status.Listed,
        Vector(Note.RehabilitatedInLife(1955))
      )
  }

  it should "call a decade too vague" in {
    val vague = verdict(author(Vector(died(1950, TimePrecision.Decade))))
    vague shouldBe Verdict(None, None, review(Reason.VagueDeathDate), Vector.empty)
  }

  it should "say that there is no death date" in {
    verdict(author(Vector.empty)).status shouldBe review(Reason.NoDeathDate)
  }

  it should "take the year of the death category where the item has none" in {
    verdict(author(Vector.empty, Vector(Source.DiedCategory(1956)))).status shouldBe Status.Listed
  }

  it should "report disagreeing death years" in {
    verdict(author(Vector(died(1955)), Vector(Source.DiedCategory(1956)))).status shouldBe
      review(Reason.DeathDatesDisagree(Vector(1955, 1956)))
  }

  it should "report disagreeing rehabilitation years" in {
    val person = author(Vector(died(1937)), Vector(wikisource(1957), wikisource(1956)))
    verdict(person).status shouldBe review(Reason.RehabilitationsDisagree(Vector(1956, 1957)))
  }

  it should "let a rehabilitation decision win over Wikisource" in {
    val person = author(Vector(died(1937)), Vector(wikisource(1960)))
    verdict(person, Decision.Rehabilitated(Id, 1956, Link)).status shouldBe Status.Listed
  }

  it should "hold an unsourced rehabilitation for review" in {
    val person = author(Vector(died(1937)), Vector(hint(1956)))
    verdict(person) shouldBe
      Verdict(None, None, review(Reason.RehabilitationUnsourced(1956)), Vector.empty)
  }

  it should "hold a posthumously rehabilitated author with no year" in {
    val person = author(Vector(died(1956)), Vector(Source.PosthumouslyRehabilitated))
    verdict(person).status shouldBe review(Reason.RehabilitatedAfterDeathUnknown)
  }

  it should "not hold one who died in another year for an unknown rehabilitation" in {
    val person = author(Vector(died(1937)), Vector(Source.PosthumouslyRehabilitated))
    verdict(person).status shouldBe Status.OtherYear(2008)
  }

  it should "let a decision settle a death year" in {
    val person = author(Vector(died(1955)), Vector(Source.DiedCategory(1956)))
    verdict(person, Decision.Died(Id, 1956, Link)).status shouldBe Status.Listed
  }

  it should "take an unsourced rehabilitation year of a person it is told to include" in {
    val person = author(Vector(died(1937)), Vector(hint(1956)))
    val included = verdict(person, Decision.Include(Id, Link))
    included.status shouldBe Status.Listed
    included.basis shouldBe Some(Basis.Rehabilitation(1956))
  }

  it should "apply the death rule to one included whose rehabilitation year is unknown" in {
    val person = author(Vector(died(1956)), Vector(Source.PosthumouslyRehabilitated))
    val included = verdict(person, Decision.Include(Id, Link))
    included.status shouldBe Status.Listed
    included.basis shouldBe Some(Basis.Death(1956))
  }

  it should "not clear a reason about the death date by including a person" in {
    val person = author(Vector(died(1950, TimePrecision.Decade)))
    verdict(person, Decision.Include(Id, Link)).status shouldBe review(Reason.VagueDeathDate)
  }

  it should "exclude by decision" in {
    verdict(author(Vector(died(1956))), Decision.Exclude(Id, "not an author")) shouldBe
      Verdict(None, None, Status.Excluded("not an author"), Vector.empty)
  }

  it should "pass over a decision on another item" in {
    verdict(author(Vector(died(1956))), Decision.Exclude(Other, "not an author")).status shouldBe
      Status.Listed
  }

  it should "give no note for a rehabilitation in the year of the death" in {
    verdict(author(Vector(died(1956)), Vector(wikisource(1956)))) shouldBe
      Verdict(Some(2027), Some(Basis.Death(1956)), Status.Listed, Vector.empty)
  }

  it should "leave out one who died in 1956 and whom uk.wikisource rehabilitates later" in {
    val later =
      verdict(author(Vector(died(1956)), Vector(Source.DiedCategory(1956), wikisource(1958))))
    later shouldBe
      Verdict(Some(2029), Some(Basis.Rehabilitation(1958)), Status.OtherYear(2029), Vector.empty)
  }

  it should "hold one who died in 1956 whose uk.wikisource field writes no year" in {
    val undated = Source.WikisourceAuthor(PageTitle("Автор:Приклад"), None)
    verdict(author(Vector(died(1956)), Vector(undated))).status shouldBe
      review(Reason.RehabilitatedAfterDeathUnknown)
    verdict(author(Vector(died(1937)), Vector(undated))).status shouldBe Status.OtherYear(2008)
  }

  it should "hold one who died in 1956 for a hint of a later rehabilitation" in {
    val person =
      author(Vector(died(1956)), Vector(Source.PosthumouslyRehabilitated, hint(1956), hint(1958)))
    verdict(person).status shouldBe review(Reason.RehabilitationUnsourced(1958))
    val included = verdict(person, Decision.Include(Id, Link))
    included.status shouldBe Status.OtherYear(2029)
  }

  it should "pass over a hint that does not touch the list's year" in {
    val person =
      author(Vector(died(1937)), Vector(Source.PosthumouslyRehabilitated, hint(1937), hint(1989)))
    verdict(person).status shouldBe Status.OtherYear(2008)
    val hinted = author(Vector(died(1937)), Vector(hint(1937), hint(1956)))
    verdict(hinted, Decision.Include(Id, Link)).basis shouldBe Some(Basis.Rehabilitation(1956))
  }

  it should "hold a row whose hint disagrees with uk.wikisource" in {
    val person = author(Vector(died(1956)), Vector(wikisource(1956), hint(1957)))
    verdict(person).status shouldBe review(Reason.RehabilitationsDisagree(Vector(1956, 1957)))
    verdict(person, Decision.Rehabilitated(Id, 1956, Link)) shouldBe
      Verdict(Some(2027), Some(Basis.Death(1956)), Status.Listed, Vector.empty)
    verdict(author(Vector(died(1956)), Vector(wikisource(1958)))).status shouldBe
      Status.OtherYear(2029)
  }

  it should "take the category's year where the item's date is vague" in {
    val person = author(Vector(died(1950, TimePrecision.Decade)), Vector(Source.DiedCategory(1956)))
    verdict(person) shouldBe
      Verdict(Some(2027), Some(Basis.Death(1956)), Status.Listed, Vector.empty)
  }

  it should "count a uk.wikisource rehabilitation after a decided death" in {
    val person = author(Vector(died(1935)), Vector(Source.DiedCategory(1937), wikisource(1956)))
    verdict(person, Decision.Died(Id, 1937, Link)) shouldBe
      Verdict(Some(2027), Some(Basis.Rehabilitation(1956)), Status.Listed, Vector.empty)
    verdict(person).status shouldBe review(Reason.DeathDatesDisagree(Vector(1935, 1937)))
  }

  it should "exclude a row for review and one it is also told to include" in {
    val excluded = Verdict(None, None, Status.Excluded("not an author"), Vector.empty)
    verdict(author(Vector.empty), Decision.Exclude(Id, "not an author")) shouldBe excluded
    verdict(
      author(Vector(died(1956))),
      Decision.Include(Id, Link),
      Decision.Exclude(Id, "not an author")
    ) shouldBe excluded
  }

  it should "note films without leaving the row out" in {
    val director = verdict(author(Vector(died(1956)), occupations = Vector("Q2526255")))
    director.status shouldBe Status.Listed
    director.notes shouldBe Vector(Note.Films)
  }

  it should "note translations" in {
    verdict(author(Vector(died(1956)), occupations = Vector("Q333634"))).notes shouldBe
      Vector(Note.Translations)
  }

  it should "note a performer only when every occupation is a performer's" in {
    val singerAndActor = author(Vector(died(1956)), occupations = Vector("Q177220", "Q33999"))
    verdict(singerAndActor).notes shouldBe Vector(Note.Performer)
    val singerAndTranslator =
      author(Vector(died(1956)), occupations = Vector("Q177220", "Q333634"))
    verdict(singerAndTranslator).notes shouldBe Vector(Note.Translations)
  }
