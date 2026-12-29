package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.jspecify.annotations.Nullable;

/// The text of the proposed kit: its roles, the blocks of its braces by slope, the deck's section
/// and whatever other sections and parts were found.
final class KitText {
  /// The blocks that hang or stand as a thin line and cannot be turned to a gentle slope.
  private static final List<String> THIN = List.of("chain", "lantern", "_rod");

  private final Roles roles;
  private final Map<String, Character> letters = new LinkedHashMap<>();
  private final Map<String, Map<Band, String>> braces = new LinkedHashMap<>();
  private final StringBuilder sections = new StringBuilder();
  private final StringBuilder parts = new StringBuilder();

  /// The role at each place of each section, and the names of the parts, for [#kit].
  private final Map<String, Map<Spot, String>> drawn = new LinkedHashMap<>();

  private final Set<String> named = new LinkedHashSet<>();

  /// The box of what was built, which a stop about the kit marks.
  private final Box whole;

  KitText(Roles roles, Box whole) {
    this.roles = roles;
    this.whole = whole;
  }

  Roles roles() {
    return roles;
  }

  /// The name of the brace entry that holds the blocks seen in some lines of a role: one that has
  /// none of their slopes with another block, or a new one.
  String brace(String role, List<Bracing.Seen> lines) {
    var seen = new EnumMap<Band, String>(Band.class);
    for (Band band : Band.values()) {
      List<String> blocks =
          lines.stream()
              .filter(line -> line.band() == band)
              .map(line -> Turned.written(line.block()))
              .toList();
      if (!blocks.isEmpty()) {
        seen.put(band, Tally.most(blocks));
      }
    }
    String name = role;
    for (int number = 2; braces.containsKey(name); number++) {
      if (agree(braces.get(name), seen)) {
        break;
      }
      name = role + "_" + number;
    }
    braces.computeIfAbsent(name, key -> new EnumMap<>(Band.class)).putAll(seen);
    return name;
  }

  private static boolean agree(Map<Band, String> held, Map<Band, String> seen) {
    return seen.entrySet().stream()
        .allMatch(
            entry -> entry.getValue().equals(held.getOrDefault(entry.getKey(), entry.getValue())));
  }

  /// The name of the brace entry for the joints of an entry, with one block for every slope.
  String joint(String brace, BlockState block) {
    var bands = new EnumMap<Band, String>(Band.class);
    for (Band band : Band.values()) {
      bands.put(band, Turned.written(block));
    }
    return Roles.named(braces, brace + "_joint", bands);
  }

  /// Fills every slope that no line of a brace was seen at with the block of the nearest slope that
  /// was, of two the steeper, and says for each brace what was filled.
  List<String> fill() {
    var notes = new java.util.ArrayList<String>();
    braces.forEach((name, bands) -> {
      var seen = new EnumMap<Band, String>(bands);
      var filled = new TreeMap<String, java.util.List<String>>();
      boolean thin = false;
      for (Band band : Band.values()) {
        if (seen.containsKey(band)) {
          continue;
        }
        String block = requireNonNull(seen.get(nearest(band, seen)));
        bands.put(band, block);
        filled.computeIfAbsent(block, key -> new java.util.ArrayList<>()).add(band.key());
        thin |= band != Band.STEEP && thin(block);
      }
      filled.forEach((block, keys) ->
          notes.add(
              "The brace "
                  + name
                  + " was seen at no "
                  + String.join(", ", keys)
                  + " slope. Those are filled with "
                  + block
                  + ", which is to be checked before it is used."));
      if (thin) {
        notes.add("A block of the brace " + name + " cannot lie along the slopes filled with it.");
      }
    });
    return notes;
  }

  private static @Nullable Band nearest(Band band, Map<Band, String> seen) {
    Band best = null;
    for (Band other : seen.keySet()) {
      if (best == null
          || Math.abs(other.ordinal() - band.ordinal())
              <= Math.abs(best.ordinal() - band.ordinal())) {
        best = other;
      }
    }
    return best;
  }

  private static boolean thin(String block) {
    String name = block.split("\\[", 2)[0];
    return THIN.stream().anyMatch(name::endsWith) || block.contains("axis=y");
  }

  /// The letter that stands for a role in the sections of this kit.
  char letter(String role) {
    return letters.computeIfAbsent(role, name -> free(name));
  }

