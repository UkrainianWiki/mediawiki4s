import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.sweble.wikitext.engine.ExpansionCallback;
import org.sweble.wikitext.engine.ExpansionFrame;
import org.sweble.wikitext.engine.FullPage;
import org.sweble.wikitext.engine.PageId;
import org.sweble.wikitext.engine.PageTitle;
import org.sweble.wikitext.engine.WtEngineImpl;
import org.sweble.wikitext.engine.config.WikiConfig;
import org.sweble.wikitext.engine.nodes.EngineNodeFactory;
import org.sweble.wikitext.engine.utils.DefaultConfigEnWp;
import org.sweble.wikitext.parser.nodes.WtBold;
import org.sweble.wikitext.parser.nodes.WtDefinitionList;
import org.sweble.wikitext.parser.nodes.WtDefinitionListDef;
import org.sweble.wikitext.parser.nodes.WtDefinitionListTerm;
import org.sweble.wikitext.parser.nodes.WtExternalLink;
import org.sweble.wikitext.parser.nodes.WtInternalLink;
import org.sweble.wikitext.parser.nodes.WtItalics;
import org.sweble.wikitext.parser.nodes.WtListItem;
import org.sweble.wikitext.parser.nodes.WtNode;
import org.sweble.wikitext.parser.nodes.WtOrderedList;
import org.sweble.wikitext.parser.nodes.WtSection;
import org.sweble.wikitext.parser.nodes.WtTable;
import org.sweble.wikitext.parser.nodes.WtTableCell;
import org.sweble.wikitext.parser.nodes.WtTableHeader;
import org.sweble.wikitext.parser.nodes.WtTableRow;
import org.sweble.wikitext.parser.nodes.WtTagExtension;
import org.sweble.wikitext.parser.nodes.WtTemplate;
import org.sweble.wikitext.parser.nodes.WtTemplateArgument;
import org.sweble.wikitext.parser.nodes.WtTemplateParameter;
import org.sweble.wikitext.parser.nodes.WtUnorderedList;
import org.sweble.wikitext.parser.nodes.WtUrl;
import org.sweble.wikitext.parser.nodes.WtValue;
import org.sweble.wikitext.parser.nodes.WtXmlAttribute;
import org.sweble.wikitext.parser.nodes.WtXmlComment;
import org.sweble.wikitext.parser.nodes.WtXmlElement;
import org.sweble.wikitext.parser.utils.StringConversionException;
import org.sweble.wikitext.parser.utils.WtRtDataPrettyPrinter;

/** The probes of runs.py with Sweble: see ../README.md. */
public final class Program {
  private static final WikiConfig CONFIG = DefaultConfigEnWp.generate();
  /** What its first step tells apart, with the comments, which the later ones take away. */
  private static final List<String> OF_FIRST = List.of("template", "parameter", "tag", "comment");
  private static final WtEngineImpl ENGINE = new WtEngineImpl(CONFIG);

  public static void main(String[] args) throws Exception {
    Protocol.serve("4.1.0", Program::answer);
  }

