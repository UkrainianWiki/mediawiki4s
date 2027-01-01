import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gplx.Bry_;
import gplx.Bry_bfr;
import gplx.Bry_bfr_;
import gplx.String_;
import gplx.xowa.Xoae_page;
import gplx.xowa.Xowe_wiki;
import gplx.xowa.addons.parsers.mediawikis.Xop_mediawiki_mgr;
import gplx.xowa.parsers.Xop_ctx;
import gplx.xowa.parsers.Xop_root_tkn;
import gplx.xowa.parsers.Xop_tkn_itm;
import gplx.xowa.parsers.Xop_tkn_itm_;
import gplx.xowa.parsers.apos.Xop_apos_tkn;
import gplx.xowa.parsers.apos.Xop_apos_tkn_;
import gplx.xowa.parsers.hdrs.Xop_hdr_tkn;
import gplx.xowa.parsers.htmls.Mwh_atr_itm;
import gplx.xowa.parsers.lists.Xop_list_tkn;
import gplx.xowa.parsers.lnkes.Xop_lnke_tkn;
import gplx.xowa.parsers.lnkis.Xop_lnki_tkn;
import gplx.xowa.parsers.miscs.Xop_ignore_tkn;
import gplx.xowa.parsers.amps.Xop_amp_tkn_ent;
import gplx.xowa.parsers.tmpls.Arg_itm_tkn;
import gplx.xowa.parsers.tmpls.Arg_nde_tkn;
import gplx.xowa.parsers.tmpls.Xot_fmtr;
import gplx.xowa.parsers.tmpls.Xot_fmtr_prm;
import gplx.xowa.parsers.tmpls.Xot_invk_tkn;
import gplx.xowa.parsers.tmpls.Xot_prm_tkn;
import gplx.xowa.parsers.xndes.Xop_xnde_tkn;
import gplx.xowa.xtns.cites.Ref_nde;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The probes of runs.py with XOWA: see ../README.md. It reads a page twice: first its templates,
 *  parameters and tags, then the page that they were expanded in. It writes the first tree as wikitext again. */
public final class Program {
  /** What its first step tells apart. */
  private static final List<String> OF_FIRST =
      Arrays.asList("template", "parameter", "tag", "comment");
  private static Xowe_wiki wiki;
  private static final Map<String, String> PAGES = new HashMap<>();

  public static void main(String[] args) throws Exception {
    Path root = Files.createTempDirectory("xowa");
    Files.createSymbolicLink(root.resolve("bin"), Paths.get("/parser/xowa/bin"));
    // Its class for programs makes a wiki and does not hand it out.
    Object made = Xop_mediawiki_mgr.New(root + "/").Make("en.wikipedia.org");
    Field hidden = made.getClass().getDeclaredField("wiki");
    hidden.setAccessible(true);
    wiki = (Xowe_wiki) hidden.get(made);
    wiki.Data__core_mgr().Db__core().Tbl__text().Create_tbl();
    Protocol.serve("4.6.15.2101", Program::answer);
    // Threads of XOWA are still there.
    System.exit(0);
  }

  private static boolean answer(JsonObject asked, Map<String, Object> answer) {
    String text = asked.get("text").getAsString();
    switch (asked.get("row").getAsString()) {
      case "read":
        answer.put("value", read(text, asked));
        return true;
      case "tree":
        List<String> kinds = new ArrayList<>();
        for (JsonElement kind : asked.getAsJsonArray("kinds")) kinds.add(kind.getAsString());
        Xop_root_tkn root = OF_FIRST.containsAll(kinds) ? first(text) : second(asked);
        answer.put("tree", tree(children(root), root.Root_src()));
        return true;
      case "tables":
        Xop_root_tkn page = second(asked);
        List<Object> tables = new ArrayList<>();
        tables(children(page), page.Root_src(), tables);
        answer.put("tables", tables);
        return true;
      case "lists":
        Xop_root_tkn whole = second(asked);
        List<Object> lists = new ArrayList<>();
        lists(children(whole), whole.Root_src(), 0, "ul", lists);
        answer.put("lists", lists);
        return true;
      case "weblinks":
        Xop_root_tkn linking = second(asked);
        List<Object> links = new ArrayList<>();
        weblinks(children(linking), linking.Root_src(), links);
        answer.put("weblinks", links);
        return true;
      case "tags":
        List<Object> tags = new ArrayList<>();
        tags(children(second(asked)), tags);
        answer.put("tags", tags);
        return true;
      case "emphasis":
        Xop_root_tkn marked = second(asked);
        List<Object> texts = new ArrayList<>();
        emphasis(children(marked), marked.Root_src(), texts);
        answer.put("emphasis", texts);
        return true;
      case "change":
      case "stays":
        answer.put("text", changed(text, asked));
        return true;
      default:
        return false;
    }
  }

