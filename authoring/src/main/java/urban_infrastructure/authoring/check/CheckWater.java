package urban_infrastructure.authoring.check;

import static java.util.Objects.requireNonNull;
import static urban_infrastructure.authoring.check.CheckCells.air;
import static urban_infrastructure.authoring.check.CheckCells.holdsWater;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Where water forms once the plan is applied. The game makes a source of an empty cell, or of one
/// with a dry block that can be waterlogged, between two sources at its sides, over ground or
/// another source. So a cell that the plan writes can come to hold water that the plan did not put
/// there, and one such cell can make the next.
///
/// This is worked out from the finished cells and the blocks of the snapshot alone. A cell of the
/// plan counts as a source from the start only where it had one before and its block can keep it,
/// whatever the plan saves there, so two cells cannot vouch for each other.
final class CheckWater {
  private static final Pattern LEAVES = Pattern.compile("minecraft:.*_leaves");

  /// The plants and other blocks that water cannot form on.
  private static final Pattern NOT_SOLID =
      Pattern.compile(
          "minecraft:((?!bamboo_).*_sapling|.*(_tulip|_mushroom)|allium|(flowering_)?azalea"
              + "|azure_bluet|big_dripleaf(_stem)?|blue_orchid|cave_vines(_plant)?|cornflower"
              + "|dandelion|dead_bush|fern|glow_lichen"
              + "|grass|hanging_roots|large_fern|lilac|lily_of_the_valley|lily_pad|moss_carpet"
              + "|oxeye_daisy|peony|pink_petals|pitcher_plant|poppy|rose_bush|short_grass"
              + "|small_dripleaf|snow|spore_blossom|sugar_cane|sunflower|sweet_berry_bush"
              + "|tall_grass|torchflower|torch|vine|water)");

  /// The blocks that water runs into and washes away, beside air and flowing water.
  private static final Pattern WASHED =
      Pattern.compile(
          "minecraft:(.*_(button|carpet|sapling|tulip|head|skull)(?<!piston_head)"
              + "|potted_.*|flower_pot|.*torch|(soul_)?fire|lava|.*_vines(_plant)?|vine"
              + "|(brown|red)_mushroom|(warped|crimson)_(fungus|roots)|.*(melon|pumpkin)_stem"
              + "|allium|azalea|flowering_azalea|azure_bluet|beetroots|blue_orchid|carrots"
              + "|chorus_flower|chorus_plant|cobweb|cocoa|comparator|cornflower|dandelion"
              + "|dead_bush|end_rod|fern|large_fern|grass|short_grass|tall_grass|frogspawn|lever"
              + "|lilac|lily_of_the_valley|lily_pad|nether_sprouts|nether_wart|oxeye_daisy|peony"
              + "|pink_petals|pitcher_crop|pitcher_plant|poppy|potatoes|powder_snow|redstone_wire"
              + "|repeater|rose_bush|snow|spore_blossom|sunflower|sweet_berry_bush|torchflower"
              + "|torchflower_crop|tripwire|tripwire_hook|wheat|wither_rose)");

  private static final Map<String, String> OPPOSITE =
      Map.of("north", "south", "south", "north", "east", "west", "west", "east");

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final BlockState SOURCE = new BlockState("minecraft:water", Map.of());

  private CheckWater() {}

  /// @param cells the cells that the plan sets a block in that can be waterlogged, and those it
  ///   clears, that the game makes a source of. Those that had a source before and keep it are not
  ///   among them
  /// @param pouring those of them whose water could run out
  /// @param spills where each of `pouring` could run to
  record Formed(Set<Position> cells, List<Position> pouring, Map<Position, Position> spills) {}

