package urban_infrastructure.authoring.check;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// A request as the rows read it: which cells are set and which cleared, what the role and tag of a
/// part say it is, and the blocks of the snapshot.
final class CheckCells {
  /// The ranks that a layout writes in the tag of a body part: an abutment's, and the highest and
  /// lowest of a support's, its cap and footing included. An entry of the type's supports has a
  /// rank one below the entry before it.
  static final int ABUTMENT = 500;

  private static final int FIRST_SUPPORT = 600;

  private static final int DECK = 900;

  /// The rank of a wall's own body, which a deck's parts have too, in another class.
  private static final int WALL = 900;

  /// The rank of a tunnel's portal, below its lining and ribs.
  private static final int PORTAL = 200;

  /// The rank of a tunnel's ribs. Its lining is above a portal and no higher than this.
  private static final int RIB = 290;

  /// The same for a brace: the rank of the first record of braces, the rank below which no brace
  /// is, and that of the first record's joint. A later record ranks one lower, its joint too.
  private static final int FIRST_BRACE = 400;

  private static final int BELOW_BRACES = 300;

  private static final int JOINT = 999;

  /// A rank as a tag writes it, followed by `c` for a cap. The tag of an odd station ends in one
  /// more character.
  private static final Pattern TAG = Pattern.compile("t(\\d{1,9})(c?)x?");

  /// The vanilla blocks that grow on the ground, which Earthworks takes for natural beside the
  /// ground itself.
  private static final Pattern PLANT =
      Pattern.compile(
          "minecraft:(.*(_leaves|_log|_sapling|_tulip|_mushroom)|allium|azalea|azure_bluet|bamboo"
              + "|big_dripleaf(_stem)?|blue_orchid|cactus|cave_vines(_plant)?|cornflower|dandelion"
              + "|dead_bush|fern|flowering_azalea|glow_lichen|grass|hanging_roots|large_fern|lilac"
              + "|lily_of_the_valley|lily_pad|moss_carpet|oxeye_daisy|peony|pink_petals"
              + "|pitcher_plant|poppy|rose_bush|short_grass|small_dripleaf|snow|spore_blossom"
              + "|sugar_cane|sunflower|sweet_berry_bush|tall_grass|torchflower)");

  private static final Set<String> AIR =
      Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air");

  /// The blocks that are water or always hold it.
  private static final Set<String> WATER =
      Set.of(
          "minecraft:water",
          "minecraft:bubble_column",
          "minecraft:kelp",
          "minecraft:kelp_plant",
          "minecraft:seagrass",
          "minecraft:tall_seagrass");

  private final CheckRequest request;
  private final CheckMembers members;
  private final Map<Position, LoweredCell> set = new HashMap<>();
  private final Set<Position> removed = new HashSet<>();
  private final Map<Position, Optional<BlockState>> blocks = new HashMap<>();

