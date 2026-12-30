package urban_infrastructure.authoring;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Lock;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureRoles;

/// A site with one lock called `step` and two channels, `head_water` and `tail_water`, for solving
/// the lock whole. The world is rock up to a height that a test gives, the water of the channels
/// that are dug, and the blocks a test puts. The lock's cells all reach the lowerer as cells, so
/// the stand-in for the Engine lays those and no sweep.
final class LockSite {
  static final Name STEP = new Name("step");
  static final Box BOUNDS = new Box(new Position(-64, 0, -64), new Position(127, 127, 63));
  static final BlockState AIR = new BlockState("minecraft:air", Map.of());
  static final BlockState STONE = new BlockState("minecraft:stone", Map.of());
  static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  /// The block of the kit's `lock` section by role.
  static final Map<String, String> KIT =
      Map.of(
          "wall", "minecraft:stone_bricks",
          "floor", "minecraft:cobblestone",
          "sill", "minecraft:polished_andesite",
          "gate", "minecraft:dark_oak_planks");

  /// A channel of the design.
  ///
  /// @param points its line
  /// @param width how wide it is
  /// @param level the y of its highest water
  /// @param depth how many blocks of water it holds
  /// @param dug whether it is in the world already
  record Channel(List<Position> points, long width, long level, long depth, boolean dug) {
    boolean covers(long x, long z) {
      Position from = points.getFirst();
      Position to = points.getLast();
      long half = width / 2;
      return x >= Math.min(from.x(), to.x()) - (from.z() == to.z() ? 0 : half)
          && x <= Math.max(from.x(), to.x()) + (from.z() == to.z() ? 0 : half)
          && z >= Math.min(from.z(), to.z()) - (from.z() == to.z() ? half : 0)
          && z <= Math.max(from.z(), to.z()) + (from.z() == to.z() ? half : 0);
    }
  }

  /// The members that the lock's design writes.
  final Map<String, Object> lock = new HashMap<>();

  final Map<String, Channel> channels = new LinkedHashMap<>();

  /// The blocks that are not rock, water or air by the rules of the site.
  final Map<Position, BlockState> blocks = new HashMap<>();

  /// The height of the highest rock of a column, by x and z.
  java.util.function.LongBinaryOperator ground = (_, _) -> 60;

  /// What the kit's section draws.
  final Map<String, String> kit = new HashMap<>(KIT);

  /// Types of the site's own.
  String types = "";

  /// The parts bound to the lock.
  final List<String> bound = new ArrayList<>();

  /// How often a solve has asked what names the lock.
  int asked;

  /// The cells that another element of the design built, as the Engine answers for them.
  final Map<Position, Builder> builders = new HashMap<>();

  /// The cells that a solve has asked who built, a list for each question.
  final List<List<Position>> queried = new ArrayList<>();

  /// What the solve gets in place of what was lowered.
  UnaryOperator<Lowering> relaid = lowered -> lowered;

  final Map<String, ByteBuffer> files = new HashMap<>();
  final Map<String, ByteBuffer> stores = new HashMap<>();
  final List<Box> protections = new ArrayList<>();
  private final Map<Position, BlockState> built = new HashMap<>();

  Box bounds = BOUNDS;

  /// A lock along +x from x 0 to x 10 at z 0, between a channel at Y 64 before it and one at Y 60
  /// past it, both 3 wide and 2 deep, on ground that each channel's bank is level with.
  static LockSite straight() {
    var site = new LockSite();
    site.lock.put("path", List.of(new Position(0, 64, 0), new Position(10, 64, 0)));
    site.lock.put("upper", "head_water");
    site.lock.put("lower", "tail_water");
    site.channel("head_water", -20, -1, 64, false);
    site.channel("tail_water", 11, 30, 60, false);
    site.ground = (x, _) -> x <= 0 ? 64 : Math.max(60, 64 - x);
    return site;
  }

  /// Gives a channel along x at z 0, 3 wide and 2 deep.
  LockSite channel(String name, long from, long to, long level, boolean dug) {
    channels.put(
        name,
        new Channel(List.of(new Position(from, 0, 0), new Position(to, 0, 0)), 3, level, 2, dug));
    return this;
  }

  Outcome solve() {
    return new StructureSolver(Lock.KIND, LockStructure::read).solve(problem(), null);
  }

  Solution solved() {
    Outcome outcome = solve();
    if (outcome instanceof Stopped stopped) {
      throw new AssertionError(stopped.summary());
    }
    return (Solution) outcome;
  }

