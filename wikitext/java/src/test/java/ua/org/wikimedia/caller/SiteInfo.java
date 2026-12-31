package ua.org.wikimedia.caller;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What a wiki that does not exist says of itself, section by section, as MediaWiki's API answers
 * {@code action=query&meta=siteinfo&formatversion=2}.
 */
record SiteInfo(Map<String, String> sections) {

  static final SiteInfo EXAMPLE =
      new SiteInfo(Map.of())
          .with(
              "general",
              """
              {"mainpage": "Example", "base": "https://example.org/wiki/Example",
               "sitename": "Example", "generator": "MediaWiki 1.47.0", "case": "first-letter",
               "lang": "en", "server": "https://example.org", "articlepath": "/wiki/$1",
               "scriptpath": "/w", "wikiid": "example", "minuploadchunksize": 1024,
               "rtl": false}""")
          .with(
              "namespaces",
              """
              {"-1": {"id": -1, "case": "first-letter", "name": "Special", "subpages": false,
                      "content": false, "canonical": "Special"},
               "0": {"id": 0, "case": "first-letter", "name": "", "subpages": false,
                     "content": true},
               "2": {"id": 2, "case": "first-letter", "name": "User", "subpages": true,
                     "content": false, "canonical": "User"},
               "6": {"id": 6, "case": "first-letter", "name": "File", "subpages": true,
                     "content": false, "canonical": "File"},
               "10": {"id": 10, "case": "first-letter", "name": "Template", "subpages": true,
                      "content": false, "canonical": "Template"},
               "14": {"id": 14, "case": "first-letter", "name": "Category", "subpages": true,
                      "content": false, "canonical": "Category"},
               "100": {"id": 100, "case": "first-letter", "name": "Ex ample", "subpages": true,
                       "content": false}}""")
          .with(
              "namespacealiases",
              """
              [{"id": 6, "alias": "Image"}]""")
          .with(
              "magicwords",
              """
              [{"name": "if", "aliases": ["if"], "case-sensitive": false},
               {"name": "lc", "aliases": ["LC:"], "case-sensitive": false},
               {"name": "ns", "aliases": ["NS:"], "case-sensitive": false},
               {"name": "pagename", "aliases": ["PAGENAME"], "case-sensitive": true},
               {"name": "!", "aliases": ["!"], "case-sensitive": true},
               {"name": "redirect", "aliases": ["#REDIRECT"], "case-sensitive": false}]""")
          .with(
              "functionhooks",
              """
              ["if", "lc", "ns", "examplehook"]""")
          .with(
              "variables",
              """
              ["pagename", "!"]""")
          .with(
              "extensiontags",
              """
              ["<pre>", "<nowiki>", "<ref>", "<Example>"]""")
          .with(
              "protocols",
              """
              ["https://", "mailto:", "//"]""");

  /** The same with this text as the section, in the place of the one that is there. */
  SiteInfo with(String section, String json) {
    Map<String, String> changed = new LinkedHashMap<>(sections);
    changed.put(section, json);
    return new SiteInfo(changed);
  }

  SiteInfo without(String section) {
    Map<String, String> changed = new LinkedHashMap<>(sections);
    changed.remove(section);
    return new SiteInfo(changed);
  }

  /** The sections as one object. */
  String query() {
    return sections.entrySet().stream()
        .map(section -> "\"%s\": %s".formatted(section.getKey(), section.getValue()))
        .collect(Collectors.joining(",\n", "{", "}"));
  }

  /** The whole answer. */
  String json() {
    return "{\"batchcomplete\": true, \"query\": " + query() + "}";
  }
}