  private static Xop_root_tkn first(String text) {
    byte[] src = Bry_.new_u8(text);
    Xop_ctx context = wiki.Parser_mgr().Ctx();
    context.Clear_all();
    Xop_root_tkn root = wiki.Parser_mgr().Main().Parse_text_to_defn_obj(
        context, context.Tkn_mkr(), wiki.Ns_mgr().Ns_main(), Bry_.new_u8("Приклад"), src).Root();
    return root.Root_src_(src);
  }

  private static Xop_root_tkn second(JsonObject asked) {
    wiki.Cache_mgr().Page_cache().Free_mem(true);
    wiki.Cache_mgr().Defn_cache().Free_mem_all();
    for (String table : new String[] {"page", "text"})
      wiki.Data__core_mgr().Db__core().Conn().Exec_sql("DELETE FROM " + table + ";");
    for (Map.Entry<String, JsonElement> one : asked.getAsJsonObject("pages").entrySet()) {
      String title = "Template:" + one.getKey().substring(one.getKey().indexOf(':') + 1);
      wiki.Db_mgr().Save_mgr().Data_create(wiki, wiki.Ttl_parse(Bry_.new_u8(title)),
          Bry_.new_u8(one.getValue().getAsString()));
    }
    Xoae_page page =
        Xoae_page.New(wiki, wiki.Ttl_parse(Bry_.new_u8(asked.get("title").getAsString())));
    page.Db().Text().Text_bry_(Bry_.new_u8(asked.get("text").getAsString()));
    wiki.Parser_mgr().Ctx().Clear_all();
    wiki.Parser_mgr().Parse(page, false);
    return page.Root();
  }

  private static String text(byte[] src, int from, int until) {
    return from < 0 || until <= from ? "" : String_.new_u8(Arrays.copyOfRange(src, from, until));
  }

  private static List<Xop_tkn_itm> children(Xop_tkn_itm token) {
    List<Xop_tkn_itm> found = new ArrayList<>();
    if (token instanceof Xop_xnde_tkn && ((Xop_xnde_tkn) token).Xnde_xtn() instanceof Ref_nde) {
      Xop_root_tkn body = ((Ref_nde) ((Xop_xnde_tkn) token).Xnde_xtn()).Body();
      if (body != null) found.add(body);
      return found;
    }
    if (token instanceof Xot_invk_tkn) {
      Xot_invk_tkn call = (Xot_invk_tkn) token;
      found.add(call.Name_tkn());
      for (int at = 0; at < call.Args_len(); at++) found.add(call.Args_get_by_idx(at));
    } else if (token instanceof Arg_nde_tkn) {
      found.add(((Arg_nde_tkn) token).Key_tkn());
      found.add(((Arg_nde_tkn) token).Val_tkn());
    } else if (token instanceof Xot_prm_tkn) {
      Xot_prm_tkn parameter = (Xot_prm_tkn) token;
      if (parameter.Find_tkn() != null) found.add(parameter.Find_tkn());
      // It hands its default to who writes it, and to nobody else.
      parameter.Tmpl_fmt(null, null, new Xot_fmtr() {
        @Override
        public void Reg_prm(Xop_ctx context, byte[] src, Xot_prm_tkn self, int number, byte[] key,
            Xop_tkn_itm other) {
          if (other != null) found.add(other);
        }

        @Override
        public void Reg_ary(Xop_ctx context, byte[] src, boolean isStatic, int from, int until,
            int count, Xop_tkn_itm[] some) {}

        @Override
        public void Reg_tmpl(Xop_ctx context, byte[] src, Xop_tkn_itm name, int count,
            Arg_nde_tkn[] arguments) {}

        @Override
        public void Reg_arg(Xop_ctx context, byte[] src, int place, Arg_nde_tkn self) {}
      });
    } else if (token instanceof Xop_lnki_tkn) {
      found.add(((Xop_lnki_tkn) token).Caption_tkn());
    } else {
      for (int at = 0; at < token.Subs_len(); at++) found.add(token.Subs_get(at));
    }
    return found;
  }

  /** What a call is called stands where an argument has its name. */
  private static String name(Xot_invk_tkn call, byte[] src) {
    Arg_nde_tkn name = call.Name_tkn();
    return written(name.KeyTkn_exists() ? name.Key_tkn() : name.Val_tkn(), src);
  }

