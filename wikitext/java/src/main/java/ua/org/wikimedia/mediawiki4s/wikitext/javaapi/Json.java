package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads JSON, so that the module needs no library for the one text that it takes. An object is a
 * {@link Map}, an array a {@link List}, a text a {@link String}, and {@code true} and {@code false}
 * are {@link Boolean}s.
 */
final class Json {

  /** The only value of {@code null}. */
  enum Null {
    NULL
  }

  /** A number as it is written: what it is worth is asked of the few that are needed. */
  record Number(String text) {}

  /** More than any answer of MediaWiki has; a value inside another takes stack here. */
  private static final int MAX_DEPTH = 100;

  private static final int HEX = 16;
  private static final int CODE_LENGTH = 4;

  private final String source;
  private int at;

  private Json(String source) {
    this.source = source;
  }

  /** The value of {@code source}, all of it; an {@link IllegalArgumentException} if it is none. */
  static Object read(String source) {
    Json json = new Json(source);
    Object value = json.value(0);
    json.skipBlanks();
    if (json.at < source.length()) {
      throw json.broken("text after the end");
    }
    return value;
  }

  private Object value(int depth) {
    if (depth > MAX_DEPTH) {
      throw broken("more than " + MAX_DEPTH + " values in one another");
    }
    skipBlanks();
    char first = peek();
    if (first == '{') {
      return object(depth);
    } else if (first == '[') {
      return array(depth);
    } else if (first == '"') {
      return string();
    } else if (first == '-' || isDigit(first)) {
      return number();
    } else if (takes("true")) {
      return Boolean.TRUE;
    } else if (takes("false")) {
      return Boolean.FALSE;
    } else if (takes("null")) {
      return Null.NULL;
    }
    throw broken("no value");
  }

  private Map<String, Object> object(int depth) {
    Map<String, Object> fields = new LinkedHashMap<>();
    at++;
    skipBlanks();
    if (peek() == '}') {
      at++;
      return fields;
    }
    while (true) {
      skipBlanks();
      if (peek() != '"') {
        throw broken("no name of a field");
      }
      String name = string();
      skipBlanks();
      if (peek() != ':') {
        throw broken("no colon");
      }
      at++;
      fields.put(name, value(depth + 1));
      if (isLast('}')) {
        return fields;
      }
    }
  }

  private List<Object> array(int depth) {
    List<Object> values = new ArrayList<>();
    at++;
    skipBlanks();
    if (peek() == ']') {
      at++;
      return values;
    }
    while (true) {
      values.add(value(depth + 1));
      if (isLast(']')) {
        return values;
      }
    }
  }

  /** Goes past the comma after a value, or past {@code end}, which it tells. */
  private boolean isLast(char end) {
    skipBlanks();
    char next = peek();
    if (next != ',' && next != end) {
      throw broken("no comma");
    }
    at++;
    return next == end;
  }

  private String string() {
    StringBuilder text = new StringBuilder();
    at++;
    while (peek() != '"') {
      char next = peek();
      if (next < ' ') {
        throw broken("a control character in a text");
      }
      at++;
      text.append(next == '\\' ? escaped() : next);
    }
    at++;
    return text.toString();
  }

  private char escaped() {
    char kind = peek();
    at++;
    return switch (kind) {
      case '"', '\\', '/' -> kind;
      case 'b' -> '\b';
      case 'f' -> '\f';
      case 'n' -> '\n';
      case 'r' -> '\r';
      case 't' -> '\t';
      case 'u' -> code();
      default -> throw broken("no such escape");
    };
  }

  private char code() {
    int code = 0;
    for (int i = 0; i < CODE_LENGTH; i++) {
      char digit = peek();
      int worth = digit < 0x80 ? Character.digit(digit, HEX) : -1;
      if (worth < 0) {
        throw broken("no code of a character");
      }
      code = code * HEX + worth;
      at++;
    }
    return (char) code;
  }

  private Number number() {
    int start = at;
    if (peek() == '-') {
      at++;
    }
    if (peek() == '0') {
      at++;
    } else {
      digits();
    }
    if (isNext('.')) {
      at++;
      digits();
    }
    if (isNext('e') || isNext('E')) {
      at++;
      if (isNext('+') || isNext('-')) {
        at++;
      }
      digits();
    }
    return new Number(source.substring(start, at));
  }

  private void digits() {
    if (!isDigit(peek())) {
      throw broken("no digit");
    }
    while (at < source.length() && isDigit(source.charAt(at))) {
      at++;
    }
  }

  private static boolean isDigit(char it) {
    return it >= '0' && it <= '9';
  }

  private boolean isNext(char it) {
    return at < source.length() && source.charAt(at) == it;
  }

  private boolean takes(String word) {
    boolean isHere = source.startsWith(word, at);
    if (isHere) {
      at += word.length();
    }
    return isHere;
  }

  private void skipBlanks() {
    while (at < source.length() && " \t\r\n".indexOf(source.charAt(at)) >= 0) {
      at++;
    }
  }

  private char peek() {
    if (at >= source.length()) {
      throw broken("the text ends too early");
    }
    return source.charAt(at);
  }

  private IllegalArgumentException broken(String what) {
    return new IllegalArgumentException("this is no JSON at character " + at + ": " + what);
  }
}
