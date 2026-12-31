import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gplx.Bry_;
import gplx.Bry_bfr;
import gplx.Bry_bfr_;
import gplx.Datetime_now;
import gplx.Gfo_invk_;
import gplx.Io_url_;
import gplx.Keyval;
import gplx.Keyval_;
import gplx.String_;
import gplx.xowa.Xoa_ttl;
import gplx.xowa.Xoae_app;
import gplx.xowa.Xoae_page;
import gplx.xowa.Xowe_wiki;
import gplx.xowa.addons.parsers.mediawikis.Xop_mediawiki_mgr;
import gplx.xowa.apps.gfs.Gfs_php_converter;
import gplx.xowa.htmls.core.htmls.Xoh_wtr_ctx;
import gplx.xowa.langs.funcs.Xol_func_itm;
import gplx.xowa.langs.kwds.Xol_kwd_grp;
import gplx.xowa.langs.kwds.Xol_kwd_grp_;
import gplx.xowa.langs.kwds.Xol_kwd_itm;
import gplx.xowa.langs.msgs.Xol_msg_itm;
import gplx.xowa.langs.msgs.Xol_msg_itm_;
import gplx.xowa.parsers.Xop_ctx;
import gplx.xowa.wikis.data.Xow_db_mgr;
import gplx.xowa.wikis.domains.Xow_domain_itm;
import gplx.xowa.wikis.domains.Xow_domain_itm_;
import gplx.xowa.wikis.nss.Xow_ns_case_;
import gplx.xowa.wikis.nss.Xow_ns_mgr;
import gplx.xowa.wikis.pages.Xopg_view_mode_;
import gplx.xowa.xtns.scribunto.Scrib_xtn_mgr;
import gplx.xowa.xtns.wbases.Wdata_wiki_mgr;
import gplx.xowa.xtns.wbases.dbs.Wbase_pid_tbl;
import gplx.xowa.xtns.wbases.dbs.Wbase_qid_tbl;
import gplx.xowa.xtns.wbases.stores.Wbase_prop_mgr_loader_;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeSet;
import java.util.function.ToLongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Answers the cases of parser-features with XOWA, by the protocol of ../README.md. */
public final class Adapter {
  private static final String VERSION = "4.6.15.2101";
  private static final String ITEMS = "www.wikidata.org";
  private static final String TABLES = "commons.wikimedia.org";
  private static final String DATA = "Data";
  private static final String MESSAGE = "MediaWiki:";
  private static final String FILE_OF_CASE = "Media:";
  /** The letters behind a link that belong to it, as a wiki's siteinfo writes them. */
  private static final Pattern TRAIL = Pattern.compile("\\(\\[([^\\]]*)\\]\\+\\)");
  private static final int DATA_ID = 486;
  /** What its user may choose for modules, `lua` or, as it comes, `luaj`. */
  private static final String ENGINE = System.getenv("ADAPTER_LUA");

  public static void main(String[] arguments) throws Exception {
    PrintStream out = new PrintStream(System.out, true, "UTF-8");
    // XOWA talks on the standard output.
    System.setOut(System.err);
    BufferedReader in =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    Site site = null;
    for (String line = in.readLine(); line != null; line = in.readLine()) {
      JsonObject asked = JsonParser.parseString(line).getAsJsonObject();
      Map<String, Object> answer = new HashMap<>();
      if (asked.has("site")) {
        site = new Site(asked);
        answer.put("ready", VERSION);
      } else {
        answer.put("id", asked.get("id").getAsString());
        try {
          site.answer(asked, answer);
        } catch (Throwable error) {
          error.printStackTrace();
          answer.put("failed", error.toString());
          if (isOurs(error)) answer.put("by", "adapter");
        }
      }
      out.println(new Gson().toJson(answer));
    }
    // Threads of XOWA are still there.
    System.exit(0);
  }