  static Formed formed(CheckCells cells) {
    var after = new HashMap<Position, BlockState>();
    var open = new HashSet<Position>();
    cells
        .set()
        .forEach((at, cell) -> {
          BlockState state = cell.state();
          if (!canHold(state) || cells.request().left().contains(at)) {
            after.put(at, state);
          } else if (kept(cells, at)) {
            after.put(at, with(state, "true"));
          } else {
            after.put(at, with(state, "false"));
            open.add(at);
          }
        });
    for (Position at : cells.removed()) {
      if (cells.set().containsKey(at)) {
        continue;
      }
      if (cells.request().flooded().contains(at) && kept(cells, at)) {
        after.put(at, SOURCE);
      } else {
        after.put(at, AIR);
        open.add(at);
      }
    }

    var formed = new HashSet<Position>();
    var next = new ArrayDeque<Position>(open);
    while (!next.isEmpty()) {
      Position at = next.removeFirst();
      // Every open cell has a state in `after`.
      BlockState state = requireNonNull(after.get(at));
      if (formed.contains(at) || !forms(cells, after, at, state)) {
        continue;
      }
      formed.add(at);
      after.put(at, air(state) ? SOURCE : with(state, "true"));
      CheckCells.faces(at).stream()
          .filter(beside -> open.contains(beside) && !formed.contains(beside))
          .forEach(next::add);
    }
    List<Position> pouring =
        formed.stream()
            .filter(
                at -> !cells.request().left().contains(at) && into(cells, after, at).isPresent())
            .sorted(
                Comparator.comparingLong(Position::y)
                    .thenComparingLong(Position::x)
                    .thenComparingLong(Position::z))
            .toList();
    var spills = new HashMap<Position, Position>();
    pouring.forEach(at -> spills.put(at, into(cells, after, at).orElseThrow()));
    return new Formed(formed, pouring, spills);
  }

  /// The first cell beside or under a source that its water could run into.
  private static Optional<Position> into(
      CheckCells cells, Map<Position, BlockState> after, Position at) {
    BlockState source = requireNonNull(after.get(at));
    Optional<Position> beside =
        CheckCells.beside(at).stream()
            .filter(next ->
                !carried(cells, next)
                    && after(cells, after, next)
                        .filter(there -> washes(there) && passes(source, at, there, next))
                        .isPresent())
            .findFirst();
    Position under = CheckCells.up(at, -1);
    return beside.or(() ->
        Optional.of(under)
            .filter(_ -> !closesUnder(source) && !carried(cells, under))
            .filter(_ -> after(cells, after, under).filter(CheckWater::washes).isPresent()));
  }

  /// Whether a culvert is there to take water into a cell.
  static boolean carried(CheckCells cells, Position at) {
    return cells.members().culvert().filter(culvert -> culvert.wet().contains(at)).isPresent();
  }

  private static boolean washes(BlockState state) {
    if (state.block().equals("minecraft:water")) {
      return !source(state);
    }
    return air(state) || WASHED.matcher(state.block()).matches();
  }

  /// Whether a block that can be waterlogged closes all of its underside.
  private static boolean closesUnder(BlockState state) {
    String block = state.block();
    boolean low = state.property("half", "bottom").equals("bottom");
    if (block.endsWith("_slab")) {
      return !state.property("type", "bottom").equals("top");
    }
    if (block.endsWith("_stairs")) {
      return low;
    }
    if (block.endsWith("_trapdoor")) {
      return low && !state.property("open", "false").equals("true");
    }
    // The rest close it whichever way they stand, as leaves close every side.
    return block.endsWith("campfire") || block.endsWith("sculk_sensor") || wholeUnder(block);
  }

  private static boolean wholeUnder(String block) {
    return LEAVES.matcher(block).matches()
        || block.equals("minecraft:mangrove_roots")
        || block.equals("minecraft:sculk_shrieker");
  }

  /// Whether a cell held a source before the plan and holds one after it by the block that the plan
  /// writes. Of a cell that the structure recorded, only the name of an older block may be known,
  /// and water with no level there is not taken for a source.
  static boolean kept(CheckCells cells, Position at) {
    return cells
        .block(at)
        .filter(CheckWater::source)
        .filter(was ->
            !cells.request().own().contains(at)
                || !was.block().equals("minecraft:water")
                || !was.property("level", "").isEmpty())
        .isPresent();
  }

  /// Whether a block can be waterlogged, dry or not. A double slab fills its cell.
  static boolean canHold(BlockState state) {
    return !state.property("waterlogged", "").isEmpty()
        && !state.property("type", "").equals("double");
  }

