package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/// The selected structure as its design file writes it. Studio's selection has the element's name
/// and file but not its kind, so the module reads that from the text.
///
/// @param name the element's name
/// @param kind the element kind of its block
/// @param members the members the block writes, each with the first token of its value
record SelectedStructure(String name, String kind, Map<String, String> members) {
  /// A comment or blank space, then a string, a word or number, or a mark.
  private static final Pattern TOKEN =
      Pattern.compile(
          "(?:[ \\t\\r\\n]++|#[^\\n]*+)*+"
              + "(\"(?:[^\"\\\\\\n]++|\\\\.)*+\"|[a-z0-9_./-]++|[\\[\\]{}=,])");

  /// The block of one of these kinds that has this name, when the text has one. Text that is broken
  /// further on is read as far as it goes, and the Engine reports what is wrong with it.
  static Optional<SelectedStructure> find(String text, String name, Set<String> kinds) {
    var tokens = tokens(text);
    int depth = 0;
    for (int i = 0; i + 2 < tokens.size(); i++) {
      String kind = tokens.get(i);
      if (depth == 0
          && kinds.contains(kind)
          && tokens.get(i + 1).equals(name)
          && tokens.get(i + 2).equals("{")) {
        return Optional.of(new SelectedStructure(name, kind, members(tokens, i + 3)));
      }
      depth += nesting(kind);
    }
    return Optional.empty();
  }

  private static List<String> tokens(String text) {
    var tokens = new ArrayList<String>();
    var matcher = TOKEN.matcher(text);
    while (matcher.lookingAt()) {
      tokens.add(matcher.group(1));
      matcher.region(matcher.end(), text.length());
    }
    return tokens;
  }

  /// The members of the block whose first token is at `start`.
  private static Map<String, String> members(List<String> tokens, int start) {
    var members = new LinkedHashMap<String, String>();
    int depth = 0;
    for (int i = start; i + 2 < tokens.size() && depth >= 0; i++) {
      if (depth == 0 && tokens.get(i + 1).equals("=")) {
        members.put(tokens.get(i), tokens.get(i + 2));
      }
      depth += nesting(tokens.get(i));
    }
    return members;
  }

  private static int nesting(String token) {
    return switch (token) {
      case "{", "[" -> 1;
      case "}", "]" -> -1;
      default -> 0;
    };
  }
}
