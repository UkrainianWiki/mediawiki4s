package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ua.org.wikimedia.caller.Refusals.assertRefusesNull;
import static ua.org.wikimedia.caller.Refusals.refusal;

import java.math.BigDecimal;
import java.time.Year;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.FieldError;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.FieldReader;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.FieldsException;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.FieldsResult;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.RecordReader;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Table;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.TableCell;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.TableRecord;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Template;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** Parameters and rows as records. What a text is for each type is in the parser's own specs. */
class FieldsTest {

  record Site(int id, String name, Optional<BigDecimal> area) {}

  private static final RecordReader<Site> SITE =
      RecordReader.of(Site.class)
          .named("id", "ID")
          .reading(BigDecimal.class, FieldReader.decimal(','));

  private static Template call(String source) {
    return Wiki.english().parse(source).templates().getFirst();
  }

  private static List<TableRecord> rows(String source) {
    return Wiki.english().parse(source).tables().getFirst().records().orElseThrow();
  }

  private static List<String> messages(FieldsResult<?> result) {
    return result.errors().stream().map(FieldError::message).toList();
  }

  @Test
  void readsARecordByTheNamesOfItsComponents() {
    FieldsResult<Site> read = call("{{Row|id=101|name=Old mill|area=12.5}}").to(Site.class);
    Site site = new Site(101, "Old mill", Optional.of(new BigDecimal("12.5")));
    assertEquals(Optional.of(site), read.value());
    assertEquals(List.of(), read.errors());
    assertEquals(site, read.orElseThrow());
  }

  @Test
  void readsARecordByTheWikisNamesAndReaders() {
    Site site = new Site(101, "Old mill", Optional.of(new BigDecimal("12.5")));
    assertEquals(site, call("{{Row|ID=101|name=Old mill|area=12,5}}").to(SITE).orElseThrow());
    Site without = new Site(1, "a", Optional.empty());
    assertEquals(without, call("{{Row|ID=1|name=a|area= }}").to(SITE).orElseThrow());
  }

  @Test
  void tellsEveryFieldThatCannotBeRead() {
    FieldsResult<Site> read = call("{{Row|ID=new|area=big}}").to(SITE);
    assertEquals(Optional.empty(), read.value());
    assertEquals(
        List.of(
            "ID: not a whole number: new", "name: no such parameter", "area: not a number: big"),
        messages(read));
    FieldError id = read.errors().getFirst();
    assertEquals(List.of("ID", "not a whole number"), List.of(id.name(), id.reason()));
    assertEquals(Optional.of("new"), id.text());
    assertEquals(Optional.empty(), read.errors().get(1).text());
    FieldsException thrown = assertThrows(FieldsException.class, read::orElseThrow);
    assertEquals(3, thrown.errors().size());
    assertTrue(thrown.getMessage().contains("name: no such parameter"), thrown.getMessage());
  }

  record Numbers(int a, Integer b, long c, Long d, BigDecimal e, Optional<Integer> f) {}

  @Test
  void readsNumbersPlainAndBoxed() {
    assertEquals(
        new Numbers(1, 2, 3, 4L, new BigDecimal("5.50"), Optional.of(6)),
        call("{{t|a=1|b=2|c=3|d=4|e=5.50|f=6}}").to(Numbers.class).orElseThrow());
    assertEquals(
        List.of("a: too large a number: 3000000000"),
        messages(call("{{t|a=3000000000|b=2|c=3|d=4|e=5|f=6}}").to(Numbers.class)));
  }

  enum Kind {
    FORT,
    MILL
  }

  record Built(Year year, Optional<Kind> kind) {}

  private static final RecordReader<Built> BUILT =
      RecordReader.of(Built.class)
          .reading(Year.class, FieldReader.text().map(Year::parse))
          .reading(Kind.class, FieldReader.text().map(Kind::valueOf));

  @Test
  void readsATypeByAReaderOfOnesOwn() {
    assertEquals(
        new Built(Year.of(1650), Optional.of(Kind.FORT)),
        call("{{t|year=1650|kind=FORT}}").to(BUILT).orElseThrow());
    List<String> told = messages(call("{{t|year=about 1650|kind=barn}}").to(BUILT));
    assertEquals(2, told.size());
    assertTrue(told.getFirst().startsWith("year: "), told.getFirst());
    assertTrue(told.getFirst().endsWith(": about 1650"), told.getFirst());
    assertTrue(told.get(1).endsWith(": barn"), told.get(1));
  }