  private char free(String role) {
    if (!letters.containsValue(role.charAt(0))) {
      return role.charAt(0);
    }
    for (char letter = 'a'; letter <= 'z'; letter++) {
      if (!letters.containsValue(letter)) {
        return letter;
      }
    }
    throw new Unreadable(
        "The deck and what stands on it are of more than 26 kinds of block, and the sections of a"
            + " kit have 26 letters. Put fewer kinds of block in the box.",
        whole);
  }

  /// Adds a section from the role at each of its places.
  ///
  /// @param cells the role at each place, by offset across and height
  /// @param bay the number of stations after which it repeats
  void section(String name, Map<Spot, String> cells, int bay) {
    section(name, cells, bay, false);
  }

  /// A tunnel lining has its anchor on the path even when all its blocks are above it.
  void lining(String name, Map<Spot, String> cells) {
    section(name, cells, 1, true);
  }

  private void section(String name, Map<Spot, String> cells, int bay, boolean includePath) {
    drawn.put(name, cells);
    int left = Math.min(0, cells.keySet().stream().mapToInt(Spot::o).min().orElse(0));
    int right = Math.max(0, cells.keySet().stream().mapToInt(Spot::o).max().orElse(0));
    int low = cells.keySet().stream().mapToInt(Spot::dy).min().orElse(0);
    if (includePath) {
      low = Math.min(0, low);
    }
    int high = Math.max(0, cells.keySet().stream().mapToInt(Spot::dy).max().orElse(0));
    var rows = new java.util.ArrayList<String>();
    for (int dy = high; dy >= low; dy--) {
      var row = new StringBuilder("    \"");
      for (int across = left; across <= right; across++) {
        String role = cells.get(new Spot(across, dy));
        row.append(role == null ? '.' : letter(role));
      }
      rows.add(row.append('"').toString());
    }
    sections
        .append("\nsection ")
        .append(name)
        .append(" {\n  bay = ")
        .append(bay)
        .append("\n  at = [")
        .append(-left)
        .append(", ")
        .append(high)
        .append("]\n  rows = [\n")
        .append(String.join(",\n", rows))
        .append("\n  ]\n}\n");
  }

  /// Adds a part, each cell of it written as `{ at = [forward, up, right] role = r }`.
  void part(String name, List<String> cells) {
    named.add(name);
    parts
        .append("\npart ")
        .append(name)
        .append(" {\n  cells = [\n    ")
        .append(String.join(",\n    ", cells))
        .append("\n  ]\n}\n");
  }

  /// The kit that [#written] gives, for a trial of the type that names it.
  Kit kit(String name) {
    var states = new LinkedHashMap<String, BlockState>();
    roles.all().forEach((role, block) -> states.put(role, Turned.read(block)));
    var lines = new LinkedHashMap<String, Map<Band, BlockState>>();
    braces.forEach((brace, bands) -> {
      var blocks = new EnumMap<Band, BlockState>(Band.class);
      bands.forEach((band, block) -> blocks.put(band, Turned.read(block)));
      lines.put(brace, blocks);
    });
    return new TrialKit(new Name(name), states, lines, drawn, named);
  }

  /// Each block that [#written] writes, with the states it is written with.
  List<BlockState> blocks() {
    var blocks = new ArrayList<BlockState>();
    roles.all().values().forEach(block -> blocks.add(Turned.read(block)));
    braces
        .values()
        .forEach(bands -> bands.values().forEach(block -> blocks.add(Turned.read(block))));
    return blocks;
  }

  /// The whole file.
  String written(String name) {
    var text = new StringBuilder("# Copied from a built structure by Copy style.\nkit ");
    text.append(name).append(" {\n  version = 1\n  roles = {\n");
    roles
        .all()
        .forEach((role, block) ->
            text.append("    ").append(role).append(" = \"").append(block).append("\"\n"));
    text.append("  }\n");
    if (!letters.isEmpty()) {
      text.append("  legend = {");
      letters.forEach((role, letter) -> text.append(' ').append(letter).append(" = ").append(role));
      text.append(" }\n");
    }
    text.append("}\n");
    braces.forEach((brace, bands) -> {
      text.append("\nbrace ").append(brace).append(" {\n");
      bands.forEach((band, block) ->
          text.append("  ").append(band.key()).append(" = \"").append(block).append("\"\n"));
      text.append("}\n");
    });
    return text.append(sections).append(parts).toString();
  }
}
