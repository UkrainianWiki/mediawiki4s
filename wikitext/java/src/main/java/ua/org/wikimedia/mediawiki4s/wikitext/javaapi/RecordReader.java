package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import static java.util.Objects.requireNonNull;

import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import scala.Product;
import scala.Tuple$;
import scala.jdk.javaapi.CollectionConverters;
import ua.org.wikimedia.mediawiki4s.wikitext.Document;
import ua.org.wikimedia.mediawiki4s.wikitext.FieldNames;
import ua.org.wikimedia.mediawiki4s.wikitext.FieldNames$;
import ua.org.wikimedia.mediawiki4s.wikitext.FieldPlan;

/**
 * How a record is read from a page: what the wiki calls its components, and the readers of types
 * beside those that {@link Fields} knows.
 *
 * <pre>{@code
 * static final RecordReader<Site> SITE =
 *     RecordReader.of(Site.class)
 *         .named("id", "ID")
 *         .reading(BigDecimal.class, FieldReader.decimal(','));
 * }</pre>
 *
 * <p>It never changes: each method gives a new one.
 *
 * @param <A> the record
 */
public final class RecordReader<A extends Record> {

  private static final Map<Class<?>, FieldReader<?>> KNOWN =
      Map.of(
          String.class, FieldReader.text(),
          Integer.class, FieldReader.wholeNumber(),
          Long.class, FieldReader.longNumber(),
          BigDecimal.class, FieldReader.decimal('.'),
          TableCell.class, FieldReader.cell());

  private final Class<A> type;
  private final Map<String, String> named;
  private final Map<Class<?>, FieldReader<?>> readers;
  private final RecordComponent[] components;
  private final Constructor<A> constructor;
  private final FieldNames names;

  /** By component, {@code null} for one with a type that has none. */
  private final @Nullable FieldReader<?>[] own;

  private RecordReader(
      Class<A> type, Map<String, String> named, Map<Class<?>, FieldReader<?>> readers) {
    this.type = type;
    this.named = named;
    this.readers = readers;
    this.components = type.getRecordComponents();
    this.constructor = constructorOf(type, components);
    this.names = FieldNames$.MODULE$.of(Scala.map(named));
    this.own = new FieldReader<?>[components.length];
    for (int i = 0; i < components.length; i++) {
      own[i] = readerOf(components[i].getGenericType());
      components[i].getAccessor().setAccessible(true);
    }
  }

  private static <A> Constructor<A> constructorOf(Class<A> type, RecordComponent[] components) {
    Class<?>[] types =
        Arrays.stream(components).map(RecordComponent::getType).toArray(Class<?>[]::new);
    try {
      Constructor<A> found = type.getDeclaredConstructor(types);
      found.setAccessible(true);
      return found;
    } catch (NoSuchMethodException missing) {
      throw new IllegalStateException("a record without its constructor", missing);
    }
  }

  /**
   * Reads each component by its own name. The record may be private: a program that is a module has
   * to open its package to this one.
   *
   * @param type the record's class
   * @param <A> the record
   * @return the reader
   * @throws IllegalArgumentException for {@code Record} itself
   */
  public static <A extends Record> RecordReader<A> of(Class<A> type) {
    if (!requireNonNull(type, "type").isRecord()) {
      throw new IllegalArgumentException("the type is no record: " + type.getName());
    }
    return new RecordReader<>(type, Map.of(), KNOWN);
  }

  /**
   * The same with what the wiki calls one component. Names are compared as they are written, capitals
   * too, and two components may have one name.
   *
   * @param component the component of the record
   * @param name the parameter's or the heading's name; a parameter without a name has its number
   * @return the new reader
   * @throws IllegalArgumentException when the record has no such component
   */
  public RecordReader<A> named(String component, String name) {
    return named(Map.of(requireNonNull(component, "component"), requireNonNull(name, "name")));
  }

  /**
   * The same with what the wiki calls several components, as a settings file may have them.
   *
   * @param names the wiki's names by the components
   * @return the new reader
   * @throws IllegalArgumentException when the record lacks one of these components
   */
  public RecordReader<A> named(Map<String, String> names) {
    Map<String, String> all = new HashMap<>(named);
    requireNonNull(names, "names")
        .forEach(
            (component, name) ->
                all.put(requireNonNull(component, "component"), requireNonNull(name, "name")));
    List<String> unknown = new ArrayList<>(all.keySet());
    unknown.removeAll(Arrays.stream(components).map(RecordComponent::getName).toList());
    if (!unknown.isEmpty()) {
      throw new IllegalArgumentException(
          "a name is given for what is no component of the record: " + told(unknown));
    }
    return new RecordReader<>(type, Map.copyOf(all), readers);
  }