  /** Whether this adapter threw, and not the parser. */
  private static boolean isOurs(Throwable error) {
    Throwable cause = error;
    while (cause.getCause() != null) cause = cause.getCause();
    for (StackTraceElement frame : cause.getStackTrace())
      if (!frame.getClassName().matches("(java|javax|jdk|sun|com\\.google\\.gson)\\..*"))
        return frame.getClassName().matches("Adapter(\\$.*)?");
    return false;
  }

  private static byte[] bytes(String text) {
    return Bry_.new_u8(text);
  }

  /** The wiki, told to XOWA in the ways that it has for it. */
  private static final class Site {
    final Xowe_wiki wiki;
    /** The wiki of tables, where XOWA looks for them. */
    final Xowe_wiki tables;
    final Map<String, String> messages = new HashMap<>();
    /** The names of the wiki's functions and variables that XOWA has not, by any of them. */
    final Map<String, String> lacked = new HashMap<>();
    final Set<String> asked = new HashSet<>();

    Site(JsonObject told) throws Exception {
      JsonObject site = told.getAsJsonObject("site");
      JsonObject query = site.getAsJsonObject("query");
      JsonObject general = query.getAsJsonObject("general");
      String language = general.get("lang").getAsString();
      TimeZone.setDefault(TimeZone.getTimeZone(site.get("zone").getAsString()));
      Path root = Files.createTempDirectory("xowa");
      Files.createSymbolicLink(root.resolve("bin"), Paths.get("/parser/xowa/bin"));
      Xop_mediawiki_mgr parsers = Xop_mediawiki_mgr.New(root + "/");
      Xoae_app app = (Xoae_app) hidden(parsers, "app");
      wiki = made(parsers, app, language + ".wikipedia.org");
      if (ENGINE != null) {
        // Its settings would find the program by the kind of the computer.
        app.Prog_mgr().App_lua().Exe_url_(
            Io_url_.new_fil_(root + "/bin/linux_64/lua/lua"));
        Gfo_invk_.Invk_by_val(wiki.Xtn_mgr().Get_or_fail(Scrib_xtn_mgr.XTN_KEY),
            "xowa.addon.scribunto.engine", ENGINE);
      }
      Matcher trail = TRAIL.matcher(general.get("linktrail").getAsString());
      if (trail.find())
        trail(trail.group(1).codePoints().toArray());
      wiki.Props().Siteinfo_misc_(bytes(general.get("sitename").getAsString() + "|"));
      namespaces(query);
      for (JsonElement one : query.getAsJsonArray("interwikimap")) {
        JsonObject other = one.getAsJsonObject();
        String address = other.get("url").getAsString();
        String domain = address.replaceFirst("^(?:https?:)?//([^/]*).*", "$1");
        wiki.Xwiki_mgr().Add_by_atrs(bytes(other.get("prefix").getAsString()), bytes(domain),
            bytes(address.replace("$1", "~{0}")));
      }
      for (Map.Entry<String, JsonElement> one : site.getAsJsonObject("messages").entrySet())
        messages.put(one.getKey(), one.getValue().getAsString());
      words(query);
      // What it looks for as a template and is a function of the wiki, it does not know.
      wiki.Cache_mgr().Page_cache().Load_wkr_(title -> {
        asked.add(String_.new_u8(title));
        return null;
      });
      tables = made(parsers, app, TABLES);
      tables.Ns_mgr().Add_new(DATA_ID, DATA);
      tables.Ns_mgr().Init();
      if (told.getAsJsonArray("entities").size() > 0) {
        Xow_db_mgr data = made(parsers, app, ITEMS).Data__core_mgr();
        // An import of a dump would make these tables; what stands in them is told below.
        data.Db__wbase_(data.Db__core());
        Wbase_qid_tbl.New_load(data).Create_tbl();
        Wbase_pid_tbl.New_load(data).Create_tbl();
        items(app.Wiki_mgr().Wdata_mgr(), told.getAsJsonArray("entities"));
      }
    }