  Stopped stopped() {
    Outcome outcome = solve();
    if (outcome instanceof Solution solution) {
      throw new AssertionError("solved: " + solution.summary());
    }
    return (Stopped) outcome;
  }

  /// Takes a solve as an editor does, and gives the solved file.
  Solved accept(Solution solution) {
    ByteBuffer formation = solution.others().getFirst().data();
    Solved solved;
    try {
      solved =
          Solved.read(
              solution.data(), StructureRoles.ALL, Lock.inputs(problem().element()), formation);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
    files.put("solved", solution.data());
    files.put("formation", formation);
    for (var store : solution.storeFiles()) {
      stores.put(store.name().filename(), store.data());
    }
    return solved;
  }

  /// The cells that the plan of a solve writes, each with its block, air for one it empties.
  static Map<Position, BlockState> planned(Solved solved) {
    var planned = new LinkedHashMap<Position, BlockState>();
    solved
        .cells()
        .forEach(cell -> planned.put(cell.at(), cell.part() == null ? AIR : cell.part().content()));
    return planned;
  }

  /// Writes into the world what the plan of an accepted solve writes.
  void build(Solved solved) {
    built.putAll(planned(solved));
  }

  /// What the Engine says loses its support, whatever a plan takes.
  List<Position> stranded = List.of();

  /// Puts a block in a cell of the world as it now is, as the game or a player does.
  void put(Position at, BlockState state) {
    built.put(at, state);
  }

  /// Digs the channels that the design has and the world does not, as an earthwork does.
  void dig() {
    channels.replaceAll(
        (_, one) -> new Channel(one.points(), one.width(), one.level(), one.depth(), true));
  }

  /// The block of every cell that differs from the world as the site makes it, by its position.
  Map<Position, BlockState> changes() {
    var changes = new LinkedHashMap<Position, BlockState>();
    built.forEach((at, state) -> {
      if (!state.equals(made(at))) {
        changes.put(at, state);
      }
    });
    return changes;
  }

  BlockState now(Position at) {
    BlockState written = built.get(at);
    return written != null ? written : made(at);
  }

  private BlockState made(Position at) {
    BlockState named = blocks.get(at);
    if (named != null) {
      return named;
    }
    for (Channel channel : channels.values()) {
      if (channel.dug()
          && channel.covers(at.x(), at.z())
          && at.y() > channel.level() - channel.depth()) {
        return at.y() <= channel.level() ? WATER : AIR;
      }
    }
    return at.y() <= ground.applyAsLong(at.x(), at.z()) ? STONE : AIR;
  }

  Problem problem() {
    Map<String, Element> named = TypeText.read(TypeSources.library() + types);
    Element structure = element(STEP, lock, files);
    Setting none =
        proxy(
            Setting.class,
            (name, _) ->
                switch (name) {
                  case "has" -> false;
                  case "count" -> 0;
                  default -> throw new AssertionError(name);
                });
    return proxy(
        Problem.class,
        (name, arguments) ->
            switch (name) {
              case "element" -> structure;
              case "named" -> other(((Name) arguments[0]).text(), named);
              case "namedBy" -> {
                asked++;
                yield bound.stream().map(Name::new).toList();
              }
              case "bounds" -> bounds;
              case "stranded" -> stranded;
              case "builders" -> answered((List<?>) arguments[0]);
              // No block that a plan wrote stands where a test here drops a record.
              case "ownBlocks" -> Set.of();
              case "storeFile" ->
                  Optional.ofNullable(stores.get(((StoreName) arguments[0]).filename()))
                      .map(ByteBuffer::duplicate);
              case "defaultBlockState" -> throw new UnsupportedOperationException(name);
              case "protections" -> protections;
              case "setting" -> none;
              case "world" -> snapshot();
              case "lower" -> lowered(arguments[0]);
              default -> throw new AssertionError(name);
            });
  }

  private Map<Position, Builder> answered(List<?> positions) {
    List<Position> cells = positions.stream().map(Position.class::cast).toList();
    queried.add(cells);
    var answered = new LinkedHashMap<Position, Builder>();
    cells.stream().filter(builders::containsKey).forEach(at -> answered.put(at, builders.get(at)));
    return answered;
  }

  private Element other(String name, Map<String, Element> types) {
    Channel channel = channels.get(name);
    if (channel != null) {
      var members = new HashMap<String, Object>();
      members.put("shape", 1);
      members.put("points", channel.points());
      members.put("width", channel.width());
      members.put("level", channel.level());
      members.put("depth", channel.depth());
      return element(new Name(name), members, Map.of());
    }
    // As the Engine does for an element that the lock does not name, a part bound to it too.
    if (!types.containsKey(name)) {
      throw new IllegalArgumentException("Unknown element: " + name);
    }
    return types.get(name);
  }

  private SnapshotWorld snapshot() {
    return proxy(
        SnapshotWorld.class,
        (name, arguments) -> {
          var at =
              new Position((Integer) arguments[0], (Integer) arguments[1], (Integer) arguments[2]);
          if (!HostLine.contains(bounds, at)) {
            throw new IllegalStateException("not captured");
          }
          BlockState state = now(at);
          return switch (name) {
            case "blockState" -> state;
            case "block" -> state.block();
            case "hasBlockEntity" -> false;
            default -> throw new AssertionError(name);
          };
        });
  }

  @SuppressWarnings("unchecked")
  private Lowering lowered(Object forms) {
    var cells = new LinkedHashMap<Position, LoweredCell>();
    for (Form form : (List<Form>) forms) {
      if (form instanceof Form.Cells laid) {
        laid.parts()
            .forEach(
                (at, part) -> cells.put(at, new LoweredCell(part.content(), Optional.of(part))));
      }
    }
    return relaid.apply(new Lowered(cells, Map.of()));
  }

  private Kit kit() {
    return proxy(
        Kit.class,
        (name, arguments) ->
            switch (name) {
              case "name" -> new Name("test");
              case "hasSection" -> ((Name) arguments[0]).text().equals("lock");
              case "section" -> {
                var painter = (KitPainter) arguments[4];
                kit.forEach((role, block) ->
                    painter.paint(new Name(role), new BlockState(block, Map.of())));
                yield List.of();
              }
              default -> throw new AssertionError(name);
            });
  }

  private Element element(Name name, Map<String, Object> members, Map<String, ByteBuffer> saved) {
    return proxy(
        Element.class,
        (asked, arguments) -> {
          if (asked.equals("name") && arguments == null) {
            return name;
          }
          if (asked.equals("digest")) {
            return digest(members.toString());
          }
          if (asked.equals("kitOrDefault")) {
            return kit();
          }
          if (asked.equals("has")
              && arguments[0] instanceof Name file
              && saved.containsKey(file.text())) {
            return true;
          }
          if (asked.equals("dataFile")) {
            ByteBuffer file = saved.get(((Name) arguments[0]).text());
            if (file == null) {
              throw new IllegalStateException("nothing is saved");
            }
            return file.duplicate();
          }
          String member =
              arguments[0] instanceof Member declared
                  ? declared.name().text()
                  : ((Name) arguments[0]).text();
          return answer(asked, members, member, arguments);
        });
  }

  @SuppressWarnings("unchecked")
  private static Object answer(
      String asked, Map<String, Object> members, String member, Object[] arguments) {
    Object value = members.get(member);
    return switch (asked) {
      case "has" -> value != null;
      case "elementOrDefault" -> new Name(value == null ? "std_lock" : (String) value);
      case "dataFileDigest" -> digest("kit");
      case "digestOf" -> digest(member + value);
      case "count" -> value == null ? 0 : ((List<?>) value).size();
      case "record" -> record(((List<?>) value).get((Integer) arguments[1]));
      default -> {
        if (value == null) {
          // As the Engine does for a member that the element's kind does not declare.
          throw new IllegalArgumentException("the design left out " + member);
        }
        yield switch (asked) {
          case "positions", "integers", "integer", "choice" -> value;
          case "name", "element" -> new Name((String) value);
          default -> throw new AssertionError(asked);
        };
      }
    };
  }

  private static RecordValue record(Object record) {
    return proxy(RecordValue.class, (_, _) -> record);
  }

  private static ByteBuffer digest(String of) {
    try {
      var sha = java.security.MessageDigest.getInstance("SHA-256");
      return ByteBuffer.wrap(sha.digest(of.getBytes(StandardCharsets.UTF_8))).asReadOnlyBuffer();
    } catch (java.security.NoSuchAlgorithmException missing) {
      throw new AssertionError(missing);
    }
  }

  private static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> answer) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (_, method, arguments) -> answer.apply(method.getName(), arguments)));
  }
}
