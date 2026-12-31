package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import scala.collection.immutable.Vector;
import scala.jdk.javaapi.CollectionConverters;

/** Between the collections of Java and those of Scala. */
final class Scala {

  private Scala() {}

  /** {@code values} in the same order. */
  static <A> Vector<A> vector(Collection<A> values) {
    return CollectionConverters.asScala(values).toVector();
  }

  /** {@code entries}, which Scala does not keep in their order. */
  static <A, B> scala.collection.immutable.Map<A, B> map(Map<A, B> entries) {
    return scala.collection.immutable.Map.from(CollectionConverters.asScala(entries));
  }

  /** Each of {@code values} as {@code read} gives it, in the same order, in a list that stays. */
  static <A, B> List<B> list(scala.collection.immutable.Seq<A> values, Function<A, B> read) {
    return CollectionConverters.asJava(values).stream().map(read).toList();
  }
}
