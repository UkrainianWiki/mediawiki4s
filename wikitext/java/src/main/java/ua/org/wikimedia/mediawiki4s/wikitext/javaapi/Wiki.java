package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import scala.jdk.javaapi.CollectionConverters;
import scala.jdk.javaapi.OptionConverters;
import ua.org.wikimedia.mediawiki4s.title.Namespace$package;
import ua.org.wikimedia.mediawiki4s.title.NamespaceInfo;
import ua.org.wikimedia.mediawiki4s.title.SiteInfo;
import ua.org.wikimedia.mediawiki4s.title.TitleCodec;
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax;
import ua.org.wikimedia.mediawiki4s.wikitext.Wikitext;

/**
 * What a wiki decides about its wikitext: the names of its namespaces, its extension tags, and the
 * words of its functions and variables. It is described in one of three ways, and no wiki is asked:
 *
 * <ul>
 *   <li>{@link #ofSiteInfo(String)} takes the wiki's own description, which is exact;
 *   <li>{@link #builder()} takes the namespaces by hand;
 *   <li>{@link #english()} needs nothing.
 * </ul>
 *
 * <p>Two wikis are equal only when they are the same one. Make one and keep it.
 */
public final class Wiki {

  private final WikiSyntax syntax;

  private Wiki(WikiSyntax syntax) {
    this.syntax = syntax;
  }

  WikiSyntax syntax() {
    return syntax;
  }

  /**
   * A wiki in English with MediaWiki's own namespaces, {@code Project} for that of the wiki itself,
   * and the tags, functions and variables of Wikimedia's wikis. Others, such as {@code Module} or
   * {@code Portal}, are added with {@link #builder()}: a page of a namespace that is not known is
   * read as one of the main namespace.
   *
   * @return the same wiki each time
   */
  public static Wiki english() {
    return English.WIKI;
  }

  /**
   * The wiki that describes itself in {@code json}, the answer to
   *
   * <pre>{@code
   * https://example.org/w/api.php?action=query&meta=siteinfo&format=json&formatversion=2
   *   &siprop=general|namespaces|namespacealiases|magicwords|functionhooks|variables|extensiontags|protocols
   * }</pre>
   *
   * <p>Save it once for each wiki. The old {@code formatversion=1} is read too. With {@code
   * interwikimap} added to {@code siprop} the prefixes of other wikis are known, so that {@code
   * w:example} is no page of this one.
   *
   * @param json the whole answer
   * @return the wiki
   * @throws IllegalArgumentException when {@code json} is something else: no JSON, an error of the
   *     wiki, or an answer that lacks one of these sections; the message tells which
   */
  public static Wiki ofSiteInfo(String json) {
    return new Wiki(SiteInfoAnswer.syntax(requireNonNull(json, "json")));
  }

  /**
   * Begins the description of a wiki by hand, from {@link #english()}.
   *
   * @return a new builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * Reads the text of a page as the page is viewed. Every text can be read: what MediaWiki would
   * show as text is text here.
   *
   * @param wikitext the text of a page
   * @return the page
   */
  public Page parse(String wikitext) {
    return new Page(Wikitext.parse(requireNonNull(wikitext, "wikitext"), syntax));
  }

  /**
   * Reads the text of a page as the pages get it that call it as a template, before its parameters
   * are filled in: without what stands in {@code <noinclude>}, with what stands in {@code
   * <includeonly>}, and, when it has {@code <onlyinclude>} and {@code </onlyinclude>}, only with what
   * stands between those. It is for reading: a change is made on the page of {@link #parse(String)}.
   *
   * @param wikitext the text of a template's page
   * @return the page
   */
  public Page parseTranscluded(String wikitext) {
    return new Page(Wikitext.parseTranscluded(requireNonNull(wikitext, "wikitext"), syntax));
  }

  /**
   * The page that {@code wikitext} redirects to, one of another wiki with its prefix. MediaWiki
   * takes the text of a page for that of the page it redirects to when it is called as a template.
   *
   * @param wikitext the text of a page
   * @return the title; empty when the page is no redirect, or one that names no page
   */
  public Optional<String> redirect(String wikitext) {
    return OptionConverters.toJava(
        Wikitext.redirect(requireNonNull(wikitext, "wikitext"), syntax));
  }

  /**
   * The title that {@code text} names, as the wiki writes it: with the namespace's own name, blanks
   * for {@code _}, and a capital first letter where the wiki has them. A part after {@code #} is
   * left out.
   *
   * @param text a title as a person or a page writes it
   * @return the title; empty when no page can have it
   */
  public Optional<String> title(String text) {
    return OptionConverters.toJava(
        syntax.titles().normalize(requireNonNull(text, "text")).toOption());
  }

