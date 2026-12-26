package urban_infrastructure.authoring.copy;

import java.util.LinkedHashMap;
import java.util.Map;
import org.assemblyengine.extension.api.space.BlockState;

/// The roles of a kit as they are named: one for each block under one word, and a number after the
/// word where it has more than one block.
final class Roles {
  private final Map<String, String> roles = new LinkedHashMap<>();

  /// The role with a word's name that stands for a block.
  String of(String word, BlockState state) {
    return named(roles, word, Turned.written(state));
  }

  /// The roles in the order they were first named, each with its block as a kit writes it.
  Map<String, String> all() {
    return roles;
  }

  /// The name under a word that stands for a value, adding one where none does.
  static <V> String named(Map<String, V> named, String word, V value) {
    String name = word;
    for (int number = 2; named.containsKey(name); number++) {
      if (named.get(name).equals(value)) {
        return name;
      }
      name = word + "_" + number;
    }
    named.put(name, value);
    return name;
  }
}