    /** A wiki with an empty database, which XOWA's own class makes and does not hand out. */
    private static Xowe_wiki made(Xop_mediawiki_mgr parsers, Xoae_app app, String domain)
        throws Exception {
      Xowe_wiki made = (Xowe_wiki) hidden(parsers.Make(domain), "wiki");
      app.Wiki_mgr().Add(made);
      // An import of a dump makes it; nothing is imported here.
      made.Data__core_mgr().Db__core().Tbl__text().Create_tbl();
      return made;
    }

    private static Object hidden(Object of, String name) throws Exception {
      Field field = of.getClass().getDeclaredField(name);
      field.setAccessible(true);
      return field.get(of);
    }

    private void namespaces(JsonObject query) {
      Xow_ns_mgr all = wiki.Ns_mgr();
      all.Clear();
      all.Aliases_clear();
      for (Map.Entry<String, JsonElement> one : query.getAsJsonObject("namespaces").entrySet()) {
        JsonObject namespace = one.getValue().getAsJsonObject();
        all.Add_new(namespace.get("id").getAsInt(), bytes(namespace.get("name").getAsString()),
            Xow_ns_case_.Tid__1st, false);
        all.Ids_get_or_null(namespace.get("id").getAsInt())
            .Subpages_enabled_(namespace.get("subpages").getAsBoolean());
        if (namespace.has("canonical"))
          all.Aliases_add(namespace.get("id").getAsInt(),
              namespace.get("canonical").getAsString().replace(' ', '_'));
      }
      for (JsonElement one : query.getAsJsonArray("namespacealiases")) {
        JsonObject alias = one.getAsJsonObject();
        all.Aliases_add(alias.get("id").getAsInt(),
            alias.get("alias").getAsString().replace(' ', '_'));
      }
      all.Init_w_defaults();
      Xow_db_mgr data = wiki.Data__core_mgr();
      data.Db__core().Conn().Exec_sql("DELETE FROM site_ns;");
      data.Db__core().Tbl__ns().Insert(all);
    }

    /** Tells the wiki's words for the functions and variables that XOWA has, each in the form that
     *  its own list of words has: `#if`, `lc`. */
    private void words(JsonObject query) {
      Set<String> called = new HashSet<>();
      query.getAsJsonArray("functionhooks").forEach(one -> called.add(one.getAsString()));
      query.getAsJsonArray("variables").forEach(one -> called.add(one.getAsString()));
      Map<String, List<String>> all = new HashMap<>();
      for (JsonElement one : query.getAsJsonArray("magicwords")) {
        JsonObject word = one.getAsJsonObject();
        String id = word.get("name").getAsString();
        if (!called.contains(id)) continue;
        List<String> names = new ArrayList<>();
        for (JsonElement alias : word.getAsJsonArray("aliases"))
          names.add(alias.getAsString().replaceAll("^#|:$", ""));
        all.put(id, names);
        int number = Xol_kwd_grp_.Id_by_bry(bytes(id));
        Xol_kwd_grp group = number < 0 ? null : wiki.Lang().Kwd_mgr().Get_at(number);
        if (group == null) continue;
        Set<String> words = new LinkedHashSet<>();
        for (Xol_kwd_itm known : group.Itms()) words.add(String_.new_u8(known.Val()));
        String mark = words.stream().anyMatch(known -> known.startsWith("#")) ? "#" : "";
        names.forEach(name -> words.add(mark + name));
        group.Srl_load(word.get("case-sensitive").getAsBoolean(),
            words.stream().map(Adapter::bytes).toArray(byte[][]::new));
      }
      wiki.Lang().Evt_lang_changed();
      all.forEach((id, names) -> {
        if (names.stream().noneMatch(name -> isKnown(name) || isKnown("#" + name)))
          for (String name : names) lacked.put(name.toLowerCase(Locale.ROOT), id);
      });
    }

