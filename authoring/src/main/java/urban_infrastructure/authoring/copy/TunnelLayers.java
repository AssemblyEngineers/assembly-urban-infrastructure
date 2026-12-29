package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.assemblyengine.extension.api.Name;
import org.jspecify.annotations.Nullable;

/// Read successive shells around the opening. The floor and roof own the corners of a layer that
/// also has walls. A section preserves an irregular cross section without new type members.
final class TunnelLayers {
  private final Map<Spot, String> lining;
  private final int left;
  private final int right;
  private final int height;
  private final KitText kit;
  private final Map<String, String> type;
  private final List<String> layers = new ArrayList<>();
  private int reach;
  private int top;
  private int bottom;

  TunnelLayers(
      Map<Spot, String> lining,
      int left,
      int right,
      int height,
      KitText kit,
      Map<String, String> type) {
    this.lining = lining;
    this.left = left;
    this.right = right;
    this.height = height;
    this.kit = kit;
    this.type = type;
    top = height;
    bottom = 1;
  }

  int reach() {
    return reach;
  }

  int top() {
    return top;
  }

  /// A tunnel type always requires a lining. Where a section is needed, keep the plain inner layer
  /// as the default and give the tunnel itself the drawn lining in the trial.
  Optional<Name> write(Scene scene, boolean east) {
    var blocks = new TreeMap<>(lining);
    while (!blocks.isEmpty() && layer(blocks)) {
      // Each successful layer removes at least one cell.
    }
    if (blocks.isEmpty() && reach > 0 && top > height && bottom < 1) {
      type.put("lining", "[" + String.join(", ", layers) + "]");
      return Optional.empty();
    }
    var section = new TreeMap<Spot, String>();
    lining.forEach((spot, block) -> {
      var state = Turned.read(block);
      var turned = Turned.of(state, scene.usual().apply(state.block()), east);
      section.put(spot, kit.roles().of("lining", turned));
    });
    kit.lining("lining", section);
    reach =
        lining.keySet().stream()
            .mapToInt(spot -> Math.max(left - spot.o(), spot.o() - right))
            .max()
            .orElse(1);
    top = lining.keySet().stream().mapToInt(Spot::dy).max().orElse(height + 1);
    type.put("lining", "[{ part = " + section.firstEntry().getValue() + " }]");
    return Optional.of(new Name("lining"));
  }

  /// A complete shell takes one record. Otherwise take the walls first, then the rows that reach
  /// their outer edges. A roof or floor alone can also be one layer wider than before.
  private boolean layer(Map<Spot, String> blocks) {
    int low = left - reach;
    int high = right + reach;
    var walls = new ArrayList<Spot>();
    for (int y = bottom; y <= top; y++) {
      walls.add(new Spot(low - 1, y));
      walls.add(new Spot(high + 1, y));
    }
    String sides = uniform(blocks, walls);
    int extra = sides == null ? 0 : 1;
    var roof = row(low - extra, high + extra, top + 1);
    var floor = row(low - extra, high + extra, bottom - 1);
    String above = uniform(blocks, roof);
    String below = uniform(blocks, floor);
    if (sides != null && sides.equals(above) && sides.equals(below)) {
      add(sides, "all");
    } else {
      if (sides != null) {
        add(sides, "walls");
      }
      if (above != null) {
        add(above, "roof");
      }
      if (below != null) {
        add(below, "floor");
      }
    }
    if (sides != null) {
      reach++;
      walls.forEach(blocks::remove);
    }
    if (above != null) {
      top++;
      roof.forEach(blocks::remove);
    }
    if (below != null) {
      bottom--;
      floor.forEach(blocks::remove);
    }
    return sides != null || above != null || below != null;
  }

  private void add(String block, String where) {
    String part = kit.roles().of("lining", Turned.read(block));
    layers.add("{ part = " + part + (where.equals("all") ? "" : " where = " + where) + " }");
  }

  private static List<Spot> row(int low, int high, int y) {
    var cells = new ArrayList<Spot>();
    for (int x = low; x <= high; x++) {
      cells.add(new Spot(x, y));
    }
    return cells;
  }

  private static @Nullable String uniform(Map<Spot, String> blocks, List<Spot> cells) {
    String first = blocks.get(cells.getFirst());
    return first != null && cells.stream().allMatch(cell -> first.equals(blocks.get(cell)))
        ? first
        : null;
  }
}
