package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedCell;

/// The last passes of a layout beside a host's deck or a clear space, over what the Engine's own
/// lowering gives: the holes it fills beside bends must not reach into what is not the structure's,
/// the filled blocks that giving up a stretch took away are saved one by one, and so is every block
/// that would leave a tunnel's clear space open to the ground.
///
/// Braces are never lowered here. Their blocks and their joints are known from their lines, and the
/// Engine takes a time that grows with the square of their number.
final class Closing {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private static final Set<String> AIR =
      Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air");

  private final Frame frame;

  /// The blocks of the braces.
  private final Set<Position> braced;

  /// The blocks of the braces' joints, where nothing else is.
  private final Set<Position> joints;

  /// The single cells so far.
  private final List<SolvedCell> cells;

  /// Every block that the structure sets by something other than a brace, as far as it is known.
  private final Set<Position> unlined = new HashSet<>();

  /// The blocks that the sweep sets to something other than air.
  private final Set<Position> swept = new HashSet<>();

  /// One end of a structure: the line's cell there and the level way out of it.
  record End(Position at, long dx, long dz, int sign) {}

  Closing(Frame frame, Set<Position> braced, Set<Position> joints, List<SolvedCell> cells) {
    this.frame = frame;
    this.braced = braced;
    this.joints = joints;
    this.cells = cells;
  }

  /// Stops on a filled block that is not the structure's, then adds the cells that the Engine no
  /// longer fills.
  ///
  /// @param sweep the sweep of the layout
  /// @param whole the sweep of the columns as they were before anything was given up, or null when
  ///   nothing was
  /// @return false when the Engine does not lower the sweep. The plan is then refused for the same
  ///   reason, and nothing can be told about what is left open.
  boolean fills(Form.Sweep sweep, Form.@Nullable Sweep whole) {
    Map<Position, LoweredCell> after = lower(sweep);
    after.keySet().stream()
        .filter(frame.reserved::contains)
        .min(ORDER)
        .ifPresent(at -> {
          throw filled(at);
        });
    unlined.addAll(after.keySet());
    after.forEach((at, cell) -> {
      if (cell.part().filter(part -> !air(part)).isPresent()) {
        swept.add(at);
      }
    });
    cells.forEach(cell -> unlined.add(cell.at()));
    if (whole == null) {
      return !after.isEmpty();
    }
    // Every block that a stretch given up held is saved by now, so what is left is what only the
    // Engine's filling gave.
    // A joint gives way to them, so it does not count as built here.
    lower(whole).entrySet().stream()
        .filter(cell -> !lined(cell.getKey()) && !frame.reserved.contains(cell.getKey()))
        .filter(cell -> !frame.shared.contains(cell.getKey()))
        .filter(cell -> !(DeckGaps.deck(cell.getValue()) && frame.gapped(cell.getKey())))
        .sorted(Map.Entry.comparingByKey(ORDER))
        .forEach(cell -> add(cell.getKey(), cell.getValue().part().orElseThrow()));
    return !after.isEmpty();
  }

  /// Whether a part clears its block. A joint does not give way to such a part.
  static boolean air(Part part) {
    return AIR.contains(part.content().block());
  }

  /// Sets a lining cell in every block that shares a face with the clear space, apart from the two
  /// mouths, and that nothing of the tunnel or of the host has. It goes after [#fills].
  void clearSpace(List<Position> clear, TunnelLayout tunnel) {
    List<End> ends = ends();
    var open = new LinkedHashMap<Position, TypeSpec.Sides>();
    for (Position block : clear) {
      for (Position next : beside(block)) {
        if (!frame.reserved.contains(next) && !built(next) && !inMouth(ends, block, next)) {
          open.merge(next, side(block, next), Closing::foremost);
        }
      }
    }
    Map<Position, Integer> stations =
        HostLine.firstStations(frame.request.line().stations(), frame.first, frame.last());
    open.forEach((at, side) -> add(at, tunnel.closing(side, HostLine.nearest(at, stations))));
  }

  /// Give a saved lining block at the foot of a jamb the portal material. Leave the sweep alone.
  void finishJambs(Map<Position, Part> jambs) {
    if (jambs.isEmpty()) {
      return;
    }
    cells.replaceAll(cell -> {
      Part portal = jambs.get(cell.at());
      if (portal != null
          && requireNonNull(cell.part()).tag().equals(PartClasses.tag(PartClasses.LINING))) {
        return new SolvedCell(cell.at(), cell.expected(), portal);
      }
      return cell;
    });
  }

  /// Fills a missed column of a portal without taking the clear space, the way in or the road.
  void fillGap(Position at, Part part) {
    if (!frame.reserved.contains(at) && !built(at)) {
      add(at, part);
    }
  }

  /// Whether something other than a brace sets a block. It goes after [#fills].
  boolean unlined(Position at) {
    return unlined.contains(at);
  }

  /// Whether the sweep sets a block to something other than air. A joint gives way to such a block.
  /// It goes after [#fills].
  boolean swept(Position at) {
    return swept.contains(at);
  }

  /// Whether nothing sets a block and it may be set: it is not of a host's deck, of the clear space
  /// or of a mouth that leads out of it. It goes after [#fills] and [#clearSpace].
  ///
  /// @param clear the blocks of the clear space
  boolean free(Position at, Set<Position> clear) {
    return !built(at)
        && !frame.reserved.contains(at)
        && !frame.shared.contains(at)
        && !inOpening(at, clear);
  }

  private boolean inOpening(Position at, Set<Position> clear) {
    if (clear.isEmpty()) {
      return false;
    }
    List<End> ends = ends();
    return beside(at).stream().anyMatch(block -> clear.contains(block) && inMouth(ends, block, at));
  }

