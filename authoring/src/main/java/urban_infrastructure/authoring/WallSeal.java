package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Wall;
import urban_infrastructure.authoring.check.CheckMembers;
import urban_infrastructure.authoring.check.EndWater;
import urban_infrastructure.authoring.check.Tight;

/// What a wall that holds water is held to beyond any other wall. Its sealed layer is every cell of
/// the columns under its top, from the lowest up to the level it holds. Each of those is a full
/// block that does not fall, what lies under the layer is tight, and past both ends the water
/// cannot get behind the wall, as [EndWater] judges. [Tight] says where water gets no further.
final class WallSeal {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  private final WallSite design;
  private final Lowered lowered;
  private final long level;

  /// The lowest block of the wall in each of its columns, by the column at height 0.
  private final Map<Position, Long> lowest = new HashMap<>();

  /// The columns under the top with the first station that each is of, in station order.
  private final Map<Position, Integer> layer = new LinkedHashMap<>();

  /// How many blocks past an end the water is followed, along the longer of x and z.
  private static final int REACH = 4;

  /// What lies past the start of the wall and past its end.
  private final List<EndWater.End> ends;

  private final Tight tight;

  /// Whether the wall stands under the rule for one that holds nothing.
  private final BooleanSupplier dryStands;

  /// The cells past the ends that an element following the wall wrote, asked about only where an
  /// end would otherwise be open.
  private final Set<Position> followed = new TreeSet<>(ORDER);

  private final java.util.function.Function<BlockState, NaturalGround.Kind> natural;

  /// The columns, at height 0, of the wall's spillways, which are open at the level.
  private final Set<Position> open;

