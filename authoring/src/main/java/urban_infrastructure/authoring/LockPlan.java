package urban_infrastructure.authoring;

import earthworks.authoring.Line;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.EndWater;
import urban_infrastructure.authoring.check.Tight;

/// The blocks of a lock over its ground.
///
/// Every column of a wall and of a head wall goes down to bearing from below the lower of the two
/// beds, so nothing passes under it. A sill goes as deep as the walls beside it: an earthwork digs
/// down to the sill of an open gate and puts soil under what it digs, so the ground under a gate
/// column is not the same after the lock is built as before. A head wall runs out from a gate until
/// the water of its side cannot get past its end, as at the end of a wall that holds water.
final class LockPlan {
  static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  /// The farthest a head wall runs out from the chamber's walls to be tied in.
  private static final long HEAD_REACH = 64;

  /// How many columns past the end of a head wall the water is followed, as past a wall's end.
  private static final int PAST = 4;

  /// What a column of the lock is.
  enum Kind {
    WALL,
    UPPER_GATE,
    LOWER_GATE,
    CHAMBER
  }

  /// One column of the lock.
  ///
  /// @param kind what it is
  /// @param bottom the y of its lowest block: its footing, or the chamber's floor
  /// @param surface the y of the highest natural rock or soil, the chamber's floor where there is
  ///   none over the site
  record Held(Kind kind, long bottom, long surface) {}

  private final LockDesign design;
  private final LockShape shape;
  private final Map<Position, Held> columns = new LinkedHashMap<>();
  private final Map<Position, Part> cells = new TreeMap<>(ORDER);
  private final TreeSet<Position> emptied = new TreeSet<>(ORDER);
  private final Tight tight;

  /// The leftmost and rightmost `v` of a column of the lock.
  private long leftmost;

  private long rightmost;

  private LockPlan(LockDesign design) {
    this.design = design;
    this.shape = design.shape();
    NaturalGround natural = NaturalGround.read(design.problem());
    this.tight =
        new Tight(
            WallSealBlocks::seals,
            state -> {
              NaturalGround.Kind kind = natural.kindOf(state);
              return WallSealBlocks.falls(state)
                  && (kind == NaturalGround.Kind.SOIL || kind == NaturalGround.Kind.ROCK);
            },
            WallSeal::bears);
  }

  /// @throws Refusal where nothing bears under a column, or a head wall cannot be tied in
  static LockPlan lay(LockDesign design) {
    var plan = new LockPlan(design);
    plan.chamberAndGates();
    plan.walls();
    for (boolean upper : new boolean[] {true, false}) {
      for (int side : new int[] {-1, 1}) {
        plan.head(upper, side);
      }
    }
    plan.columns.forEach(plan::fill);
    return plan;
  }

  Map<Position, Held> columns() {
    return columns;
  }

  /// The blocks that the lock sets, by cell.
  Map<Position, Part> cells() {
    return cells;
  }

  /// The cells that the lock keeps empty.
  TreeSet<Position> emptied() {
    return emptied;
  }

  /// The cells of the lock's blocks, as its solved file holds them.
  List<SolvedCell> solved() {
    var solved = new ArrayList<SolvedCell>();
    cells.forEach((at, part) -> solved.add(new SolvedCell(at, null, part)));
    return solved;
  }

  private void chamberAndGates() {
    for (long u = 0; u <= shape.length(); u++) {
      Kind kind =
          !shape.gateRow(u) ? Kind.CHAMBER : u < shape.gate() ? Kind.UPPER_GATE : Kind.LOWER_GATE;
      long sill =
          kind == Kind.CHAMBER
              ? design.floor()
              : Math.min(
                  bearing(shape.column(u, shape.left(u) - 1)),
                  bearing(shape.column(u, shape.right(u) + 1)));
      for (long v = shape.left(u); v <= shape.right(u); v++) {
        Position column = shape.column(u, v);
        columns.put(column, new Held(kind, sill, surface(column)));
        reaches(v);
      }
    }
  }

  private void walls() {
    for (long u = 0; u <= shape.length(); u++) {
      for (long v = shape.wallLeft(u); v <= shape.wallRight(u); v++) {
        wall(u, v);
      }
    }
  }

  private void wall(long u, long v) {
    Position column = shape.column(u, v);
    reaches(v);
    if (!columns.containsKey(column)) {
      columns.put(column, new Held(Kind.WALL, bearing(column), surface(column)));
    }
  }

  private void reaches(long v) {
    leftmost = Math.min(leftmost, v);
    rightmost = Math.max(rightmost, v);
  }

  /// What the lock takes for water getting no further past its own blocks.
  Tight tight() {
    return tight;
  }

