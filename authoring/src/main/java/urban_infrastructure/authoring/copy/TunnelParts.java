package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.authoring.Places;

/// Repeated rings and fittings. The layout spaces rings between the portal faces and lights over
/// the whole stretch, skipping those faces.
final class TunnelParts {
  private TunnelParts() {}

  /// A cut through a run of rings can leave a pattern that the rib rule cannot lay.
  record Rings(Set<Integer> stations, Set<String> sectionBlocks) {}

  /// A ring has one material on the two sides, the roof and the floor. The pattern has to be one
  /// that the layout can repeat. Prefer the usual spacing when several values give the same places.
  static Rings rings(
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
    var sectionBlocks = new TreeSet<String>();
    for (var group : byBlock.entrySet()) {
      var stations = group.getValue();
      if (stations.size() < 2 || stations.size() == to - from + 1) {
        continue;
      }
      int every = even(stations, from, to);
      if (every > 0) {
        type.put("rib", roles.of("rib", Turned.read(group.getKey())));
        type.put("rib_every", Integer.toString(every));
        return new Rings(new TreeSet<>(stations), Set.of());
      }
      sectionBlocks.add(group.getKey());
    }
    return new Rings(Set.of(), sectionBlocks);
  }

  private static @Nullable String ring(Map<Spot, String> row, int left, int right, int height) {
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
  static boolean lights(
      List<Map<Spot, String>> rows,
      Map<Spot, String> lining,
      Rings rings,
      int from,
      int to,
      int left,
      int right,
      Predicate<Spot> onRing,
      KitText kit,
      Map<String, String> type) {
    var places = new TreeMap<Spot, Map<String, List<Integer>>>();
    var shapes = new TreeMap<Integer, Map<Spot, String>>();
    for (int i = from; i <= to; i++) {
      for (var entry : rows.get(i).entrySet()) {
        var at = entry.getKey();
        if (entry.getValue().equals(lining.get(at))) {
          continue;
        }
        if (rings.sectionBlocks().contains(entry.getValue()) && onRing.test(at)) {
          shapes
              .computeIfAbsent(i, key -> new TreeMap<>())
              .put(
                  new Spot(at.o(), at.dy() - 1),
                  kit.roles().of("ring", Turned.read(entry.getValue())));
          continue;
        }
        if (rings.stations().contains(i)
            && entry.getValue().equals(kit.roles().all().get(type.get("rib")))
            && onRing.test(at)) {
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
    ringSections(shapes, sections, kit, rows.size() - 1, from, to);
    if (!sections.isEmpty()) {
      type.put("guides", "[{ name = center base = floor }]");
      type.put("sections", "[" + String.join(", ", sections) + "]");
    }
    return !shapes.isEmpty();
  }

  /// A bend can spread the sides of a ring across neighboring stations. Keep each distinct cross
  /// section together so a tall ring needs just one entry at each place it stands.
  private static void ringSections(
      Map<Integer, Map<Spot, String>> shapes,
      List<String> sections,
      KitText kit,
      int last,
      int from,
      int to) {
    var names = new java.util.LinkedHashMap<String, Map<Spot, String>>();
    var places = new TreeMap<String, List<Integer>>();
    shapes.forEach((station, cells) -> {
      String name = Roles.named(names, "ring", cells);
      places.computeIfAbsent(name, key -> new ArrayList<>()).add(station);
    });
    names.forEach((name, cells) -> {
      kit.section(name, cells, 1);
      var stations = requireNonNull(places.get(name));
      String prefix = "{ section = " + name + " follows = center";
      String spacing = spacing(stations, last, from, to);
      if (spacing != null) {
        sections.add(prefix + spacing + " }");
      } else {
        for (int station : stations) {
          sections.add(prefix + single(last, station) + " }");
        }
      }
    });
  }

  private static String single(int last, int station) {
    return " every = " + (last + 1) + " spacing = fixed start = " + station;
  }

  private static @Nullable String spacing(List<Integer> stations, int last, int from, int to) {
    if (stations.size() == 1) {
      return single(last, stations.getFirst());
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
