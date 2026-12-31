package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The ground a bridge asks of an earthwork that fits it: a row for each column where it meets the
/// ground, and a claim on every cell that the bridge fills. Where the ground holds the deck itself,
/// each column in which the deck rests on it has a row too. Under a span there is a row only where
/// rock took the place of an underside.
///
/// The columns of each abutment are held at the block under the deck's soffit, with the deck and
/// [#HEADROOM] blocks over it clear, so that the ground beside an end comes up to the deck and no
/// higher. The soffit of a column is that of the station of the whole line nearest to it, which on
/// a climb on a slant need not be the end. Such a column has a face toward each column of the deck
/// beside it that is past the abutment, so that the fill behind an end need not slope down under
/// the span. An underside takes the block under a carried deck, which the carried element holds. So
/// in a column of an end that the element holds in its own formation, the end of a bridge with an
/// underside holds the element's height, not the one under the underside: an earthwork takes only
/// one. The columns that a support stands in are held at the ground that is there, and are kept
/// clear up to the soffit, so that an earthwork neither cuts the ground from under a leg nor buries
/// the leg. So are those where the ground takes the place of a leg, a footing or a cap, which would
/// otherwise be dug from under what rests there. That goes for the columns under a carried deck
/// too, but for those that the carried element holds in its own formation.
///
/// Rock that took the place of an underside is held in the same way, under a deck of either kind:
/// dug out, it would leave the deck open there, and the next solve would have blocks to set. It is
/// held at its own top, which is under the deck, also where the end of a bridge asks for that top
/// to be cleared.
///
/// Where the ground beside the deck reaches the soffit's height, as on a hillside, the row holds
/// the top of that ground, so that an earthwork leaves the hill as it is. A tower that the ground
/// takes over the deck is held so too, at the top of the ground that takes it. Where that top lies
/// above the box the bridge declares, the column has no row, and neither has a column under the
/// deck whose ground stands over the soffit, unless that ground took the place of an underside and
/// ends under the deck.
final class BridgeFormation {
  /// The blocks over a deck that an earthwork leaves open at each abutment.
  static final int HEADROOM = 8;

  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  /// The sides of a column in the order of [#NEIGHBORS].
  private static final List<Formation.Side> SIDES =
      List.of(Formation.Side.WEST, Formation.Side.EAST, Formation.Side.NORTH, Formation.Side.SOUTH);

  private static final List<Position> NEIGHBORS =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  /// A row: the height of the block to hold, and how many above it stay clear.
  private record Held(long top, long clear) {}

  /// A side of a column of an abutment that faces a column of the deck past it, which the earthwork
  /// beside the bridge slopes away from, at the height of the block it holds there.
  record Face(int x, int z, int top, Formation.Side side) {}

  private BridgeFormation() {}

  /// Adds the rows and the faces of a bridge to a formation.
  ///
  /// @param grounded where the ground stands for a column of a support, at the height that the
  ///   column would reach
  /// @param borne the columns in which the ground holds the deck itself
  /// @param leftToRock the height of the highest rock that took the place of an underside, by the
  ///   column at height 0
  static void claim(
      BridgeDesign design,
      Lowered lowered,
      List<Position> grounded,
      Set<Position> borne,
      Map<Position, Long> leftToRock,
      StructureFormation formation) {
    var rows = new TreeMap<Position, Held>(ORDER);
    Supports.Walked walk =
        Supports.walked(design.line(), design.problem()::lower, design.request().roles());
    Set<Position> abutments = abutments(design, walk, rows);
    supports(design, lowered, grounded, borne, rows);
    underside(design, leftToRock, rows);

    rows.forEach((column, held) ->
        formation.column(
            Math.toIntExact(column.x()),
            Math.toIntExact(column.z()),
            Math.toIntExact(held.top()),
            Math.toIntExact(held.clear())));
    for (Face face : faces(design, walk, abutments, rows)) {
      formation.face(face.x(), face.z(), face.top(), face.side());
    }
  }

  /// The faces that [#claim] asks for at the ends with an abutment, which Studio draws.
  static List<Face> faces(BridgeDesign design, Map<Position, Long> leftToRock) {
    var rows = new TreeMap<Position, Held>(ORDER);
    Supports.Walked walk =
        Supports.walked(design.line(), design.problem()::lower, design.request().roles());
    Set<Position> abutments = abutments(design, walk, rows);
    underside(design, leftToRock, rows);
    return faces(design, walk, abutments, rows);
  }