  long leftmost() {
    return leftmost;
  }

  long rightmost() {
    return rightmost;
  }

  /// Takes the head wall of one gate on one side out until the water cannot get past its end.
  private void head(boolean upper, int side) {
    long plane = upper ? 0 : shape.length();
    long inward = upper ? 1 : -1;
    long rows = shape.headRows();
    long edge = shape.wallLeft(plane);
    for (long row = 0; row < rows; row++) {
      long u = plane + inward * row;
      edge = side < 0 ? Math.min(edge, shape.wallLeft(u)) : Math.max(edge, shape.wallRight(u));
    }
    for (long row = 0; row < rows; row++) {
      long u = plane + inward * row;
      long from = side < 0 ? shape.wallLeft(u) : shape.wallRight(u);
      for (long v = from; v != edge; v += side) {
        wall(u, v + side);
      }
    }
    for (long reached = 0; reached <= HEAD_REACH; reached++) {
      List<Position> open = untied(upper, side, edge);
      if (open.isEmpty()) {
        return;
      }
      if (reached == HEAD_REACH) {
        throw untiedStop(upper, HEAD_REACH + " blocks out", open);
      }
      edge += side;
      for (long row = 0; row < rows; row++) {
        Position next = shape.column(plane + inward * row, edge);
        Box site = design.problem().bounds();
        if (!HostLine.contains(site, new Position(next.x(), site.min().y(), next.z()))) {
          throw untiedStop(upper, "at the edge of the site", open);
        }
      }
      for (long row = 0; row < rows; row++) {
        wall(plane + inward * row, edge);
      }
    }
  }

  /// The cells past the end of a head wall through which water gets past it, none where it is tied.
  /// A head wall is also not at its end while the water of its side still lies before the next
  /// column.
  private List<Position> untied(boolean upper, int side, long edge) {
    long plane = upper ? 0 : shape.length();
    long inward = upper ? 1 : -1;
    LockEnds.Water water = upper ? design.ends().upper() : design.ends().lower();
    Position before = shape.column(plane - inward, edge + side);
    if (water.body().filter(body -> body.covers(before)).isPresent()) {
      return List.of(new Position(before.x(), water.level(), before.z()));
    }
    var inside = new TreeSet<Position>(ORDER);
    var past = new LinkedHashMap<Position, Integer>();
    var front = new TreeSet<Position>(ORDER);
    var back = new TreeSet<Position>(ORDER);
    long bottom = Long.MAX_VALUE;
    for (long row = 0; row < shape.headRows(); row++) {
      long u = plane + inward * row;
      Position end = shape.column(u, edge);
      inside.add(end);
      bottom = Math.min(bottom, columns.get(end).bottom());
      for (int step = 1; step <= PAST; step++) {
        Position column = shape.column(u, edge + (long) side * step);
        past.put(column, step);
        if (row == 0) {
          front.add(column);
        }
        if (row == shape.headRows() - 1) {
          back.add(column);
        }
      }
    }
    return EndWater.around(
        new EndWater.End(inside, past, front, back),
        bottom,
        water.level(),
        at -> columns.containsKey(new Position(at.x(), 0, at.z())) && at.y() <= design.top(),
        this::tight);
  }

  private Refusal untiedStop(boolean upper, String where, List<Position> open) {
    Position first = open.getFirst();
    String reason =
        "The head wall at the "
            + (upper ? "upper" : "lower")
            + " gate of "
            + design.problem().element().name().text()
            + " cannot be tied in: "
            + where
            + ", water still gets past its end at "
            + StructureBlocks.told(first)
            + ". Move the lock to where the ground beside it reaches the water.";
    return new Refusal(reason, StructureBlocks.around(open)).at(path());
  }

  /// Whether water gets no further at a cell that the lock does not set. A cell that a named body
  /// will fill is open, built or not.
  private boolean tight(Position at) {
    for (LockEnds.Water water : List.of(design.ends().upper(), design.ends().lower())) {
      if (at.y() > water.bed()
          && at.y() <= water.level()
          && water.body().filter(body -> body.covers(at)).isPresent()) {
        return false;
      }
    }
    return tight.at(cell -> StructureBlocks.block(design.world(), cell), at);
  }

