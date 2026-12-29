package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/// Repeated columns on the outside of the body. A column that stands at most stations is part of
/// the face. A column at regular intervals and reaching the ground is a support.
final class WallButtresses {
  private WallButtresses() {}

  private record Column(String block, int rise) {}

  /// Read a support on each side. Its width is counted from the body out to the furthest column of
  /// the same material that reaches the same height.
  static void write(
      List<WallProfile> profiles,
      int thick,
      boolean coping,
      int deep,
      int returns,
      Roles roles,
      Map<String, String> type) {
    var supports = new ArrayList<String>();
    for (int side : List.of(-1, 1)) {
      int edge = side > 0 ? 0 : 1 - thick;
      var places = new TreeMap<Integer, Column>();
      for (int i = 0; i < profiles.size(); i++) {
        if (side < 0 && returns > 0 && (i < thick || i >= profiles.size() - thick)) {
          continue;
        }
        var profile = profiles.get(i);
        // The proposal puts both batters before it looks for supports.
        String batter = requireNonNull(type.get(side > 0 ? "batter" : "batter_back"));
        var support = protrusion(profile, edge, side, deep, coping, batter);
        if (support != null) {
          places.put(i, support);
        }
      }
      if (places.size() >= 2 && places.size() * 2 < profiles.size()) {
        record(profiles, places, side, edge, roles, supports);
      }
    }
    if (!supports.isEmpty()) {
      type.put("supports", "[" + String.join(", ", supports) + "]");
    }
  }

  /// Find the highest block past the fitted face, ignoring the footing and the face itself.
  private static @Nullable Column protrusion(
      WallProfile profile, int edge, int side, int deep, boolean coping, String batter) {
    int top = profile.top(coping);
    String[] ratio = batter.split("/");
    int num = Integer.parseInt(ratio[0]);
    int den = ratio.length == 1 ? 1 : Integer.parseInt(ratio[1]);
    for (int offset = 1; offset <= 33; offset++) {
      int column = edge + side * offset;
      int high = Math.min(top, profile.highest(column));
      String block = profile.at(column, high);
      if (block == null) {
        break;
      }
      if ((top - high) * num / den < offset && high - profile.bottom(column) >= Math.max(2, deep)) {
        return new Column(block, high - top);
      }
    }
    return null;
  }

  /// A fixed interval writes its first station. Adjacent stations of a single support count toward
  /// its length, not the interval to the next support.
  private static void record(
      List<WallProfile> profiles,
      Map<Integer, Column> places,
      int side,
      int edge,
      Roles roles,
      List<String> supports) {
    var stations = new ArrayList<>(places.keySet());
    int first = stations.getFirst();
    int length = 1;
    while (places.containsKey(first + length)) {
      length++;
    }
    if (length == places.size() || length > 64) {
      return;
    }
    int every = stations.get(length) - first;
    var column = requireNonNull(places.get(first));
    for (int station : stations) {
      if ((station - first) % every >= length || !column.equals(places.get(station))) {
        return;
      }
    }
    var profile = profiles.get(first);
    int high = profile.top(false) + column.rise;
    if (!column.block.equals(profile.at(edge + side, high))) {
      high--;
    }
    int wide = 1;
    while (wide < 33 && column.block.equals(profile.at(edge + side * (wide + 1), high))) {
      wide++;
    }
    var part = roles.of("buttress", Turned.read(column.block));
    supports.add(
        "{ part = "
            + part
            + " side = "
            + (side > 0 ? "right" : "left")
            + " across = "
            + wide
            + " wide = "
            + wide
            + " long = "
            + length
            + " spacing = fixed every = "
            + every
            + " start = "
            + first
            + " rise = "
            + column.rise
            + " }");
  }
}