  private WallSeal(
      WallSite design,
      TypeLayout layout,
      Lowered lowered,
      BooleanSupplier dryStands,
      Set<Position> open) {
    this.open = open;
    this.design = design;
    this.dryStands = dryStands;
    this.lowered = lowered;
    this.level = level(design, layout.wallTops());
    this.natural = design.natural();
    this.tight = new Tight(WallSealBlocks::seals, this::loose, WallSeal::bears);
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(WallWater::body).isPresent()) {
            lowest.merge(column(at), at.y(), Math::min);
          }
        });
    StructureLine line = design.line();
    Supports.Walked walk =
        Supports.walked(line, design.request().lower(), design.request().roles());
    long left = 1 - design.type().spec().requiredWall().thick();
    for (int station = line.first(); station <= line.last(); station++) {
      for (long across = left; across <= 0; across++) {
        for (Position at : walk.stretch(across, station)) {
          layer.putIfAbsent(column(at), station);
        }
      }
    }
    this.ends = ends(walk, left);
  }

  /// The seal of the laid wall.
  ///
  /// @param dryStands whether the wall would stand under the rule for one that holds nothing, asked
  ///   only for what a stop offers
  /// @throws Refusal where the wall cannot hold water to its level
  static WallSeal of(
      WallSite design,
      TypeLayout layout,
      Lowered lowered,
      BooleanSupplier dryStands,
      Set<Position> open) {
    var seal = new WallSeal(design, layout, lowered, dryStands, open);
    seal.requireSealed();
    seal.requireTightUnder();
    seal.requireTied();
    return seal;
  }

  /// The height of the highest block of water that the wall holds.
  long level() {
    return level;
  }

  /// The height of the highest block that seals in a column: the level, and under it in the opening
  /// of a spillway.
  long upTo(Position column) {
    return open.contains(column) ? level - 1 : level;
  }

  /// The lowest block of the wall in a column that it has.
  private long bottom(Position column) {
    return requireNonNull(lowest.get(column));
  }

  /// The runs of the sealed layer: each column under the top from its lowest block to the level.
  Map<Position, Long> runs() {
    var runs = new LinkedHashMap<Position, Long>();
    for (Position column : layer.keySet()) {
      if (bottom(column) <= upTo(column)) {
        runs.put(column, bottom(column));
      }
    }
    return runs;
  }

  /// What the review says of the water, each sentence with a space before it.
  String told() {
    long flowing =
        lowered.cells().entrySet().stream()
            .filter(cell -> cell.getValue().part().isPresent())
            .filter(cell ->
                StructureBlocks.block(design.world(), cell.getKey())
                    .filter(was ->
                        was.block().equals("minecraft:water")
                            && !was.property("level", "0").equals("0"))
                    .isPresent())
            .count();
    String told = " It holds water up to Y " + level + ".";
    return flowing == 0
        ? told
        : told
            + " Water was flowing in "
            + flowing
            + (flowing == 1 ? " cell" : " cells")
            + " where it stands, which the game rearranges once the plan is applied.";
  }

  /// What the check is told, with what holds the water.
  CheckMembers checked(CheckMembers laid) {
    var seal =
        new CheckMembers.Seal(
            level,
            ends,
            followed,
            state -> WallSealBlocks.full(state) && !WallSealBlocks.falls(state),
            tight,
            open);
    return new CheckMembers(
        laid.guides(),
        laid.braces(),
        laid.supports(),
        laid.asked(),
        laid.wall().map(wall -> opened(wall).sealed(seal)));
  }

  /// What is asked of the wall, with the columns of its spillways lower by their openings.
  private CheckMembers.Wall opened(CheckMembers.Wall asked) {
    if (open.isEmpty()) {
      return asked;
    }
    var stations = new ArrayList<CheckMembers.Station>();
    for (CheckMembers.Station station : asked.stations()) {
      var held = new HashMap<Position, Long>(station.held());
      station.columns().stream().filter(open::contains).forEach(at -> held.put(at, level - 1));
      var coped = new LinkedHashSet<>(station.coped());
      coped.removeAll(open);
      stations.add(new CheckMembers.Station(station.columns(), station.top(), coped, held));
    }
    return new CheckMembers.Wall(
        stations,
        asked.ends(),
        asked.bearing(),
        asked.leastCourses(),
        asked.maxStep(),
        asked.coping(),
        asked.copingOut());
  }

  static long level(WallSite design, List<Long> tops) {
    int lowest =
        IntStream.range(0, tops.size())
            .boxed()
            .min(Comparator.comparingLong(tops::get))
            .orElseThrow();
    long most = tops.get(lowest);
    OptionalLong written = design.waterLevel();
    if (written.isPresent() && written.getAsLong() > most) {
      boolean coping = design.type().spec().requiredWall().coping().isPresent();
      throw new Refusal(
              "The water_level of "
                  + name(design)
                  + " is "
                  + written.getAsLong()
                  + ", and the wall can hold water up to Y "
                  + most
                  + " at the most, "
                  + (coping ? "the block under its coping" : "its highest block")
                  + " at station "
                  + (design.line().first() + lowest)
                  + ". Write "
                  + most
                  + " or less, or raise the wall.",
              StructureBlocks.around(design.line().stations()))
          .at(new StopSubject(design.name(), Wall.WATER_LEVEL.name()));
    }
    return written.orElse(most);
  }

  /// Every cell of a column of the layer is a block of the wall that water does not pass.
  private void requireSealed() {
    layer.forEach((column, station) -> {
      for (long y = bottom(column); y <= upTo(column); y++) {
        var at = new Position(column.x(), y, column.z());
        Optional<BlockState> held =
            Optional.ofNullable(lowered.cells().get(at))
                .filter(cell -> cell.part().isPresent())
                .map(LoweredCell::state);
        boolean sealed =
            held.filter(state -> WallSealBlocks.full(state) && !WallSealBlocks.falls(state))
                .isPresent();
        if (!sealed) {
          throw leaks(at, station, held);
        }
      }
    });
  }

  /// The stop for a cell of the layer that water passes, at the member of the type that names the
  /// part, where the block is one of the type's parts in the kit.
  private Refusal leaks(Position at, int station, Optional<BlockState> held) {
    String where =
        "The wall "
            + name(design)
            + " cannot hold water: "
            + StructureBlocks.told(at)
            + ", station "
            + station
            + ", has ";
    String rule =
        " Every block under its top up to Y " + level + " has to hold water back and not fall.";
    var box = new Box(at, at);
    if (held.isEmpty()) {
      return new Refusal(where + "no block." + rule, box).at(design.line().source());
    }
    String block = held.get().block();
    TypeSpec.Wall wall = design.type().spec().requiredWall();
    var parts = new ArrayList<Map.Entry<Name, StopSubject>>();
    parts.add(Map.entry(wall.part(), member("part")));
    for (int i = 0; i < wall.courses().size(); i++) {
      var course = new StopSubject(typeName(), new Name("courses"), i, new Name("part"));
      parts.add(Map.entry(wall.courses().get(i).part(), course));
    }
    wall.footing().ifPresent(role -> parts.add(Map.entry(role, member("footing"))));
    wall.coping().ifPresent(role -> parts.add(Map.entry(role, member("coping"))));
    Kit kit = design.request().kit();
    for (Map.Entry<Name, StopSubject> part : parts) {
      if (kit.hasRole(part.getKey()) && kit.role(part.getKey()).block().equals(block)) {
        String reason =
            where
                + block
                + ", part "
                + part.getKey().text()
                + " of kit "
                + kit.name().text()
                + ", which lets water by or falls. Use a full block.";
        return new Refusal(reason, box).at(part.getValue());
      }
    }
    return new Refusal(where + block + "." + rule, box).at(design.line().source());
  }

  /// What lies under each column of the layer is tight, down to the lowest block of the columns
  /// beside it.
  private void requireTightUnder() {
    layer.forEach((column, station) -> {
      long bottom = bottom(column);
      long low = bottom - 1;
      for (Position side : beside(column)) {
        low = Math.min(low, lowest.getOrDefault(side, bottom));
      }
      for (long y = low; y < bottom && y <= level; y++) {
        var at = new Position(column.x(), y, column.z());
        if (!tight(at)) {
          String reason =
              "The wall "
                  + name(design)
                  + " cannot hold water: it would pass under it at "
                  + StructureBlocks.told(at)
                  + ", station "
                  + station
                  + ", which holds "
                  + told(at)
                  + ". Move the wall to tight ground, or give its type a deeper bearing.";
          throw new Refusal(reason, new Box(at, at)).at(design.line().source());
        }
      }
    });
  }

  /// Past each end, water that comes in from the front cannot get behind the wall. An open cell
  /// there that an element following the wall wrote does not open the end: an earthwork that fits
  /// the wall is solved after it, knows its formation and answers for its own water.
  private void requireTied() {
    var open = new ArrayList<Position>();
    ends.forEach(end -> open.addAll(around(end, level)));
    if (open.isEmpty()) {
      return;
    }
    // Asked only where an end would be open, since a solve records what it asks about.
    followed.addAll(design.followed().apply(open));
    requireTied("start", ends.getFirst());
    requireTied("end", ends.getLast());
  }

  private void requireTied(String which, EndWater.End end) {
    List<Position> open = around(end, level);
    if (open.isEmpty()) {
      return;
    }
    Position first = open.getFirst();
    String reason =
        "The "
            + which
            + " of the wall "
            + name(design)
            + " is open: "
            + StructureBlocks.told(first)
            + " past it holds "
            + told(first)
            + (open.size() == 1
                ? ", the one open cell up to Y "
                : ", the first of " + open.size() + " open cells up to Y ")
            + level
            + ". Take the line on"
            + otherWay();
    throw new Refusal(reason, StructureBlocks.around(open)).at(design.line().source());
  }

  /// What a stop for an open end offers beside a longer line: a level that ties both ends, or a
  /// wall that holds nothing, where the rule for such a wall lets it stand.
  private String otherWay() {
    OptionalLong lower = lowerLevel();
    if (lower.isPresent()) {
      return ", or write water_level = " + lower.getAsLong() + ".";
    }
    return dryStands.getAsBoolean()
        ? ", or write holds = nothing."
        : " to ground that reaches Y " + level + ".";
  }

  /// The highest level under the wall's at which both ends are tied, empty where there is none down
  /// to the lowest block of the layer.
  private OptionalLong lowerLevel() {
    long bottom = layer.keySet().stream().mapToLong(lowest::get).min().orElse(level);
    for (long lower = level - 1; lower >= bottom; lower--) {
      long upTo = lower;
      if (ends.stream().allMatch(end -> around(end, upTo).isEmpty())) {
        return OptionalLong.of(lower);
      }
    }
    return OptionalLong.empty();
  }

  /// The cells past one end through which water gets behind the wall when it stands at `upTo`,
  /// judged down to the foot of the wall at that end.
  private List<Position> around(EndWater.End end, long upTo) {
    long bottom = end.inside().stream().mapToLong(lowest::get).min().orElse(upTo);
    return EndWater.around(end, bottom, upTo, this::sets, at -> followed.contains(at) || tight(at));
  }

  /// Whether the wall sets a block at a cell, and not only clears it.
  private boolean sets(Position at) {
    LoweredCell cell = lowered.cells().get(at);
    return cell != null && cell.part().isPresent();
  }

  private boolean tight(Position at) {
    return tight.at(this::finished, at);
  }

  /// Whether ground that falls rests on a block.
  static boolean bears(BlockState state) {
    return !SupportBlocks.AIR.contains(state.block())
        && !state.block().equals("minecraft:water")
        && !StructureWater.washesAway(state.block())
        && !VanillaTraits.foliage().contains(state.block());
  }

  /// The block at a cell once the wall is built.
  private Optional<BlockState> finished(Position at) {
    LoweredCell cell = lowered.cells().get(at);
    return cell == null ? StructureBlocks.block(design.world(), at) : Optional.of(cell.state());
  }

  private boolean loose(BlockState state) {
    NaturalGround.Kind kind = natural.apply(state);
    return WallSealBlocks.falls(state)
        && (kind == NaturalGround.Kind.SOIL || kind == NaturalGround.Kind.ROCK);
  }

  private String told(Position at) {
    return finished(at).map(BlockState::block).orElse("a block the snapshot lacks");
  }

  /// For each end of the wall, the columns that the lines of its offsets go on to past it. The line
  /// is drawn longer at both ends, so that one that ends where the wall does goes on as it ran.
  private List<EndWater.End> ends(Supports.Walked walk, long left) {
    StructureLine line = design.line();
    long base = line.corners().getFirst().y();
    var corners = new ArrayList<Position>();
    line.corners().forEach(at -> corners.add(new Position(at.x(), base, at.z())));
    int end = corners.size() - 1;
    long more = REACH + 1 - left;
    Position first = longer(corners.get(1), corners.get(0), more);
    Position last = longer(corners.get(end - 1), corners.get(end), more);
    corners.set(0, first);
    corners.set(end, last);
    var path = new Path(corners, line.radii(), Path.Laying.WALKED);
    var atStart = new Past();
    var atEnd = new Past();
    for (long across = left; across <= 0; across++) {
      List<Position> lane = path.cells(across).stream().map(cell -> column(cell.at())).toList();
      Position inside = column(walk.stretch(across, line.first()).getFirst());
      atStart.follow(across, left, inside, lane, lane.indexOf(inside), -1);
      inside = column(walk.stretch(across, line.last()).getLast());
      atEnd.follow(across, left, inside, lane, lane.lastIndexOf(inside), 1);
    }
    return List.of(atStart.end(), atEnd.end());
  }

  /// The columns past one end, gathered offset by offset.
  private static final class Past {
    private final Set<Position> inside = new LinkedHashSet<>();
    private final Map<Position, Integer> columns = new LinkedHashMap<>();
    private final Set<Position> front = new LinkedHashSet<>();
    private final Set<Position> back = new LinkedHashSet<>();

    /// Takes the columns of one offset, whose lane goes on past the wall from its column at `from`,
    /// in the steps of `way`.
    private void follow(
        long across, long left, Position last, List<Position> lane, int from, int way) {
      inside.add(last);
      for (int index = from + way; ; index += way) {
        if (from < 0 || index < 0 || index >= lane.size()) {
          throw new IllegalStateException("a longer line left out " + last);
        }
        Position column = lane.get(index);
        long past = Math.max(Math.abs(column.x() - last.x()), Math.abs(column.z() - last.z()));
        if (past > REACH) {
          return;
        }
        columns.merge(column, Math.toIntExact(past), Math::min);
        if (across == 0) {
          front.add(column);
        }
        if (across == left) {
          back.add(column);
        }
      }
    }

    private EndWater.End end() {
      return new EndWater.End(inside, columns, front, back);
    }
  }

  /// A point at least `cells` blocks past the end of a leg that runs from `from` to `end`, on the
  /// same straight line and on a whole block.
  private static Position longer(Position from, Position end, long cells) {
    long dx = end.x() - from.x();
    long dz = end.z() - from.z();
    long step =
        java.math.BigInteger.valueOf(dx).gcd(java.math.BigInteger.valueOf(dz)).longValueExact();
    long times = cells / Math.max(Math.abs(dx / step), Math.abs(dz / step)) + 1;
    return new Position(end.x() + times * (dx / step), end.y(), end.z() + times * (dz / step));
  }

  private static List<Position> beside(Position column) {
    return List.of(
        new Position(column.x() - 1, 0, column.z()),
        new Position(column.x() + 1, 0, column.z()),
        new Position(column.x(), 0, column.z() - 1),
        new Position(column.x(), 0, column.z() + 1));
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  private StopSubject member(String name) {
    return new StopSubject(typeName(), new Name(name));
  }

  private Name typeName() {
    return design.type().name();
  }

  private static String name(WallSite design) {
    return design.name().text();
  }
}