  /**
   * The same with a reader for all components of one type, and for those that are an {@code Optional}
   * of it. It takes the place of the one that is there.
   *
   * <p>None can be given for a type with types of its own, such as {@code List<String>}: make a record
   * or a class that holds the list.
   *
   * @param type the type of the components
   * @param reader its reader
   * @param <B> the type
   * @return the new reader
   */
  public <B> RecordReader<A> reading(Class<B> type, FieldReader<? extends B> reader) {
    Map<Class<?>, FieldReader<?>> all = new HashMap<>(readers);
    all.put(boxed(requireNonNull(type, "type")), requireNonNull(reader, "reader"));
    return new RecordReader<>(this.type, named, Map.copyOf(all));
  }

  /**
   * The wiki's names that none of {@code rows} has, not even empty: mistyped ones, or parameters that
   * these pages never use. Such a component is empty in every row, and with an {@code Optional} or
   * {@link Fields#over(Record, RecordReader)} nothing else tells it. A column is had by every row of
   * its table. Only the names that were told are looked for, not the components' own.
   *
   * @param rows the calls or rows that are read
   * @return the names; all of them when there are no rows
   */
  public Set<String> unseen(Collection<? extends Fields> rows) {
    List<ua.org.wikimedia.mediawiki4s.wikitext.Fields> all = new ArrayList<>();
    for (Fields row : requireNonNull(rows, "rows")) {
      all.add(requireNonNull(row, "row").fields());
    }
    return Set.copyOf(CollectionConverters.asJava(names.unseen(Scala.vector(all))));
  }

  FieldNames names() {
    return names;
  }

  FieldsResult<A> read(Fields source) {
    refuseUnread(false);
    return FieldsResult.of(plan(source.document()).read(source.fields(), names));
  }

  FieldsResult<A> over(Fields source, A value) {
    if (named.isEmpty()) {
      throw new IllegalArgumentException("no names are given, so nothing would be read");
    }
    refuseUnread(true);
    Object[] before = new Object[components.length];
    for (int i = 0; i < components.length; i++) {
      before[i] = valueOf(components[i], value);
    }
    return FieldsResult.of(
        plan(source.document()).over(source.fields(), tuple(before), names));
  }

  /** Refuses components without a reader, or only those of them that have a name. */
  private void refuseUnread(boolean isOnlyNamed) {
    List<String> unread = new ArrayList<>();
    boolean isGeneric = false;
    for (int i = 0; i < components.length; i++) {
      String name = components[i].getName();
      if (own[i] == null && (!isOnlyNamed || named.containsKey(name))) {
        unread.add(name + " (" + components[i].getGenericType().getTypeName() + ")");
        isGeneric |= !(components[i].getGenericType() instanceof Class<?>);
      }
    }
    if (!unread.isEmpty()) {
      throw new IllegalArgumentException(
          "there is no reader for the type of the component: "
              + told(unread)
              + (isGeneric ? "; no reader can be given for a type with types of its own" : ""));
    }
  }

  private FieldPlan<A> plan(Document page) {
    Object[] labels = Arrays.stream(components).map(RecordComponent::getName).toArray();
    Object[] made =
        Arrays.stream(own).map(reader -> reader == null ? "none" : reader.of(page)).toArray();
    return new FieldPlan<>(tuple(labels), tuple(made), values -> record((Product) values));
  }

  /** Scala's tuples are only a {@code Product} to Java. */
  private static Product tuple(Object[] values) {
    return Tuple$.MODULE$.fromArray(values);
  }

  private A record(Product values) {
    Object[] all = new Object[components.length];
    for (int i = 0; i < all.length; i++) {
      all[i] = values.productElement(i);
    }
    try {
      return constructor.newInstance(all);
    } catch (InvocationTargetException thrown) {
      throw unchecked(thrown);
    } catch (ReflectiveOperationException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static Object valueOf(RecordComponent component, Record value) {
    try {
      return component.getAccessor().invoke(value);
    } catch (InvocationTargetException thrown) {
      throw unchecked(thrown);
    } catch (ReflectiveOperationException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** What the record's own code threw, which cannot be a checked exception. */
  private static RuntimeException unchecked(InvocationTargetException thrown) {
    if (thrown.getCause() instanceof Error error) {
      throw error;
    }
    return thrown.getCause() instanceof RuntimeException own
        ? own
        : new IllegalStateException(thrown.getCause());
  }

  private @Nullable FieldReader<?> readerOf(Type component) {
    if (component instanceof Class<?> plain) {
      return readers.get(boxed(plain));
    }
    if (component instanceof ParameterizedType made && made.getRawType() == Optional.class) {
      FieldReader<?> within = readerOf(made.getActualTypeArguments()[0]);
      return within == null ? null : within.optional();
    }
    return null;
  }

  private static Class<?> boxed(Class<?> type) {
    return MethodType.methodType(type).wrap().returnType();
  }

  private static String told(List<String> names) {
    return String.join(", ", names.stream().sorted().toList());
  }
}