  private static String written(Arg_itm_tkn part, byte[] src) {
    return text(src, part.Dat_bgn(), part.Dat_end()).trim();
  }

  // The first step: calls and their arguments.

  private static String read(String text, JsonObject asked) {
    byte[] src = Bry_.new_u8(text);
    Xot_invk_tkn call = call(first(text), src, asked.get("call").getAsString());
    if (call == null) throw new Protocol.NotFound();
    int at = names(call, src).lastIndexOf(asked.get("name").getAsString());
    return at < 0 ? null : written(call.Args_get_by_idx(at).Val_tkn(), src);
  }

  /** What the values of a call are called, those without a name by their number. */
  private static List<String> names(Xot_invk_tkn call, byte[] src) {
    List<String> names = new ArrayList<>();
    int place = 0;
    for (int at = 0; at < call.Args_len(); at++) {
      Arg_nde_tkn argument = call.Args_get_by_idx(at);
      names.add(argument.KeyTkn_exists() ? written(argument.Key_tkn(), src)
          : String.valueOf(++place));
    }
    return names;
  }

  /** Its writer goes through the tree, and a program that extends it writes a part otherwise. The
   *  blanks around a value are in the value, so the program writes them anew. */
  private static final class Changed extends Xot_fmtr_prm {
    private final Xot_invk_tkn call;
    private final Map<String, String> set = new HashMap<>();
    private final List<String> removed = new ArrayList<>();

    Changed(Xot_invk_tkn call, JsonObject asked) {
      this.call = call;
      if (asked.has("set"))
        asked.getAsJsonObject("set").entrySet()
            .forEach(one -> set.put(one.getKey(), one.getValue().getAsString()));
      if (asked.has("remove"))
        asked.getAsJsonArray("remove").forEach(name -> removed.add(name.getAsString()));
    }

    private void write(String text) {
      for (byte one : Bry_.new_u8(text)) Write(one);
    }

    @Override
    public void Reg_tmpl(Xop_ctx context, byte[] src, Xop_tkn_itm name, int count,
        Arg_nde_tkn[] arguments) {
      if (name != call.Name_tkn()) {
        super.Reg_tmpl(context, src, name, count, arguments);
        return;
      }
      write("{{");
      name.Tmpl_fmt(context, src, this);
      List<String> names = names(call, src);
      for (int at = 0; at < count; at++) {
        Arg_nde_tkn argument = arguments[at];
        boolean named = argument.KeyTkn_exists();
        String own = names.get(at);
        if (removed.contains(own)) continue;
        write("|");
        // Of two with one name a template gets the last.
        if (!set.containsKey(own) || names.lastIndexOf(own) != at) {
          argument.Tmpl_fmt(context, src, this);
          continue;
        }
        if (named) {
          argument.Key_tkn().Tmpl_fmt(context, src, this);
          write("=");
        }
        String was = printed(argument.Val_tkn(), context, src, new Xot_fmtr_prm());
        String behind = was.trim().isEmpty() ? "" : was.replaceFirst("(?s)^.*\\S", "");
        write(was.replaceFirst("(?s)\\S.*$", "") + set.remove(own) + behind);
      }
      set.forEach((own, value) -> write("|" + own + "=" + value));
      write("}}");
    }
  }

  private static String printed(
      Xop_tkn_itm token, Xop_ctx context, byte[] src, Xot_fmtr_prm writer) {
    Bry_bfr written = Bry_bfr_.New();
    token.Tmpl_fmt(context, src, writer);
    writer.Print(written);
    return written.To_str_and_clear();
  }

  private static String changed(String text, JsonObject asked) {
    byte[] src = Bry_.new_u8(text);
    Xop_root_tkn root = first(text);
    Xot_invk_tkn call = call(root, src, asked.get("call").getAsString());
    if (call == null) throw new Protocol.NotFound();
    return printed(root, wiki.Parser_mgr().Ctx(), src, new Changed(call, asked));
  }

  private static Xot_invk_tkn call(Xop_tkn_itm token, byte[] src, String name) {
    if (token instanceof Xot_invk_tkn) {
      String own = name((Xot_invk_tkn) token, src);
      if (!own.isEmpty() && (own.substring(0, 1).toUpperCase() + own.substring(1)).equals(name))
        return (Xot_invk_tkn) token;
    }
    for (Xop_tkn_itm child : children(token)) {
      Xot_invk_tkn found = call(child, src, name);
      if (found != null) return found;
    }
    return null;
  }

