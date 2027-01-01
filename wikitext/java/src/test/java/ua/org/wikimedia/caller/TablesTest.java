package ua.org.wikimedia.caller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ua.org.wikimedia.caller.Refusals.assertRefusesNull;
import static ua.org.wikimedia.caller.Refusals.refusal;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Node;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Table;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.TableCell;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.TableGrid;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.TableRecord;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.TableRow;
import ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki;

/** Tables of a page. That each reads as in Scala is in {@code SameAsScalaSpec}. */
class TablesTest {

  private static final String RESULTS =
      """
      == Results ==
      {| class="wikitable"
      |+ Of a contest
      ! Name !! Place !! Photos
      |- id="a"
      | [[User:ExampleUser|Example]] || rowspan="2" | 1 || 12
      |-
      | Another || 12
      |}""";

  private final Page page = Wiki.english().parse(RESULTS);
  private final Table table = page.tables().getFirst();

  private static List<String> words(List<TableCell> cells) {
    return cells.stream().map(TableCell::words).toList();
  }

  @Test
  void givesTheRowsAndCellsAsThePageHasThem() {
    List<TableRow> rows = table.rows();
    assertEquals(
        List.of(
            List.of("Name", "Place", "Photos"),
            List.of("Example", "1", "12"),
            List.of("Another", "12")),
        rows.stream().map(row -> words(row.cells())).toList());
    assertEquals("id=\"a\"", page.text(rows.get(1).attributes()).strip());
    assertEquals("class=\"wikitable\"", page.text(table.attributes()).strip());
    TableCell example = rows.get(1).cells().getFirst();
    assertEquals("[[User:ExampleUser|Example]]", example.text());
    assertEquals(" [[User:ExampleUser|Example]] ", page.text(example.content()));
    assertFalse(example.isHeader());
    assertTrue(rows.getFirst().cells().getFirst().isHeader());
    TableCell merged = rows.get(1).cells().get(1);
    assertEquals(List.of(2, 1), List.of(merged.rowspan(), merged.colspan()));
    assertEquals("rowspan=\"2\"", page.text(merged.attributes()).strip());
  }

  @Test
  void givesTheCaptionAndTheSection() {
    assertEquals(Optional.of("Of a contest"), table.caption().map(TableCell::words));
    assertEquals(Optional.of("== Results =="), table.section().map(page::text));
    Table bare = Wiki.english().parse("{|\n| a\n|}").tables().getFirst();
    assertEquals(Optional.empty(), bare.caption());
    assertEquals(Optional.empty(), bare.section());
  }

  @Test
  void givesAMergedCellInEachPlaceThatItCovers() {
    TableGrid grid = table.grid();
    assertTrue(grid.isWhole());
    assertEquals(Optional.empty(), grid.lack());
    List<TableGrid.Place> last = grid.rows().get(2);
    assertEquals(
        List.of("Another", "1", "12"),
        words(last.stream().map(TableGrid.Place::cell).toList()));
    assertEquals(
        List.of(false, true, false), last.stream().map(TableGrid.Place::isCovered).toList());
  }

  @Test
  void tellsWhyAGridIsNotWhole() {
    Map<String, TableGrid.Lack> lacks =
        Map.of(
            "{|\n| a || b || rowspan=2 | c\n|-\n| d\n|}",
            TableGrid.Lack.GAP,
            "{|\n| {{merged}} | a\n|}",
            TableGrid.Lack.UNKNOWN,
            "{|\n" + "| colspan=1000 | a\n|-\n".repeat(101) + "|}",
            TableGrid.Lack.TOO_LARGE);
    lacks.forEach(
        (source, lack) -> {
          TableGrid grid = Wiki.english().parse(source).tables().getFirst().grid();
          assertEquals(Optional.of(lack), grid.lack(), source);
          assertFalse(grid.isWhole(), source);
        });
  }

  @Test
  void givesAColumnByItsHeading() {
    assertEquals(
        Optional.of(List.of("Example", "Another")), table.column("Name").map(TablesTest::words));
    assertEquals(Optional.of(List.of("1", "1")), table.column("Place").map(TablesTest::words));
    assertEquals(Optional.empty(), table.column("Year"));
  }

  @Test
  void givesTheRowsByTheirHeadings() {
    List<TableRecord> records = table.records().orElseThrow();
    assertEquals(2, records.size());
    TableRecord second = records.get(1);
    assertEquals(List.of("Name", "Place", "Photos"), List.copyOf(second.cells().keySet()));
    assertEquals(Optional.of("1"), second.cell("Place").map(TableCell::words));
    assertEquals(Optional.empty(), second.cell("Year"));
    assertThrows(UnsupportedOperationException.class, () -> second.cells().clear());
    Table untold = Wiki.english().parse("{|\n| a\n|-\n| b\n|}").tables().getFirst();
    assertEquals(Optional.empty(), untold.records());
  }

  @Test
  void tellsOfTheCallsThatMayBeRows() {
    Page rows = Wiki.english().parse("{|\n! a\n{{Row|1}}\n{{Row|2}}\n|}");
    assertEquals(
        List.of("{{Row|1}}", "{{Row|2}}"),
        rows.tables().getFirst().loose().stream().map(rows::text).map(String::strip).toList());
    assertEquals(List.of(), table.loose());
  }

  @Test
  void givesTheTablesInACellAndTheLinksOfIt() {
    Page outer = Wiki.english().parse("{|\n| [[a]]\n{|\n| [[b]]\n|}\n| [[c]]\n|}");
    assertEquals(2, outer.tables().size());
    TableCell cell = outer.tables().getFirst().rows().getFirst().cells().getFirst();
    assertEquals(List.of(outer.tables().get(1)), cell.tables());
    List<Node.Link> held = outer.links().stream().filter(cell::contains).toList();
    assertEquals(List.of("a", "b"), held.stream().map(outer::target).toList());
    assertEquals("a", cell.words());
    Node ofAnother = Wiki.english().parse("[[a]]").links().getFirst();
    assertTrue(refusal(() -> cell.contains(ofAnother)).contains("another page"));
  }

  @Test
  void isEqualByPlaceAndHasItsText() {
    Table same = page.tables().getFirst();
    assertEquals(same.rows().get(1).cells(), table.rows().get(1).cells());
    assertEquals(table.caption(), same.caption());
    assertNotEquals(table, Wiki.english().parse(RESULTS).tables().getFirst());
    assertTrue(page.text(table).startsWith("{| class"));
    assertTrue(page.text(table.rows().get(1)).startsWith("|- id="));
    assertEquals("Table[start=14, end=" + RESULTS.length() + "]", table.toString());
  }

  @Test
  void refusesNullByTheNameOfTheArgument() {
    TableRecord record = table.records().orElseThrow().getFirst();
    assertRefusesNull("heading", () -> table.column(null));
    assertRefusesNull("heading", () -> record.cell(null));
    assertRefusesNull("node", () -> table.caption().orElseThrow().contains(null));
  }

  @Test
  void readsATableInHtml() {
    String text = "<table><tr><th>Name<th>Year<tr id=\"a\"><td>[[Mill]]</td><td>1650</td></tr></table>";
    Page made = Wiki.english().parse("{|\n| b\n|}\n" + text);
    assertEquals(List.of(false, true), made.tables().stream().map(Table::isHtml).toList());
    Table second = made.tables().get(1);
    assertEquals(text, made.text(second));
    assertEquals("<td>1650</td>", made.text(second.rows().get(1).cells().get(1)));
    assertEquals(
        List.of("Mill", "1650"),
        words(List.copyOf(second.records().orElseThrow().getFirst().cells().values())));
  }
}