    /** Letters, and ranges of them such as `a-z`. */
    private void trail(int[] letters) {
      for (int at = 0; at < letters.length; at++) {
        boolean isRange = at + 2 < letters.length && letters[at + 1] == '-';
        int last = isRange ? letters[at + 2] : letters[at];
        for (int letter = letters[at]; letter <= last; letter++)
          wiki.Lang().Lnki_trail_mgr().Add(bytes(new String(Character.toChars(letter))));
        if (isRange) at += 2;
      }
    }

    private boolean isKnown(String name) {
      Xol_func_itm found = new Xol_func_itm();
      byte[] called = bytes(name);
      wiki.Lang().Func_regy().Find_defn(found, called, 0, called.length);
      return found.Tid() != 0;
    }

    /** The items as pages of a wiki of items, and what XOWA's import of a dump would note of them:
     *  which page has which item, the properties by their names, their types. */
    private void items(Wdata_wiki_mgr all, JsonArray entities) {
      Xowe_wiki of = all.Wdata_wiki();
      if (of.Ns_mgr().Ids_get_or_null(Wdata_wiki_mgr.Ns_property) == null) {
        of.Ns_mgr().Add_new(Wdata_wiki_mgr.Ns_property, Wdata_wiki_mgr.Ns_property_name);
        of.Ns_mgr().Init();
      }
      List<Keyval> types = new ArrayList<>();
      Bry_bfr buffer = Bry_bfr_.New();
      for (JsonElement one : entities) {
        JsonObject entity = one.getAsJsonObject();
        String id = entity.has("id") ? entity.get("id").getAsString()
            : entity.get("entity").getAsString();
        boolean isProperty = id.startsWith("P");
        save(of, isProperty ? Wdata_wiki_mgr.Ns_property_name + ":" + id : id, entity.toString());
        if (isProperty && entity.has("datatype")) {
          types.add(Keyval_.new_(id, entity.get("datatype").getAsString()));
          for (JsonElement label : values(entity, "labels"))
            all.Pid_mgr.Add(bytes(label.getAsJsonObject().get("language").getAsString() + "|"
                + label.getAsJsonObject().get("value").getAsString()),
                Integer.parseInt(id.substring(1)));
        }
        for (JsonElement link : values(entity, "sitelinks")) {
          String name = link.getAsJsonObject().get("site").getAsString();
          if (name.equals(String_.new_u8(wiki.Wdata_wiki_abrv()))) {
            Xoa_ttl title =
                wiki.Ttl_parse(bytes(link.getAsJsonObject().get("title").getAsString()));
            Xow_domain_itm domain = wiki.Domain_itm();
            all.Qid_mgr.Add(buffer, domain.Lang_orig_key(), domain.Domain_type_id(),
                title.Ns().Num_bry(), title.Page_db(), bytes(id));
          }
        }
      }
      all.Prop_mgr().Loader_(Wbase_prop_mgr_loader_.New_mock(types.toArray(new Keyval[0])));
    }

    private static List<JsonElement> values(JsonObject of, String key) {
      List<JsonElement> found = new ArrayList<>();
      if (of.has(key) && of.get(key).isJsonObject())
        of.getAsJsonObject(key).entrySet().forEach(one -> found.add(one.getValue()));
      return found;
    }

    private static void save(Xowe_wiki of, String title, String text) {
      of.Db_mgr().Save_mgr().Data_create(of, of.Ttl_parse(bytes(title)), bytes(text));
    }

