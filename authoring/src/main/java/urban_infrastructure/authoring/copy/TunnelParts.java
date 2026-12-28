package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import urban_infrastructure.authoring.Places;

/// Repeated rings and fittings. The layout spaces rings between the portal faces and lights over
/// the whole stretch, skipping those faces.
final class TunnelParts {
  private TunnelParts() {}

  /// A ring has one material on the two sides, the roof and the floor. The pattern has to be one
  /// that the layout can repeat. Prefer the usual spacing when several values give the same places.
  static Set<Integer> rings(
      List<Map<Spot, String>> rows,
      int from,
      int to,
      int left,
      int right,
      int height,
      Roles roles,
      Map<String, String> type) {
    var byBlock = new TreeMap<String, List<Integer>>();
    for (int i = from; i <= to; i++) {
      String block = ring(rows.get(i), left, right, height);
      if (block != null) {
        byBlock.computeIfAbsent(block, key -> new ArrayList<>()).add(i);
      }
    }
    for (var group : byBlock.entrySet()) {
      var stations = group.getValue();
      if (stations.size() < 2 || stations.size() == to - from + 1) {
        continue;
      }
      int every = even(stations, from, to);
      if (every > 0) {
        type.put("rib", roles.of("rib", Turned.read(group.getKey())));
        type.put("rib_every", Integer.toString(every));
        return new TreeSet<>(stations);
      }
    }
    return Set.of();
  }

  private static String ring(Map<Spot, String> row, int left, int right, int height) {
    String block = row.get(new Spot(left - 1, 0));
    if (block == null) {
      return null;
    }
    for (int x = left - 1; x <= right + 1; x++) {
      if (!block.equals(row.get(new Spot(x, 0)))
          || x != 0 && !block.equals(row.get(new Spot(x, height + 1)))) {
        return null;
      }
    }
    for (int y = 1; y <= height; y++) {
      if (!block.equals(row.get(new Spot(left - 1, y)))
          || !block.equals(row.get(new Spot(right + 1, y)))) {
        return null;
      }
    }
    return block;
  }

  private static int even(List<Integer> stations, int from, int to) {
    int step = Math.max(2, Math.round((float) (to - from) / (stations.size() - 1)));
    for (int every : List.of(step, step - 1, step + 1)) {
      if (every >= 2
          && every <= 4096
          && Places.even(to - from, every, 1).stream()
              .map(n -> n.intValue() + from)
              .toList()
              .equals(stations)) {
        return every;
      }
    }
    return 0;
  }

  /// Small changes to the settled section are fittings. Group identical blocks at one offset and
  /// height. A single lamp is a part, a row of lamps gets the spacing of its stations.
  static void lights(
      List<Map<Spot, String>> rows,
      Map<Spot, String> lining,
      Set<Integer> rings,
      int from,
      int to,
      int left,
      int right,
      int height,
      KitText kit,
      Map<String, String> type) {
    var places = new TreeMap<Spot, Map<String, List<Integer>>>();
    for (int i = from; i <= to; i++) {
      for (var entry : rows.get(i).entrySet()) {
        var at = entry.getKey();
        if (entry.getValue().equals(lining.get(at))) {
          continue;
        }
        if (rings.contains(i)
            && entry.getValue().equals(kit.roles().all().get(type.get("rib")))
            && at.o() >= left - 1
            && at.o() <= right + 1
            && at.dy() >= 0
            && at.dy() <= height + 1) {
          continue;
        }
        if (!lining.containsKey(at) && (at.o() < left - 1 || at.o() > right + 1)) {
          continue;
        }
        places
            .computeIfAbsent(at, key -> new TreeMap<>())
            .computeIfAbsent(entry.getValue(), key -> new ArrayList<>())
            .add(i);
      }
    }
    var sections = new ArrayList<String>();
    places.forEach((spot, groups) ->
        groups.forEach((block, stations) -> {
          String spacing = spacing(stations, rows.size() - 1, from, to);
          if (spacing != null) {
            String part = kit.roles().of("lamp", Turned.read(block));
            sections.add(
                "{ part = "
                    + part
                    + " follows = center across = "
                    + spot.o()
                    + " up = "
                    + (spot.dy() - 1)
                    + spacing
                    + " }");
          }
        }));
    if (!sections.isEmpty()) {
      type.put("guides", "[{ name = center base = floor }]");
      type.put("sections", "[" + String.join(", ", sections) + "]");
    }
  }

  private static String spacing(List<Integer> stations, int last, int from, int to) {
    if (stations.size() == 1) {
      return " every = " + (last + 1) + " spacing = fixed start = " + stations.getFirst();
    }
    int step = stations.get(1) - stations.getFirst();
    if (step <= 4096
        && Places.fixed(last, step, stations.getFirst(), 1).stream()
            .map(Long::intValue)
            .filter(i -> i >= from && i <= to)
            .toList()
            .equals(stations)) {
      return " every = " + step + " spacing = fixed start = " + stations.getFirst();
    }
    int bays = stations.size() - 1 + (from > 0 ? 1 : 0) + (to < last ? 1 : 0);
    int usual = Math.max(2, Math.round((float) last / bays));
    for (int every : List.of(usual, usual - 1, usual + 1)) {
      if (every >= 2
          && every <= 4096
          && Places.even(last, every, 1).stream()
              .map(Long::intValue)
              .filter(i -> i >= from && i <= to)
              .toList()
              .equals(stations)) {
        return " every = " + every + " spacing = even";
      }
    }
    return null;
  }
}
