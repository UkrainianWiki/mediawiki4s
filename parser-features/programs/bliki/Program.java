import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import info.bliki.htmlcleaner.TagNode;
import info.bliki.wiki.filter.ITextConverter;
import info.bliki.wiki.filter.ParsedPageName;
import info.bliki.wiki.filter.PlainTextConverter;
import info.bliki.wiki.filter.WPCell;
import info.bliki.wiki.filter.WPList;
import info.bliki.wiki.filter.WPListElement;
import info.bliki.wiki.filter.WPTable;
import info.bliki.wiki.model.IWikiModel;
import info.bliki.wiki.model.ImageFormat;
import info.bliki.wiki.model.WikiModel;
import info.bliki.wiki.model.WikiModelContentException;
import info.bliki.wiki.tags.BrTag;
import info.bliki.wiki.tags.NowikiTag;
import info.bliki.wiki.tags.RefTag;
import info.bliki.wiki.tags.WPATag;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The probes of runs.py with Bliki: see ../README.md. It expands templates before it makes its tree,
 *  tells whoever extends its model the name and the values of each, and has no wikitext to give
 *  back. */
public final class Program {
  private static final Map<Character, String> KINDS = Map.of('*', "ul", '#', "ol", ';', "dt", ':', "dd");

  public static void main(String[] args) throws Exception {
    Protocol.serve("05f830e", Program::answer);
  }

  private static boolean answer(JsonObject asked, Map<String, Object> answer) throws Exception {
    String row = asked.get("row").getAsString();
    if (!List.of("read", "tree", "tables", "lists", "weblinks", "tags", "emphasis")
        .contains(row)) return false;
    List<Map<String, String>> calls = new ArrayList<>();
    Map<String, String> pages = new HashMap<>();
    for (Map.Entry<String, JsonElement> page : asked.getAsJsonObject("pages").entrySet())
      pages.put(page.getKey().substring(page.getKey().indexOf(':') + 1),
          page.getValue().getAsString());
    List<Object> toWeb = new ArrayList<>();
    WikiModel model = new WikiModel("${image}", "${title}") {
      @Override
      public String getRawWikiContent(ParsedPageName page, Map<String, String> parameters)
          throws WikiModelContentException {
        String own = super.getRawWikiContent(page, parameters);
        return own != null ? own : pages.get(page.pagename);
      }

      @Override
      public void substituteTemplateCall(String name, Map<String, String> values, Appendable to)
          throws IOException {
        if (row.equals("read") && (name.substring(0, 1).toUpperCase() + name.substring(1))
            .equals(asked.get("call").getAsString())) calls.add(new HashMap<>(values));
        super.substituteTemplateCall(name, values, to);
      }

      @Override
      public void appendExternalLink(String scheme, String link, String label, boolean bare) {
        toWeb.add(Arrays.asList(link, bare || label.equals(link) ? null : label));
        super.appendExternalLink(scheme, link, label, bare);
      }
    };
    // The nodes of a page are what the parser gives to a converter.
    List<Object> nodes = new ArrayList<>();
    model.render(new ITextConverter() {
      @Override
      public void nodesToText(List<?> some, Appendable buffer, IWikiModel of) {
        nodes.addAll(some);
      }

      @Override
      public void imageNodeToText(
          TagNode image, ImageFormat format, Appendable buffer, IWikiModel of) {}

      @Override
      public boolean renderLinks() {
        return false;
      }
    }, asked.get("text").getAsString());
    model.setUp();
    if (row.equals("read")) {
      if (calls.isEmpty()) throw new Protocol.NotFound();
      answer.put("value", calls.get(0).get(asked.get("name").getAsString()));
      return true;
    }
    List<Object> found = new ArrayList<>();
    if (row.equals("tree")) found = tree(nodes);
    else if (row.equals("tables")) tables(nodes, model, found);
    else if (row.equals("weblinks")) found = toWeb;
    else if (row.equals("tags")) tags(nodes, found);
    else if (row.equals("emphasis")) emphasis(nodes, model, found);
    else lists(nodes, 0, "", model, found);
    answer.put(row, found);
    return true;
  }

  /** What stands in a node: the cells of a table and the items of a list have trees of their own. */
  private static List<Object> inside(Object node) {
    List<Object> found = new ArrayList<>();
    if (node instanceof WPTable table) {
      for (WPCell cell : cells(table).stream().flatMap(List::stream).toList())
        if (cell.getTagStack() != null) found.addAll(cell.getTagStack().getNodeList());
    } else if (node instanceof WPList list) {
      if (!list.isEmpty()) found.addAll(list.getNestedElements());
    } else if (node instanceof WPListElement item) {
      if (item.getTagStack() != null) found.addAll(item.getTagStack().getNodeList());
    } else if (node instanceof TagNode tag) {
      found.addAll(tag.getChildren());
    } else if (node instanceof List<?> some) {
      found.addAll(some);
    }
    return found;
  }

