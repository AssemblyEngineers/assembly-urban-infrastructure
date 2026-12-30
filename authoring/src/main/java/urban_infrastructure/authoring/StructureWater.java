package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;

/// The water of the cells of a structure or of fixtures, so that the plan leaves none to move.
///
/// A block that can be waterlogged is written waterlogged where the cell held a water source, so
/// that the surface of the water stays whole, and where the game would make a source there once the
/// plan is applied. A cell that the plan would empty is written as water where the game would make
/// a source there. The game does so between two sources at a cell's sides, over ground or another
/// source, and one such cell can make the next. Where the water was flowing and no source would
/// form, a block is written dry, since a waterlogged block there would be a source that pours where
/// no water was.
///
/// A source that the plan makes where there was none may have no way out, since it could pour out
/// of the pool it was taken from.
///
/// Falling and flowing water over a cell that water can go down through does not run to the sides.
/// Where the plan puts a block or a source in that cell, it starts to, and may wet ground that was
/// dry.
final class StructureWater {
  private static final String WATERLOGGED = "waterlogged";

  private static final String WATER_BLOCK = "minecraft:water";

  /// How many steps past the cell beside it water looks for a way down, as the game has it.
  private static final int DROP_SEARCH = 4;

  /// The steps to a way down where the search finds none.
  private static final int NO_DROP = Integer.MAX_VALUE;

  static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  /// The highest level number of flowing water. Water at this level spreads no farther.
  private static final int LAST_LEVEL = 7;

  /// What [#stepsFromFeed] gives for water that nothing reaches.
  private static final int DRY = LAST_LEVEL + 1;

  /// Any full block, for a cell that another element fills.
  private static final BlockState FULL = new BlockState("minecraft:stone", Map.of());

  /// The quarters of a side of a block, as bits: the two of the lower half, then the two of the
  /// upper, each pair from the lower x or z on.
  private static final int LOWER = 0b0011;

  private static final int UPPER = 0b1100;
  private static final int WHOLE = LOWER | UPPER;

  /// The plants that hold up water as ground does.
  private static final Set<String> SOLID_PLANTS =
      Set.of("minecraft:bamboo", "minecraft:bamboo_sapling", "minecraft:cactus");

  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  /// The blocks beside air and flowing water that water runs into and washes away, as the game has
  /// it.
  private static final Pattern WASHED =
      Pattern.compile(
          "minecraft:(lava|vine|.*(_button|_carpet|_sapling|_tulip)|(brown|red)_mushroom"
              + "|flower_pot|potted_.*|(soul_|redstone_)?(wall_)?torch|(soul_)?fire"
              + "|(creeper|dragon|piglin|player|zombie)(_wall)?_head|(wither_)?skeleton(_wall)?_skull"
              + "|(attached_)?(melon|pumpkin)_stem|(warped|crimson)_(fungus|roots)"
              + "|(twisting|weeping|cave)_vines(_plant)?|chorus_(flower|plant)|tripwire(_hook)?"
              + "|torchflower(_crop)?|pitcher_(crop|plant)|(large_)?fern|(tall_|short_)?grass"
              + "|(flowering_)?azalea|(powder_)?snow|allium|azure_bluet|beetroots|blue_orchid"
              + "|carrots|cobweb|cocoa|comparator|cornflower|dandelion|dead_bush|end_rod|frogspawn"
              + "|lever|lilac|lily_of_the_valley|lily_pad|nether_sprouts|nether_wart|oxeye_daisy"
              + "|peony|pink_petals|poppy|potatoes|redstone_wire|repeater|rose_bush|spore_blossom"
              + "|sunflower|sweet_berry_bush|wheat|wither_rose)");

  /// The sides of a cell that water comes in from, clockwise from the north.
  private enum Side {
    NORTH(0, -1),
    EAST(1, 0),
    SOUTH(0, 1),
    WEST(-1, 0);

