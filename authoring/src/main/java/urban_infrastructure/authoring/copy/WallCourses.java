package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// Read bands of another block from both ends of the wall. A band must be present at most stations
/// where the body reaches its height. A band seen from both ends is written only once.
final class WallCourses {
  private WallCourses() {}

  private record Band(String block, int offset, int deep) {}

  /// Choose the body by its share of all the rows. A row is counted once, not once per block.
  static void write(List<List<String>> rows, Roles roles, Map<String, String> members) {
    String body =
        Tally.mostOrNone(
            rows.stream().flatMap(List::stream).filter(block -> block != null).toList());
    if (body == null) {
      return;
    }
    members.put("part", roles.of("wall", Turned.read(body)));
    var top = bands(rows, body);
    var foot = bands(rows.stream().map(List::reversed).toList(), body);
    int length = rows.stream().mapToInt(List::size).max().orElseThrow();
    // On a wall of constant height the same row can be named from either end. Name it from
    // the nearer end, and prefer the top when it is equally far from both.
    if (rows.stream().allMatch(row -> row.size() == length)) {
      var repeated =
          top.stream()
              .filter(band ->
                  top.stream()
                          .filter(
                              other -> other.block.equals(band.block) && other.deep == band.deep)
                          .count()
                      >= 3)
              .map(Band::block)
              .toList();
      top.removeIf(
          band -> !repeated.contains(band.block) && band.offset > length - band.offset - band.deep);
      foot.removeIf(
          band -> repeated.contains(band.block) || band.offset >= length - band.offset - band.deep);
    }

    var records = new ArrayList<String>();
    write(top, "top", roles, records, length);
    write(foot, "foot", roles, records, length);
    if (!records.isEmpty()) {
      members.put("courses", "[" + String.join(", ", records) + "]");
    }
  }

  /// Group adjacent rows of the same material before looking for repetition.
  private static List<Band> bands(List<List<String>> rows, String body) {
    var counts = new TreeMap<Integer, Map<String, Integer>>();
    for (var station : rows) {
      for (int i = 0; i < station.size(); i++) {
        String block = station.get(i);
        if (block != null) {
          counts.computeIfAbsent(i, key -> new TreeMap<>()).merge(block, 1, Integer::sum);
        }
      }
    }
    var bands = new ArrayList<Band>();
    counts.forEach((offset, blocks) -> {
      var most = blocks.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow();
      if (most.getValue() * 2 <= rows.size() || body.equals(most.getKey())) {
        return;
      }
      var previous = bands.isEmpty() ? null : bands.getLast();
      if (previous != null
          && previous.block.equals(most.getKey())
          && previous.offset + previous.deep == offset
          && previous.deep < 64) {
        bands.removeLast();
        bands.add(new Band(previous.block, previous.offset, previous.deep + 1));
      } else if (offset <= 384) {
        bands.add(new Band(most.getKey(), offset, 1));
      }
    });
    return bands;
  }

  /// A repeat must account for each occurrence through the last row, including a partial band.
  private static boolean complete(Band first, List<Band> rest, int every, int length) {
    for (int at = first.offset + every; at < length; at += every) {
      if (!rest.contains(new Band(first.block, at, Math.min(first.deep, length - at)))) {
        return false;
      }
    }
    return true;
  }

  /// A repeating band is one record. A gap in the sequence ends the repeat.
  private static void write(
      List<Band> bands, String end, Roles roles, List<String> records, int length) {
    while (!bands.isEmpty()) {
      Band first = bands.removeFirst();
      int every = 0;
      for (var next : bands) {
        if (first.block.equals(next.block) && first.deep == next.deep) {
          every = next.offset - first.offset;
          break;
        }
      }
      if (every > first.deep && every <= 384 && complete(first, bands, every, length)) {
        int period = every;
        bands.removeIf(next ->
            first.block.equals(next.block)
                && first.deep == next.deep
                && (next.offset - first.offset) % period == 0);
      } else {
        every = 0;
      }
      String part = roles.of("band", Turned.read(first.block));
      records.add(
          "{ part = "
              + part
              + " from = "
              + end
              + " offset = "
              + first.offset
              + " deep = "
              + first.deep
              + (every > 0 ? " every = " + every : "")
              + " }");
    }
  }
}
