package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static ua.org.wikimedia.caller.Refusals.assertRefusesNull;

import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.SiteInfoException;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/**
 * A wiki of its site information, by hand and the English one. That each names pages and has words
 * as the Scala classes do is in {@code WikiSpec}.
 */
class WikiTest {

  /** Checks that an answer is refused in few words, with {@code told} among them. */
  private static void assertRefuses(String json, String told) {
    String message =
        assertThrows(SiteInfoException.class, () -> Wiki.ofSiteInfo(json)).getMessage();
    assertTrue(message.length() < 300, () -> "too long: " + message);
    assertTrue(message.contains(told), message);
  }

  // Of its site information

  @Test
  void findsARedirectByTheWikisOwnWord() {
    SiteInfo ukrainian =
        SiteInfo.EXAMPLE.with(
            "magicwords",
            """
            [{"name": "redirect", "aliases": ["#ПЕРЕНАПРАВЛЕННЯ", "#REDIRECT"],
              "case-sensitive": false}]""");
    Wiki wiki = Wiki.ofSiteInfo(ukrainian.json());
    assertEquals(Optional.of("Приклад"), wiki.redirect("#перенаправлення [[приклад]]"));
    assertEquals(Optional.empty(), wiki.redirect("[[приклад]]"));
  }

  @Test
  void knowsTheOtherWikisWhenTheAnswerNamesThem() {
    SiteInfo answer = SiteInfo.EXAMPLE.with("interwikimap", "[{\"prefix\": \"w\"}]");
    assertEquals(Optional.of("w:example"), Wiki.ofSiteInfo(answer.json()).title("W:example"));
    assertEquals(
        Optional.of("W:example"), Wiki.ofSiteInfo(SiteInfo.EXAMPLE.json()).title("w:example"));
  }

