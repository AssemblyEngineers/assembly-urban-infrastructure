package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.StructureRoles;

/// The blocks that one conduit's design keeps clear and lines, as `docs/types.md` says under "The
/// cells of a conduit". It depends on the line, the size and the layers of the type alone, not on
/// the ground, so every conduit of a site works out the shape of every other one as its own.
///
/// @param name the conduit
/// @param drain whether it is a drain
/// @param clear the blocks of the clear space, the headroom at each step included
/// @param lining the blocks around it, each with what it is of
/// @param ends its two ends, or none where it takes no cap
/// @param shafts its shafts, each in the first of its places
/// @param places the ways a shaft can stand at a station, the one that is taken first in front:
///   with a ladder one for each wall that the ladder can hang on, without one a single way
record ConduitShape(
    Name name,
    boolean drain,
    Set<Position> clear,
    Map<Position, Lining> lining,
    List<End> ends,
    List<Shaft> shafts,
    IntFunction<List<Shaft>> places) {
  /// The layer of a lining block, or [#CLOSING] for one that only closes the shape.
  ///
  /// @param rank that of [PartClasses], which is [PartClasses#RIB] in a rib
  /// @param side the side of the clear space that a closing block is on
  record Lining(int rank, TypeSpec.Sides side, int station) {
    static final int CLOSING = 0;
  }

  /// One end of a conduit.
  ///
  /// @param face the clear blocks of the end station
  /// @param cap the blocks past the end that close it
  /// @param dx the way out along X, -1, 0 or 1
  /// @param dz the way out along Z
  /// @param station the end station
  record End(Set<Position> face, Set<Position> cap, int dx, int dz, int station) {}

  /// A vertical shaft over one station. Its clear space is a square of `size` blocks that reaches
  /// up from `bottom`, the first block over the clear space of the conduit, and its lining the ring
  /// around that. It has no top here: the conduit that owns it stops at the ground.
  ///
  /// @param floor the lowest clear block of the conduit at the station
  /// @param ladder the column of the clear space that a ladder stands in, at height 0
  /// @param facing the way that has the ladder's wall on its right, to which the ladder and the
  ///   cover are turned: the way the line runs there, where that wall is the right one
  record Shaft(
      int station,
      long minX,
      long minZ,
      long size,
      long floor,
      long bottom,
      Position ladder,
      Side facing) {
    /// Whether a block lies over or under the clear space.
    boolean over(Position at) {
      return within(at, 0);
    }

    boolean clear(Position at) {
      return at.y() >= bottom && within(at, 0);
    }

    boolean wall(Position at) {
      return at.y() >= bottom && within(at, 1) && !within(at, 0);
    }

    /// Whether a block lies over or under the clear space or the walls.
    boolean around(Position at) {
      return within(at, 1);
    }

    /// The block of the ladder at a height.
    Position rung(long y) {
      return new Position(ladder.x(), y, ladder.z());
    }

    /// The block of the wall that the rung at a height hangs on.
    Position behind(long y) {
      // The right of a way ahead is one block along (-z, x) of it.
      Position ahead = Walk.step(facing);
      return new Position(ladder.x() - ahead.z(), y, ladder.z() + ahead.x());
    }

    /// The blocks of the clear space up to a height, from the lowest.
    List<Position> inside(long top) {
      return blocks(top, 0, this::clear);
    }

    /// The blocks of the lining up to a height, from the lowest.
    List<Position> around(long top) {
      return blocks(top, 1, this::wall);
    }

    /// The blocks directly under the clear space.
    List<Position> under() {
      var found = new ArrayList<Position>();
      for (long z = minZ; z < minZ + size; z++) {
        for (long x = minX; x < minX + size; x++) {
          found.add(new Position(x, bottom - 1, z));
        }
      }
      return found;
    }

    private List<Position> blocks(long top, long grow, Predicate<Position> is) {
      var found = new ArrayList<Position>();
      for (long y = bottom; y <= top; y++) {
        for (long nz = minZ - grow; nz < minZ + size + grow; nz++) {
          for (long nx = minX - grow; nx < minX + size + grow; nx++) {
            var at = new Position(nx, y, nz);
            if (is.test(at)) {
              found.add(at);
            }
          }
        }
      }
      return found;
    }

    private boolean within(Position at, long grow) {
      return at.x() >= minX - grow
          && at.x() < minX + size + grow
          && at.z() >= minZ - grow
          && at.z() < minZ + size + grow;
    }
  }

  /// A wall that the ladder of a shaft can hang on, seen along the line, in the order that they are
  /// taken.
  private enum Wall {
    RIGHT,
    LEFT,
    AHEAD,
    BEHIND
  }

  /// What a conduit is made like.
  ///
  /// @param layers the layers of the lining, from the inside out
  /// @param ribEvery the spacing of the ribs, 0 where the type has none
  record Size(long width, long height, List<TypeSpec.Layer> layers, long ribEvery, long ribLong) {
    Size {
      layers = List.copyOf(layers);
    }

    long left() {
      return -((width - 1) / 2);
    }

    long right() {
      return width / 2;
    }

    /// How many blocks thick the walls are, which is also how thick a cap is.
    int walls() {
      return (int)
          layers.stream()
              .filter(layer ->
                  layer.where() == TypeSpec.Sides.ALL || layer.where() == TypeSpec.Sides.WALLS)
              .count();
    }
  }

  /// A block of the cross-section, across the line and up from it.
  record Cross(long across, long up) {}

  static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::x);

  private static final BlockState STONE = new BlockState("minecraft:stone", Map.of());

  ConduitShape {
    clear = Collections.unmodifiableSet(new LinkedHashSet<>(clear));
    lining = Collections.unmodifiableMap(new LinkedHashMap<>(lining));
    ends = List.copyOf(ends);
    shafts = List.copyOf(shafts);
  }

  /// The blocks of the cross-section of the clear space.
  static List<Cross> clearCross(Size size) {
    var cross = new ArrayList<Cross>();
    for (long up = 1; up <= size.height(); up++) {
      for (long across = size.left(); across <= size.right(); across++) {
        cross.add(new Cross(across, up));
      }
    }
    return cross;
  }

  /// The blocks of the cross-section of the layers, each with the rank of its layer. A layer goes
  /// round the box that the clear space and the layers before it make, as a tunnel's does. Empty
  /// when the layers together do not cover all four sides.
  static Map<Cross, Integer> liningCross(Size size) {
    var cross = new LinkedHashMap<Cross, Integer>();
    long left = size.left();
    long right = size.right();
    long bottom = 1;
    long top = size.height();
    for (int i = 0; i < size.layers().size(); i++) {
      TypeSpec.Sides where = size.layers().get(i).where();
      int rank = PartClasses.LINING - i;
      boolean roof = where == TypeSpec.Sides.ALL || where == TypeSpec.Sides.ROOF;
      boolean walls = where == TypeSpec.Sides.ALL || where == TypeSpec.Sides.WALLS;
      boolean floor = where == TypeSpec.Sides.ALL || where == TypeSpec.Sides.FLOOR;
      long wider = walls ? 1 : 0;
      for (long across = left - wider; across <= right + wider; across++) {
        if (roof) {
          cross.putIfAbsent(new Cross(across, top + 1), rank);
        }
        if (floor) {
          cross.putIfAbsent(new Cross(across, bottom - 1), rank);
        }
      }
      for (long up = bottom; walls && up <= top; up++) {
        cross.putIfAbsent(new Cross(left - 1, up), rank);
        cross.putIfAbsent(new Cross(right + 1, up), rank);
      }
      left -= wider;
      right += wider;
      bottom -= floor ? 1 : 0;
      top += roof ? 1 : 0;
    }
    return allSides(size) ? cross : Map.of();
  }

  /// Whether the layers together cover the roof, the walls and the floor.
  private static boolean allSides(Size size) {
    var sides = size.layers().stream().map(layer -> layer.where()).toList();
    return sides.contains(TypeSpec.Sides.ALL)
        || sides.contains(TypeSpec.Sides.ROOF)
            && sides.contains(TypeSpec.Sides.WALLS)
            && sides.contains(TypeSpec.Sides.FLOOR);
  }

  /// Works out the shape of a conduit along its line.
  ///
  /// @param name the conduit
  /// @param line its line, with the stretch it covers
  /// @param size its clear space and layers, which cover all four sides
  /// @param lower the Engine's lowering
  /// @param shafts the stations that a shaft goes up from, and the width of each
  /// @param ladder whether the shafts hold a ladder
  /// @throws earthworks.authoring.Refusal when the Engine cannot lay it
  static ConduitShape of(
      Name name,
      boolean drain,
      StructureLine line,
      Size size,
      Function<List<Form>, Lowering> lower,
      List<Integer> shafts,
      long shaftSize,
      boolean ladder) {
    var builder = new Builder(line, size, lower);
    var clear = new LinkedHashSet<>(builder.ranks(builder.clearSections()).keySet());
    clear.addAll(headroom(clear));
    Map<Position, Lining> lining = builder.lining(clear);
    List<End> ends = builder.ends(clear);
    for (End end : ends) {
      end.cap().stream()
          .filter(at -> !clear.contains(at))
          .forEach(at ->
              lining.putIfAbsent(
                  at, new Lining(Lining.CLOSING, TypeSpec.Sides.WALLS, end.station())));
    }
    builder.close(clear, lining);
    IntFunction<List<Shaft>> places = station -> builder.places(station, shaftSize, ladder);
    List<Shaft> up = shafts.stream().map(station -> places.apply(station).getFirst()).toList();
    return new ConduitShape(name, drain, clear, lining, ends, up, places);
  }

  /// The blocks that the Engine gives a walked sweep of some columns along a line, each with its
  /// part. The heights of the columns count from that of the line's first corner.
  static Map<Position, Part> lowered(
      StructureLine line, Size size, Function<List<Form>, Lowering> lower, Columns columns) {
    return new Builder(line, size, lower).lower(columns);
  }

  /// The floor of each clear block: the lowest of the unbroken run of clear blocks in its column
  /// that holds it.
  static Map<Position, Long> floors(Set<Position> clear) {
    var sorted = new TreeSet<Position>(ORDER);
    sorted.addAll(clear);
    var floors = new TreeMap<Position, Long>(ORDER);
    for (Position at : sorted) {
      Long under = floors.get(new Position(at.x(), at.y() - 1, at.z()));
      floors.put(at, under == null ? at.y() : under);
    }
    return floors;
  }

  /// The blocks that make each step of one block three blocks clear on its lower side.
  private static List<Position> headroom(Set<Position> clear) {
    Map<Position, Long> floors = floors(clear);
    var more = new ArrayList<Position>();
    floors.forEach((at, floor) -> {
      for (Position next : Closing.beside(at)) {
        Long other = floors.get(next);
        if (next.y() == at.y() && other != null && other == floor + 1) {
          more.add(new Position(at.x(), floor + 2, at.z()));
        }
      }
    });
    return more;
  }

  /// Lowers the cross-sections of one line.
  private static final class Builder {
    private final StructureLine line;
    private final Size size;
    private final Function<List<Form>, Lowering> lower;
    private final Walk walk;
    private final long base;

    Builder(StructureLine line, Size size, Function<List<Form>, Lowering> lower) {
      this.line = line;
      this.size = size;
      this.lower = lower;
      this.base = line.corners().getFirst().y();
      this.walk =
          Walk.of(
              line,
              lower,
              new TypeRoles(
                  StructureRoles.BODY,
                  StructureRoles.SURFACE,
                  StructureRoles.EDGE,
                  StructureRoles.FIXTURE));
    }

    /// The height of the line at a station, from that of its first corner.
    private long line(int station) {
      return line.stations().get(station).y() - base;
    }

    private static Part part(int rank) {
      return Part.of(StructureRoles.BODY, PartClasses.tag(rank), STONE);
    }

    private void claim(Columns columns, int station, Cross cross, int rank) {
      int at = Math.toIntExact(line(station) + cross.up());
      columns.claim(cross.across(), station, at, at, part(rank), rank, null);
    }

    Columns clearSections() {
      var columns = new Columns();
      for (int station = line.first(); station <= line.last(); station++) {
        for (Cross cross : clearCross(size)) {
          claim(columns, station, cross, PartClasses.LINING);
        }
      }
      return columns;
    }

    private Columns liningSections() {
      var columns = new Columns();
      Map<Cross, Integer> layers = liningCross(size);
      for (int station = line.first(); station <= line.last(); station++) {
        for (var cross : layers.entrySet()) {
          claim(columns, station, cross.getKey(), cross.getValue());
        }
      }
      rings(columns);
      return columns;
    }

    /// A ring in the place of the first layer at each rib.
    private void rings(Columns columns) {
      if (size.ribEvery() == 0) {
        return;
      }
      int length = line.last() - line.first();
      for (long from : Places.even(length, size.ribEvery(), size.ribLong())) {
        for (long k = from; k < from + size.ribLong() && k <= length; k++) {
          int station = line.first() + (int) k;
          for (long across = size.left() - 1; across <= size.right() + 1; across++) {
            claim(columns, station, new Cross(across, 0), PartClasses.RIB);
            claim(columns, station, new Cross(across, size.height() + 1), PartClasses.RIB);
          }
          for (long up = 1; up <= size.height(); up++) {
            claim(columns, station, new Cross(size.left() - 1, up), PartClasses.RIB);
            claim(columns, station, new Cross(size.right() + 1, up), PartClasses.RIB);
          }
        }
      }
    }

    /// The blocks of a walked sweep of some columns, each with the rank of its part.
    Map<Position, Integer> ranks(Columns columns) {
      var ranks = new TreeMap<String, Integer>();
      for (int rank : ranksInUse()) {
        ranks.put(PartClasses.tag(rank), rank);
        ranks.put(Emitter.odd(PartClasses.tag(rank)), rank);
      }
      var cells = new TreeMap<Position, Integer>(ORDER);
      lower(columns).forEach((at, part) -> cells.put(at, ranks.get(part.tag())));
      return cells;
    }

    /// The blocks that a walked sweep of some columns gives.
    Map<Position, Part> lower(Columns columns) {
      for (long across : columns.offsets()) {
        walk.cell(across, line.first());
      }
      var sections = new ArrayList<List<Section>>();
      for (int station = 0; station < walk.stations(); station++) {
        boolean inside = station >= line.first() && station <= line.last();
        sections.add(inside ? columns.sections(station) : List.of());
      }
      var path =
          line.corners().stream()
              .<Anchor>map(corner -> new Anchor.At(new Position(corner.x(), base, corner.z())))
              .toList();
      var sweep =
          new Form.Sweep(
              path,
              line.radii(),
              Path.Laying.WALKED,
              List.of(),
              List.of(),
              Emitter.keys(sections, line.last()),
              List.of());
      if (!(lower.apply(List.of(sweep)) instanceof Lowered lowered)) {
        throw new Refusal(
                "The conduit reaches outside the assembly.",
                StructureBlocks.around(line.stations()))
            .at(line.source());
      }
      var cells = new TreeMap<Position, Part>(ORDER);
      lowered.cells().forEach((at, cell) -> cells.put(at, cell.part().orElseThrow()));
      return cells;
    }

    private List<Integer> ranksInUse() {
      var ranks = new ArrayList<Integer>();
      ranks.add(PartClasses.RIB);
      for (int i = 0; i < size.layers().size(); i++) {
        ranks.add(PartClasses.LINING - i);
      }
      return ranks;
    }

    /// The layers and ribs, without the clear space.
    Map<Position, Lining> lining(Set<Position> clear) {
      var lining = new LinkedHashMap<Position, Lining>();
      Map<Position, Integer> stations =
          HostLine.firstStations(line.stations(), line.first(), line.last());
      ranks(liningSections())
          .forEach((at, rank) -> {
            if (!clear.contains(at)) {
              int station = HostLine.nearest(at, stations);
              lining.put(at, new Lining(rank, TypeSpec.Sides.WALLS, station));
            }
          });
      return lining;
    }

    List<End> ends(Set<Position> clear) {
      return List.of(end(line.first(), -1, clear), end(line.last(), 1, clear));
    }

    private End end(int station, int sign, Set<Position> clear) {
      Closing.End leg = Closing.end(line, station, sign);
      boolean alongX = Math.abs(leg.dx()) >= Math.abs(leg.dz());
      int dx = alongX ? Long.signum(leg.dx()) : 0;
      int dz = alongX ? 0 : Long.signum(leg.dz());
      var face = new TreeSet<Position>(ORDER);
      var cross = new ArrayList<>(liningCross(size).keySet());
      var inside = clearCross(size);
      cross.addAll(inside);
      var whole = new TreeSet<Position>(ORDER);
      for (Cross block : cross) {
        for (Position at : blocks(station, block)) {
          whole.add(at);
          if (inside.contains(block) && clear.contains(at)) {
            face.add(at);
          }
        }
      }
      var cap = new TreeSet<Position>(ORDER);
      for (Position at : whole) {
        for (int k = 1; k <= size.walls(); k++) {
          cap.add(new Position(at.x() + (long) k * dx, at.y(), at.z() + (long) k * dz));
        }
      }
      return new End(face, cap, dx, dz, station);
    }

    /// The ways a shaft can stand at a station. A shaft no wider than the conduit stands against
    /// the right wall, so that a ladder on that wall reaches from the floor to the top, and a wider
    /// one without a ladder is centered. With a ladder it stands against whichever wall holds that.
    List<Shaft> places(int station, long wide, boolean ladder) {
      return ladder
          ? Stream.of(Wall.values()).map(wall -> shaft(station, wide, wall, true)).toList()
          : List.of(shaft(station, wide, Wall.RIGHT, false));
    }

    private Shaft shaft(int station, long wide, Wall wall, boolean ladder) {
      long floor = line.stations().get(station).y() + 1;
      Side facing = walk.station(station).facing();
      Position ahead = Walk.step(facing);
      boolean centered = !ladder && wide > size.width();
      long across = centered ? 0 : wall == Wall.LEFT ? size.left() : size.right();
      Position column = walk.cell(across, station);
      // How far the square reaches from the column: to the left of the line and ahead along it.
      long middle = (wide - 1) / 2;
      long left =
          switch (wall) {
            case LEFT -> 1 - wide;
            case RIGHT, AHEAD, BEHIND -> centered ? -middle : 0;
          };
      long along =
          switch (wall) {
            case RIGHT, LEFT -> -middle;
            case AHEAD -> 1 - wide;
            case BEHIND -> 0;
          };
      long minX = Long.MAX_VALUE;
      long minZ = Long.MAX_VALUE;
      for (long i : new long[] {left, left + wide - 1}) {
        for (long j : new long[] {along, along + wide - 1}) {
          // One column left of the right column is one block along (z, -x) of the way ahead.
          minX = Math.min(minX, column.x() + i * ahead.z() + j * ahead.x());
          minZ = Math.min(minZ, column.z() - i * ahead.x() + j * ahead.z());
        }
      }
      var ladderAt = new Position(column.x(), 0, column.z());
      return new Shaft(
          station, minX, minZ, wide, floor, floor + size.height(), ladderAt, turned(facing, wall));
    }

    /// The way that has a wall of a line on its right.
    private static Side turned(Side facing, Wall wall) {
      Position ahead = Walk.step(facing);
      Position to =
          switch (wall) {
            case RIGHT -> ahead;
            case LEFT -> new Position(-ahead.x(), 0, -ahead.z());
            case AHEAD -> new Position(ahead.z(), 0, -ahead.x());
            case BEHIND -> new Position(-ahead.z(), 0, ahead.x());
          };
      return Stream.of(Side.NORTH, Side.EAST, Side.SOUTH, Side.WEST)
          .filter(side -> Walk.step(side).equals(to))
          .findFirst()
          .orElseThrow();
    }

    private List<Position> blocks(int station, Cross cross) {
      long y = base + line(station) + cross.up();
      return walk.stretch(cross.across(), station).stream()
          .map(cell -> new Position(cell.x(), y, cell.z()))
          .toList();
    }

    /// Lines every block that shares a face with the clear space and is neither clear nor lining,
    /// as beside a bend and at a step.
    void close(Set<Position> clear, Map<Position, Lining> lining) {
      Map<Position, Integer> stations =
          HostLine.firstStations(line.stations(), line.first(), line.last());
      var open = new TreeMap<Position, TypeSpec.Sides>(ORDER);
      for (Position block : clear) {
        for (Position next : Closing.beside(block)) {
          if (!clear.contains(next) && !lining.containsKey(next)) {
            open.merge(next, side(block, next), Builder::foremost);
          }
        }
      }
      open.forEach((at, side) -> {
        int station = HostLine.nearest(at, stations);
        lining.put(at, new Lining(Lining.CLOSING, side, station));
      });
    }

    private static TypeSpec.Sides side(Position clear, Position next) {
      if (next.y() == clear.y()) {
        return TypeSpec.Sides.WALLS;
      }
      return next.y() < clear.y() ? TypeSpec.Sides.FLOOR : TypeSpec.Sides.ROOF;
    }

    private static TypeSpec.Sides foremost(TypeSpec.Sides one, TypeSpec.Sides other) {
      for (TypeSpec.Sides side : List.of(TypeSpec.Sides.FLOOR, TypeSpec.Sides.ROOF)) {
        if (one == side || other == side) {
          return side;
        }
      }
      return TypeSpec.Sides.WALLS;
    }
  }
}