    private final int x;
    private final int z;

    Side(int x, int z) {
      this.x = x;
      this.z = z;
    }

    Side turned(int quarters) {
      return values()[Math.floorMod(ordinal() + quarters, 4)];
    }

    Position of(Position at) {
      return new Position(at.x() + x, at.y(), at.z() + z);
    }
  }

  /// What the plan has to write for the water.
  ///
  /// @param wet the cells of parts to save waterlogged, each with the part that the layout gave it.
  ///   Such a cell wins over the sweep's, which has the same part but for the property
  /// @param flooded the cells that the plan would empty and has to write as water
  /// @param filledParts the cells of parts that the game would fill
  /// @param spills the new sources that could pour out, the lowest first
  /// @param turned the lowest water that the plan turns onto dry ground, if it turns any
  record Water(
      List<SolvedCell> wet,
      Set<Position> flooded,
      Set<Position> filledParts,
      List<Spill> spills,
      Optional<Turned> turned) {
    /// The first new source that could pour out, if any could.
    Optional<Spill> spill() {
      return spills.stream().findFirst();
    }
  }

  /// A cell that the plan makes a source of, and one beside or under it that the water could run
  /// into.
  ///
  /// @param part whether the source is in a block that the structure sets, and not in a cell it
  ///   clears
  record Spill(Position at, Position into, boolean part) {}

  /// Water that a plan turns aside.
  ///
  /// @param water the cell of the water, which the plan does not write
  /// @param under the cell under it, where the plan puts a block or a source
  /// @param into the first dry cell beside the water that it would then run into
  /// @param falling whether the water falls, and does not only flow
  record Turned(Position water, Position under, Position into, boolean falling) {
    /// What the plan would do, as the rest of a sentence that begins with what would do it.
    String told() {
      return "turn the water that "
          + (falling ? "falls" : "flows")
          + " at "
          + StructureBlocks.told(water)
          + " into "
          + StructureBlocks.told(into)
          + ", which is dry now, with the block it puts at "
          + StructureBlocks.told(under);
    }
  }

  private StructureWater() {}

  /// The water of a plan.
  ///
  /// @param before the blocks of the world as it was before the element
  /// @param lowered what the layout's forms lower to
  /// @param changes what the plan changes beside those cells, with every block of a part dry
  /// @param standing the cells of parts that keep the water they stand with, and whether each is
  ///   waterlogged. No such cell is a new source
  /// @param waterway the cells that water is meant to run into once the plan is built, so a new
  ///   source may pour into them
  static Water of(
      Function<Position, Optional<BlockState>> before,
      StructureRecord record,
      Lowered lowered,
      List<SolvedCell> changes,
      Map<Position, Boolean> standing,
      Predicate<Position> waterway) {
    return of(before, record, lowered, changes, standing, waterway, waterway, _ -> false);
  }

