package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.BlockState;

/// What is left once the structure is read and yet repeats: what every leg of a support has at its
/// stations, which becomes a section of the kit, and small things that stand alike in two places or
/// more, which become parts.
final class Ornaments {
  /// The most blocks of a thing that becomes a part, and the most it reaches in each direction.
  private static final int MOST_BLOCKS = 16;

  private static final int MOST_REACH = 3;

  private final Grid grid;

  /// What the legs of one support have across the line at their stations.
  ///
  /// @param support the support
  /// @param cells the block at each place of the cross-section
  record AtSupport(int support, Map<Spot, BlockState> cells) {}

  /// One block of a small thing, from its lowest block.
  record Piece(int forward, int up, int right, BlockState state) {}

  /// Where a small thing stands: the place of its lowest block.
  record Place(int station, int column, int height) {}

  /// A small thing that stands in more places than one.
  record Small(List<Piece> pieces, List<Place> places) {}

  record Found(List<AtSupport> sections, List<Small> parts) {}

  private Ornaments(Grid grid) {
    this.grid = grid;
  }

  static Found read(Grid grid, List<Support> supports) {
    var ornaments = new Ornaments(grid);
    var sections = new ArrayList<AtSupport>();
    for (int i = 0; i < supports.size(); i++) {
      Map<Spot, BlockState> cells = ornaments.section(supports.get(i));
      if (!cells.isEmpty()) {
        sections.add(new AtSupport(i, cells));
      }
    }
    return new Found(sections, ornaments.parts());
  }

  /// The blocks that stand at the same place at every station of every leg of a support. What only
  /// some stations or legs have is left open, so that it is a part or is named as not copied.
  private Map<Spot, BlockState> section(Support support) {
    var held = new TreeMap<String, List<Cell>>();
    var places = new TreeMap<String, Spot>();
    for (Cell cell : grid.open()) {
      int station = cell.at().t();
      if (support.legs().stream()
          .anyMatch(leg -> station >= leg.first() && station <= leg.last())) {
        String key = cell.at().o() + " " + cell.at().dy() + " " + Turned.written(cell.state());
        held.computeIfAbsent(key, k -> new ArrayList<>()).add(cell);
        places.put(key, Spot.of(cell.at()));
      }
    }
    var section = new TreeMap<Spot, BlockState>();
    int whole = support.legs().stream().mapToInt(leg -> leg.last() - leg.first() + 1).sum();
    held.forEach((key, cells) -> {
      if (cells.size() == whole) {
        section.put(places.get(key), cells.getFirst().state());
        cells.forEach(cell -> grid.claim(cell.at()));
      }
    });
    return section;
  }

  private List<Small> parts() {
    var open = new TreeMap<At, Cell>();
    grid.open().forEach(cell -> open.put(cell.at(), cell));
    var kinds = new LinkedHashMap<String, Small>();
    var members = new LinkedHashMap<String, List<Cell>>();
    while (!open.isEmpty()) {
      List<Cell> thing = thing(open);
      if (!small(thing)) {
        continue;
      }
      Cell lowest = lowest(thing);
      List<Piece> pieces = pieces(thing, lowest.at());
      String key = written(pieces);
      var at = new Place(lowest.at().t(), lowest.at().o(), lowest.at().dy());
      kinds.computeIfAbsent(key, k -> new Small(pieces, new ArrayList<>())).places().add(at);
      members.computeIfAbsent(key, k -> new ArrayList<>()).addAll(thing);
    }
    var parts = new ArrayList<Small>();
    kinds.forEach((key, small) -> {
      if (small.places().size() > 1) {
        parts.add(small);
        requireNonNull(members.get(key)).forEach(cell -> grid.leave(cell.at()));
      }
    });
    return parts;
  }

  /// Takes out of the open blocks one and all that touch it, by a face, an edge or a corner.
  static List<Cell> thing(TreeMap<At, Cell> open) {
    var thing = new ArrayList<Cell>();
    var next = new ArrayDeque<Cell>();
    next.add(open.pollFirstEntry().getValue());
    while (!next.isEmpty()) {
      Cell cell = next.remove();
      thing.add(cell);
      for (int i = 0; i < 27; i++) {
        At at = cell.at();
        var beside = new At(at.t() + i / 9 - 1, at.o() + i / 3 % 3 - 1, at.dy() + i % 3 - 1);
        Cell found = open.remove(beside);
        if (found != null) {
          next.add(found);
        }
      }
    }
    return thing;
  }

  /// Whether a thing is small enough to be a part.
  static boolean small(List<Cell> thing) {
    var along = thing.stream().mapToInt(cell -> cell.at().t()).summaryStatistics();
    var across = thing.stream().mapToInt(cell -> cell.at().o()).summaryStatistics();
    return thing.size() <= MOST_BLOCKS
        && along.getMax() - along.getMin() < MOST_REACH
        && across.getMax() - across.getMin() < MOST_REACH;
  }

  private static Cell lowest(List<Cell> thing) {
    Cell lowest = thing.getFirst();
    for (Cell cell : thing) {
      At at = cell.at();
      At best = lowest.at();
      if (at.dy() < best.dy() || at.dy() == best.dy() && at.compareTo(best) < 0) {
        lowest = cell;
      }
    }
    return lowest;
  }

  private static List<Piece> pieces(List<Cell> thing, At lowest) {
    return thing.stream()
        .sorted(java.util.Comparator.comparing(Cell::at))
        .map(cell ->
            new Piece(
                cell.at().t() - lowest.t(),
                cell.at().dy() - lowest.dy(),
                cell.at().o() - lowest.o(),
                cell.state()))
        .toList();
  }

  private static String written(List<Piece> pieces) {
    var text = new StringBuilder();
    pieces.forEach(piece ->
        text.append(piece.forward())
            .append(',')
            .append(piece.up())
            .append(',')
            .append(piece.right())
            .append(Turned.written(piece.state()))
            .append(';'));
    return text.toString();
  }
}
