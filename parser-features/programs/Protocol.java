import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.util.HashMap;
import java.util.Map;

/** What the programs in Java share: lines of JSON in and out, as README.md has it. */
final class Protocol {
  private Protocol() {}

  /** The parser has no such call in the page, which is its answer and no fault of the program. */
  static final class NotFound extends RuntimeException {
    private static final long serialVersionUID = 1;

    NotFound() {
      super("the parser found no such call");
    }
  }

  interface Answering {
    /** Puts the answer to a probe under its key; false when the parser has nothing to call. */
    boolean answer(JsonObject asked, Map<String, Object> answer) throws Exception;
  }

  static void serve(String version, Answering program) throws Exception {
    PrintStream out = new PrintStream(System.out, true, "UTF-8");
    // The parser may print; only answers go to where they are read from.
    System.setOut(System.err);
    BufferedReader in = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
    Gson gson = new GsonBuilder().serializeNulls().create();
    in.readLine();
    JsonObject ready = new JsonObject();
    ready.addProperty("ready", version);
    out.println(gson.toJson(ready));
    for (String line = in.readLine(); line != null; line = in.readLine()) {
      JsonObject asked = new JsonParser().parse(line).getAsJsonObject();
      Map<String, Object> answer = new HashMap<>();
      answer.put("id", asked.get("id").getAsString());
      try {
        if (!program.answer(asked, answer)) answer.put("cannot", asked.get("row").getAsString());
      } catch (Throwable error) {
        error.printStackTrace();
        answer.put("failed", error.toString());
        if (isOurs(error)) answer.put("by", "program");
      }
      out.println(gson.toJson(answer));
    }
  }

  /** Whether the program threw, and not the parser: the last code that is not Java's own. */
  private static boolean isOurs(Throwable error) {
    if (error instanceof NotFound) return false;
    Throwable cause = error;
    while (cause.getCause() != null) cause = cause.getCause();
    for (StackTraceElement frame : cause.getStackTrace())
      if (!frame.getClassName().matches("(java|javax|jdk|sun|com\\.google\\.gson)\\..*"))
        return frame.getClassName().matches("(Program|Protocol)(\\$.*)?");
    return false;
  }

  /** An element of a tree, whose children are added to the list under `children`. */
  static Map<String, Object> element(String kind, Object name, Object children) {
    Map<String, Object> made = new HashMap<>();
    made.put("kind", kind);
    made.put("name", name == null ? null : name.toString());
    made.put("children", children);
    return made;
  }
}