  private static boolean answer(JsonObject asked, Map<String, Object> answer) throws Exception {
    PageId id = new PageId(PageTitle.make(CONFIG, asked.get("title").getAsString()), -1);
    String text = asked.get("text").getAsString();
    switch (asked.get("row").getAsString()) {
      case "read" -> {
        WtTemplateArgument argument = argument(
            call(ENGINE.preprocess(id, text, false, null).getPage(), asked),
            asked.get("name").getAsString());
        answer.put("value", argument == null ? null : print(argument.getValue()));
      }
      case "change", "stays" -> {
        WtNode page = ENGINE.preprocess(id, text, false, null).getPage();
        change(call(page, asked), asked);
        answer.put("text", print(page));
      }
      case "tree" -> {
        List<String> kinds = new ArrayList<>();
        asked.getAsJsonArray("kinds").forEach(kind -> kinds.add(kind.getAsString()));
        answer.put("tree", tree(OF_FIRST.containsAll(kinds)
            ? ENGINE.preprocess(id, text, false, null).getPage() : parsed(id, text)));
      }
      case "tables" -> {
        List<Object> found = new ArrayList<>();
        tables(expanded(id, text, asked), found);
        answer.put("tables", found);
      }
      case "lists" -> {
        List<Object> found = new ArrayList<>();
        lists(expanded(id, text, asked), 0, "", found);
        answer.put("lists", found);
      }
      case "weblinks" -> {
        List<Object> found = new ArrayList<>();
        weblinks(expanded(id, text, asked), found);
        answer.put("weblinks", found);
      }
      case "tags" -> {
        List<Object> found = new ArrayList<>();
        tags(expanded(id, text, asked), found);
        answer.put("tags", found);
      }
      case "emphasis" -> {
        List<Object> found = new ArrayList<>();
        emphasis(expanded(id, text, asked), found);
        answer.put("emphasis", found);
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  /** The tree as the README shows how to get it; without a source of pages the calls stay. */
  private static WtNode parsed(PageId id, String text) throws Exception {
    return ENGINE.postprocess(id, text, null).getPage();
  }

  /** The same with the templates put in, from the pages of the case. */
  private static WtNode expanded(PageId id, String text, JsonObject asked) throws Exception {
    return ENGINE.postprocess(id, text, new Pages(asked.getAsJsonObject("pages"))).getPage();
  }

  private record Pages(JsonObject texts) implements ExpansionCallback {
    @Override
    public FullPage retrieveWikitext(ExpansionFrame frame, PageTitle title) {
      for (Map.Entry<String, JsonElement> page : texts.entrySet())
        if (page.getKey().substring(page.getKey().indexOf(':') + 1)
            .equals(title.getDenormalizedTitle()))
          return new FullPage(new PageId(title, -1), page.getValue().getAsString());
      return null;
    }

    @Override
    public String fileUrl(PageTitle title, int width, int height) {
      return null;
    }
  }

  private static String print(WtNode node) {
    return WtRtDataPrettyPrinter.print(node);
  }

  /** A name without its comments, as the parser's own class for texts gives it, else as written. */
  private static String name(WtNode node) {
    try {
      return CONFIG.getAstTextUtils().astToText(node).strip();
    } catch (StringConversionException notOnlyText) {
      return print(node).strip();
    }
  }

  // Template calls: the parser's first step has them, before anything else is read.

  private static WtTemplate call(WtNode node, JsonObject asked) {
    WtTemplate found = found(node, asked.get("call").getAsString());
    if (found == null) throw new Protocol.NotFound();
    return found;
  }

  private static WtTemplate found(WtNode node, String name) {
    if (node instanceof WtTemplate call) {
      String own = name(call.getName());
      if (!own.isEmpty()
          && (own.substring(0, 1).toUpperCase() + own.substring(1)).equals(name)) return call;
    }
    for (WtNode child : node) {
      WtTemplate found = found(child, name);
      if (found != null) return found;
    }
    return null;
  }

  /** The last argument of a name, as a template gets it. */
  private static WtTemplateArgument argument(WtTemplate call, String name) {
    WtTemplateArgument found = null;
    int place = 0;
    for (WtNode one : call.getArgs())
      if (one instanceof WtTemplateArgument argument) {
        String own = argument.hasName() ? name(argument.getName()) : String.valueOf(++place);
        if (own.equals(name)) found = argument;
      }
    return found;
  }

  /** The values and the list of the arguments are set in the tree. A value has the blanks around it,
   *  so the new one gets them too. */
  private static void change(WtTemplate call, JsonObject asked) {
    EngineNodeFactory make = CONFIG.getNodeFactory();
    if (asked.has("set"))
      for (Map.Entry<String, JsonElement> one : asked.getAsJsonObject("set").entrySet()) {
        String value = one.getValue().getAsString();
        WtTemplateArgument argument = argument(call, one.getKey());
        if (argument != null) {
          String old = print(argument.getValue());
          String bare = old.strip();
          argument.setValue(value(make, bare.isEmpty() ? value
              : old.substring(0, old.indexOf(bare)) + value
                  + old.substring(old.indexOf(bare) + bare.length())));
        } else {
          WtTemplateArgument added = make.tmplArg(
              make.name(make.list(make.text(one.getKey()))), value(make, value));
          if (call.getArgs().isEmpty()) call.setArgs(make.tmplArgs(make.list(added)));
          else call.getArgs().add(added);
        }
      }
    if (asked.has("remove"))
      for (JsonElement one : asked.getAsJsonArray("remove"))
        call.getArgs().remove(argument(call, one.getAsString()));
  }

  private static WtValue value(EngineNodeFactory make, String text) {
    return make.value(make.list(make.text(text)));
  }

  // The tree of the whole page.

  private static List<Object> tree(WtNode node) {
    List<Object> found = new ArrayList<>();
    for (WtNode child : node) {
      if (child instanceof WtSection section) {
        // What a section holds stands behind its heading, not in it.
        found.add(Protocol.element("heading", section.getLevel(), tree(section.getHeading())));
        found.addAll(tree(section.getBody()));
        continue;
      }
      List<Object> inside = tree(child);
      if (child instanceof WtTemplate one)
        found.add(Protocol.element("template", name(one.getName()), inside));
      else if (child instanceof WtTemplateParameter one)
        found.add(Protocol.element("parameter", name(one.getName()), inside));
      else if (child instanceof WtTagExtension one)
        found.add(Protocol.element("tag", one.getName(), inside));
      else if (child instanceof WtXmlComment) found.add(Protocol.element("comment", null, inside));
      else if (child instanceof WtInternalLink one)
        found.add(Protocol.element("link", name(one.getTarget()), inside));
      else if (child instanceof WtBold) found.add(Protocol.element("bold", null, inside));
      else if (child instanceof WtTable) found.add(Protocol.element("table", null, inside));
      else found.addAll(inside);
    }
    return found;
  }

  private static boolean is(WtNode node, String... names) {
    return node instanceof WtXmlElement element
        && List.of(names).contains(element.getName().toLowerCase());
  }

  /** A text without the tables, or the lists, that stand in it. */
  private static String own(WtNode body, boolean ofTable) {
    StringBuilder all = new StringBuilder();
    for (WtNode one : body)
      if (!(ofTable ? isTable(one) : isList(one))) all.append(print(one));
    return all.toString();
  }

  private static boolean isTable(WtNode node) {
    return node instanceof WtTable || is(node, "table");
  }

  private static void tables(WtNode node, List<Object> found) {
    for (WtNode child : node) {
      if (isTable(child)) {
        List<Object> rows = new ArrayList<>();
        found.add(rows);
        rows(child, rows);
      }
      tables(child, found);
    }
  }

  private static void rows(WtNode node, List<Object> rows) {
    for (WtNode child : node) {
      if (isTable(child)) continue;
      if (child instanceof WtTableRow || is(child, "tr")) {
        List<Object> cells = new ArrayList<>();
        rows.add(cells);
        cells(child, cells);
      } else {
        rows(child, rows);
      }
    }
  }

  private static void cells(WtNode node, List<Object> cells) {
    for (WtNode child : node) {
      if (child instanceof WtTableCell cell) cells.add(own(cell.getBody(), true));
      else if (child instanceof WtTableHeader cell) cells.add(own(cell.getBody(), true));
      else if (is(child, "td", "th")) cells.add(own(((WtXmlElement) child).getBody(), true));
      else if (!isTable(child)) cells(child, cells);
    }
  }

  /** The scheme of an address stands apart in it, without its colon. */
  private static String address(WtUrl url) {
    return url.getProtocol().isEmpty() ? url.getPath() : url.getProtocol() + ":" + url.getPath();
  }

  private static void weblinks(WtNode node, List<Object> found) {
    for (WtNode child : node) {
      if (child instanceof WtExternalLink link)
        found.add(Arrays.asList(
            address(link.getTarget()), link.hasTitle() ? inside(link.getTitle()) : null));
      else if (child instanceof WtUrl url) found.add(Arrays.asList(address(url), null));
      else weblinks(child, found);
    }
  }

  private static void tags(WtNode node, List<Object> found) {
    for (WtNode child : node) {
      if (child instanceof WtXmlElement element) {
        Map<String, String> attributes = new HashMap<>();
        for (WtNode one : element.getXmlAttributes())
          if (one instanceof WtXmlAttribute attribute)
            attributes.put(name(attribute.getName()),
                attribute.hasValue() ? name(attribute.getValue()) : "");
        found.add(List.of(element.getName(), attributes));
      }
      tags(child, found);
    }
  }

  private static void emphasis(WtNode node, List<Object> found) {
    for (WtNode child : node) {
      if (child instanceof WtBold) found.add(List.of("bold", inside(child)));
      if (child instanceof WtItalics) found.add(List.of("italic", inside(child)));
      emphasis(child, found);
    }
  }

  /** What stands in a node, without its marks. */
  private static String inside(WtNode node) {
    StringBuilder all = new StringBuilder();
    for (WtNode one : node) all.append(print(one));
    return all.toString();
  }

  private static boolean isList(WtNode node) {
    return node instanceof WtUnorderedList || node instanceof WtOrderedList
        || node instanceof WtDefinitionList || is(node, "ul", "ol", "dl");
  }

  private static void lists(WtNode node, int level, String kind, List<Object> found) {
    for (WtNode child : node) {
      if (isList(child)) {
        lists(child, level + 1,
            child instanceof WtOrderedList || is(child, "ol") ? "ol" : "ul", found);
        continue;
      }
      if (child instanceof WtListItem) found.add(List.of(kind, level, own(child, false)));
      else if (child instanceof WtDefinitionListTerm)
        found.add(List.of("dt", level, own(child, false)));
      else if (child instanceof WtDefinitionListDef)
        found.add(List.of("dd", level, own(child, false)));
      else if (is(child, "li"))
        found.add(List.of(kind, level, own(((WtXmlElement) child).getBody(), false)));
      lists(child, level, kind, found);
    }
  }
}