  /// Whether the structure has a block there, a joint of a line among them.
  private boolean built(Position at) {
    return lined(at) || joints.contains(at);
  }

  private boolean lined(Position at) {
    return unlined.contains(at) || braced.contains(at);
  }

  private void add(Position at, Part part) {
    cells.add(new SolvedCell(at, null, part));
    unlined.add(at);
  }

  private List<End> ends() {
    StructureLine line = frame.request.line();
    return List.of(end(line, frame.first, -1), end(line, frame.last(), 1));
  }

  private Map<Position, LoweredCell> lower(Form.Sweep sweep) {
    return frame.request.lower().apply(List.of(bare(sweep))) instanceof Lowered lowered
        ? lowered.cells()
        : Map.of();
  }

  /// A sweep without its braces.
  static Form.Sweep bare(Form.Sweep sweep) {
    return new Form.Sweep(
        sweep.path(),
        sweep.radii(),
        sweep.laying(),
        sweep.profile(),
        List.of(),
        sweep.keys(),
        List.of());
  }

  private Refusal filled(Position at) {
    List<Position> corners = frame.request.line().corners();
    Position bend =
        corners.subList(1, corners.size() - 1).stream()
            .min(Comparator.comparingLong(c -> Math.abs(c.x() - at.x()) + Math.abs(c.z() - at.z())))
            .orElse(corners.getFirst());
    String reason =
        "The Engine fills the block at "
            + at.x()
            + ", "
            + at.y()
            + ", "
            + at.z()
            + " beside the bend at X "
            + bend.x()
            + ", Z "
            + bend.z()
            + ", which is the deck of the host or the clear space. Give the bend a radius or the"
            + " structure another width.";
    return new Refusal(reason, new Box(at, at)).at(frame.request.line().source());
  }

  /// How far from an end a mouth reaches, past a clear space of a width.
  static int reach(long width) {
    return Math.toIntExact(width + 1);
  }

  /// The end at a station, `sign` being 1 at the far end of a structure and -1 at the near one. The
  /// way out of it is along the leg that the next station of the line past it is on, so that it is
  /// the way the line goes on where the end is on a corner. Where the line stops at the end, as a
  /// path does, it is along the leg that the end is on.
  static End end(StructureLine line, int station, int sign) {
    List<Position> stations = line.stations();
    Position past = stations.get(Math.clamp(station + sign, 0, stations.size() - 1));
    List<Position> corners = line.corners();
    int leg = leg(corners, past);
    Position from = corners.get(leg);
    Position to = corners.get(leg + 1);
    return new End(
        stations.get(station), sign * (to.x() - from.x()), sign * (to.z() - from.z()), sign);
  }

  /// Which leg of the line a block is on: the one nearest to it in plan, the first of two as near.
  private static int leg(List<Position> corners, Position at) {
    int nearest = 0;
    double least = Double.MAX_VALUE;
    for (int i = 0; i + 1 < corners.size(); i++) {
      double away = away(at, corners.get(i), corners.get(i + 1));
      if (away < least) {
        nearest = i;
        least = away;
      }
    }
    return nearest;
  }

  /// The square of the level distance from a block to a leg.
  private static double away(Position at, Position from, Position to) {
    double dx = to.x() - from.x();
    double dz = to.z() - from.z();
    double length = dx * dx + dz * dz;
    double along =
        length == 0
            ? 0
            : Math.clamp(((at.x() - from.x()) * dx + (at.z() - from.z()) * dz) / length, 0, 1);
    double x = from.x() + along * dx - at.x();
    double z = from.z() + along * dz - at.z();
    return x * x + z * z;
  }

  /// Whether the step from a clear block to one beside it goes out of a mouth: it leads away along
  /// the line, to a block that is past an end of the structure and near it. A block behind a front
  /// is a side of the tunnel, though a slant may put it past the last station.
  private boolean inMouth(List<End> ends, Position clear, Position next) {
    int reach = reach(frame.right - frame.left + 1);
    return ends.stream()
        .anyMatch(end -> {
          long x = next.x() - end.at().x();
          long z = next.z() - end.at().z();
          TunnelFront front = frame.fronts.get(end.sign());
          return (front == null || front.ahead(new Position(next.x(), 0, next.z())))
              && Math.max(Math.abs(x), Math.abs(z)) <= reach
              && x * end.dx() + z * end.dz() > 0
              && (next.x() - clear.x()) * end.dx() + (next.z() - clear.z()) * end.dz() > 0;
        });
  }

  /// The six blocks that share a face with one.
  static List<Position> beside(Position at) {
    return List.of(
        new Position(at.x(), at.y() - 1, at.z()),
        new Position(at.x(), at.y() + 1, at.z()),
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x(), at.y(), at.z() - 1),
        new Position(at.x(), at.y(), at.z() + 1));
  }

  /// Which side of the clear space a block is on, seen from one clear block beside it.
  private static TypeSpec.Sides side(Position clear, Position next) {
    if (next.y() == clear.y()) {
      return TypeSpec.Sides.WALLS;
    }
    return next.y() < clear.y() ? TypeSpec.Sides.FLOOR : TypeSpec.Sides.ROOF;
  }

  /// A block under some clear block is floor, else one over a clear block is roof, else wall.
  private static TypeSpec.Sides foremost(TypeSpec.Sides one, TypeSpec.Sides other) {
    for (TypeSpec.Sides side : List.of(TypeSpec.Sides.FLOOR, TypeSpec.Sides.ROOF)) {
      if (one == side || other == side) {
        return side;
      }
    }
    return TypeSpec.Sides.WALLS;
  }
}
