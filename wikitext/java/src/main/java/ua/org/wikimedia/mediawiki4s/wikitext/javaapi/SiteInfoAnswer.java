package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import scala.jdk.javaapi.OptionConverters;
import ua.org.wikimedia.mediawiki4s.title.MarkupWords;
import ua.org.wikimedia.mediawiki4s.title.NamespaceInfo;
import ua.org.wikimedia.mediawiki4s.title.SiteInfo;
import ua.org.wikimedia.mediawiki4s.title.TitleCodec;
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax;

/**
 * What a wiki says of itself, {@code action=query&meta=siteinfo}, in either format of its API: with
 * {@code formatversion=1} the name of a namespace is under {@code *}, what is true is an empty text
 * and what is false is not there.
 */
final class SiteInfoAnswer {

  private static final int MAX_CODE = 100;

  private final Map<?, ?> query;

  private SiteInfoAnswer(Map<?, ?> query) {
    this.query = query;
  }

  /** The syntax of the wiki that gave {@code json}. */
  static WikiSyntax syntax(String json) {
    if (!(Json.read(json) instanceof Map<?, ?> answer)) {
      throw refused("it is no JSON object");
    }
    requireNoError(answer);
    if (!(answer.get("query") instanceof Map<?, ?> query)) {
      throw refused("it has no 'query'");
    }
    SiteInfoAnswer read = new SiteInfoAnswer(query);
    return WikiSyntax.of(read.titles(), read.words());
  }

  private static void requireNoError(Map<?, ?> answer) {
    Object error = answer.get("error");
    if (answer.get("errors") instanceof List<?> errors && !errors.isEmpty()) {
      error = errors.get(0);
    }
    if (error != null) {
      boolean hasCode = error instanceof Map<?, ?> told && told.get("code") instanceof String;
      String code = hasCode ? (String) ((Map<?, ?>) error).get("code") : "";
      String shown = code.substring(0, Math.min(code.length(), MAX_CODE));
      throw refused(("it is an error " + shown).strip());
    }
  }

  private TitleCodec titles() {
    if (!(section("general") instanceof Map<?, ?> general)) {
      throw refused("'general' is no object");
    }
    List<NamespaceInfo> namespaces = new ArrayList<>();
    if (!(section("namespaces") instanceof Map<?, ?> listed)) {
      throw refused("'namespaces' is no object");
    }
    listed.forEach((key, value) -> namespaces.add(namespace(new Entry("namespaces", key, value))));
    List<SiteInfo.NamespaceAlias> aliases =
        entries(
            "namespacealiases",
            entry -> new SiteInfo.NamespaceAlias(entry.id(), entry.name("alias")));
    List<SiteInfo.Interwiki> otherWikis =
        query.containsKey("interwikimap")
            ? entries("interwikimap", entry -> otherWiki(entry.text("prefix")))
            : List.of();
    return TitleCodec.apply(
            Scala.vector(namespaces), Scala.vector(aliases), Scala.vector(otherWikis))
        .forLanguage(new Entry("query", "general", general).text("lang"));
  }

  private static NamespaceInfo namespace(Entry entry) {
    @Nullable String canonical = entry.has("canonical") ? entry.text("canonical") : null;
    return new NamespaceInfo(
        entry.id(),
        entry.name("name"),
        OptionConverters.toScala(Optional.ofNullable(canonical)),
        NamespaceInfo.Case$.MODULE$.fromWire(entry.text("case")),
        entry.flag("subpages"),
        entry.flag("content"));
  }

  /** Only its prefix tells how a title reads. */
  private static SiteInfo.Interwiki otherWiki(String prefix) {
    return SiteInfo.Interwiki$.MODULE$.apply(prefix, "", false, scala.Option.empty());
  }

  private MarkupWords words() {
    Map<String, scala.collection.immutable.Vector<MarkupWords.Word>> magicWords =
        new LinkedHashMap<>();
    entries("magicwords", entry -> magicWords.put(entry.text("name"), entry.words()));
    return MarkupWords.listed(
        Scala.vector(texts("extensiontags")),
        Scala.vector(texts("functionhooks")),
        Scala.vector(texts("variables")),
        Scala.vector(texts("protocols")),
        Scala.vector(
            query.containsKey("doubleunderscores") ? texts("doubleunderscores") : List.of()),
        Scala.map(magicWords));
  }

  private Object section(String name) {
    Object section = query.get(name);
    if (section == null) {
      throw refused("it has no '" + name + "': ask the wiki for siprop=" + name + " too");
    }
    return section;
  }

  private List<?> list(String name) {
    if (!(section(name) instanceof List<?> values)) {
      throw refused("'" + name + "' is no list");
    }
    return values;
  }

  private List<String> texts(String name) {
    return Entry.texts("'" + name + "'", list(name));
  }

  private <A> List<A> entries(String name, Function<Entry, A> read) {
    List<?> values = list(name);
    List<A> done = new ArrayList<>(values.size());
    for (int i = 0; i < values.size(); i++) {
      done.add(read.apply(new Entry(name, i, values.get(i))));
    }
    return done;
  }

  private static IllegalArgumentException refused(String why) {
    return new IllegalArgumentException("this is no site information of a wiki: " + why);
  }

  /** A {@code value} of {@code section}, and by what it is found there. */
  private record Entry(String section, Object key, Object value) {

    private @Nullable Object field(String name) {
      if (!(value instanceof Map<?, ?> fields)) {
        throw broken("it is no object");
      }
      return fields.get(name);
    }

    boolean has(String name) {
      return field(name) != null;
    }

    String text(String name) {
      if (!(field(name) instanceof String text)) {
        throw broken("'" + name + "' is no text");
      }
      return text;
    }

    /** The text that is under {@code *} in the old format. */
    String name(String name) {
      return has(name) || !has("*") ? text(name) : text("*");
    }

    boolean flag(String name) {
      Object value = field(name);
      return value != null && !Boolean.FALSE.equals(value);
    }

    int id() {
      try {
        if (field("id") instanceof Json.Number number) {
          return Integer.parseInt(number.text());
        }
      } catch (NumberFormatException e) {
        // Its message would repeat the number, however long that is.
      }
      throw broken("'id' is no whole number");
    }

    scala.collection.immutable.Vector<MarkupWords.Word> words() {
      if (!(field("aliases") instanceof List<?> aliases)) {
        throw broken("'aliases' is no list");
      }
      boolean caseSensitive = flag("case-sensitive");
      return Scala.vector(
          texts(where() + " 'aliases'", aliases).stream()
              .map(text -> new MarkupWords.Word(text, caseSensitive))
              .toList());
    }

    static List<String> texts(String where, List<?> values) {
      List<String> texts = new ArrayList<>(values.size());
      for (Object value : values) {
        if (!(value instanceof String text)) {
          throw refused(where + " has a value that is no text");
        }
        texts.add(text);
      }
      return texts;
    }

    private String where() {
      String shown = key.toString();
      return "'" + section + "' "
          + shown.substring(0, Math.min(shown.length(), MAX_CODE));
    }

    private IllegalArgumentException broken(String why) {
      return refused(where() + ": " + why);
    }
  }
}