  @Test
  void letsAFaultOfAReaderOutThatIsNoRefusal() {
    RecordReader<Built> broken =
        BUILT.reading(
            Year.class,
            FieldReader.text()
                .map(
                    text -> {
                      throw new IllegalStateException("broken");
                    }));
    assertThrows(IllegalStateException.class, () -> call("{{t|year=1650}}").to(broken));
  }

  record Numbered(String first, String second) {}

  @Test
  void readsAParameterWithoutANameByItsNumber() {
    RecordReader<Numbered> reader =
        RecordReader.of(Numbered.class).named(Map.of("first", "1", "second", "2"));
    assertEquals(new Numbered("a", "b"), call("{{t|a|b}}").to(reader).orElseThrow());
  }

  record Town(String name, TableCell people) {}

  @Test
  void readsTheRowsOfATable() {
    List<TableRecord> rows = rows("{|\n! Town !! People\n|-\n| [[Example]] || 1200\n|-\n| b\n|}");
    RecordReader<Town> reader =
        RecordReader.of(Town.class).named("name", "Town").named("people", "People");
    Town town = rows.getFirst().to(reader).orElseThrow();
    assertEquals("Example", town.name());
    assertSame(rows.getFirst().cell("People").orElseThrow().getClass(), town.people().getClass());
    assertEquals(rows.getFirst().cell("People").orElseThrow(), town.people());
    assertEquals(List.of("People: no value"), messages(rows.get(1).to(reader)));
    assertEquals(
        List.of("people: not a cell of a table: 5"),
        messages(call("{{t|name=a|people=5}}").to(Town.class)));
  }

  record Listed(String page, String id, String name, List<String> notes) {}

  @Test
  void putsWhatThePageTellsOverAValueThatIsThere() {
    RecordReader<Listed> reader =
        RecordReader.of(Listed.class).named("id", "ID").named("name", "name");
    Listed before = new Listed("Example list", "1", "none", List.of("a"));
    Template row = call("{{Row|ID=new|page=x|name=|area=3|note=lost|empty=}}");
    assertEquals(
        new Listed("Example list", "new", "none", List.of("a")),
        row.over(before, reader).orElseThrow());
    Map<String, String> others = row.others(reader);
    assertEquals(Map.of("page", "x", "area", "3", "note", "lost"), others);
    assertEquals(List.of("page", "area", "note"), List.copyOf(others.keySet()));
  }

  @Test
  void tellsTheNamesThatNoRowHas() {
    List<Template> rows = Wiki.english().parse("{{t|ID=1}} {{t|name=}}").templates();
    RecordReader<Site> reader = SITE.named("name", "name").named("area", "Area");
    assertEquals(Set.of("Area"), reader.unseen(rows));
    assertEquals(Set.of("ID", "name", "Area"), reader.unseen(List.of()));
  }

  @Test
  void doesNotChangeAReader() {
    RecordReader<Site> plain = RecordReader.of(Site.class);
    plain.named("id", "ID");
    plain.reading(BigDecimal.class, FieldReader.decimal(','));
    assertEquals(
        List.of("id: no such parameter", "area: not a number: 1,5"),
        messages(call("{{t|ID=1|name=a|area=1,5}}").to(plain)));
  }

  record Unread(List<String> names, Optional<List<String>> more) {}

  @Test
  void refusesWhatDoesNotFitTheRecord() {
    assertTrue(refusal(() -> SITE.named("nmae", "x")).contains("nmae"));
    assertTrue(refusal(() -> SITE.named(Map.of("nmae", "x"))).contains("nmae"));
    String unread = refusal(() -> call("{{t}}").to(Unread.class));
    assertTrue(unread.contains("names") && unread.contains("more"), unread);
    RecordReader<Listed> notes = RecordReader.of(Listed.class).named("notes", "note");
    Listed before = new Listed("", "", "", List.of());
    assertTrue(refusal(() -> call("{{t|note=a}}").over(before, notes)).contains("notes"));
    RecordReader<Listed> none = RecordReader.of(Listed.class);
    assertTrue(refusal(() -> call("{{t}}").over(before, none)).contains("no names"));
    assertThrows(IllegalArgumentException.class, () -> FieldReader.decimal('1'));
  }