  private static List<Object> tree(List<?> nodes) {
    List<Object> found = new ArrayList<>();
    for (Object node : nodes) {
      List<Object> children = tree(inside(node));
      String name = node instanceof TagNode tag ? String.valueOf(tag.getName()) : "";
      if (node instanceof WPATag link)
        found.add(Protocol.element("link", link.getTitle(), children));
      else if (node instanceof RefTag) found.add(Protocol.element("tag", "ref", children));
      else if (node instanceof WPTable) found.add(Protocol.element("table", null, children));
      else if (name.equals("b")) found.add(Protocol.element("bold", null, children));
      else if (name.matches("h[1-6]"))
        found.add(Protocol.element("heading", name.substring(1), children));
      else found.addAll(children);
    }
    return found;
  }

  /** The elements that the parser makes of marks: a paragraph, a link, bold and italic text. */
  private static final List<String> OF_MARKS = List.of("p", "a", "b", "i", "bi");

  private static void tags(List<?> nodes, List<Object> found) {
    for (Object node : nodes) {
      // `<br>` is no node that others could stand in, and the parser tells no attributes of it.
      if (node instanceof BrTag tag) found.add(List.of(tag.getName(), Map.of()));
      if (node instanceof TagNode tag && !(tag instanceof NowikiTag)
          && !OF_MARKS.contains(tag.getName()))
        found.add(List.of(tag.getName(), tag.getAttributes()));
      tags(inside(node), found);
    }
  }

  /** What is both has one element, `bi`. */
  private static void emphasis(List<?> nodes, WikiModel model, List<Object> found)
      throws IOException {
    for (Object node : nodes) {
      if (is(node, "b", "bi")) found.add(List.of("bold", text(inside(node), model)));
      if (is(node, "i", "bi")) found.add(List.of("italic", text(inside(node), model)));
      emphasis(inside(node), model, found);
    }
  }

  private static List<List<WPCell>> cells(WPTable table) {
    List<List<WPCell>> rows = new ArrayList<>();
    for (int row = 0; row < table.getRowsSize(); row++) {
      List<WPCell> cells = new ArrayList<>();
      for (int cell = 0; cell < table.get(row).size(); cell++)
        if (table.get(row).get(cell).getType() != WPCell.CAPTION)
          cells.add(table.get(row).get(cell));
      rows.add(cells);
    }
    return rows;
  }

  private static String text(List<?> nodes, WikiModel model) throws IOException {
    StringBuilder text = new StringBuilder();
    new PlainTextConverter().nodesToText(nodes, text, model);
    return text.toString();
  }

  private static boolean is(Object node, String... names) {
    return node instanceof TagNode tag && List.of(names).contains(tag.getName());
  }

  private static void tables(List<?> nodes, WikiModel model, List<Object> found)
      throws IOException {
    for (Object node : nodes) {
      if (node instanceof WPTable table) {
        List<Object> rows = new ArrayList<>();
        found.add(rows);
        for (List<WPCell> row : cells(table)) {
          List<Object> cells = new ArrayList<>();
          for (WPCell cell : row)
            cells.add(cell.getTagStack() == null ? "" : text(
                cell.getTagStack().getNodeList().stream()
                    .filter(one -> !(one instanceof WPTable)).toList(), model));
          rows.add(cells);
        }
      } else if (is(node, "table")) {
        List<Object> rows = new ArrayList<>();
        found.add(rows);
        rows(inside(node), model, rows);
      }
      tables(inside(node), model, found);
    }
  }

  private static void rows(List<?> nodes, WikiModel model, List<Object> rows) throws IOException {
    for (Object node : nodes) {
      if (is(node, "table")) continue;
      if (!is(node, "tr")) {
        rows(inside(node), model, rows);
        continue;
      }
      List<Object> cells = new ArrayList<>();
      for (Object cell : inside(node))
        if (is(cell, "td", "th")) cells.add(text(inside(cell), model));
      rows.add(cells);
    }
  }

  /** An item of wikitext has its marks, which tell the kind and the level. */
  private static void lists(
      List<?> nodes, int level, String kind, WikiModel model, List<Object> found)
      throws IOException {
    for (Object node : nodes) {
      if (node instanceof WPListElement item) {
        char[] marks = item.getSequence();
        found.add(List.of(KINDS.get(marks[marks.length - 1]), marks.length,
            text(inside(item), model)));
      } else if (is(node, "ul", "ol")) {
        lists(inside(node), level + 1, ((TagNode) node).getName(), model, found);
        continue;
      } else if (is(node, "li")) {
        found.add(List.of(kind, level, text(
            inside(node).stream().filter(one -> !is(one, "ul", "ol")).toList(), model)));
      }
      lists(inside(node), level, kind, model, found);
    }
  }
}