  /// Adds the rows of the ends that have an abutment and returns their columns.
  private static Set<Position> abutments(
      BridgeDesign design, Supports.Walked walk, Map<Position, Held> rows) {
    StructureLine line = design.line();
    SupportRows asked = design.asked();
    // Without an underside the end and the carried element hold the same block.
    Map<Position, Long> under =
        design.type().spec().underside().isPresent() ? hosted(design) : Map.of();
    var columns = new HashSet<Position>();
    Map<Position, Integer> stations =
        HostLine.firstStations(line.stations(), 0, line.stations().size() - 1);
    TypeSpec.Ends ends = design.type().spec().abutments();
    var stood = new ArrayList<Integer>();
    if (ends.atStart()) {
      stood.add(line.first());
    }
    if (ends.atEnd()) {
      stood.add(line.last());
    }
    for (int station : stood) {
      for (Position column : columns(design, walk, station)) {
        columns.add(column);
        int nearest = HostLine.nearest(column, stations);
        long top = under.getOrDefault(column, asked.soffit(nearest) - 1);
        long clear = line.stations().get(nearest).y() - top + HEADROOM;
        rows.putIfAbsent(column, new Held(top, clear));
      }
    }
    return columns;
  }

  private static List<Position> columns(BridgeDesign design, Supports.Walked walk, int station) {
    var columns = new ArrayList<Position>();
    for (long across = design.asked().left(); across <= design.asked().right(); across++) {
      for (Position at : walk.stretch(across, station)) {
        columns.add(new Position(at.x(), 0, at.z()));
      }
    }
    return columns;
  }

  private static List<Face> faces(
      BridgeDesign design,
      Supports.Walked walk,
      Set<Position> abutments,
      Map<Position, Held> rows) {
    StructureLine line = design.line();
    var past = new HashSet<Position>();
    // Two stations from each end, since a diagonal line's next column is not always one over.
    for (int step = 1; step <= 2; step++) {
      for (int station : new int[] {line.first() + step, line.last() - step}) {
        if (station > line.first() && station < line.last()) {
          past.addAll(columns(design, walk, station));
        }
      }
    }
    past.removeAll(abutments);
    var faces = new ArrayList<Face>();
    abutments.stream()
        .sorted(ORDER)
        .forEach(column -> {
          for (int side = 0; side < SIDES.size(); side++) {
            Position step = NEIGHBORS.get(side);
            if (past.contains(new Position(column.x() + step.x(), 0, column.z() + step.z()))) {
              faces.add(
                  new Face(
                      Math.toIntExact(column.x()),
                      Math.toIntExact(column.z()),
                      Math.toIntExact(requireNonNull(rows.get(column)).top()),
                      SIDES.get(side)));
            }
          }
        });
    return faces;
  }

  /// The columns that legs and footings stand in, those that the ground takes and those in which
  /// the deck rests on it, at their highest rock or soil. A leg that ends in the air stands on
  /// nothing, so its column asks for no ground. A column that the carried element holds is left to
  /// it, which holds it at its own height.
  private static void supports(
      BridgeDesign design,
      Lowered lowered,
      List<Position> grounded,
      Set<Position> borne,
      Map<Position, Held> rows) {
    // The lowest height that the search for the ground of each column may start at.
    var from = new TreeMap<Position, Long>(ORDER);
    Set<String> hanging = hanging(design);
    for (Map.Entry<Position, LoweredCell> cell : lowered.cells().entrySet()) {
      if (cell.getValue()
          .part()
          .filter(BridgeCheck::supportColumn)
          .filter(part -> !hanging.contains(part.tag().replaceFirst("x$", "")))
          .isPresent()) {
        from.putIfAbsent(column(cell.getKey()), Long.MIN_VALUE);
      }
    }
    // What the deck rests on has to stay, also where nothing of the bridge is under it.
    borne.forEach(column -> from.putIfAbsent(column, Long.MIN_VALUE));
    // Where the ground takes a tower that rises over the deck, what holds it is up there.
    grounded.forEach(top -> from.merge(column(top), top.y(), Math::max));

    Map<Position, Long> hosted = hosted(design);
    StructureLine line = design.line();
    Map<Position, Integer> stations =
        HostLine.firstStations(line.stations(), line.first(), line.last());
    from.forEach((column, lowest) -> {
      if (rows.containsKey(column) || hosted.containsKey(column)) {
        return;
      }
      // The search starts at the deck's height at the station nearest to the column, which a column
      // beside the deck has too. A guide can hang lower in a column than where it is then built.
      int nearest = HostLine.nearest(column, stations);
      long soffit = design.asked().soffit(nearest);
      long start = Math.max(lowest, soffit);
      heldAt(design, column, line.stations().get(nearest).y(), soffit, start)
          .ifPresent(
              height -> rows.put(column, new Held(height, Math.max(0, soffit - 1 - height))));
    });
  }

