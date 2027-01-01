import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import info.bliki.extensions.scribunto.template.Frame;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import wiki.MagicWords;
import wiki.NameSpaces;
import wiki.TemplateParser;
import wiki.parserfunctions.ParserFunction;
import wiki.parserfunctions.ParserFunctions;
import wiki.tools.WikiFormatter;
import wiki.tools.WikiPage;

/** Answers the cases of parser-features with wikiparser-java, by the protocol of ../README.md. */
public final class Adapter {
  private static final String VERSION = "1.0.9-feddeab";

  /** What the parser writes into a page in the place of a module that failed. */
  private static final String FAILURE = "<strong class=\"error\">Module error: ";

  /** How it tells of a function with `#` that it has not, when it is asked to trace. */
  private static final String UNKNOWN = "unexpected identifier:";

  private static final int TEMPLATE = 10;
  private static final int MODULE = 828;

  public static void main(String[] args) throws Exception {
    PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
    // The parser prints; only answers go to where they are read from.
    System.setOut(System.err);
    var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    Site site = new Site(
        JsonParser.parseString(in.readLine()).getAsJsonObject().getAsJsonObject("site"));
    out.println(new Gson().toJson(Map.of("ready", VERSION)));
    for (String line = in.readLine(); line != null; line = in.readLine()) {
      JsonObject asked = JsonParser.parseString(line).getAsJsonObject();
      Map<String, Object> answer = new HashMap<>();
      answer.put("id", asked.get("id").getAsString());
      try {
        answer(site, asked, answer);
      } catch (Throwable error) {
        error.printStackTrace();
        answer.put("failed", error.toString());
        if (isOurs(error)) answer.put("by", "adapter");
      }
      out.println(new Gson().toJson(answer));
    }
  }

  /** Whether this adapter threw, and not the parser: the last code that is not Java's own. */
  private static boolean isOurs(Throwable error) {
    Throwable cause = error;
    while (cause.getCause() != null) cause = cause.getCause();
    for (StackTraceElement frame : cause.getStackTrace())
      if (!frame.getClassName().matches("(java|javax|jdk|sun|com\\.google\\.gson)\\..*"))
        return frame.getClassName().matches("Adapter(\\$.*)?");
    return false;
  }

  private static void answer(Site site, JsonObject asked, Map<String, Object> answer) {
    Set<String> lacks = new TreeSet<>();
    Templates templates = new Templates(site, lacks);
    HashMap<String, String> modules = new HashMap<>();
    for (var page : asked.getAsJsonObject("pages").entrySet())
      site.put(page.getKey(), page.getValue().getAsString(), templates, modules);
    String title = asked.get("title").getAsString();
    TemplateParser parser = new TemplateParser();
    WikiPage page =
        new WikiPage(title, null, site.locale, parser, templates, modules, true, null, false);
    var said = new ByteArrayOutputStream();
    System.setOut(new PrintStream(said, true, StandardCharsets.UTF_8));
    String text;
    try {
      text = parser.parse(asked.get("text").getAsString(), page);
      if (asked.get("want").getAsString().equals("html"))
        text = WikiFormatter.formatWikiText(new StringBuilder(title), new StringBuilder(text),
            site.address, site.locale.getLanguage());
    } finally {
      System.setOut(System.err);
    }
    for (String line : said.toString(StandardCharsets.UTF_8).split("\n"))
      if (line.startsWith(UNKNOWN)) site.lacking(line.substring(UNKNOWN.length()), lacks);
    if (text.contains(FAILURE)) answer.put("failed", text);
    else answer.put(asked.get("want").getAsString(), text);
    answer.put("lacks", lacks);
  }

  /** The pages that the parser looks up; it does so with a function that it has not, too. */
  private static final class Templates extends HashMap<String, String> {
    private static final long serialVersionUID = 1;
    private final transient Site site;
    private final transient Set<String> lacks;

    Templates(Site site, Set<String> lacks) {
      this.site = site;
      this.lacks = lacks;
    }

    @Override
    public String get(Object name) {
      String page = super.get(name);
      if (page == null) site.lacking((String) name, lacks);
      return page;
    }
  }

  /** The wiki, told to the parser in the ways that it has for it. */
  private static final class Site {
    final Locale locale;
    final String address;
    /** All names of a namespace, by each of them. */
    final Map<String, Set<String>> namespaces = new HashMap<>();
    final Map<String, Integer> numbers = new HashMap<>();
    /** The names of the wiki's functions and variables that the parser has not, by any of them. */
    final Map<String, String> lacked = new HashMap<>();

    Site(JsonObject told) throws IOException {
      JsonObject query = told.getAsJsonObject("query");
      JsonObject general = query.getAsJsonObject("general");
      locale = Locale.forLanguageTag(general.get("lang").getAsString());
      // It writes the names of days and months in the locale of the machine.
      Locale.setDefault(locale);
      address = (general.get("server").getAsString() + general.get("articlepath").getAsString())
          .replace("$1", "").replace("%", "%%");
      namespaces(query);
      words(query);
      files(query, told.getAsJsonObject("messages"));
    }

