package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/// The elements of design text with what their members say. Studio's API has an element's name and
/// file and nothing of its members, so the module reads the few it shows from the text.
final class DesignText {
  /// Records nest a few deep, so text nested further is not a design that the Engine reads.
  private static final int DEPTH = 16;

  /// What a member says.
  sealed interface Value {}

  /// A name, a number or a string, as written.
  record Word(String text) implements Value {}

  /// A list in brackets.
  record Items(List<Value> values) implements Value {}

  /// A record in braces.
  record Fields(Map<String, Value> members) implements Value {
    /// The word a member says, empty when it is left out or says something else.
    Optional<String> word(String member) {
      return members.get(member) instanceof Word word ? Optional.of(word.text()) : Optional.empty();
    }

    /// The records a member lists, none when it is left out.
    List<Fields> records(String member) {
      if (!(members.get(member) instanceof Items items)) return List.of();
      return items.values().stream()
          .filter(Fields.class::isInstance)
          .map(Fields.class::cast)
          .toList();
    }
  }

  /// One element.
  record Element(String kind, String name, Fields fields) {}

  private final List<String> tokens;
  private int at;

  private DesignText(List<String> tokens) {
    this.tokens = tokens;
  }

  /// The elements of the text in order. Text that is broken is read up to the element it breaks.
  static List<Element> elements(String text) {
    var tokens = new ArrayList<String>();
    SelectedStructure.tokenize(text, tokens);
    var reader = new DesignText(tokens);
    var elements = new ArrayList<Element>();
    while (reader.at + 2 < tokens.size() && tokens.get(reader.at + 2).equals("{")) {
      String kind = tokens.get(reader.at);
      String name = tokens.get(reader.at + 1);
      reader.at += 2;
      Optional<Value> body = reader.value(0);
      if (body.isEmpty() || !(body.get() instanceof Fields fields)) break;
      elements.add(new Element(kind, name, fields));
    }
    return elements;
  }

  /// The element of this kind and name, read from its own block alone, so that text that is broken
  /// elsewhere does not take from it what it says. Empty when its block is not there or does not
  /// read.
  static Optional<Element> element(String text, String kind, String name) {
    var tokens = new ArrayList<String>();
    SelectedStructure.tokenize(text, tokens);
    var reader = new DesignText(tokens);
    int depth = 0;
    for (int i = 0; i + 2 < tokens.size(); i++) {
      if (depth == 0
          && tokens.get(i).equals(kind)
          && tokens.get(i + 1).equals(name)
          && tokens.get(i + 2).equals("{")) {
        reader.at = i + 2;
        return reader
            .value(0)
            .filter(Fields.class::isInstance)
            .map(body -> new Element(kind, name, (Fields) body));
      }
      depth += SelectedStructure.nesting(tokens.get(i));
    }
    return Optional.empty();
  }

  private Optional<Value> value(int depth) {
    if (at >= tokens.size() || depth > DEPTH) return Optional.empty();
    String token = tokens.get(at++);
    return switch (token) {
      case "{" -> fields(depth + 1);
      case "[" -> items(depth + 1);
      case "}", "]", "=", "," -> Optional.empty();
      default -> Optional.of(new Word(token));
    };
  }

  private Optional<Value> fields(int depth) {
    var members = new LinkedHashMap<String, Value>();
    while (!closed("}")) {
      if (at + 1 >= tokens.size() || !tokens.get(at + 1).equals("=")) return Optional.empty();
      String member = tokens.get(at);
      at += 2;
      Optional<Value> value = value(depth);
      if (value.isEmpty()) return Optional.empty();
      members.put(member, value.get());
    }
    return Optional.of(new Fields(Collections.unmodifiableMap(members)));
  }

  private Optional<Value> items(int depth) {
    var values = new ArrayList<Value>();
    while (!closed("]")) {
      Optional<Value> value = value(depth);
      if (value.isEmpty()) return Optional.empty();
      values.add(value.get());
    }
    return Optional.of(new Items(List.copyOf(values)));
  }

  /// Passes commas, and the closing mark when it is next.
  private boolean closed(String mark) {
    while (at < tokens.size() && tokens.get(at).equals(",")) at++;
    if (at >= tokens.size() || !tokens.get(at).equals(mark)) return false;
    at++;
    return true;
  }
}