  CheckCells(CheckRequest request, CheckMembers members) {
    this.request = request;
    this.members = members;
    removed.addAll(request.removed());
    request
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().isPresent()) {
            set.put(at, cell);
          } else {
            removed.add(at);
          }
        });
  }

  CheckMembers members() {
    return members;
  }

  CheckRequest request() {
    return request;
  }

  /// The cells that a part is set in.
  Map<Position, LoweredCell> set() {
    return set;
  }

  /// The cells that are cleared.
  Set<Position> removed() {
    return removed;
  }

  /// The cells that are set or cleared.
  Set<Position> touched() {
    var touched = new HashSet<>(set.keySet());
    touched.addAll(removed);
    return touched;
  }

  /// Whether a cell is one that the plan clears beside the structure.
  boolean clearsBeside(Position at) {
    return !set.containsKey(at) && request.cleared().contains(at);
  }

  /// Whether a cell only gives back what the structure recorded as its own: it clears the cell of a
  /// block that the structure put there.
  boolean givesBack(Position at) {
    return removed.contains(at) && !set.containsKey(at) && request.own().contains(at);
  }

  /// Whether a cell is part of the whole that holds the structure up: one it sets, a block of the
  /// deck it carries, which the Engine counts with it, or one that an end leaves to what stands
  /// beside. Such a block is read from that one's solved file, built or not.
  boolean whole(Position at) {
    return set.containsKey(at) || request.carried().contains(at) || members.shared().contains(at);
  }

  /// What a cell is of a support or an abutment: the rank that tells them apart, whether it is a
  /// cap's or a step's, the rest being their columns, and whether it is a step's. The rank of a
  /// step is that of its support's columns.
  record Held(int rank, boolean cap, boolean step) {}

  /// Empty for a cell that is of no support and no abutment.
  Optional<Held> support(Position at) {
    return tag(at)
        .flatMap(tag -> {
          int rank = Integer.parseInt(tag.group(1));
          // Steps are numbered down from one below an abutment as columns are from the first entry
          // of the supports, and stay above every brace.
          if (rank > FIRST_BRACE && rank < ABUTMENT) {
            return Optional.of(new Held(rank + FIRST_SUPPORT - ABUTMENT + 1, true, true));
          }
          return rank >= ABUTMENT && rank <= FIRST_SUPPORT
              ? Optional.of(new Held(rank, !tag.group(2).isEmpty(), false))
              : Optional.empty();
        });
  }

  /// Whether the cell set at a place is one of a wall's own body, its coping and footing included.
  boolean wall(Position at) {
    return tag(at)
        .map(tag -> Integer.parseInt(tag.group(1)))
        .filter(rank -> rank == WALL)
        .isPresent();
  }

  /// The rank in the tag of the body part set at a place, or empty where none is.
  OptionalInt rank(Position at) {
    return tag(at)
        .map(tag -> OptionalInt.of(Integer.parseInt(tag.group(1))))
        .orElse(OptionalInt.empty());
  }

  /// Whether the cell set at a place is one of a tunnel's portal.
  boolean portal(Position at) {
    OptionalInt rank = rank(at);
    return rank.isPresent() && rank.getAsInt() == PORTAL;
  }

  /// The body tags of a rib and the records of sections, numbered down from 700 for up to 64 rows.
  boolean ribOrLight(Position at) {
    int rank = rank(at).orElse(0);
    return rank == RIB || rank >= 637 && rank <= 700;
  }

  /// Whether the cell set at a place is one of a tunnel's lining or ribs.
  boolean lining(Position at) {
    OptionalInt rank = rank(at);
    return rank.isPresent() && rank.getAsInt() > PORTAL && rank.getAsInt() <= RIB;
  }

  /// Whether the cell set at a place is one of a brace or of a joint.
  boolean braced(Position at) {
    return tag(at)
        .map(tag -> Integer.parseInt(tag.group(1)))
        .filter(rank ->
            rank > BELOW_BRACES && rank <= FIRST_BRACE
                || rank > JOINT - (FIRST_BRACE - BELOW_BRACES) && rank <= JOINT)
        .isPresent();
  }

  /// The tag of the body part set at a place, taken apart, or empty where none is.
  private Optional<Matcher> tag(Position at) {
    LoweredCell cell = set.get(at);
    if (cell == null) {
      return Optional.empty();
    }
    Part part = cell.part().orElseThrow();
    Matcher tag = TAG.matcher(part.tag());
    return part.role().spatialClass() == SpatialClass.BODY && tag.matches()
        ? Optional.of(tag)
        : Optional.empty();
  }

  /// The set cells of the structure's own deck, of whatever class they are.
  Stream<Position> deckParts() {
    return set.entrySet().stream()
        .filter(cell -> {
          Matcher tag = TAG.matcher(cell.getValue().part().orElseThrow().tag());
          return tag.matches() && Integer.parseInt(tag.group(1)) == DECK;
        })
        .map(Map.Entry::getKey);
  }

  static boolean abutment(int rank) {
    return rank == ABUTMENT;
  }

  /// The rank of the columns and caps of an entry of the type's supports.
  static int rank(int entry) {
    return FIRST_SUPPORT - entry;
  }

  /// The cells of the walked surface of the structure's own deck, and the blocks of the carried one
  /// along its stretch.
  List<Position> deck() {
    var deck = new ArrayList<>(request.carriedStretch());
    set.keySet().stream().filter(this::walked).forEach(deck::add);
    return deck;
  }

  /// Whether a cell is one of a deck, the structure's own or the carried one.
  boolean ofADeck(Position at) {
    return request.carried().contains(at) || set.containsKey(at) && walked(at);
  }

  private boolean walked(Position at) {
    return requireNonNull(set.get(at)).part().orElseThrow().role().spatialClass()
        == SpatialClass.SURFACE;
  }

  /// The block the snapshot holds, empty where it holds none.
  Optional<BlockState> block(Position at) {
    return blocks.computeIfAbsent(at, this::read);
  }

  private Optional<BlockState> read(Position at) {
    try {
      return Optional.of(
          request
              .world()
              .snapshot()
              .blockState(
                  Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z())));
    } catch (IllegalStateException uncaptured) {
      return Optional.empty();
    }
  }

  static boolean plant(BlockState state) {
    return PLANT.matcher(state.block()).matches();
  }

  static boolean air(BlockState state) {
    return AIR.contains(state.block());
  }

  static boolean holdsWater(BlockState state) {
    return WATER.contains(state.block()) || state.property("waterlogged", "false").equals("true");
  }

  static boolean contains(Box box, Position at) {
    return at.x() >= box.min().x()
        && at.x() <= box.max().x()
        && at.y() >= box.min().y()
        && at.y() <= box.max().y()
        && at.z() >= box.min().z()
        && at.z() <= box.max().z();
  }

  static Position up(Position at, long blocks) {
    return new Position(at.x(), at.y() + blocks, at.z());
  }

  /// The six cells that share a face with a cell.
  static List<Position> faces(Position at) {
    var faces = new ArrayList<>(beside(at));
    faces.add(up(at, -1));
    faces.add(up(at, 1));
    return faces;
  }

  /// The four cells that share a side with a cell at its height.
  static List<Position> beside(Position at) {
    return List.of(
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x(), at.y(), at.z() - 1),
        new Position(at.x(), at.y(), at.z() + 1));
  }
}