  /** Made when it is first asked for. */
  private static final class English {
    private static final Wiki WIKI = builder().build();
  }

  /**
   * Describes a wiki by hand. It has MediaWiki's own namespaces under their English names, which
   * every wiki reads beside its own, and the tags, functions and variables of Wikimedia's wikis in
   * English. The words of the wiki's own language are known only by {@link
   * Wiki#ofSiteInfo(String)}.
   *
   * <p>A builder may change, and is for one thread.
   */
  public static final class Builder {

    /** Special, User, MediaWiki and the talk of these two, whatever the wiki's setting. */
    private static final Set<Integer> ALWAYS_CAPITALISED = Set.of(-1, 2, 3, 8, 9);

    private static final int FILE = 6;
    private static final int FILE_TALK = 7;

    private final Map<Integer, String> canonical = new TreeMap<>();
    private final Map<Integer, String> names = new TreeMap<>();
    private final List<SiteInfo.NamespaceAlias> aliases = new ArrayList<>();
    private boolean isCaseSensitive;
    private String language = "";

    private Builder() {
      CollectionConverters.asJava(Namespace$package.Namespace$.MODULE$.CanonicalNames())
          .forEach((id, name) -> canonical.put((Integer) id, name));
      names.putAll(canonical);
      names.put(0, "");
      aliases.add(new SiteInfo.NamespaceAlias(FILE, "Image"));
      aliases.add(new SiteInfo.NamespaceAlias(FILE_TALK, "Image talk"));
    }

    /**
     * Names a namespace. Of one of MediaWiki's own, such as 10 for templates, the English name goes
     * on to be read; any other is added.
     *
     * @param id its number
     * @param name how the wiki writes it; the last one counts when a number is given twice
     * @param aliases other names that the wiki reads
     * @return this builder
     * @throws IllegalArgumentException for a name that is blank or has a {@code :}, and for the
     *     number 0, since the main namespace has no name
     */
    public Builder namespace(int id, String name, String... aliases) {
      requireNonNull(name, "name");
      requireNonNull(aliases, "aliases");
      if (id == 0) {
        throw new IllegalArgumentException("the main namespace has no name");
      }
      String cleaned = cleaned(name);
      List<SiteInfo.NamespaceAlias> added = new ArrayList<>();
      for (String alias : aliases) {
        added.add(new SiteInfo.NamespaceAlias(id, cleaned(requireNonNull(alias, "aliases"))));
      }
      names.put(id, cleaned);
      this.aliases.addAll(added);
      return this;
    }

    private static String cleaned(String name) {
      String cleaned = name.replace('_', ' ').strip();
      if (cleaned.isEmpty() || cleaned.indexOf(':') >= 0) {
        throw new IllegalArgumentException("the name of a namespace is blank or has a colon");
      }
      return cleaned;
    }

    /**
     * Tells that the wiki keeps the first letter of a title as it is written, as Wiktionaries do:
     * {@code $wgCapitalLinks} is {@code false} there. Accounts, special pages and the wiki's
     * messages have a capital one all the same.
     *
     * @return this builder
     */
    public Builder caseSensitive() {
      isCaseSensitive = true;
      return this;
    }

    /**
     * Tells the language of the wiki, which some capital letters depend on: in Turkish that of
     * {@code i} is {@code İ}.
     *
     * @param language its code, such as {@code tr}
     * @return this builder
     */
    public Builder language(String language) {
      this.language = requireNonNull(language, "language");
      return this;
    }

    /**
     * The wiki as it is described now. The builder may go on.
     *
     * @return a new wiki
     */
    public Wiki build() {
      List<NamespaceInfo> namespaces = new ArrayList<>();
      names.forEach(
          (id, name) ->
              namespaces.add(
                  new NamespaceInfo(
                      id,
                      name,
                      OptionConverters.toScala(Optional.ofNullable(canonical.get(id))),
                      caseRule(id),
                      id != 0,
                      id == 0)));
      TitleCodec titles =
          TitleCodec.apply(
                  Scala.vector(namespaces), Scala.vector(aliases), Scala.vector(List.of()))
              .forLanguage(language);
      return new Wiki(WikiSyntax.wikimedia(titles));
    }

    private NamespaceInfo.Case caseRule(int id) {
      return isCaseSensitive && !ALWAYS_CAPITALISED.contains(id)
          ? NamespaceInfo.Case$.CaseSensitive
          : NamespaceInfo.Case$.FirstLetter;
    }
  }
}
