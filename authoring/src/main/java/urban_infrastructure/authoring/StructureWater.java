package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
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
final class StructureWater {
  private static final String WATERLOGGED = "waterlogged";

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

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
  record Water(
      List<SolvedCell> wet, Set<Position> flooded, Set<Position> filledParts, List<Spill> spills) {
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
    return of(before, record, lowered, changes, standing, waterway, _ -> false);
  }

  /// The water of a plan beside an element that is applied with it.
  ///
  /// @param filledToo the cells that the other element fills. The water is judged as it will be
  ///   with them full, though `before` may not hold them yet
  static Water of(
      Function<Position, Optional<BlockState>> before,
      StructureRecord record,
      Lowered lowered,
      List<SolvedCell> changes,
      Map<Position, Boolean> standing,
      Predicate<Position> waterway,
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
    return new Water(cells, flooded, filledParts, spills);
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