    private void namespaces(JsonObject query) {
      Map<Integer, Set<String>> all = new HashMap<>();
      for (JsonElement one : values(query.get("namespaces"))) {
        JsonObject namespace = one.getAsJsonObject();
        Set<String> names = all.computeIfAbsent(
            namespace.get("id").getAsInt(), id -> new HashSet<>());
        names.add(namespace.get("name").getAsString());
        if (namespace.has("canonical")) names.add(namespace.get("canonical").getAsString());
      }
      for (JsonElement one : query.getAsJsonArray("namespacealiases")) {
        JsonObject alias = one.getAsJsonObject();
        all.get(alias.get("id").getAsInt()).add(alias.get("alias").getAsString());
      }
      all.forEach((id, names) -> {
        NameSpaces.NameSpace known = NameSpaces.getNameSpace(id);
        for (String name : names) {
          namespaces.put(name, names);
          numbers.put(name, id);
          // Some of its namespaces take no other name.
          if (known != null && known.get_aliases() != null && !name.isEmpty())
            known.add_alias(NameSpaces.normaliseNameSpace(name));
        }
      });
    }

    /** It takes other names for functions, but not for variables, which it knows by a list of its
     *  own; a name of the wiki's for one of these is a function that asks that list. */
    private void words(JsonObject query) {
      Set<String> known = strings(query.getAsJsonArray("functionhooks"));
      known.addAll(strings(query.getAsJsonArray("variables")));
      for (JsonElement one : query.getAsJsonArray("magicwords")) {
        JsonObject word = one.getAsJsonObject();
        String id = word.get("name").getAsString();
        if (!known.contains(id)) continue;
        Set<String> aliases = new TreeSet<>();
        for (String alias : strings(word.getAsJsonArray("aliases"))) aliases.add(called(alias));
        ParserFunction function = null;
        String mark = "";
        MagicWords.MagicWord variable = null;
        for (String alias : aliases) {
          for (String start : List.of("", "#"))
            if (ParserFunctions.get(start + alias) != null) {
              function = ParserFunctions.get(start + alias);
              mark = start;
            }
          if (MagicWords.get(alias) != null) variable = MagicWords.get(alias);
        }
        for (String alias : aliases) {
          if (function != null) ParserFunctions.put(mark + alias, function);
          else if (variable == null) lacked.put(alias, id);
          else if (MagicWords.get(alias) == null)
            ParserFunctions.put(alias, new Variable(variable));
        }
      }
    }

    /** What it reads from files: its own words of a language, and the wiki's messages. */
    private void files(JsonObject query, JsonObject messages) throws IOException {
      Properties words = new Properties();
      for (JsonElement one : values(query.get("namespaces"))) {
        JsonObject namespace = one.getAsJsonObject();
        int id = namespace.get("id").getAsInt();
        String name = NameSpaces.normaliseNameSpace(namespace.get("name").getAsString());
        if (id == TEMPLATE) words.setProperty("template", name);
        if (id == MODULE) words.setProperty("module", name);
      }
      for (JsonElement one : query.getAsJsonArray("magicwords")) {
        JsonObject word = one.getAsJsonObject();
        // It takes one name beside the English one, and the first is the wiki's own.
        if (word.get("name").getAsString().equals("redirect"))
          words.setProperty("redirect", word.getAsJsonArray("aliases").get(0).getAsString()
              .replaceFirst("^#", ""));
      }
      String language = locale.getLanguage();
      Files.createDirectories(Path.of("wiki"));
      try (Writer to =
          Files.newBufferedWriter(Path.of("wiki", "wiktionary_" + language + ".properties"))) {
        words.store(to, null);
      }
      // The stroke is a part of the name on this system.
      if (messages != null)
        Files.writeString(Path.of("resources\\" + language + ".json"), messages.toString());
    }

    /** Puts a page where the parser looks for it: templates and modules by their names alone, and
     *  others, which it looks up as templates, by the title with each name of the namespace. */
    void put(String title, String text, Map<String, String> templates,
        Map<String, String> modules) {
      int colon = title.indexOf(':');
      String namespace = colon < 0 ? "" : title.substring(0, colon);
      int number = numbers.getOrDefault(namespace, 0);
      String name = title.substring(colon + 1);
      if (number == TEMPLATE) templates.put(name, text);
      else if (number == MODULE) modules.put(name, text);
      else if (number != 0)
        for (String one : namespaces.get(namespace)) templates.put(one + ":" + name, text);
    }

    void lacking(String name, Set<String> lacks) {
      String id = lacked.get(called(name.replaceFirst(":(?s:.*)$", "")));
      if (id != null) lacks.add(id);
    }

    static String called(String name) {
      return name.strip().toLowerCase(Locale.ROOT).replaceAll("^#|:$", "");
    }

    static List<JsonElement> values(JsonElement some) {
      List<JsonElement> all = new ArrayList<>();
      if (some.isJsonObject())
        some.getAsJsonObject().entrySet().forEach(one -> all.add(one.getValue()));
      else some.getAsJsonArray().forEach(all::add);
      return all;
    }

    static Set<String> strings(JsonArray some) {
      Set<String> all = new HashSet<>();
      some.forEach(one -> all.add(one.getAsString()));
      return all;
    }
  }

  /** A variable of the parser's list under another name, with its value as that list gives it. */
  private static final class Variable extends ParserFunction {
    private final MagicWords.MagicWord word;

    Variable(MagicWords.MagicWord word) {
      this.word = word;
    }

    @Override
    public String evaluate(WikiPage page, ArrayList<String> values, Frame parent) {
      return MagicWords.evaluate(word, values.isEmpty() ? null : values.get(0), page);
    }
  }
}
