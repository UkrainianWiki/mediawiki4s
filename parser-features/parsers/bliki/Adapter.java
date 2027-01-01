import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import info.bliki.extensions.scribunto.template.Frame;
import info.bliki.wiki.filter.MagicWord;
import info.bliki.wiki.filter.ParsedPageName;
import info.bliki.wiki.model.Configuration;
import info.bliki.wiki.model.WikiModel;
import info.bliki.wiki.model.WikiModelContentException;
import info.bliki.wiki.namespaces.INamespace.INamespaceValue;
import info.bliki.wiki.namespaces.Namespace;
import info.bliki.wiki.template.ITemplateFunction;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/** Answers the cases of parser-features with Bliki, by the protocol of ../README.md. */
public final class Adapter {
  private static final String VERSION = "05f830e";

  /** What Bliki writes into a page in the place of what it failed at. */
  private static final List<String> FAILURES =
      List.of("TemplateParserError", "TemplateParser exception:");

  /** The keys by which Bliki's own files of languages name the namespaces. */
  private static final Map<Integer, String> NAMESPACES = Map.ofEntries(
      Map.entry(-2, "media"), Map.entry(-1, "special"), Map.entry(1, "talk"),
      Map.entry(2, "user"), Map.entry(3, "usertalk"), Map.entry(4, "meta"),
      Map.entry(5, "metatalk"), Map.entry(6, "image"), Map.entry(7, "imagetalk"),
      Map.entry(8, "mediawiki"), Map.entry(9, "mediawikitalk"), Map.entry(10, "template"),
      Map.entry(11, "templatetalk"), Map.entry(12, "help"), Map.entry(13, "helptalk"),
      Map.entry(14, "category"), Map.entry(15, "categorytalk"), Map.entry(100, "portal"),
      Map.entry(101, "portaltalk"), Map.entry(828, "module"), Map.entry(829, "moduletalk"));