  /// The y of the lowest block of a column that stands on bearing under both beds.
  private long bearing(Position column) {
    long under = Math.min(design.ends().upper().bed(), design.floor()) - 2;
    OptionalLong bearing =
        design.terrain().bearing(column.x(), column.z(), design.type().bearing(), under);
    if (bearing.isEmpty()) {
      Position at = new Position(column.x(), under, column.z());
      String reason =
          "Nothing bears under the lock "
              + design.problem().element().name().text()
              + " at "
              + StructureBlocks.told(at)
              + ": it stands on "
              + (design.type().bearing() == Supports.Bearing.ROCK
                  ? "rock three blocks deep"
                  : "ground that does not fall")
              + " below Y "
              + (under + 1)
              + ". Move the lock, or give its type another bearing.";
      throw new Refusal(reason, new Box(at, at)).at(path());
    }
    return bearing.getAsLong() + 1;
  }

  private long surface(Position column) {
    return Math.max(design.floor(), design.terrain().surface(column.x(), column.z()));
  }

  private StopSubject path() {
    return new StopSubject(design.problem().element().name(), StructureMembers.PATH.name());
  }

  /// Sets the blocks and the empty cells of one column.
  private void fill(Position column, Held held) {
    long top = design.top();
    LockParts parts = design.parts();
    switch (held.kind()) {
      case WALL -> {
        set(column, held.bottom(), top - 1, parts.wall());
        set(column, top, top, parts.coping());
      }
      case CHAMBER -> {
        set(column, held.bottom(), held.bottom(), parts.floor());
        set(column, held.bottom() + 1, design.chamberLevel(), parts.water());
        empty(column, design.chamberLevel() + 1, Math.max(top, held.surface()));
      }
      case UPPER_GATE -> gate(column, held, design.ends().upper());
      case LOWER_GATE -> gate(column, held, design.ends().lower());
    }
  }

  /// A sill up to the bed of its side, and over it a gate, or the water of an open one: each cell
  /// at or under the lower of the two waters that meet there.
  private void gate(Position column, Held held, LockEnds.Water side) {
    long top = design.top();
    LockParts parts = design.parts();
    set(column, held.bottom(), side.bed(), parts.sill());
    if (design.open()) {
      long wet = Math.min(side.level(), design.chamberLevel());
      set(column, side.bed() + 1, wet, parts.water());
      empty(column, Math.max(side.bed(), wet) + 1, Math.max(top, held.surface()));
    } else {
      set(column, side.bed() + 1, top, parts.gate());
      empty(column, top + 1, held.surface());
    }
  }

  private void set(Position column, long from, long to, Part part) {
    for (long y = from; y <= to; y++) {
      cells.put(new Position(column.x(), y, column.z()), part);
    }
  }

  private void empty(Position column, long from, long to) {
    for (long y = from; y <= to; y++) {
      emptied.add(new Position(column.x(), y, column.z()));
    }
  }

  /// The places of the slot of one gate: over its sill in each column of the opening, in the row
  /// that the path comes to first.
  List<SolvedSlotPoint> places(boolean upper) {
    long u = upper ? 0 : shape.length() + 1 - shape.gate();
    long y = (upper ? design.ends().upper().bed() : design.ends().lower().bed()) + 1;
    var places = new ArrayList<SolvedSlotPoint>();
    for (long v = shape.left(u); v <= shape.right(u); v++) {
      Position column = shape.column(u, v);
      places.add(
          new SolvedSlotPoint(
              places.size(), new Position(column.x(), y, column.z()), shape.forward()));
    }
    return places;
  }

  /// The two corners of the line that the solved file holds, over the sill of the upper gate. It
  /// reaches as far past the lower gate as it takes to have a station for each place of a slot.
  List<Position> corners() {
    long y = design.ends().upper().bed();
    long places = Math.max(places(true).size(), places(false).size());
    Position first = shape.column(0, shape.middle(0));
    Position last = shape.column(Math.max(shape.length(), places - 1), shape.aside());
    return List.of(new Position(first.x(), y, first.z()), new Position(last.x(), y, last.z()));
  }

  /// The box around every column, from the lowest footing to the top or the highest ground, and
  /// around some cells over that.
  Box declared(List<Position> over) {
    var all = new ArrayList<>(over);
    columns.forEach((column, held) -> {
      all.add(new Position(column.x(), held.bottom(), column.z()));
      all.add(new Position(column.x(), Math.max(design.top(), held.surface()), column.z()));
    });
    return StructureBlocks.around(all);
  }

  /// The stations of the line that the solved file holds.
  List<Position> stations() {
    long y = design.ends().upper().bed();
    var stations = new ArrayList<Position>();
    new Line(corners(), List.of(0L, 0L))
        .stations()
        .forEach(cell -> stations.add(new Position(cell.at().x(), y, cell.at().z())));
    return stations;
  }

  /// The block that a named body or the world has at a cell before the lock, for the check.
  Optional<BlockState> before(Position at) {
    return StructureBlocks.block(design.world(), at);
  }
}
