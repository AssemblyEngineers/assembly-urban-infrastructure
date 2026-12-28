package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.Position;

/// The lines of a [SolvedDrawing] that say what a structure asks of an earthwork. A `face` is a
/// line along sides of columns. An `opening` is a box, given by two of its corners.
final class FormationDrawing {
  private static final Comparator<Position> BY_ROW =
      Comparator.comparingLong(Position::z).thenComparingLong(Position::x);

  private FormationDrawing() {}

  /// The faces and openings of a formation, read back from the bytes that the solve saves.
  static List<SolvedDrawing.Line> of(ByteBuffer formation) {
    Formation.Decoded asked = Formation.decode(formation);
    var lines = new ArrayList<SolvedDrawing.Line>(faces(asked.rows()));
    lines.addAll(openings(asked));
    return lines;
  }

  /// The sides that the earthwork slopes away from. A side between two columns that are held at one
  /// height has no slope, so it is left out.
  private static List<SolvedDrawing.Line> faces(List<Formation.Row> rows) {
    var tops = new HashMap<Position, Integer>();
    rows.forEach(row -> tops.put(new Position(row.x(), 0, row.z()), row.topY()));
    Set<Position> alongX = new LinkedHashSet<>();
    Set<Position> alongZ = new LinkedHashSet<>();
    for (Formation.Row row : rows) {
      for (Formation.Side side : Formation.Side.values()) {
        if ((row.faceMask() & bit(side)) != 0 && !level(tops, row, side)) {
          add(row.x(), row.topY() + 1L, row.z(), side, alongX, alongZ);
        }
      }
    }
    return joined(alongX, alongZ);
  }

  /// The bit of a side in a row's mask, as [Formation.Row] gives it.
  private static int bit(Formation.Side side) {
    return switch (side) {
      case WEST -> 0x01;
      case EAST -> 0x02;
      case NORTH -> 0x04;
      case SOUTH -> 0x08;
    };
  }

  private static boolean level(
      Map<Position, Integer> tops, Formation.Row row, Formation.Side side) {
    long x = row.x();
    long z = row.z();
    switch (side) {
      case WEST -> x--;
      case EAST -> x++;
      case NORTH -> z--;
      case SOUTH -> z++;
    }
    return Integer.valueOf(row.topY()).equals(tops.get(new Position(x, 0, z)));
  }

  /// Puts one side of a column among the sides that run along x or along z, as the corner that it
  /// starts at.
  static void add(
      long x, long y, long z, Formation.Side side, Set<Position> alongX, Set<Position> alongZ) {
    switch (side) {
      case NORTH -> alongX.add(new Position(x, y, z));
      case SOUTH -> alongX.add(new Position(x, y, z + 1));
      case WEST -> alongZ.add(new Position(x, y, z));
      case EAST -> alongZ.add(new Position(x + 1, y, z));
    }
  }

  /// Each straight run of sides as one `face` line.
  static List<SolvedDrawing.Line> joined(Set<Position> alongX, Set<Position> alongZ) {
    var lines = new ArrayList<SolvedDrawing.Line>(runs(alongX, 1, 0));
    lines.addAll(runs(alongZ, 0, 1));
    return lines;
  }

  /// Joins the sides that follow one another, each given by the corner it starts at.
  private static List<SolvedDrawing.Line> runs(Set<Position> starts, int x, int z) {
    var lines = new ArrayList<SolvedDrawing.Line>();
    for (Position start : starts) {
      if (starts.contains(new Position(start.x() - x, start.y(), start.z() - z))) {
        continue;
      }
      Position end = new Position(start.x() + x, start.y(), start.z() + z);
      while (starts.contains(end)) {
        end = new Position(end.x() + x, end.y(), end.z() + z);
      }
      lines.add(new SolvedDrawing.Line("face", List.of(start, end)));
    }
    return lines;
  }

  /// The boxes that cover the cells that the earthwork keeps empty of ground: the openings and the
  /// claims that are kept open. Columns with one range of heights are joined into rectangles.
  private static List<SolvedDrawing.Line> openings(Formation.Decoded asked) {
    var columns = new TreeMap<Position, TreeSet<Long>>(BY_ROW);
    asked.openings().forEach(cell -> fill(columns, cell.x(), cell.z(), cell.fromY(), cell.toY()));
    asked.claims().stream()
        .filter(Formation.Claim::keptOpen)
        .forEach(cell -> fill(columns, cell.x(), cell.z(), cell.fromY(), cell.toY()));

    // By the lowest and highest height of a run, at y 0.
    var ranges = new TreeMap<Long, TreeMap<Long, TreeSet<Position>>>();
    columns.forEach((column, heights) -> runsOf(ranges, column, heights));

    var lines = new ArrayList<SolvedDrawing.Line>();
    ranges.forEach(
        (from, tops) -> tops.forEach((to, cells) -> lines.addAll(boxes(from, to, cells))));
    return lines;
  }

  private static void fill(Map<Position, TreeSet<Long>> columns, int x, int z, int from, int to) {
    var heights = columns.computeIfAbsent(new Position(x, 0, z), _ -> new TreeSet<>());
    for (long y = from; y <= to; y++) {
      heights.add(y);
    }
  }

  private static void runsOf(
      Map<Long, TreeMap<Long, TreeSet<Position>>> ranges,
      Position column,
      NavigableSet<Long> heights) {
    long from = heights.first();
    for (long y : heights) {
      if (!heights.contains(y - 1)) {
        from = y;
      }
      if (!heights.contains(y + 1)) {
        ranges
            .computeIfAbsent(from, _ -> new TreeMap<>())
            .computeIfAbsent(y, _ -> new TreeSet<>(BY_ROW))
            .add(column);
      }
    }
  }

  /// Takes from the first column of the first row the widest row of columns, then every further row
  /// that has all of it, and so on until no column is left.
  private static List<SolvedDrawing.Line> boxes(long from, long to, TreeSet<Position> cells) {
    var lines = new ArrayList<SolvedDrawing.Line>();
    while (!cells.isEmpty()) {
      Position start = cells.first();
      long width = 1;
      while (cells.contains(new Position(start.x() + width, 0, start.z()))) {
        width++;
      }
      long depth = 1;
      while (hasRow(cells, start.x(), start.z() + depth, width)) {
        depth++;
      }
      for (long z = start.z(); z < start.z() + depth; z++) {
        for (long x = start.x(); x < start.x() + width; x++) {
          cells.remove(new Position(x, 0, z));
        }
      }
      lines.add(
          new SolvedDrawing.Line(
              "opening",
              List.of(
                  new Position(start.x(), from, start.z()),
                  new Position(start.x() + width, to + 1, start.z() + depth))));
    }
    return lines;
  }

  private static boolean hasRow(Set<Position> cells, long x, long z, long width) {
    for (long across = 0; across < width; across++) {
      if (!cells.contains(new Position(x + across, 0, z))) {
        return false;
      }
    }
    return true;
  }
}
