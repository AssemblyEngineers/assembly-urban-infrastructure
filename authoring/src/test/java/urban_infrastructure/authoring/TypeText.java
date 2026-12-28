package urban_infrastructure.authoring;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.RecordValue;

/// The type elements written in a piece of design text, as elements that answer for their members
/// the way the Engine's do. It reads what a type is written with: integers, numbers, words, records
/// and lists of records.
final class TypeText {
  private static final Pattern TOKEN =
      Pattern.compile("#[^\n]*|-?\\d+(?:/\\d+)?|[a-z_][a-z0-9_]*|[{}\\[\\]=,]|\\s+");

  /// The member that only one kind of type declares. A `lock_type` and a `weir_type` also have
  /// `thick`.
  private static final Map<String, String> MARKERS =
      Map.of(
          "bridge_type",
          "max_span",
          "wall_type",
          "thick",
          "tunnel_type",
          "rib",
          "lock_type",
          "gate_thick",
          "weir_type",
          "crest");

  /// The words of every choice, by their places. No word has two but `floor`, which is read by its
  /// field, and those of the fields in [#FIELD_CHOICES].
  private static final List<List<String>> CHOICES =
      List.of(
          List.of("center", "left", "right", "both"),
          List.of("deck", "soffit"),
          List.of("top", "foot"),
          List.of("floor", "crown"),
          List.of("structure", "span"),
          List.of("same", "opposite"),
          List.of("straight", "steps", "smooth"),
          List.of("even", "fixed"),
          List.of("any", "above", "below"),
          List.of("crest", "line"),
          List.of("none", "back"),
          List.of("nothing", "water"),
          List.of("bored", "covered", "either"),
          List.of("headwall", "collar", "flush"));

  /// The fields whose words other choices have at other places.
  private static final Map<String, List<String>> FIELD_CHOICES =
      Map.of(
          "abutments", List.of("both", "start", "end", "none"),
          "abutment_bearing", List.of("rock", "ground"),
          "bearing", List.of("rock", "ground", "none"),
          "floating", List.of("no", "yes"),
          "into_deck", List.of("no", "yes"));

  private static final List<String> LAYER_SIDES = List.of("all", "roof", "walls", "floor");

  private final List<String> tokens = new ArrayList<>();
  private int next;

  private TypeText(String text) {
    Matcher matcher = TOKEN.matcher(text);
    int at = 0;
    while (at < text.length()) {
      if (!matcher.find(at) || matcher.start() != at) {
        throw new IllegalArgumentException("unreadable text at " + text.substring(at));
      }
      String token = matcher.group();
      if (!token.isBlank() && !token.startsWith("#")) {
        tokens.add(token);
      }
      at = matcher.end();
    }
  }

  /// Every type of the text by its name, in the order written.
  static Map<String, Element> read(String text) {
    var reader = new TypeText(text);
    var types = new LinkedHashMap<String, Element>();
    while (reader.next < reader.tokens.size()) {
      String kind = reader.take();
      String name = reader.take();
      types.put(name, element(kind, name, reader.record()));
    }
    return types;
  }

  private String take() {
    return tokens.get(next++);
  }

  private void expect(String token) {
    String found = take();
    if (!found.equals(token)) {
      throw new IllegalArgumentException("wanted " + token + " and found " + found);
    }
  }

  private Map<String, Object> record() {
    expect("{");
    var members = new LinkedHashMap<String, Object>();
    while (!tokens.get(next).equals("}")) {
      if (tokens.get(next).equals(",")) {
        next++;
        continue;
      }
      String member = take();
      expect("=");
      members.put(member, value());
    }
    next++;
    return members;
  }

  private Object value() {
    if (tokens.get(next).equals("[")) {
      next++;
      var records = new ArrayList<Map<String, Object>>();
      while (!tokens.get(next).equals("]")) {
        if (tokens.get(next).equals(",")) {
          next++;
          continue;
        }
        records.add(record());
      }
      next++;
      return records;
    }
    String word = take();
    if (!word.matches("-?\\d+(/\\d+)?")) {
      return word;
    }
    int slash = word.indexOf('/');
    return slash < 0
        ? new Rational(Long.parseLong(word), 1)
        : new Rational(
            Long.parseLong(word.substring(0, slash)), Long.parseLong(word.substring(slash + 1)));
  }

  private static Element element(String kind, String name, Map<String, Object> members) {
    String marker = MARKERS.get(kind);
    return (Element)
        Proxy.newProxyInstance(
            Element.class.getClassLoader(),
            new Class<?>[] {Element.class},
            (_, method, arguments) -> {
              if (method.getName().equals("name") && arguments == null) {
                return new Name(name);
              }
              String member = ((Name) arguments[0]).text();
              if (method.getName().equals("has")
                  && MARKERS.containsValue(member)
                  && !member.equals(marker)
                  && !((kind.equals("lock_type") || kind.equals("weir_type"))
                      && member.equals("thick"))) {
                throw new IllegalArgumentException(kind + " declares no " + member);
              }
              return answer(method.getName(), members, member, arguments);
            });
  }

  private static RecordValue recordValue(Map<String, Object> fields) {
    return (RecordValue)
        Proxy.newProxyInstance(
            RecordValue.class.getClassLoader(),
            new Class<?>[] {RecordValue.class},
            (_, method, arguments) ->
                answer(method.getName(), fields, ((Name) arguments[0]).text(), arguments));
  }

  @SuppressWarnings("unchecked")
  private static Object answer(
      String asked, Map<String, Object> members, String member, Object[] arguments) {
    Object value = members.get(member);
    if (asked.equals("has")) {
      return value != null;
    }
    if (value == null) {
      throw new IllegalStateException("the text left out " + member);
    }
    return switch (asked) {
      case "integer" -> ((Rational) value).numerator();
      case "number" -> value;
      case "name" -> new Name((String) value);
      case "choice" -> place(member, (String) value);
      case "count" -> ((List<?>) value).size();
      case "record" -> recordValue(((List<Map<String, Object>>) value).get((Integer) arguments[1]));
      default -> throw new AssertionError(asked);
    };
  }

  private static int place(String field, String word) {
    if (FIELD_CHOICES.containsKey(field)) {
      return FIELD_CHOICES.get(field).indexOf(word);
    }
    if (field.equals("where") && LAYER_SIDES.contains(word)) {
      return LAYER_SIDES.indexOf(word);
    }
    return CHOICES.stream()
        .filter(words -> words.contains(word))
        .findFirst()
        .map(words -> words.indexOf(word))
        .orElseThrow(() -> new IllegalArgumentException("no choice has the word " + word));
  }
}
