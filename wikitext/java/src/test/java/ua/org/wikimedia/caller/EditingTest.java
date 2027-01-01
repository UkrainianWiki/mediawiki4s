package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static ua.org.wikimedia.caller.Refusals.assertRefusesNull;
import static ua.org.wikimedia.caller.Refusals.refusal;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Edit;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.EditRefusal;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.EditRefusedException;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Template;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** Changes of a page. That each gives what the Scala classes give is in {@code EditingSpec}. */
class EditingTest {

  private final Wiki wiki = Wiki.english();

  @Test
  void takesSeveralEditsOneAfterAnotherOrInAListInAnyOrder() {
    Page page = wiki.parse("{{Card|name=Castle|year=1650}} {{card|year=1651|note=x}}");
    List<Template> cards = page.templates("Card");
    Edit first = cards.getFirst().set("year", "1652");
    Edit second = cards.get(1).set("year", "1652");
    Edit third = cards.get(1).remove("note");
    String changed = "{{Card|name=Castle|year=1652}} {{card|year=1652}}";
    assertEquals(changed, page.edited(first, second, third));
    assertEquals(changed, page.edited(List.of(third, second, first)));
    assertEquals(changed, page.edited(Set.of(first, second, third)));
    assertEquals(page.source(), page.edited());
    assertEquals(page.source(), page.edited(List.of()));
  }

  @Test
  void addsParametersInTheOrderOfTheEdits() {
    Page page = wiki.parse("{{t|a=1}}");
    Template call = page.templates().getFirst();
    Edit x = call.set("x", "1");
    Edit y = call.set("y", "2");
    assertEquals("{{t|a=1|x=1|y=2}}", page.edited(x, y));
    assertEquals("{{t|a=1|y=2|x=1}}", page.edited(y, x));
  }

  @Test
  void tellsWhyAChangeIsRefusedWithoutWordsOfTheLibrarysInside() {
    Page page = wiki.parse("{{t|a|b|c=1}}");
    Template call = page.templates().getFirst();
    Template ofAnother = wiki.parse("{{t|a=1}}").templates().getFirst();
    Template transcluded = wiki.parseTranscluded("{{t|a=1}}").templates().getFirst();
    List<String> messages =
        List.of(
            refusal(() -> page.edited(call.remove("1"), call.remove("2"))),
            refusal(() -> page.edited(call.set("n", "1"), call.set("n", "2"))),
            refusal(() -> page.edited(ofAnother.remove("a"))),
            refusal(() -> call.set("c", "a|b")),
            refusal(() -> transcluded.set("a", "2")));
    for (String message : messages) {
      assertFalse(message.contains("requirement"), message);
      assertFalse(message.toLowerCase(Locale.ROOT).contains("document"), message);
      assertFalse(message.contains("Wikitext"), message);
    }
  }

  private static EditRefusal reason(Executable change) {
    return assertThrows(EditRefusedException.class, change).reason();
  }

  @Test
  void tellsWhatCanBeDoneAboutAChangeThatIsRefused() {
    Page page = wiki.parse("{{t|a= x |b}} {{#if:a|b}} {{u|a=<ref>}} {{u}}</ref>}}");
    Template call = page.templates("t").getFirst();
    Template function = page.templates().get(1);
    Template around = page.templates("u").getFirst();
    assertEquals(EditRefusal.VALUE, reason(() -> call.set("a", "b|c")));
    assertEquals(EditRefusal.NOT_A_TEMPLATE, reason(() -> function.remove("1")));
    assertEquals(EditRefusal.OTHER_CALLS, reason(() -> around.set("a", "1")));
    assertEquals(EditRefusal.OTHER_CALLS, reason(() -> around.remove("a")));
    Edit set = call.set("a", "1");
    assertEquals(EditRefusal.OVERLAP, reason(() -> page.edited(set, call.remove("a"))));
    Template marked = wiki.parse("{{t|a=1<noinclude/>}}").templates().getFirst();
    assertEquals(EditRefusal.PAGE, reason(() -> marked.remove("a")));
  }

  @Test
  void tellsAMistakeOfTheProgramFromAChangeThatIsRefused() {
    Page page = wiki.parse("{{t|a=1}}");
    Edit ofAnother = wiki.parse("{{t|a=1}}").templates().getFirst().set("a", "2");
    Template transcluded = wiki.parseTranscluded("{{t|a=1}}").templates().getFirst();
    assertThrowsExactly(IllegalArgumentException.class, () -> page.edited(ofAnother));
    assertThrowsExactly(IllegalArgumentException.class, () -> transcluded.set("a", "2"));
  }

  @Test
  void printsNothingOfThePageOrOfTheNewValue() {
    Template call = wiki.parse("{{t|a=1}}").templates().getFirst();
    assertEquals("Edit(1 change)", call.set("a", "2").toString());
    assertEquals("Edit(0 changes)", call.remove("b").toString());
  }

  @Test
  void refusesNullByTheNameOfTheArgument() {
    Page page = wiki.parse("{{t|a=1}}");
    Template call = page.templates().getFirst();
    assertRefusesNull("name", () -> call.set(null, "a"));
    assertRefusesNull("value", () -> call.set("a", null));
    assertRefusesNull("name", () -> call.remove(null));
    assertRefusesNull("swallowed", () -> call.set("a", "b", null));
    assertRefusesNull("swallowed", () -> call.remove("a", null));
    assertRefusesNull("edits", () -> page.edited((List<Edit>) null));
    assertRefusesNull("edits", () -> page.edited((Edit) null));
  }
}