    void answer(JsonObject question, Map<String, Object> answer) {
      wiki.Cache_mgr().Page_cache().Free_mem(true);
      wiki.Cache_mgr().Ifexist_cache().Clear();
      wiki.Cache_mgr().Defn_cache().Free_mem_all();
      wiki.Cache_mgr().Lst_cache().Clear();
      wiki.Cache_mgr().Misc_cache().Clear();
      wiki.Parser_mgr().Scrib().Core_term();
      tables.Cache_mgr().Page_cache().Free_mem(true);
      tables.Cache_mgr().Ifexist_cache().Clear();
      for (Xowe_wiki one : new Xowe_wiki[] {wiki, tables})
        for (String table : new String[] {"page", "text"})
          one.Data__core_mgr().Db__core().Conn().Exec_sql("DELETE FROM " + table + ";");
      numbers(question.getAsJsonObject("statistics"));
      wiki.Msg_mgr().Clear();
      messages.forEach(this::message);
      for (Map.Entry<String, JsonElement> page : question.getAsJsonObject("pages").entrySet())
        if (page.getKey().startsWith(MESSAGE)) {
          String key = page.getKey().substring(MESSAGE.length()).replace(' ', '_');
          message(key.substring(0, 1).toLowerCase(Locale.ROOT) + key.substring(1),
              page.getValue().getAsString());
        }
      for (Map.Entry<String, JsonElement> page : question.getAsJsonObject("pages").entrySet())
        if (page.getKey().startsWith(FILE_OF_CASE))
          // A file that the wiki has: XOWA looks for its page on Commons.
          save(tables, "File:" + page.getKey().substring(FILE_OF_CASE.length()), "");
        else
          save(page.getKey().startsWith(DATA + ":") ? tables : wiki, page.getKey(),
              page.getValue().getAsString());
      asked.clear();
      Xoae_page page =
          Xoae_page.New(wiki, wiki.Ttl_parse(bytes(question.get("title").getAsString())));
      page.Db().Text().Text_bry_(bytes(question.get("text").getAsString()));
      page.Db().Page().Modified_on_(Datetime_now.Get());
      Xop_ctx context = wiki.Parser_mgr().Ctx();
      context.Clear_all();
      // The page is new: to clear it would only take its time away.
      wiki.Parser_mgr().Parse(page, false);
      String expanded = String_.new_u8(page.Root().Data_mid());
      if (question.get("want").getAsString().equals("html")) {
        Bry_bfr buffer = Bry_bfr_.New();
        wiki.Html_mgr().Page_wtr_mgr().Wkr(Xopg_view_mode_.Tid__read)
            .Write_hdump(buffer, context, Xoh_wtr_ctx.Embeddable, page);
        answer.put("html", buffer.To_str_and_clear());
      } else {
        answer.put("text", expanded);
      }
      answer.put("lacks", lacks(expanded));
    }

    /** The numbers of the wiki, which XOWA reads from its database. It has 0 for those that nobody
     *  tells. */
    private void numbers(JsonObject told) {
      ToLongFunction<String> of = name -> told == null ? 0 : told.get(name).getAsLong();
      wiki.Stats().Load_by_db(of.applyAsLong("pages"), of.applyAsLong("articles"),
          (int) of.applyAsLong("images"), of.applyAsLong("edits"), 0, of.applyAsLong("users"),
          of.applyAsLong("activeusers"), (int) of.applyAsLong("admins"));
    }

    /** The text of a message, as XOWA takes one from a page. */
    private void message(String key, String text) {
      Xol_msg_itm message = wiki.Msg_mgr().Get_or_make(bytes(key));
      message.Defined_in_(Xol_msg_itm.Defined_in__wiki);
      Xol_msg_itm_.update_val_(message, Gfs_php_converter.To_gfs(Bry_bfr_.New(), bytes(text)));
    }

    /** The names that the wiki has and that XOWA took for templates: it looked for them, or left a
     *  link to them. */
    private Set<String> lacks(String expanded) {
      String template = wiki.Ns_mgr().Ns_template().Name_db_str() + ":";
      List<String> taken = new ArrayList<>(asked);
      Matcher link = Pattern.compile("\\[\\[:([^\\[\\]|]*)").matcher(expanded);
      while (link.find()) taken.add(link.group(1));
      Set<String> found = new TreeSet<>();
      for (String title : taken)
        if (title.startsWith(template)) {
          String name = title.substring(template.length()).replaceAll("^#|:.*", "")
              .toLowerCase(Locale.ROOT);
          if (lacked.containsKey(name)) found.add(lacked.get(name));
        }
      return found;
    }
  }
}