  private static boolean source(BlockState state) {
    return state.block().equals("minecraft:water")
        ? state.property("level", "0").equals("0")
        : holdsWater(state);
  }

  private static boolean forms(
      CheckCells cells, Map<Position, BlockState> after, Position at, BlockState state) {
    long sources =
        CheckCells.beside(at).stream()
            .filter(next ->
                after(cells, after, next)
                    .filter(CheckWater::source)
                    .filter(beside -> passes(state, at, beside, next))
                    .isPresent())
            .count();
    return sources >= 2
        && after(cells, after, CheckCells.up(at, -1))
            .filter(below ->
                source(below) || !air(below) && !NOT_SOLID.matcher(below.block()).matches())
            .isPresent();
  }

  private static Optional<BlockState> after(
      CheckCells cells, Map<Position, BlockState> after, Position at) {
    BlockState planned = after.get(at);
    return planned == null ? cells.block(at) : Optional.of(planned);
  }

  /// Whether water gets from one block to the one beside it: their faces toward each other do not
  /// close the side between them. A side is four quarters, and a face that closes one closes it
  /// whole.
  private static boolean passes(BlockState into, Position at, BlockState from, Position beside) {
    String toward =
        beside.x() > at.x()
            ? "east"
            : beside.x() < at.x() ? "west" : beside.z() > at.z() ? "south" : "north";
    return !List.of("lower-first", "lower-second", "upper-first", "upper-second").stream()
        .allMatch(quarter ->
            closes(into, toward, quarter)
                || closes(from, requireNonNull(OPPOSITE.get(toward)), quarter));
  }

  /// Whether a block's face on a side closes a quarter of it: the lower or upper half, and in it
  /// the first or second part, from the lower x or z on. Of the blocks that can be waterlogged,
  /// only these close any: slabs, stairs, leaves, mangrove roots, the sculk sensors and shrieker,
  /// ladders and open trapdoors.
  private static boolean closes(BlockState state, String side, String quarter) {
    String block = state.block();
    boolean lower = quarter.startsWith("lower");
    if (block.endsWith("_slab")) {
      String type = state.property("type", "bottom");
      return type.equals("double") || type.equals(lower ? "bottom" : "top");
    }
    if (block.endsWith("_stairs")) {
      return stairCloses(state, side, quarter);
    }
    if (block.endsWith("sculk_sensor") || block.equals("minecraft:sculk_shrieker")) {
      return lower;
    }
    return wholeSide(state, side);
  }

  /// Whether a block's face on a side closes all of it, of those that close a side whole or not at
  /// all.
  private static boolean wholeSide(BlockState state, String side) {
    String block = state.block();
    if (LEAVES.matcher(block).matches() || block.equals("minecraft:mangrove_roots")) {
      return true;
    }
    boolean door =
        block.equals("minecraft:ladder")
            || block.endsWith("_trapdoor") && state.property("open", "false").equals("true");
    // Each stands against the side it faces away from.
    return door && side.equals(OPPOSITE.get(state.property("facing", "north")));
  }

  private static boolean stairCloses(BlockState state, String side, String quarter) {
    if (quarter.startsWith("lower") == state.property("half", "bottom").equals("bottom")) {
      return true;
    }

    // The step stands over the side the stair faces, half of it at an outer corner and a half more
    // at an inner one.
    boolean eastWest = side.equals("east") || side.equals("west");
    String part =
        quarter.endsWith("first") ? eastWest ? "north" : "west" : eastWest ? "south" : "east";
    String facing = state.property("facing", "north");
    String shape = state.property("shape", "straight");
    List<String> around = List.of("north", "east", "south", "west");
    int turn = shape.endsWith("_left") ? 3 : 1;
    String turned = around.get((around.indexOf(facing) + turn) % 4);
    boolean faced = side.equals(facing) || part.equals(facing);
    boolean corner = side.equals(turned) || part.equals(turned);
    if (shape.startsWith("inner")) {
      return faced || corner;
    }
    return faced && (corner || shape.equals("straight"));
  }

  private static BlockState with(BlockState state, String waterlogged) {
    var properties = new HashMap<>(state.properties());
    properties.put("waterlogged", waterlogged);
    return new BlockState(state.block(), properties);
  }
}
