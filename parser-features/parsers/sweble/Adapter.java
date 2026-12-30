import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.StringWriter;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.sweble.wikitext.engine.ExpansionCallback;
import org.sweble.wikitext.engine.ExpansionDebugHooks;
import org.sweble.wikitext.engine.ExpansionFrame;
import org.sweble.wikitext.engine.ExpansionVisitor;
import org.sweble.wikitext.engine.FullPage;
import org.sweble.wikitext.engine.PageId;
import org.sweble.wikitext.engine.PageTitle;
import org.sweble.wikitext.engine.WtEngineImpl;
import org.sweble.wikitext.engine.config.WikiConfig;
import org.sweble.wikitext.engine.nodes.EngProcessedPage;
import org.sweble.wikitext.engine.output.HtmlRenderer;
import org.sweble.wikitext.engine.output.HtmlRendererCallback;
import org.sweble.wikitext.engine.output.MediaInfo;
import org.sweble.wikitext.engine.utils.LanguageConfigGenerator;
import org.sweble.wikitext.engine.utils.NoTransparentRtDataPrettyPrinter;
import org.sweble.wikitext.parser.nodes.WtIgnored;
import org.sweble.wikitext.parser.nodes.WtImageLink;
import org.sweble.wikitext.parser.nodes.WtInternalLink;
import org.sweble.wikitext.parser.nodes.WtNode;
import org.sweble.wikitext.parser.nodes.WtOnlyInclude;
import org.sweble.wikitext.parser.nodes.WtSection;
import org.sweble.wikitext.parser.nodes.WtTagExtension;
import org.sweble.wikitext.parser.nodes.WtTemplate;
import org.sweble.wikitext.parser.nodes.WtTemplateArgument;
import org.sweble.wikitext.parser.nodes.WtTemplateParameter;
import org.sweble.wikitext.parser.nodes.WtUrl;
import org.sweble.wikitext.parser.nodes.WtXmlComment;
import org.sweble.wikitext.parser.utils.WtRtDataPrinter;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** Answers the cases of parser-features with Sweble, by the protocol of ../README.md. */
public final class Adapter {
  private static final String VERSION = "4.1.0";

  /** The parts of a wiki's siteinfo that Sweble's own LanguageConfigGenerator reads. */
  private static final Map<String, String> PARTS = Map.of(
      "general", "general", "namespaces", "ns", "namespacealiases", "ns",
      "interwikimap", "iw", "magicwords", "magicword", "extensiontags", "t");

  public static void main(String[] args) throws Exception {
    PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
    // The parser may print; only answers go to where they are read from.
    System.setOut(System.err);
    var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    JsonObject site = JsonParser.parseString(in.readLine()).getAsJsonObject()
        .getAsJsonObject("site").getAsJsonObject("query");
    WikiConfig config = config(site);
    out.println(new Gson().toJson(Map.of("ready", VERSION)));
    for (String line = in.readLine(); line != null; line = in.readLine()) {
      JsonObject asked = JsonParser.parseString(line).getAsJsonObject();
      Map<String, Object> answer = new HashMap<>();
      answer.put("id", asked.get("id").getAsString());
      try {
        answer(config, site, asked, answer);
      } catch (Throwable error) {
        error.printStackTrace();
        Throwable cause = error.getCause() == null ? error : error.getCause();
        failed(answer, error, cause.toString());
      }
      out.println(new Gson().toJson(answer));
    }
  }

  /** Tells what failed: the parser, or this adapter, when the code that threw is its own. */
  private static void failed(Map<String, Object> answer, Throwable error, String what) {
    answer.put("failed", what);
    if (isOurs(error)) answer.put("by", "adapter");
  }

  private static boolean isOurs(Throwable error) {
    Throwable cause = error;
    while (cause.getCause() != null) cause = cause.getCause();
    for (StackTraceElement frame : cause.getStackTrace())
      if (!frame.getClassName().matches("(java|javax|jdk|sun|com\\.google\\.gson)\\..*"))
        return frame.getClassName().matches("Adapter(\\$.*)?");
    return false;
  }