  // The tree. Bold text is a pair of tokens in it, one that begins and one that ends.

  private static List<Object> tree(List<Xop_tkn_itm> tokens, byte[] src) {
    List<Object> top = new ArrayList<>();
    Deque<List<Object>> open = new ArrayDeque<>();
    open.push(top);
    for (Xop_tkn_itm token : tokens) {
      if (token instanceof Xop_apos_tkn) {
        String command = command(token);
        if (command.matches(".*b[bi]*-.*") && open.size() > 1) open.pop();
        if (command.matches(".*b[bi]*\\+.*")) {
          List<Object> inside = new ArrayList<>();
          open.peek().add(Protocol.element("bold", null, inside));
          open.push(inside);
        }
        continue;
      }
      List<Object> inside = tree(children(token), src);
      Object element = element(token, src, inside);
      if (element == null) open.peek().addAll(inside);
      else open.peek().add(element);
    }
    return top;
  }

  private static Object element(Xop_tkn_itm token, byte[] src, List<Object> inside) {
    if (token instanceof Xot_invk_tkn)
      return Protocol.element(
          "template", name((Xot_invk_tkn) token, src), inside);
    if (token instanceof Xot_prm_tkn)
      return Protocol.element("parameter", written(((Xot_prm_tkn) token).Find_tkn(), src), inside);
    if (token instanceof Xop_ignore_tkn
        && ((Xop_ignore_tkn) token).Ignore_type() == Xop_ignore_tkn.Ignore_tid_comment)
      return Protocol.element("comment", null, inside);
    if (token instanceof Xop_hdr_tkn)
      return Protocol.element("heading", ((Xop_hdr_tkn) token).Num(), inside);
    if (token instanceof Xop_lnki_tkn)
      return Protocol.element("link", ((Xop_lnki_tkn) token).Ttl() == null ? null
          : String_.new_u8(((Xop_lnki_tkn) token).Ttl().Full_txt()), inside);
    if (token.Tkn_tid() == Xop_tkn_itm_.Tid_tblw_tb) return Protocol.element("table", null, inside);
    if (token instanceof Xop_xnde_tkn) {
      String name = tag(token);
      if (((Xop_xnde_tkn) token).Tag().Xtn() || name.equals("nowiki"))
        return Protocol.element("tag", name, inside);
      if (name.equals("table")) return Protocol.element("table", null, inside);
    }
    return null;
  }

  private static String tag(Xop_tkn_itm token) {
    return token instanceof Xop_xnde_tkn ? ((Xop_xnde_tkn) token).Tag().Name_str() : "";
  }

  /** The page's text of some tokens, without those that `left` tells to leave out. */
  private static String own(
      List<Xop_tkn_itm> tokens, byte[] src, java.util.function.Predicate<Xop_tkn_itm> left) {
    StringBuilder all = new StringBuilder();
    // A line end between two tokens has no token with a place of its own.
    int at = -1;
    for (Xop_tkn_itm token : tokens) {
      int from = token.Src_bgn_grp(token.Tkn_grp(), token.Tkn_sub_idx());
      int until = token.Src_end_grp(token.Tkn_grp(), token.Tkn_sub_idx());
      if (from < 0 || until < from) continue;
      String between = text(src, at, from);
      if (between.trim().isEmpty()) all.append(between);
      if (token instanceof Xop_amp_tkn_ent)
        all.appendCodePoint(((Xop_amp_tkn_ent) token).Char_int());
      else if (!left.test(token) && !(token instanceof Xop_ignore_tkn))
        all.append(text(src, Math.max(from, at), until));
      at = Math.max(at, until);
    }
    return all.toString();
  }

  private static boolean isTable(Xop_tkn_itm token) {
    return token.Tkn_tid() == Xop_tkn_itm_.Tid_tblw_tb || tag(token).equals("table");
  }

  private static void tables(List<Xop_tkn_itm> tokens, byte[] src, List<Object> found) {
    for (Xop_tkn_itm token : tokens) {
      if (isTable(token)) {
        List<Object> rows = new ArrayList<>();
        found.add(rows);
        rows(children(token), src, rows);
      }
      tables(children(token), src, found);
    }
  }