  /// Holds the rock that took the place of an underside. A row that is there already is raised to
  /// that rock and clears up to where it did. A column under a span gets one, but none where ground
  /// stands over the deck there, which the row would have an earthwork cut back, and none that the
  /// carried element holds.
  private static void underside(
      BridgeDesign design, Map<Position, Long> leftToRock, Map<Position, Held> rows) {
    Map<Position, Long> hosted = hosted(design);
    StructureLine line = design.line();
    Map<Position, Integer> stations =
        HostLine.firstStations(line.stations(), line.first(), line.last());
    leftToRock.forEach((column, rock) -> {
      // The row stays at the rock also where another station sets blocks of the bridge down through
      // it. Lower than that, the earthwork would get a pit beside the rows next to it.
      long top = rock;
      int nearest = HostLine.nearest(column, stations);
      Held held = rows.get(column);
      if (held != null) {
        if (held.top() < top) {
          rows.put(column, new Held(top, Math.max(0, held.top() + held.clear() - top)));
        }
      } else if (!hosted.containsKey(column)
          && !ground(design, column.x(), line.stations().get(nearest).y() + 1, column.z())) {
        long clear = Math.max(0, design.asked().soffit(nearest) - 1 - top);
        rows.put(column, new Held(top, clear));
      }
    });
  }

  /// The tags of the columns of the supports that end in the air.
  private static Set<String> hanging(BridgeDesign design) {
    List<TypeSpec.Support> supports = design.type().spec().supports();
    return IntStream.range(0, supports.size())
        .filter(entry -> supports.get(entry).bearing() == Supports.Bearing.NONE)
        .mapToObj(entry -> PartClasses.tag(PartClasses.SUPPORT - entry))
        .collect(Collectors.toSet());
  }

  /// The height to hold a column of a support at, or nothing where it has no row. The search starts
  /// at the soffit, and higher only for a tower that the ground takes over the deck.
  private static OptionalLong heldAt(
      BridgeDesign design, Position column, long deck, long soffit, long start) {
    if (start == soffit && design.asked().lowest().containsKey(column)) {
      // A row under ground that stands over the soffit would have an earthwork cut the hill back
      // from it, beside the deck too. With an underside the block over the soffit can be a carried
      // deck, which hides the hill over it.
      boolean hidden =
          design.type().spec().underside().isPresent()
              && ground(design, column.x(), deck + 1, column.z());
      return hidden || ground(design, column.x(), soffit + 1, column.z())
          ? OptionalLong.empty()
          : below(design, column, soffit);
    }
    return ground(design, column.x(), start, column.z())
        ? hillTop(design, column, start)
        : below(design, column, start);
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// The height that the carried element holds in each column of its own formation, by the column
  /// at height 0. Its stations stand on the ground there, and the others are spans. A bridge that
  /// carries nothing, or an element that keeps no formation, holds none.
  private static Map<Position, Long> hosted(BridgeDesign design) {
    var hosted = new HashMap<Position, Long>();
    HostBlocks.formation(design.problem())
        .ifPresent(saved -> {
          for (Formation.Row row : saved.rows()) {
            hosted.put(new Position(row.x(), 0, row.z()), (long) row.topY());
          }
        });
    return hosted;
  }

  /// The highest rock or soil of a column at or under a height.
  private static OptionalLong below(BridgeDesign design, Position column, long from) {
    for (long y = from; y >= design.declared().min().y(); y--) {
      if (ground(design, column.x(), y, column.z())) {
        return OptionalLong.of(y);
      }
    }
    return OptionalLong.empty();
  }

  /// The top of the ground that stands at a height, or nothing when it reaches the top of the
  /// declared box, above which the solve reads nothing.
  private static OptionalLong hillTop(BridgeDesign design, Position column, long from) {
    for (long y = from + 1; y <= design.declared().max().y(); y++) {
      if (!ground(design, column.x(), y, column.z())) {
        return OptionalLong.of(y - 1);
      }
    }
    return OptionalLong.empty();
  }

  private static boolean ground(BridgeDesign design, long x, long y, long z) {
    NaturalGround.Kind kind =
        BridgeCheck.block(design, new Position(x, y, z))
            .map((BlockState state) -> design.ground().kindOf(state))
            .orElse(NaturalGround.Kind.NONE);
    return kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL;
  }
}
