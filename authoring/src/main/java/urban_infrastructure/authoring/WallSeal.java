package urban_infrastructure.authoring;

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

/// What a wall that holds water is held to beyond any other wall. Its sealed layer is every cell of
/// the columns under its top, from the lowest up to the level it holds. Each of those is a full
/// block that does not fall, what lies under the layer is tight, and past both ends the layer meets
/// natural ground or blocks that stand there, up to that level.
final class WallSeal {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  private final WallDesign design;
  private final Lowered lowered;
  private final long level;

  /// The lowest block of the wall in each of its columns, by the column at height 0.
  private final Map<Position, Long> lowest = new HashMap<>();

  /// The columns under the top with the first station that each is of, in station order.
  private final Map<Position, Integer> layer = new LinkedHashMap<>();

  private final List<CheckMembers.Tie> ties;
  private final NaturalGround natural;

  private WallSeal(WallDesign design, TypeLayout layout, Lowered lowered) {
    this.design = design;
    this.lowered = lowered;
    this.level = level(design, layout.wallTops());
    this.natural = NaturalGround.read(design.problem());
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(WallWater::body).isPresent()) {
            lowest.merge(column(at), at.y(), Math::min);
          }
        });
    StructureLine line = design.line();
    Supports.Walked walk = Supports.walked(line, design.problem()::lower, design.request().roles());
    long left = 1 - design.type().spec().wall().thick();
    for (int station = line.first(); station <= line.last(); station++) {
      for (long across = left; across <= 0; across++) {
        for (Position at : walk.stretch(across, station)) {
          layer.putIfAbsent(column(at), station);
        }
      }
    }
    this.ties = ties(walk, left);
  }

  /// The seal of the laid wall.
  ///
  /// @throws Refusal where the wall cannot hold water to its level
  static WallSeal of(WallDesign design, TypeLayout layout, Lowered lowered) {
    var seal = new WallSeal(design, layout, lowered);
    seal.requireSealed();
    seal.requireTightUnder();
    seal.requireTied(true);
    seal.requireTied(false);
    return seal;
  }

  /// The height of the highest block of water that the wall holds.
  long level() {
    return level;
  }

  /// The runs of the sealed layer: each column under the top from its lowest block to the level.
  Map<Position, Long> runs() {
    var runs = new LinkedHashMap<Position, Long>();
    for (Position column : layer.keySet()) {
      if (lowest.get(column) <= level) {
        runs.put(column, lowest.get(column));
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
            ties,
            state -> WallSealBlocks.full(state) && !WallSealBlocks.falls(state),
            WallSealBlocks::falls);
    return new CheckMembers(
        laid.guides(),
        laid.braces(),
        laid.supports(),
        laid.asked(),
        laid.wall().map(wall -> wall.sealed(seal)));
  }

  private static long level(WallDesign design, List<Long> tops) {
    int lowest =
        IntStream.range(0, tops.size())
            .boxed()
            .min(Comparator.comparingLong(tops::get))
            .orElseThrow();
    long most = tops.get(lowest);
    OptionalLong written = design.waterLevel();
    if (written.isPresent() && written.getAsLong() > most) {
      boolean coping = design.type().spec().wall().coping().isPresent();
      throw design.refuse(
          Wall.WATER_LEVEL,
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
              + " or less, or raise the wall.");
    }
    return written.orElse(most);
  }

  /// Every cell of a column of the layer is a block of the wall that water does not pass.
  private void requireSealed() {
    layer.forEach((column, station) -> {
      for (long y = lowest.get(column); y <= level; y++) {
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
            + " cannot hold water: at "
            + StructureBlocks.told(at)
            + ", station "
            + station
            + ", ";
    String rule =
        " Every block of the columns under its top, up to Y "
            + level
            + ", has to be a full block that neither falls nor is waterlogged.";
    var box = new Box(at, at);
    if (held.isEmpty()) {
      return new Refusal(where + "it has no block." + rule, box).at(design.line().source());
    }
    String block = held.get().block();
    TypeSpec.Wall wall = design.type().spec().wall();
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
                + "it has "
                + block
                + ", the part "
                + part.getKey().text()
                + " of the kit "
                + kit.name().text()
                + ", which water passes or which can fall."
                + rule
                + " Use a kit that draws that part with such a block.";
        return new Refusal(reason, box).at(part.getValue());
      }
    }
    String reason = where + "it has " + block + ", which water passes or which can fall." + rule;
    return new Refusal(reason, box).at(design.line().source());
  }

  /// What lies under each column of the layer is tight, down to the lowest block of the columns
  /// beside it.
  private void requireTightUnder() {
    layer.forEach((column, station) -> {
      long bottom = lowest.get(column);
      long low = bottom - 1;
      for (Position side : beside(column)) {
        if (layer.containsKey(side)) {
          low = Math.min(low, lowest.get(side));
        }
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
                  + ". What is under the wall has to be a full block that stays where it is."
                  + " Move the wall to ground that is tight, or give its type a deeper bearing.";
          throw new Refusal(reason, new Box(at, at)).at(design.line().source());
        }
      }
    });
  }

  /// Past one end, every cell beside the layer up to the level is tight.
  private void requireTied(boolean start) {
    var open = new TreeSet<Position>(ORDER);
    for (CheckMembers.Tie tie : ties) {
      if (tie.start() != start) {
        continue;
      }
      for (long y = lowest.get(tie.inside()); y <= level; y++) {
        var at = new Position(tie.beyond().x(), y, tie.beyond().z());
        if (!tight(at)) {
          open.add(at);
        }
      }
    }
    if (open.isEmpty()) {
      return;
    }
    String end = start ? "start" : "end";
    Position first = open.first();
    String reason =
        "The "
            + end
            + " of the wall "
            + name(design)
            + " is open: "
            + StructureBlocks.told(first)
            + " past it holds "
            + told(first)
            + (open.size() == 1
                ? ", the one open cell there up to Y "
                : ", the first of " + open.size() + " open cells there up to Y ")
            + level
            + ". Water would get around the wall. Take the line on to ground that reaches Y "
            + level
            + ", or against blocks that stand there and hold water, such as a wall that is built.";
    throw new Refusal(reason, StructureBlocks.around(List.copyOf(open))).at(design.line().source());
  }

  /// Whether water gets no further at a cell once the wall is built: it holds a block that seals,
  /// or natural ground that falls and rests on something.
  private boolean tight(Position at) {
    Optional<BlockState> held = finished(at);
    if (held.isEmpty()) {
      return false;
    }
    if (WallSealBlocks.seals(held.get())) {
      return true;
    }
    Position under = at;
    while (finished(under).filter(this::loose).isPresent()) {
      under = new Position(under.x(), under.y() - 1, under.z());
    }
    return !under.equals(at)
        && finished(under)
            .filter(below ->
                !SupportBlocks.AIR.contains(below.block())
                    && !below.block().equals("minecraft:water")
                    && !StructureWater.washesAway(below.block())
                    && !VanillaTraits.foliage().contains(below.block()))
            .isPresent();
  }

  /// The block at a cell once the wall is built.
  private Optional<BlockState> finished(Position at) {
    LoweredCell cell = lowered.cells().get(at);
    return cell == null ? StructureBlocks.block(design.world(), at) : Optional.of(cell.state());
  }

  private boolean loose(BlockState state) {
    NaturalGround.Kind kind = natural.kindOf(state);
    return WallSealBlocks.falls(state)
        && (kind == NaturalGround.Kind.SOIL || kind == NaturalGround.Kind.ROCK);
  }

  private String told(Position at) {
    return finished(at).map(BlockState::block).orElse("a block the snapshot lacks");
  }

  /// For each offset of the layer and each end of the wall, the column that the line of that offset
  /// goes on to past the end. The line is drawn a step longer at both ends, so that one that ends
  /// where the wall does goes on as it ran.
  private List<CheckMembers.Tie> ties(Supports.Walked walk, long left) {
    StructureLine line = design.line();
    long base = line.corners().getFirst().y();
    var corners = new ArrayList<Position>();
    line.corners().forEach(at -> corners.add(new Position(at.x(), base, at.z())));
    int end = corners.size() - 1;
    Position first = longer(corners.get(1), corners.get(0));
    Position last = longer(corners.get(end - 1), corners.get(end));
    corners.set(0, first);
    corners.set(end, last);
    var path = new Path(corners, line.radii(), Path.Laying.WALKED);
    var ties = new LinkedHashSet<CheckMembers.Tie>();
    for (long across = left; across <= 0; across++) {
      List<Position> lane = path.cells(across).stream().map(cell -> column(cell.at())).toList();
      Position inside = column(walk.stretch(across, line.first()).getFirst());
      tie(ties, true, inside, lane, lane.indexOf(inside) - 1);
      inside = column(walk.stretch(across, line.last()).getLast());
      tie(ties, false, inside, lane, lane.lastIndexOf(inside) + 1);
    }
    return List.copyOf(ties);
  }

  private void tie(
      Set<CheckMembers.Tie> ties, boolean start, Position inside, List<Position> lane, int beyond) {
    if (beyond < 0 || beyond >= lane.size()) {
      throw new IllegalStateException("a longer line left out " + inside);
    }
    if (!layer.containsKey(lane.get(beyond))) {
      ties.add(new CheckMembers.Tie(start, inside, lane.get(beyond)));
    }
  }

  /// A point past the end of a leg that runs from `from` to `end`, on the same straight line and on
  /// a whole block.
  private static Position longer(Position from, Position end) {
    long dx = end.x() - from.x();
    long dz = end.z() - from.z();
    long step =
        java.math.BigInteger.valueOf(dx).gcd(java.math.BigInteger.valueOf(dz)).longValueExact();
    return new Position(end.x() + dx / step, end.y(), end.z() + dz / step);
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

  private static String name(WallDesign design) {
    return design.problem().element().name().text();
  }
}