  private static void rows(List<Xop_tkn_itm> tokens, byte[] src, List<Object> rows) {
    for (Xop_tkn_itm token : tokens) {
      if (isTable(token)) continue;
      if (token.Tkn_tid() == Xop_tkn_itm_.Tid_tblw_tr || tag(token).equals("tr")) {
        List<Object> cells = new ArrayList<>();
        rows.add(cells);
        for (Xop_tkn_itm cell : children(token))
          if (cell.Tkn_tid() == Xop_tkn_itm_.Tid_tblw_td
              || cell.Tkn_tid() == Xop_tkn_itm_.Tid_tblw_th || tag(cell).matches("t[dh]"))
            cells.add(own(children(cell), src, Program::isTable));
      } else {
        rows(children(token), src, rows);
      }
    }
  }

  private static void weblinks(List<Xop_tkn_itm> tokens, byte[] src, List<Object> found) {
    for (Xop_tkn_itm token : tokens) {
      if (token instanceof Xop_lnke_tkn) {
        Xop_lnke_tkn link = (Xop_lnke_tkn) token;
        String label = link.Lnke_typ() == Xop_lnke_tkn.Lnke_typ_text ? ""
            : own(children(link), src, one -> false);
        found.add(Arrays.asList(text(src, link.Lnke_href_bgn(), link.Lnke_href_end()),
            label.isEmpty() ? null : label));
        continue;
      }
      weblinks(children(token), src, found);
    }
  }

  /** The cells of a table in wikitext are tokens of another kind than its tags. */
  private static void tags(List<Xop_tkn_itm> tokens, List<Object> found) {
    for (Xop_tkn_itm token : tokens) {
      if (token instanceof Xop_xnde_tkn) {
        Xop_xnde_tkn tag = (Xop_xnde_tkn) token;
        if (!tag.Tag().Xtn() && !tag(tag).equals("nowiki")) {
          Map<String, String> attributes = new HashMap<>();
          if (tag.Atrs_ary() != null)
            for (Mwh_atr_itm one : tag.Atrs_ary())
              if (one.Valid())
                attributes.put(String_.new_u8(one.Key_bry()), one.Val_as_str());
          found.add(Arrays.asList(tag(tag), attributes));
        }
      }
      tags(children(token), found);
    }
  }

  private static final Pattern COMMAND = Pattern.compile("([bi]+)([+-])");

  /** A text is what stands between the token that begins it and the one that ends it. */
  private static void emphasis(List<Xop_tkn_itm> tokens, byte[] src, List<Object> found) {
    for (int at = 0; at < tokens.size(); at++) {
      if (tokens.get(at) instanceof Xop_apos_tkn) {
        Matcher command = COMMAND.matcher(command(tokens.get(at)));
        while (command.find())
          if (command.group(2).equals("+"))
            for (String kind : command.group(1).split("")) {
              int until = at + 1;
              while (until < tokens.size() && !(tokens.get(until) instanceof Xop_apos_tkn
                  && command(tokens.get(until)).matches(".*" + kind + "[bi]?-.*"))) until++;
              found.add(Arrays.asList(kind.equals("b") ? "bold" : "italic",
                  own(tokens.subList(at + 1, until), src, one -> false)));
            }
      }
      emphasis(children(tokens.get(at)), src, found);
    }
  }

  private static String command(Xop_tkn_itm token) {
    return Xop_apos_tkn_.Cmd_str(((Xop_apos_tkn) token).Apos_cmd());
  }

  private static final Map<Byte, String> KINDS = new HashMap<>();

  static {
    KINDS.put((byte) '*', "ul");
    KINDS.put((byte) '#', "ol");
    KINDS.put((byte) ';', "dt");
    KINDS.put((byte) ':', "dd");
  }

  /** An item is what stands between its token and the next one of a list. */
  private static void lists(
      List<Xop_tkn_itm> tokens, byte[] src, int level, String kind, List<Object> found) {
    for (int at = 0; at < tokens.size(); at++) {
      Xop_tkn_itm token = tokens.get(at);
      if (token instanceof Xop_list_tkn && ((Xop_list_tkn) token).List_bgn() == 1) {
        int until = at + 1;
        while (until < tokens.size() && !(tokens.get(until) instanceof Xop_list_tkn)) until++;
        found.add(Arrays.asList(KINDS.get(((Xop_list_tkn) token).List_itmTyp()),
            ((Xop_list_tkn) token).List_path().length,
            own(tokens.subList(at + 1, until), src, one -> false)));
      }
      boolean isList = tag(token).matches("[uo]l");
      if (tag(token).equals("li"))
        found.add(Arrays.asList(
            kind, level, own(children(token), src, one -> tag(one).matches("[uo]l"))));
      lists(children(token), src, isList ? level + 1 : level, isList ? tag(token) : kind, found);
    }
  }
}