  public static void main(String[] args) throws Exception {
    PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
    // The parser may print; only answers go to where they are read from.
    System.setOut(System.err);
    var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    Site site = new Site(JsonParser.parseString(in.readLine()).getAsJsonObject()
        .getAsJsonObject("site").getAsJsonObject("query"));
    out.println(new Gson().toJson(Map.of("ready", VERSION)));
    for (String line = in.readLine(); line != null; line = in.readLine()) {
      JsonObject asked = JsonParser.parseString(line).getAsJsonObject();
      Map<String, Object> answer = new HashMap<>();
      answer.put("id", asked.get("id").getAsString());
      try {
        answer(site, asked, answer);
      } catch (Throwable error) {
        error.printStackTrace();
        failed(answer, error, error.toString());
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

  private static void answer(Site site, JsonObject asked, Map<String, Object> answer)
      throws IOException {
    Model model = new Model(site);
    for (var page : asked.getAsJsonObject("pages").entrySet())
      model.pages.put(model.key(page.getKey()), page.getValue().getAsString());
    String[] title = model.splitNsTitle(asked.get("title").getAsString());
    model.setNamespaceName(title[0]);
    model.setPageName(title[1]);
    // Without the frame of the page itself Bliki runs no module.
    model.setFrame(new Frame(
        ParsedPageName.parsePageName(model, asked.get("title").getAsString(),
            model.getNamespace().getMain(), false, false),
        new HashMap<>(), null, false));
    String want = asked.get("want").getAsString();
    String source = asked.get("text").getAsString();
    String text = want.equals("html") ? model.render(source) : model.parseTemplates(source);
    if (model.broken != null) failed(answer, model.broken, model.broken.toString());
    else if (FAILURES.stream().anyMatch(text::contains)) answer.put("failed", text);
    else answer.put(want, text);
    answer.put("lacks", model.lacks);
  }

  /** The wiki, told to Bliki in the ways that it has for it. */
  private static final class Site {
    final Configuration configuration = new Configuration();
    final Locale locale;
    final String address;
    final String script;
    final JsonArray namespaceAliases;
    final ListResourceBundle bundle;
    /** The wiki's own names of the variables and functions that are words to Bliki. */
    final Map<String, MagicWord.MagicWordE> words = new HashMap<>();
    /** The names of the wiki's functions and variables that Bliki has not, by any of them. */
    final Map<String, String> lacked = new HashMap<>();

    Site(JsonObject query) {
      JsonObject general = query.getAsJsonObject("general");
      locale = Locale.forLanguageTag(general.get("lang").getAsString());
      // It writes the names of days and months in the locale of the machine.
      Locale.setDefault(locale);
      String server = general.get("server").getAsString();
      address = server + general.get("articlepath").getAsString().replace("$1", "${title}");
      script = server + general.get("script").getAsString() + "?title=${title}";
      namespaceAliases = query.getAsJsonArray("namespacealiases");
      List<Object[]> names = new ArrayList<>();
      for (JsonElement one : values(query.get("namespaces"))) {
        JsonObject namespace = one.getAsJsonObject();
        String key = NAMESPACES.get(namespace.get("id").getAsInt());
        String name = namespace.get("name").getAsString().replace(' ', '_');
        if (key != null) names.add(new Object[] {"wiki.api." + key + "1", name});
      }
      bundle = new ListResourceBundle() {
        @Override
        protected Object[][] getContents() {
          return names.toArray(new Object[0][]);
        }
      };
      for (JsonElement one : query.getAsJsonArray("interwikimap")) {
        JsonObject wiki = one.getAsJsonObject();
        configuration.addInterwikiLink(
            wiki.get("prefix").getAsString(), wiki.get("url").getAsString());
      }
      for (JsonElement protocol : query.getAsJsonArray("protocols"))
        configuration.addUriScheme(protocol.getAsString().replaceAll(":(//)?$", ""));
      words(query);
    }

    private void words(JsonObject query) {
      Set<String> functions = strings(query.getAsJsonArray("functionhooks"));
      Set<String> variables = strings(query.getAsJsonArray("variables"));
      for (JsonElement one : query.getAsJsonArray("magicwords")) {
        JsonObject word = one.getAsJsonObject();
        String id = word.get("name").getAsString();
        if (!functions.contains(id) && !variables.contains(id)) continue;
        Set<String> aliases = new TreeSet<>();
        for (String alias : strings(word.getAsJsonArray("aliases")))
          aliases.add(called(alias));
        ITemplateFunction function = null;
        String mark = "";
        MagicWord.MagicWordE magic = null;
        for (String alias : aliases) {
          for (String start : List.of("", "#")) {
            ITemplateFunction known = configuration.getTemplateMap().get(start + alias);
            if (known != null) {
              function = known;
              mark = start;
            }
          }
          if (MagicWord.getMagicWord(alias) != null) magic = MagicWord.getMagicWord(alias);
        }
        for (String alias : aliases) {
          if (function != null) configuration.addTemplateFunction(mark + alias, function);
          if (magic != null) words.put(alias, magic);
          if (function == null && magic == null) lacked.put(alias, id);
        }
      }
    }

    static String called(String name) {
      return name.strip().toLowerCase(Locale.ROOT).replaceAll("^#|:$", "");
    }

    static List<JsonElement> values(JsonElement some) {
      List<JsonElement> all = new ArrayList<>();
      if (some.isJsonObject()) some.getAsJsonObject().entrySet().forEach(e -> all.add(e.getValue()));
      else some.getAsJsonArray().forEach(all::add);
      return all;
    }

    static Set<String> strings(JsonArray some) {
      Set<String> all = new HashSet<>();
      some.forEach(one -> all.add(one.getAsString()));
      return all;
    }

    Namespace namespace() {
      Namespace all = new Namespace(bundle);
      for (JsonElement one : namespaceAliases) {
        JsonObject alias = one.getAsJsonObject();
        var namespace = all.getNamespaceByNumber(alias.get("id").getAsInt());
        if (namespace != null) namespace.addAlias(alias.get("alias").getAsString());
      }
      return all;
    }
  }

  private static final class Model extends WikiModel {
    private final Site site;
    final Map<String, String> pages = new HashMap<>();
    final Set<String> lacks = new TreeSet<>();
    /** What the methods below threw themselves, which Bliki catches and writes into the page. */
    RuntimeException broken;

    /** A file is at the wiki's page that leads to it, since the parser asks for one form of all
     *  addresses and MediaWiki's have a part of the name's hash. */
    Model(Site site) {
      super(site.configuration, site.locale, site.namespace(),
          site.address.replace("${title}", "Special:FilePath/${image}"), site.address);
      this.site = site;
    }

    String key(String title) {
      int colon = title.indexOf(':');
      INamespaceValue namespace =
          colon < 0 ? null : getNamespace().getNamespace(title.substring(0, colon));
      return namespace == null
          ? key(getNamespace().getMain(), title)
          : key(namespace, title.substring(colon + 1));
    }

    /** A title as the wiki keeps it: with spaces, and with a capital first. */
    private static String key(INamespaceValue namespace, String title) {
      String name = title.replace('_', ' ').strip();
      int first = name.isEmpty() ? 0 : name.offsetByCodePoints(0, 1);
      return namespace.getCode().code + ":"
          + name.substring(0, first).toUpperCase(Locale.ROOT) + name.substring(first);
    }

    @Override
    public String getRawWikiContent(ParsedPageName page, Map<String, String> parameters)
        throws WikiModelContentException {
      String word = super.getRawWikiContent(page, parameters);
      return word != null || page.magicWord != null
          ? word
          : noted(() -> pages.get(key(page.namespace, page.pagename)));
    }

    @Override
    public String getWikiBaseURL() {
      return site.address;
    }

    @Override
    public String getWikiBaseEditURL() {
      return site.script;
    }

    @Override
    public MagicWord.MagicWordE getMagicWord(String name) {
      MagicWord.MagicWordE known = super.getMagicWord(name);
      return known != null || site == null
          ? known
          : noted(() -> site.words.get(Site.called(name)));
    }

    @Override
    public ITemplateFunction getTemplateFunction(String name) {
      ITemplateFunction known = super.getTemplateFunction(name);
      if (known == null) lacking(name);
      return known;
    }

    @Override
    public void substituteTemplateCall(
        String name, Map<String, String> parameters, Appendable writer) throws IOException {
      if (name.indexOf(':') < 0) lacking(name);
      super.substituteTemplateCall(name, parameters, writer);
    }

    private void lacking(String name) {
      String id = noted(() -> site.lacked.get(Site.called(name)));
      if (id != null) lacks.add(id);
    }

    private <A> A noted(Supplier<A> ours) {
      try {
        return ours.get();
      } catch (RuntimeException error) {
        broken = error;
        throw error;
      }
    }
  }
}