  private static void answer(
      WikiConfig config, JsonObject site, JsonObject asked, Map<String, Object> answer)
      throws Exception {
    Map<String, String> pages = new HashMap<>();
    for (var page : asked.getAsJsonObject("pages").entrySet())
      pages.put(name(PageTitle.make(config, page.getKey())), page.getValue().getAsString());
    Lacking lacking = new Lacking(site);
    WtEngineImpl engine = new WtEngineImpl(config);
    engine.setDebugHooks(lacking);
    PageTitle title = PageTitle.make(config, asked.get("title").getAsString());
    PageId id = new PageId(title, -1);
    String text = asked.get("text").getAsString();
    if (asked.get("want").getAsString().equals("tree")) {
      tree(engine, id, text, answer);
      return;
    }
    EngProcessedPage page;
    if (asked.get("want").getAsString().equals("html")) {
      page = engine.postprocess(id, text, new Pages(pages));
      answer.put("html", HtmlRenderer.print(new Addresses(pages), config, title, page));
    } else {
      page = engine.expand(id, text, new Pages(pages));
      answer.put("text", NoTransparentRtDataPrettyPrinter.print(page.getPage()));
    }
    answer.put("lacks", lacking.names);
    List<String> told = new ArrayList<>();
    page.getWarnings().forEach(warning -> told.add(String.valueOf(warning.getMessage())));
    answer.put("told", told);
  }

  /** The elements of a page: calls, tags and comments of the parser's first step, what stands in
   *  tags for other pages of that step for a page that is included, headings and links of its
   *  second step. It has one kind of links, but for files. */
  private static void tree(WtEngineImpl engine, PageId id, String text, Map<String, Object> answer)
      throws Exception {
    WtNode page = engine.preprocess(id, text, false, null).getPage();
    Elements viewed = new Elements(page, text);
    Elements included = new Elements(engine.preprocess(id, text, true, null).getPage(), text);
    Elements parsed = new Elements(engine.parse(id, text, null).getPage(), text);
    List<Map<String, Object>> tree = new ArrayList<>();
    viewed.add(tree, "template", "parameter", "tag", "comment", "includeonly");
    included.add(tree, "noinclude", "onlyinclude");
    parsed.add(tree, "heading", "link", "file");
    answer.put("tree", tree);
    answer.put("back", WtRtDataPrinter.print(page).equals(text));
    answer.put("lacks", List.of("category", "language"));
  }

  /** Writes a tree back as the parser does and notes where each element stands in that text. */
  private static final class Elements extends WtRtDataPrinter {
    private static final String OPEN = "<onlyinclude>";
    private static final String CLOSE = "</onlyinclude>";
    private static final String COMMENT = "<!--";
    private static final String COMMENT_END = "-->";

    private final String source;
    private final StringWriter written;
    private final List<Map<String, Object>> found = new ArrayList<>();

    Elements(WtNode page, String source) {
      this(page, source, new StringWriter());
    }

    private Elements(WtNode page, String source, StringWriter to) {
      super(to);
      this.source = source;
      written = to;
      go(page);
    }

    String text() {
      return written.toString();
    }

    void add(List<Map<String, Object>> tree, String... kinds) {
      for (Map<String, Object> one : found)
        if (List.of(kinds).contains(one.get("kind"))) tree.add(one);
    }

    /** How many characters are written: Java counts units of UTF-16. */
    private int at() {
      p.flush();
      return characters(text());
    }

    private static int characters(String some) {
      return some.codePointCount(0, some.length());
    }

    /** The parser leaves the tags of `<onlyinclude>` out of its tree. They have one form only, so
     *  they are put back, the closing one where the page has it. */
    private void onlyInclude(WtNode node) {
      p.verbatim(OPEN);
      super.dispatch(node);
      p.flush();
      if (source.startsWith(CLOSE, text().length())) p.verbatim(CLOSE);
    }

    /** A comment that stands alone in its line has the blanks around it and the end of the line. */
    private static List<Integer> ofComment(int start, String text) {
      int from = text.indexOf(COMMENT);
      int end = text.lastIndexOf(COMMENT_END);
      int to = end < from + COMMENT.length() ? text.length() : end + COMMENT_END.length();
      return List.of(start + characters(text.substring(0, from)),
          start + characters(text.substring(0, to)));
    }

    @Override
    protected void dispatch(WtNode node) {
      int start = at();
      if (node instanceof WtOnlyInclude) onlyInclude(node);
      else super.dispatch(node);
      Map<String, Object> element = element(node);
      if (element == null) return;
      element.put("at", node instanceof WtXmlComment
          ? ofComment(start, print(node)) : List.of(start, at()));
      found.add(element);
    }

