package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.List;
import scala.collection.immutable.Vector;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;

/** The nodes of the parser as those of this module. */
final class Pieces {

  private Pieces() {}

  static List<Node> nodes(Document document, Vector<ua.org.wikimedia.mediawiki4s.wikitext.Node> all) {
    return Scala.list(all, node -> node(document, node));
  }

  static List<Node.Part> parts(
      Document document, Vector<ua.org.wikimedia.mediawiki4s.wikitext.Part> all) {
    return Scala.list(all, part -> new Node.Part(document, part));
  }

  static List<Node.Argument> arguments(
      Document document, Vector<ua.org.wikimedia.mediawiki4s.wikitext.Argument> all) {
    return Scala.list(all, argument -> new Node.Argument(document, argument));
  }

  /**
   * {@code node} of {@code document}. A kind that is missing here can only come from another version
   * of the parser than the one that this module names, since {@code FacesSpec} compares them.
   */
  static Node node(Document document, ua.org.wikimedia.mediawiki4s.wikitext.Node node) {
    if (node instanceof ua.org.wikimedia.mediawiki4s.wikitext.Node.Text text) {
      return new Node.Text(document, text);
    } else if (node instanceof ua.org.wikimedia.mediawiki4s.wikitext.Node.Template call) {
      return new Node.Call(document, call);
    } else if (node instanceof ua.org.wikimedia.mediawiki4s.wikitext.Node.Link link) {
      return new Node.Link(document, link);
    } else if (node instanceof ua.org.wikimedia.mediawiki4s.wikitext.Node.Comment comment) {
      return new Node.Comment(document, comment);
    } else if (node instanceof ua.org.wikimedia.mediawiki4s.wikitext.Node.Extension tag) {
      return new Node.Extension(document, tag);
    } else if (node instanceof ua.org.wikimedia.mediawiki4s.wikitext.Node.Heading heading) {
      return new Node.Heading(document, heading);
    } else if (node instanceof ua.org.wikimedia.mediawiki4s.wikitext.Node.Parameter parameter) {
      return new Node.Parameter(document, parameter);
    } else if (node instanceof ua.org.wikimedia.mediawiki4s.wikitext.Node.Ignored ignored) {
      return new Node.Ignored(document, ignored);
    }
    throw ofAnotherVersion("a node " + node.getClass().getSimpleName());
  }

  /** That the parser gave something that this module does not know. */
  static IllegalStateException ofAnotherVersion(String what) {
    return new IllegalStateException(
        "mediawiki4s-wikitext and mediawiki4s-wikitext-java are of different versions: "
            + what
            + " is not known here");
  }
}
