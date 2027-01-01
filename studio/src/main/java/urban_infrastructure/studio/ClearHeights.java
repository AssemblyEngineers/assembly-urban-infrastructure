package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import org.assemblyengine.studio.api.SiteFiles;

/// The clear heights that the design asks for now, as its `settings urban_infrastructure` blocks
/// write them. A height the design does not write is left to the solved file, which has the one
/// that its solve used.
///
/// @param road the clear height over a road, `clear_over_road`
/// @param water the clear height over water, `clear_over_water`
record ClearHeights(OptionalInt road, OptionalInt water) {
  static final ClearHeights UNWRITTEN = new ClearHeights(OptionalInt.empty(), OptionalInt.empty());

  /// What the design has of the two settings, from every design file of the assembly.
  static ClearHeights read(SiteFiles files) throws Exception {
    ClearHeights found = UNWRITTEN;
    for (String file : DesignFiles.list(files)) {
      found = found.with(of(files.readDesignText(file)));
    }
    return found;
  }

  private ClearHeights with(ClearHeights other) {
    return new ClearHeights(
        other.road.isPresent() ? other.road : road, other.water.isPresent() ? other.water : water);
  }

  /// What one design text writes.
  static ClearHeights of(String text) {
    List<String> tokens = new ArrayList<>();
    SelectedStructure.tokenize(text, tokens);
    OptionalInt road = OptionalInt.empty();
    OptionalInt water = OptionalInt.empty();
    boolean inside = false;
    int depth = 0;
    for (int i = 0; i < tokens.size(); i++) {
      String token = tokens.get(i);
      if (depth == 0 && token.equals("settings") && i + 2 < tokens.size()) {
        inside = tokens.get(i + 1).equals("urban_infrastructure") && tokens.get(i + 2).equals("{");
      }
      if (inside && depth == 1 && i + 2 < tokens.size() && tokens.get(i + 1).equals("=")) {
        OptionalInt value = number(tokens.get(i + 2));
        if (token.equals("clear_over_road")) road = value;
        if (token.equals("clear_over_water")) water = value;
      }
      depth += SelectedStructure.nesting(token);
      if (depth == 0 && token.equals("}")) inside = false;
    }
    return new ClearHeights(road, water);
  }

  private static OptionalInt number(String token) {
    return token.matches("[0-9]{1,4}")
        ? OptionalInt.of(Integer.parseInt(token))
        : OptionalInt.empty();
  }
}