    /** What is in a node, without the marks around it. */
    private static String content(WtNode node) {
      StringBuilder all = new StringBuilder();
      for (WtNode one : node) all.append(print(one));
      return all.toString();
    }

    private static Map<String, Object> element(WtNode node) {
      Map<String, Object> made = new HashMap<>();
      if (node instanceof WtTemplate call) {
        made.put("kind", "template");
        made.put("name", print(call.getName()));
        List<Map<String, Object>> values = new ArrayList<>();
        int place = 0;
        for (WtNode one : call.getArgs()) {
          if (!(one instanceof WtTemplateArgument argument)) continue;
          boolean isNamed = argument.hasName();
          if (!isNamed) place++;
          values.add(Map.of("name", isNamed ? print(argument.getName()) : String.valueOf(place),
              "value", print(argument.getValue()), "place", !isNamed));
        }
        made.put("args", values);
      } else if (node instanceof WtTemplateParameter parameter) {
        made.put("kind", "parameter");
        made.put("name", print(parameter.getName()));
        made.put("default", parameter.hasDefault() ? print(parameter.getDefault()) : null);
      } else if (node instanceof WtTagExtension tag) {
        made.put("kind", "tag");
        made.put("name", tag.getName());
        made.put("content", tag.hasBody() ? tag.getBody().getContent() : null);
      } else if (node instanceof WtXmlComment) {
        made.put("kind", "comment");
      } else if (node instanceof WtIgnored ignored) {
        String text = print(ignored).toLowerCase(Locale.ROOT);
        if (text.startsWith("<includeonly")) made.put("kind", "includeonly");
        else if (text.startsWith("<noinclude")) made.put("kind", "noinclude");
        else return null;
      } else if (node instanceof WtOnlyInclude) {
        made.put("kind", "onlyinclude");
      } else if (node instanceof WtSection section) {
        made.put("kind", "heading");
        made.put("level", section.getLevel());
        made.put("title", content(section.getHeading()));
      } else if (node instanceof WtInternalLink link) {
        made.put("kind", "link");
        made.put("target", print(link.getTarget()));
      } else if (node instanceof WtImageLink link) {
        made.put("kind", "file");
        made.put("target", print(link.getTarget()));
      } else {
        return null;
      }
      return made;
    }
  }

  private static String name(PageTitle title) {
    return title.getDenormalizedFullTitle();
  }

  private record Pages(Map<String, String> texts) implements ExpansionCallback {
    @Override
    public FullPage retrieveWikitext(ExpansionFrame frame, PageTitle title) {
      String text = texts.get(name(title));
      return text == null ? null : new FullPage(new PageId(title, -1), text);
    }

    /** The one file that the wiki of the cases has, at the address that MediaWiki gives it. */
    @Override
    public String fileUrl(PageTitle title, int width, int height) {
      if (!title.getTitle().equals("Example.png")) return null;
      String file = "7/70/Example.png";
      return "https://upload.example.org/local/" + (width > 0
          ? "thumb/" + file + "/" + width + "px-Example.png"
          : file);
    }
  }

  /** What the parser asks while it writes HTML: which pages there are, and the file. */
  private record Addresses(Map<String, String> texts) implements HtmlRendererCallback {
    private static final int WIDTH = 400;
    private static final int HEIGHT = 300;

    @Override
    public MediaInfo getMediaInfo(String title, int width, int height) {
      if (!title.endsWith(":Example.png")) return null;
      int shown = width > 0 ? width : WIDTH;
      String file = "https://upload.example.org/local/7/70/Example.png";
      return new MediaInfo(
          title, title, file, WIDTH, HEIGHT, file, shown, shown * HEIGHT / WIDTH);
    }

    @Override
    public boolean resourceExists(PageTitle target) {
      return texts.containsKey(name(target));
    }

    @Override
    public String makeUrl(PageTitle target) {
      return makeUrlMissingTarget(target.getNormalizedFullTitle());
    }

    @Override
    public String makeUrl(WtUrl target) {
      return target.getProtocol().isEmpty()
          ? target.getPath()
          : target.getProtocol() + ":" + target.getPath();
    }

    @Override
    public String makeUrlMissingTarget(String path) {
      return "/wiki/" + URLEncoder.encode(path, StandardCharsets.UTF_8);
    }
  }

  /** The wiki's functions and variables that the parser has not in its list, and so takes for
   *  templates. */
  private static final class Lacking extends ExpansionDebugHooks {
    private final Map<String, String> functions = new HashMap<>();
    private final Map<String, String> variables = new HashMap<>();
    final Set<String> names = new TreeSet<>();