  @Test
  void takesNoNoticeOfWarningsAndOfSectionsThatItDoesNotKnow() {
    String json =
        """
        {"batchcomplete": true, "warnings": {"query": {"warnings": "example"}}, "query": %s}"""
            .formatted(SiteInfo.EXAMPLE.with("statistics", "{\"pages\": 1}").query());
    assertEquals(Optional.of("Example"), Wiki.ofSiteInfo(json).title("example"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          {"error":{"code":"readapidenied","info":"x"}} | readapidenied
          {"errors":[{"code":"readapidenied"}]}         | readapidenied
          {"error":"x"}                                 | error
          """)
  void refusesAnAnswerThatIsAnErrorWithItsCode(String json, String told) {
    assertRefuses(json, told);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "general",
        "namespaces",
        "namespacealiases",
        "magicwords",
        "functionhooks",
        "variables",
        "extensiontags",
        "protocols"
      })
  void refusesAnAnswerThatLacksASectionAndNamesIt(String section) {
    assertRefuses(SiteInfo.EXAMPLE.without(section).json(), "siprop=" + section);
  }

  @Test
  void refusesAnAnswerWithoutTheQuery() {
    assertRefuses("{\"batchcomplete\":true}", "query");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          namespaces | {"0": 1}                                                | namespaces
          namespaces | {"0": {"case": "first-letter", "name": ""}}             | id
          namespaces | {"0": {"id": "0", "case": "first-letter", "name": ""}}  | id
          namespaces | {"0": {"id": 0.5, "case": "first-letter", "name": ""}}  | id
          namespaces | {"0": {"id": 0, "case": "first-letter"}}                | '''name'''
          magicwords | [{"name": "if", "aliases": "x", "case-sensitive": true}] | aliases
          variables  | {}                                                      | variables
          protocols  | [1]                                                     | protocols
          """)
  void refusesASectionInAnotherFormAndTellsWhere(String section, String json, String told) {
    assertRefuses(SiteInfo.EXAMPLE.with(section, json).json(), told);
  }

  @Test
  void refusesATextThatIsCutAnywhere() {
    String json = SiteInfo.EXAMPLE.json();
    for (int end = 0; end < json.length(); end++) {
      assertRefuses(json.substring(0, end), "");
    }
    assertRefuses(json + "}", "JSON");
  }

  static Stream<Arguments> hostileJson() {
    String digits = "9".repeat(1_000_000);
    String namespaces =
        """
        {"0": {"id": %s, "case": "first-letter", "name": ""}}""".formatted(digits);
    return Stream.of(
        argumentSet("lists", "[".repeat(1_000_000), "JSON"),
        argumentSet("objects", "{\"a\":".repeat(500_000), "JSON"),
        argumentSet("a long number", digits, "JSON"),
        argumentSet(
            "a long id", SiteInfo.EXAMPLE.with("namespaces", namespaces).json(), "id"),
        argumentSet("half a surrogate that never ends", "\"\\ud800", "JSON"));
  }

  @ParameterizedTest
  @MethodSource("hostileJson")
  void refusesHostileJsonSoonAndWithoutTakingStack(String json, String told) {
    assertRefuses(json, told);
  }

  @Test
  void keepsHalfASurrogateAsItIs() {
    SiteInfo answer =
        SiteInfo.EXAMPLE.with(
            "namespaces",
            """
            {"0": {"id": 0, "case": "first-letter", "name": ""},
             "100": {"id": 100, "case": "first-letter", "name": "a\\ud800b"}}""");
    assertEquals(
        Optional.of("a\ud800b:C"), Wiki.ofSiteInfo(answer.json()).title("a\ud800b:c"));
  }

  // By hand

  @Test
  void hasTheNamesGivenByHandBesideTheEnglishOnes() {
    Wiki wiki =
        Wiki.builder()
            .namespace(10, "Шаблон", "Ш")
            .namespace(100, "Портал_a")
            .language("uk")
            .build();
    assertEquals(Optional.of("Шаблон:Приклад"), wiki.title("ш:приклад"));
    assertEquals(Optional.of("Шаблон:Приклад"), wiki.title("template:приклад"));
    assertEquals(Optional.of("Портал a:Приклад"), wiki.title("портал a:приклад"));
    assertEquals(Optional.of("File:A.jpg"), wiki.title("image:a.jpg"));
  }

  @Test
  void followsTheRuleOfItsLanguageForTheFirstLetter() {
    assertEquals(
        Optional.of("İstanbul"), Wiki.builder().language("tr").build().title("istanbul"));
    assertEquals(Optional.of("Istanbul"), Wiki.builder().build().title("istanbul"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"example", "Template:example", "File:a.jpg", "Category:a"})
  void keepsTheFirstLetterWhenItIsCaseSensitive(String title) {
    assertEquals(Optional.of(title), Wiki.builder().caseSensitive().build().title(title));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Special", "User", "User talk", "MediaWiki", "MediaWiki talk"})
  void capitalisesInTheNamespacesWhereMediaWikiAlwaysDoes(String namespace) {
    assertEquals(
        Optional.of(namespace + ":Example"),
        Wiki.builder().caseSensitive().build().title(namespace + ":example"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " _", "a:b"})
  void refusesANamespaceThatNoPageCanName(String name) {
    Wiki.Builder builder = Wiki.builder();
    assertThrows(IllegalArgumentException.class, () -> builder.namespace(100, name));
    assertThrows(IllegalArgumentException.class, () -> builder.namespace(100, "a", name));
  }

  @Test
  void refusesANameForTheMainNamespace() {
    assertThrows(IllegalArgumentException.class, () -> Wiki.builder().namespace(0, "Main"));
  }

  @Test
  void staysAsItIsWhenItsBuilderGoesOn() {
    Wiki.Builder builder = Wiki.builder();
    Wiki wiki = builder.build();
    builder.namespace(10, "Example");
    assertEquals(Optional.of("Template:A"), wiki.title("template:a"));
  }

  @Test
  void refusesNullByTheNameOfTheArgument() {
    assertRefusesNull("json", () -> Wiki.ofSiteInfo(null));
    assertRefusesNull("name", () -> Wiki.builder().namespace(10, null));
    assertRefusesNull("aliases", () -> Wiki.builder().namespace(10, "a", (String) null));
    assertRefusesNull("language", () -> Wiki.builder().language(null));
    assertRefusesNull("text", () -> Wiki.english().title(null));
    assertRefusesNull("wikitext", () -> Wiki.english().redirect(null));
  }
}