  /// The water of a plan beside an element that is applied with it.
  ///
  /// @param carries the cells that water which falls or flows is meant to get to once the plan is
  ///   built, so a block of the plan may turn it into them
  /// @param filledToo the cells that the other element fills. The water is judged as it will be
  ///   with them full, though `before` may not hold them yet
  static Water of(
      Function<Position, Optional<BlockState>> before,
      StructureRecord record,
      Lowered lowered,
      List<SolvedCell> changes,
      Map<Position, Boolean> standing,
      Predicate<Position> waterway,
      Predicate<Position> carries,
      Predicate<Position> filledToo) {
    // What each cell of the plan holds after it, but for the water still to be found.
    var planned = new HashMap<Position, BlockState>();
    var open = new TreeSet<Position>(ORDER);
    for (SolvedCell cell : changes) {
      if (cell.part() == null) {
        planned.put(cell.at(), AIR);
        open.add(cell.at());
      } else {
        planned.put(cell.at(), cell.part().content());
      }
    }
    var parts = new HashMap<Position, Part>();
    var wet = new TreeSet<Position>(ORDER);
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().isEmpty()) {
            return;
          }
          parts.put(at, cell.part().orElseThrow());
          planned.put(at, cell.state());
          open.remove(at);
          if (takesWater(cell.state())) {
            Boolean stands = standing.get(at);
            if (stands == null ? heldSource(before, record, at) : stands) {
              wet.add(at);
              planned.put(at, filled(cell.state()));
            } else if (stands == null) {
              open.add(at);
            }
          }
        });

    Function<Position, Optional<BlockState>> after =
        at ->
            Optional.ofNullable(planned.get(at))
                .or(() -> filledToo.test(at) ? Optional.of(FULL) : before.apply(at));
    Set<Position> filled = fill(planned, open, after);

    var flooded = new HashSet<Position>();
    var filledParts = new HashSet<Position>();
    for (Position at : filled) {
      if (!parts.containsKey(at)) {
        flooded.add(at);
        continue;
      }
      wet.add(at);
      filledParts.add(at);
    }
    List<SolvedCell> cells =
        wet.stream()
            .map(at -> new SolvedCell(at, null, waterlogged(requireNonNull(parts.get(at)))))
            .toList();
    Function<Position, Optional<BlockState>> unmeant =
        at -> waterway.test(at) ? Optional.empty() : after.apply(at);
    // The fill takes no cell that held a source before the structure, so each of these is a new
    // one.
    List<Spill> spills =
        filled.stream()
            .sorted(ORDER)
            .flatMap(at ->
                wayOut(at, requireNonNull(planned.get(at)), unmeant)
                    .map(into -> new Spill(at, into, parts.containsKey(at)))
                    .stream())
            .toList();
    Function<Position, Optional<BlockState>> built =
        at -> {
          if (!filled.contains(at)) {
            return after.apply(at);
          }
          return Optional.of(
              parts.containsKey(at) ? filled(requireNonNull(planned.get(at))) : WATER);
        };
    Optional<Turned> turned =
        turned(before, built, planned.keySet().stream().sorted(ORDER).toList(), carries);
    return new Water(cells, flooded, filledParts, spills, turned);
  }

  /// The first water that a plan turns onto dry ground. The plan does not write the cells that the
  /// water then gets to, so the next solve would refuse the ground, and the water would stay when
  /// the plan is taken out. Water that only reaches cells which hold water already changes nothing,
  /// and neither does water that runs dry once the plan is built or gets no farther than its cell.
  ///
  /// @param before the blocks of the world as it was before the element
  /// @param after the blocks once the plan is built, empty where the site does not hold the cell
  /// @param written the cells that the plan puts a block in, in the order to tell them
  /// @param waterway the cells that water is meant to run into once the plan is built
  static Optional<Turned> turned(
      Function<Position, Optional<BlockState>> before,
      Function<Position, Optional<BlockState>> after,
      Iterable<Position> written,
      Predicate<Position> waterway) {
    var fed = new HashMap<Position, Boolean>();
    for (Position under : written) {
      var at = new Position(under.x(), under.y() + 1, under.z());
      // The cell under is asked first, so that nothing is read over a block that stood before.
      if (!goesDown(before, under) || goesDown(after, under)) {
        continue;
      }
      Optional<BlockState> water = after.apply(at).filter(StructureWater::flowing);
      // The level that counts is the one after the plan, which can be another than now.
      if (water.isEmpty() || stepsFromFeed(after, at, fed) >= LAST_LEVEL) {
        continue;
      }
      for (Position into : ways(after, at)) {
        if (!waterway.test(into) && before.apply(into).filter(StructureWater::dry).isPresent()) {
          return Optional.of(new Turned(at, under, into, level(water.get()) >= 8));
        }
      }
    }
    return Optional.empty();
  }

  /// Whether a block is water that is no source.
  private static boolean flowing(BlockState state) {
    return state.block().equals(WATER_BLOCK) && level(state) != 0;
  }

  private static int level(BlockState water) {
    return Integer.parseInt(water.property("level", "0"));
  }

  private static boolean dry(BlockState state) {
    return !state.block().equals(WATER_BLOCK) && !SupportBlocks.holdsWater(state);
  }

  /// Whether water above a cell goes down into it, or ends on the water that it holds. In both
  /// cases it does not run to the sides.
  private static boolean goesDown(Function<Position, Optional<BlockState>> world, Position at) {
    return world
        .apply(at)
        .filter(state ->
            washes(state)
                || state.block().equals(WATER_BLOCK)
                || SupportBlocks.holdsWater(state) && !closedAbove(state))
        .isPresent();
  }

  /// Whether a block that holds water stops water from above.
  private static boolean closedAbove(BlockState state) {
    String block = state.block();
    if (block.endsWith("_slab")) {
      return !state.property("type", "bottom").equals("bottom");
    }
    if (block.endsWith("_stairs")) {
      return state.property("half", "bottom").equals("top");
    }
    if (block.endsWith("_trapdoor")) {
      return state.property("half", "bottom").equals("top")
          && state.property("open", "false").equals("false");
    }
    return VanillaTraits.leaves().contains(block) || block.equals("minecraft:mangrove_roots");
  }

  /// How far water runs to reach a cell once the plan is built: 0 where it falls into the cell,
  /// otherwise the level that the cell then has, and [#DRY] where nothing reaches it. The walk goes
  /// through the water that touches the cell at its height, nearest first, to a source, to a fall
  /// or to a cell that the site does not hold. It goes through water that falls on downward too,
  /// since a cell takes its level from any water beside it.
  ///
  /// @param fed what is known so far of the cells that water falls from, each walked once
  private static int stepsFromFeed(
      Function<Position, Optional<BlockState>> after, Position at, Map<Position, Boolean> fed) {
    var seen = new HashSet<Position>(List.of(at));
    List<Position> reached = List.of(at);
    for (int steps = 0; !reached.isEmpty(); steps++) {
      for (Position cell : reached) {
        if (fallsInto(after, cell, fed)) {
          return steps;
        }
      }
      if (steps == LAST_LEVEL) {
        break;
      }

      var next = new ArrayList<Position>();
      for (Position cell : reached) {
        for (Side side : Side.values()) {
          Position beside = side.of(cell);
          if (seen.contains(beside)) {
            continue;
          }
          Optional<BlockState> held = after.apply(beside);
          if (held.isEmpty() || gives(held.get(), side.turned(2))) {
            return steps + 1;
          }
          // Any other block may give water on another of its sides, so it can be asked again.
          if (held.get().block().equals(WATER_BLOCK)) {
            seen.add(beside);
            next.add(beside);
          }
        }
      }
      reached = next;
    }
    return DRY;
  }

  /// Whether a block is a source that no face of its own holds back on one side.
  private static boolean gives(BlockState state, Side side) {
    return source(state) && covered(state, side) != WHOLE;
  }

  /// Whether water still falls into a cell once the plan is built: from a source that is open
  /// below, from water which is itself still fed, or from a cell that the site does not hold.
  private static boolean fallsInto(
      Function<Position, Optional<BlockState>> after, Position at, Map<Position, Boolean> fed) {
    var up = new Position(at.x(), at.y() + 1, at.z());
    Optional<BlockState> above = after.apply(up);
    if (above.isEmpty()) {
      return true;
    }
    if (source(above.get())) {
      return !closedBelow(above.get());
    }
    if (!above.get().block().equals(WATER_BLOCK)) {
      return false;
    }
    Boolean known = fed.get(up);
    if (known == null) {
      known = stepsFromFeed(after, up, fed) != DRY;
      fed.put(up, known);
    }
    return known;
  }

  /// The cells beside water over a block that the water runs to, as the game has it: those with the
  /// shortest way to a cell that it can go down through, and every open one where no such way is
  /// near enough.
  private static List<Position> ways(Function<Position, Optional<BlockState>> after, Position at) {
    var ways = new ArrayList<Position>();
    int best = NO_DROP;
    for (Side side : Side.values()) {
      Position beside = side.of(at);
      if (!open(after, beside)) {
        continue;
      }
      int far = drops(after, beside) ? 0 : toDrop(after, beside, side, 1);
      if (far < best) {
        best = far;
        ways.clear();
      }
      if (far == best) {
        ways.add(beside);
      }
    }
    return ways;
  }

  /// The steps from the cell beside the water to the nearest way down, not going straight back.
  private static int toDrop(
      Function<Position, Optional<BlockState>> after, Position at, Side from, int steps) {
    int best = NO_DROP;
    for (Side side : Side.values()) {
      Position next = side.of(at);
      if (side == from.turned(2) || !open(after, next)) {
        continue;
      }
      if (drops(after, next)) {
        return steps;
      }
      if (steps < DROP_SEARCH) {
        best = Math.min(best, toDrop(after, next, side, steps + 1));
      }
    }
    return best;
  }

  private static boolean open(Function<Position, Optional<BlockState>> world, Position at) {
    return world.apply(at).filter(StructureWater::washes).isPresent();
  }

  private static boolean drops(Function<Position, Optional<BlockState>> world, Position at) {
    return goesDown(world, new Position(at.x(), at.y() - 1, at.z()));
  }

  /// Refuses a plan that would turn water onto dry ground.
  ///
  /// @throws earthworks.authoring.Refusal always, at the water
  static void refuseTurned(StructureContext context, Turned turned) {
    String reason =
        context.subject()
            + " would "
            + turned.told()
            + ". Move the "
            + context.design().word()
            + " or give the water a way.";
    throw new Refusal(reason, new Box(turned.water(), turned.water()))
        .at(context.design().source());
  }

  /// Refuses a plan that would make a water source with a way out.
  ///
  /// @throws earthworks.authoring.Refusal always, at the source
  static void refuseSpill(StructureContext context, Spill spill) {
    String reason =
        context.subject()
            + " would make a water source at "
            + StructureBlocks.told(spill.at())
            + (spill.part() ? "" : ", where it clears a block,")
            + " that could pour out into "
            + StructureBlocks.told(spill.into())
            + ". "
            + context.design().spillAdvice(spill.part());
    throw new Refusal(reason, new Box(spill.at(), spill.at())).at(context.design().source());
  }

  /// The first cell that a source could pour into: one beside it or under it that holds air,
  /// flowing water or something that water washes away, with no face between them to hold the water
  /// back.
  static Optional<Position> wayOut(
      Position at, BlockState source, Function<Position, Optional<BlockState>> after) {
    for (Side side : Side.values()) {
      Position beside = side.of(at);
      if (after.apply(beside).filter(StructureWater::washes).isPresent()
          && covered(source, side) != WHOLE) {
        return Optional.of(beside);
      }
    }
    var below = new Position(at.x(), at.y() - 1, at.z());
    return after
        .apply(below)
        .filter(there -> washes(there) && !closedBelow(source))
        .map(_ -> below);
  }

  /// Whether water that gets to a block washes it away, as with grass and flowers.
  static boolean washesAway(String block) {
    return WASHED.matcher(block).matches();
  }

  /// Whether water gets into the cell of a block: it is air, water that flows, or washed away. None
  /// of these holds water back with a face of its own.
  private static boolean washes(BlockState state) {
    if (state.block().equals("minecraft:water")) {
      return !source(state);
    }
    return air(state) || WASHED.matcher(state.block()).matches();
  }

  /// Whether a block that can be waterlogged closes its whole underside.
  private static boolean closedBelow(BlockState state) {
    String block = state.block();
    if (block.endsWith("_slab")) {
      return !state.property("type", "bottom").equals("top");
    }
    if (block.endsWith("_stairs")) {
      return state.property("half", "bottom").equals("bottom");
    }
    if (block.endsWith("_trapdoor")) {
      return state.property("half", "bottom").equals("bottom")
          && state.property("open", "false").equals("false");
    }
    return VanillaTraits.leaves().contains(block)
        || block.equals("minecraft:mangrove_roots")
        || block.endsWith("sculk_sensor")
        || block.equals("minecraft:sculk_shrieker")
        || block.endsWith("campfire");
  }

  /// Fills each open cell that the game would make a source of, until no more would be, and gives
  /// those cells. A cell that fills can only help others to, so the order changes nothing.
  static Set<Position> fill(
      Map<Position, BlockState> planned,
      Set<Position> open,
      Function<Position, Optional<BlockState>> after) {
    var filled = new HashSet<Position>();
    var next = new TreeSet<Position>(ORDER);
    next.addAll(open);
    while (!next.isEmpty()) {
      Position at = next.removeFirst();
      // Every open cell has a state in the plan.
      BlockState dry = requireNonNull(planned.get(at));
      if (filled.contains(at) || !fills(at, dry, after)) {
        continue;
      }
      filled.add(at);
      planned.put(at, air(dry) ? WATER : filled(dry));
      for (Side side : Side.values()) {
        Position beside = side.of(at);
        if (open.contains(beside)) {
          next.add(beside);
        }
      }
      var above = new Position(at.x(), at.y() + 1, at.z());
      if (open.contains(above)) {
        next.add(above);
      }
    }
    return filled;
  }

  /// Whether the game makes a source of a cell that is empty or holds a dry block: at least two of
  /// its four sides have a source that the faces between let in, and the block below is solid or a
  /// source.
  private static boolean fills(
      Position at, BlockState dry, Function<Position, Optional<BlockState>> after) {
    int sources = 0;
    for (Side side : Side.values()) {
      Optional<BlockState> beside = after.apply(side.of(at));
      if (beside.filter(StructureWater::source).isPresent()
          && (covered(dry, side) | covered(beside.orElseThrow(), side.turned(2))) != WHOLE) {
        sources++;
      }
    }
    return sources >= 2
        && after
            .apply(new Position(at.x(), at.y() - 1, at.z()))
            .filter(below -> source(below) || solid(below))
            .isPresent();
  }

  /// Whether the cell held a water source before the structure: water at level 0, a water plant or
  /// a waterlogged block. One that somebody built is refused by the check.
  ///
  /// Where the structure stands, the record says what was there, and a cell that it knows only the
  /// name of counts as none.
  private static boolean heldSource(
      Function<Position, Optional<BlockState>> before, StructureRecord record, Position at) {
    Optional<BlockState> held = record.owns(at) ? record.original(at) : before.apply(at);
    return held.filter(StructureWater::source).isPresent();
  }

  /// Whether a block is a source of water: water at level 0, a plant or a column that is always
  /// water, or a waterlogged block.
  static boolean source(BlockState state) {
    if (state.block().equals("minecraft:water")) {
      return state.property("level", "0").equals("0");
    }
    return SupportBlocks.holdsWater(state);
  }

  /// Whether water in a cell runs on to the cells beside it: a source does, and so does flowing
  /// water that stands on something solid or on a source. Other water falls, and water at level 7
  /// ends where it is.
  static boolean runsOn(SnapshotWorld world, Position at) {
    Optional<BlockState> held = StructureBlocks.block(world, at);
    if (held.filter(StructureWater::source).isPresent()) {
      return true;
    }
    return held.filter(water -> water.block().equals("minecraft:water"))
            .filter(water -> !water.property("level", "0").equals("7"))
            .isPresent()
        && StructureBlocks.block(world, new Position(at.x(), at.y() - 1, at.z()))
            .filter(below -> source(below) || solid(below))
            .isPresent();
  }

  /// Whether a block holds up the water that would form on it.
  private static boolean solid(BlockState state) {
    String block = state.block();
    return !air(state)
        && !block.equals("minecraft:water")
        && !block.equals("minecraft:vine")
        && (!VanillaTraits.foliage().contains(block) || SOLID_PLANTS.contains(block));
  }

  static boolean air(BlockState state) {
    return SupportBlocks.AIR.contains(state.block());
  }

  /// The quarters of one side that a block closes. Water passes between two blocks unless they
  /// close all four between them. Of the blocks that can be waterlogged, only these close any:
  /// slabs, stairs, leaves, mangrove roots, the sculk sensors and shrieker, ladders and open
  /// trapdoors.
  private static int covered(BlockState state, Side side) {
    String block = state.block();
    if (VanillaTraits.leaves().contains(block) || block.equals("minecraft:mangrove_roots")) {
      return WHOLE;
    }
    if (block.endsWith("sculk_sensor") || block.equals("minecraft:sculk_shrieker")) {
      return LOWER;
    }
    if (block.equals("minecraft:ladder")
        || block.endsWith("_trapdoor") && state.property("open", "false").equals("true")) {
      // Each stands against the side it faces away from.
      return side == facing(state).turned(2) ? WHOLE : 0;
    }
    if (block.endsWith("_slab")) {
      return switch (state.property("type", "bottom")) {
        case "bottom" -> LOWER;
        case "top" -> UPPER;
        default -> WHOLE;
      };
    }
    return block.endsWith("_stairs") ? stairs(state, side) : 0;
  }

  /// A stair is a slab, and on its other half a step over the side it faces: half of that step
  /// where it turns out at a corner, and a half more where it turns in.
  private static int stairs(BlockState state, Side side) {
    boolean bottom = state.property("half", "bottom").equals("bottom");
    Side facing = facing(state);
    String shape = state.property("shape", "straight");
    Side turn = facing.turned(shape.endsWith("_left") ? -1 : 1);
    int step = 0;
    for (int half = 0; half < 2; half++) {
      // The two quarter columns of the step that are against this side, from the lower x or z on.
      Side lower = side.x == 0 ? Side.WEST : Side.NORTH;
      Side along = half == 0 ? lower : lower.turned(2);
      boolean faced = side == facing || along == facing;
      boolean turned = side == turn || along == turn;
      boolean filled =
          switch (shape) {
            case "straight" -> faced;
            case "inner_left", "inner_right" -> faced || turned;
            default -> faced && turned;
          };
      if (filled) {
        step |= 1 << half;
      }
    }
    return bottom ? LOWER | step << 2 : UPPER | step;
  }

  private static Side facing(BlockState state) {
    return Side.valueOf(state.property("facing", "north").toUpperCase(Locale.ROOT));
  }

  /// Whether a block can be waterlogged and is not. A double slab fills its cell.
  private static boolean takesWater(BlockState state) {
    return state.property(WATERLOGGED, "").equals("false")
        && !state.property("type", "").equals("double");
  }

  private static BlockState filled(BlockState state) {
    var properties = new LinkedHashMap<>(state.properties());
    properties.put(WATERLOGGED, "true");
    return new BlockState(state.block(), properties);
  }

  /// The part with its block waterlogged, and everything else that the kit says of it.
  static Part waterlogged(Part part) {
    return new Part(
        part.role(), part.tag(), filled(part.content()), part.firmness(), part.payload());
  }

  /// The cells of a layout with these in place of any at the same positions.
  static List<SolvedCell> with(List<SolvedCell> cells, List<SolvedCell> wet) {
    var merged = new LinkedHashMap<Position, SolvedCell>();
    cells.forEach(cell -> merged.put(cell.at(), cell));
    wet.forEach(cell -> merged.put(cell.at(), cell));
    return List.copyOf(merged.values());
  }
}
