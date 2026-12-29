package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/// Which kind of structure an element is. Studio's selection has its name and file but not its
/// kind, so the module reads that from the design text.
///
/// @param name the element's name
/// @param kind the element kind of its block
record SelectedStructure(String name, String kind) {
  /// Comments and blank space.
  private static final String SPACE = "(?:[ \\t\\r\\n]++|#[^\\n]*+)*+";

  /// Space, then a string, a word or number, or a mark.
  private static final Pattern TOKEN =
      Pattern.compile(SPACE + "(\"(?:[^\"\\\\\\n]++|\\\\.)*+\"|[a-z0-9_./-]++|[\\[\\]{}=,])");

  private static final Pattern REST = Pattern.compile(SPACE);

  /// What the design text says of one element.
  ///
  /// @param structure the structure that the element is, or null
  /// @param read whether the text could be read as far as the element
  record Found(@Nullable SelectedStructure structure, boolean read) {}

  /// Looks for the block of one of these kinds that has this name. Text that is broken further on
  /// is read as far as it goes, and the Engine reports what is wrong with it. An element with no
  /// block of those kinds counts as read when a block of another kind has its name, or when the
  /// whole text reads with every bracket closed.
  static Found find(String text, String name, Set<String> kinds) {
    var tokens = new ArrayList<String>();
    boolean whole = tokenize(text, tokens);
    boolean other = false;
    int depth = 0;
    for (int i = 0; i < tokens.size(); i++) {
      String kind = tokens.get(i);
      if (depth == 0
          && i + 2 < tokens.size()
          && tokens.get(i + 1).equals(name)
          && tokens.get(i + 2).equals("{")) {
        if (kinds.contains(kind)) return new Found(new SelectedStructure(name, kind), true);
        other = true;
      }
      depth += nesting(kind);
    }
    return new Found(null, other || whole && depth == 0);
  }

  /// A token and where it stands in its text.
  record Token(String text, int start, int end) {}

  /// The tokens of the text as far as it reads, each with its place.
  static List<Token> tokens(String text) {
    var tokens = new ArrayList<Token>();
    var matcher = TOKEN.matcher(text);
    while (matcher.lookingAt()) {
      tokens.add(new Token(matcher.group(1), matcher.start(1), matcher.end(1)));
      matcher.region(matcher.end(), text.length());
    }
    return tokens;
  }

  /// Adds the tokens of the text, and says whether they reach its end.
  static boolean tokenize(String text, List<String> tokens) {
    var matcher = TOKEN.matcher(text);
    while (matcher.lookingAt()) {
      tokens.add(matcher.group(1));
      matcher.region(matcher.end(), text.length());
    }
    return matcher.usePattern(REST).matches();
  }

  /// How a token changes the depth of brackets.
  static int nesting(String token) {
    return switch (token) {
      case "{", "[" -> 1;
      case "}", "]" -> -1;
      default -> 0;
    };
  }
}