    Lacking(JsonObject site) {
      Set<String> ofFunctions = strings(site.getAsJsonArray("functionhooks"));
      Set<String> ofVariables = strings(site.getAsJsonArray("variables"));
      for (JsonElement one : site.getAsJsonArray("magicwords")) {
        String id = one.getAsJsonObject().get("name").getAsString();
        for (String alias : strings(one.getAsJsonObject().getAsJsonArray("aliases"))) {
          if (ofFunctions.contains(id)) functions.put(called(alias), id);
          if (ofVariables.contains(id)) variables.put(called(alias), id);
        }
      }
    }

    private static String called(String alias) {
      return alias.strip().toLowerCase(Locale.ROOT).replaceAll("^#|:$", "");
    }

    @Override
    public WtNode beforeResolveTransclusion(
        ExpansionVisitor visitor, WtTemplate call, String target, List<WtTemplateArgument> args) {
      int colon = target.indexOf(':');
      String name = colon >= 0
          ? functions.get(called(target.substring(0, colon)))
          : variables.get(called(target));
      if (name != null) names.add(name);
      return PROCEED;
    }
  }

  private static Set<String> strings(JsonArray some) {
    Set<String> all = new HashSet<>();
    some.forEach(one -> all.add(one.getAsString()));
    return all;
  }

  /** The wiki as Sweble's own generator makes it of the wiki's siteinfo, which it reads as XML. */
  private static WikiConfig config(JsonObject site) throws Exception {
    Map<String, String> urls = new HashMap<>();
    for (var part : PARTS.entrySet()) {
      Path file = Files.createTempFile(part.getKey(), ".xml");
      write(site.get(part.getKey()), part.getKey(), part.getValue(), file);
      urls.put(part.getKey(), file.toUri().toURL().toString());
    }
    JsonObject general = site.getAsJsonObject("general");
    return LanguageConfigGenerator.generateWikiConfig(
        general.get("sitename").getAsString(), general.get("server").getAsString(),
        general.get("lang").getAsString(), urls.get("namespacealiases"), urls.get("namespaces"),
        urls.get("interwikimap"), urls.get("magicwords"), urls.get("general"),
        urls.get("extensiontags"));
  }

  /** A part of the siteinfo as the API writes it with format=xml. */
  private static void write(JsonElement part, String name, String child, Path file)
      throws Exception {
    Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
    Element root = document.createElement("query");
    document.appendChild(root);
    Element holder = document.createElement(name);
    root.appendChild(holder);
    if (name.equals("general")) {
      attributes(holder, part.getAsJsonObject());
    } else {
      List<JsonElement> all = new ArrayList<>();
      if (part.isJsonObject()) part.getAsJsonObject().entrySet().forEach(e -> all.add(e.getValue()));
      else part.getAsJsonArray().forEach(all::add);
      for (JsonElement one : all) {
        Element element = document.createElement(child);
        holder.appendChild(element);
        if (one.isJsonPrimitive()) {
          element.setTextContent(one.getAsString());
        } else {
          JsonObject fields = one.getAsJsonObject();
          attributes(element, fields);
          String text = name.equals("namespaces") ? "name" : "alias";
          if (child.equals("ns")) {
            element.removeAttribute(text);
            element.setTextContent(fields.get(text).getAsString());
          }
          if (fields.has("aliases")) {
            Element aliases = document.createElement("aliases");
            element.appendChild(aliases);
            for (JsonElement alias : fields.getAsJsonArray("aliases")) {
              Element word = document.createElement("alias");
              word.setTextContent(alias.getAsString());
              aliases.appendChild(word);
            }
          }
        }
      }
    }
    TransformerFactory.newInstance().newTransformer()
        .transform(new DOMSource(document), new StreamResult(file.toFile()));
  }

  /** The API leaves out a switch that is off and writes one that is on as an empty attribute. */
  private static void attributes(Element element, JsonObject fields) {
    for (var field : fields.entrySet()) {
      if (!field.getValue().isJsonPrimitive()) continue;
      var value = field.getValue().getAsJsonPrimitive();
      if (!value.isBoolean()) element.setAttribute(field.getKey(), value.getAsString());
      else if (value.getAsBoolean()) element.setAttribute(field.getKey(), "");
    }
  }
}