  record Checked(int id) {
    Checked {
      if (id < 1) {
        throw new IllegalArgumentException("no id");
      }
    }
  }

  @Test
  void throwsWhatTheRecordItselfThrows() {
    assertEquals("no id", refusal(() -> call("{{t|id=0}}").to(Checked.class)));
  }

  @Test
  void refusesNullByTheNameOfTheArgument() {
    Template row = call("{{t}}");
    Site site = new Site(1, "", Optional.empty());
    assertRefusesNull("type", () -> row.to((Class<Site>) null));
    assertRefusesNull("reader", () -> row.to((RecordReader<Site>) null));
    assertRefusesNull("value", () -> row.over(null, SITE));
    assertRefusesNull("reader", () -> row.over(site, null));
    assertRefusesNull("reader", () -> row.others(null));
    assertRefusesNull("type", () -> RecordReader.of(null));
    assertRefusesNull("component", () -> SITE.named(null, "a"));
    assertRefusesNull("name", () -> SITE.named("id", null));
    assertRefusesNull("names", () -> SITE.named(null));
    assertRefusesNull("type", () -> SITE.reading(null, FieldReader.text()));
    assertRefusesNull("reader", () -> SITE.reading(String.class, null));
    assertRefusesNull("rows", () -> SITE.unseen(null));
    assertRefusesNull("change", () -> FieldReader.text().map(null));
  }

  record Tags(List<String> tags) {}

  @Test
  void tellsThatATypeWithTypesOfItsOwnIsNotRead() {
    RecordReader<Tags> reader =
        RecordReader.of(Tags.class)
            .reading(List.class, FieldReader.text().map(text -> List.of(text.split(","))));
    String told = refusal(() -> call("{{t|tags=a,b}}").to(reader));
    assertTrue(told.contains("no reader can be given for a type with types of its own"), told);
    assertTrue(told.contains("tags (java.util.List<java.lang.String>)"), told);
  }

  @Test
  void rowsAndErrorsAreEqualByWhatTheyHave() {
    String source = "{|\n! a !! b\n|-\n| 1 || x\n|-\n| 1 || x\n|}";
    Table table = Wiki.english().parse(source).tables().getFirst();
    List<TableRecord> once = table.records().orElseThrow();
    List<TableRecord> again = table.records().orElseThrow();
    assertEquals(once, again);
    assertEquals(once.hashCode(), again.hashCode());
    assertNotEquals(once.get(0), once.get(1));
    assertEquals("TableRecord(2 cells)", once.get(0).toString());

    Template call = call("{{Row|ID=new|name=a}}");
    List<FieldError> errors = call.to(SITE).errors();
    assertEquals(errors, call.to(SITE).errors());
    assertEquals(errors.hashCode(), call.to(SITE).errors().hashCode());
    assertNotEquals(errors, call("{{Row|ID=old|name=a}}").to(SITE).errors());
    assertEquals("FieldsResult(errors: 1)", call.to(SITE).toString());
    assertEquals(
        "FieldsResult(a record)", call("{{Row|ID=1|name=secret}}").to(SITE).toString());
  }

  record Empty(String a) {}

  @Test
  void anEmptyMessageIsNoReason() {
    RecordReader<Empty> reader =
        RecordReader.of(Empty.class)
            .reading(
                String.class,
                FieldReader.text()
                    .map(
                        text -> {
                          throw new IllegalArgumentException(" ");
                        }));
    assertEquals(
        List.of("a: IllegalArgumentException: 1"), messages(call("{{t|a=1}}").to(reader)));
  }

  @Test
  void refusesWhatIsNoRecordAndNamesWhatIsNull() {
    assertTrue(refusal(() -> RecordReader.of(Record.class)).contains("type"));
    Map<String, String> names = new HashMap<>();
    names.put("id", null);
    assertRefusesNull("name", () -> SITE.named(names));
    assertRefusesNull("row", () -> SITE.unseen(Arrays.asList(call("{{t}}"), null)));
  }
}
