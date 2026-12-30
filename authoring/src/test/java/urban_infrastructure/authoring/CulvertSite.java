package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.LongBinaryOperator;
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
import urban_infrastructure.Culvert;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureRoles;

/// A site with one culvert called `pipe`, for solving the culvert whole. The world is rock up to a
/// height that a test gives, the water of the columns that a test makes wet, and the blocks that a
/// test puts. A channel of the design and a road are elements that the culvert may name. The
/// culvert's cells all reach the lowerer as cells, so the stand-in for the Engine lays those and no
/// sweep.
final class CulvertSite {
  static final Name PIPE = new Name("pipe");
  static final Box BOUNDS = new Box(new Position(-64, 0, -64), new Position(127, 127, 63));
  static final BlockState AIR = new BlockState("minecraft:air", Map.of());
  static final BlockState STONE = new BlockState("minecraft:stone", Map.of());
  static final BlockState DIRT = new BlockState("minecraft:dirt", Map.of());
  static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  /// The water of one column: the y of its highest solid block under it and of its highest water.
  record Water(long bed, long level) {}

  /// The members that the culvert's design writes.
  final Map<String, Object> culvert = new HashMap<>();

  /// The members of the other elements of the design, by name.
  final Map<String, Map<String, Object>> others = new LinkedHashMap<>();

  /// The saved files of the other elements, by element and file name.
  final Map<String, Map<String, ByteBuffer>> saved = new HashMap<>();

  /// The wet columns, each by its x and z at y 0.
  final Map<Position, Water> water = new HashMap<>();

  /// The blocks that are not rock, water or air by the rules of the site.
  final Map<Position, BlockState> blocks = new HashMap<>();

  /// The height of the highest rock of a column, by x and z.
  LongBinaryOperator ground = (_, _) -> 64;

  /// What the kit's section draws.
  final Map<String, String> kit =
      new HashMap<>(
          Map.of("wall", "minecraft:stone_bricks", "invert", "minecraft:polished_andesite"));

  /// The name of the kit's only section.
  String section = Culvert.SECTION;

  /// Types of the site's own.
  String types = "";

  /// The cells that another element of the design built, and what stood there first.
  final Map<Position, Builder> builders = new HashMap<>();

  final Map<Position, BlockState> first = new HashMap<>();

  /// What the solve gets in place of what was lowered.
  UnaryOperator<Lowering> relaid = lowered -> lowered;

  final Map<String, ByteBuffer> files = new HashMap<>();
  final Map<String, ByteBuffer> stores = new HashMap<>();
  private final Map<Position, BlockState> built = new HashMap<>();

  Box bounds = BOUNDS;

  /// A culvert along +x from x 0 to x 10 at z 0, in a channel 3 wide with a bed at Y 61 and water
  /// up to Y 63, on ground that the banks are level with.
  static CulvertSite straight() {
    var site = new CulvertSite();
    site.path(new Position(0, 63, 0), new Position(10, 63, 0));
    site.channel(-20, 40, -1, 1, 61, 63);
    return site;
  }

  CulvertSite path(Position... points) {
    culvert.put("path", List.of(points));
    return this;
  }

  /// Makes the columns from x `from` to `to` and from z `first` to `last` wet.
  CulvertSite channel(long from, long to, long first, long last, long bed, long level) {
    for (long x = from; x <= to; x++) {
      for (long z = first; z <= last; z++) {
        water.put(new Position(x, 0, z), new Water(bed, level));
      }
    }
    return this;
  }

  /// Names a water body called `stream` in the culvert's channel.
  CulvertSite body(Position from, Position to, long width, long level, long depth) {
    var members = new HashMap<String, Object>();
    members.put("shape", 1);
    members.put("points", List.of(flat(from), flat(to)));
    members.put("width", width);
    members.put("level", level);
    members.put("depth", depth);
    others.put("stream", members);
    culvert.put("channel", "stream");
    return this;
  }

  /// The points of a water body give its line in plan.
  private static Position flat(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// Gives a road called `street` that the culvert passes under. One that stands on the ground has
  /// a saved formation, which asks for ground one under its deck over the given columns.
  CulvertSite road(Position from, Position to, long width, boolean onGround) {
    var members = new HashMap<String, Object>();
    members.put("line", List.of(from, to));
    members.put("width", width);
    others.put("street", members);
    culvert.put("crosses", List.of("street"));
    if (onGround) {
      var claims = Formation.builder();
      long half = width / 2;
      boolean alongX = from.z() == to.z();
      for (long x = Math.min(from.x(), to.x()) - (alongX ? 0 : half);
          x <= Math.max(from.x(), to.x()) + (alongX ? 0 : half);
          x++) {
        for (long z = Math.min(from.z(), to.z()) - (alongX ? half : 0);
            z <= Math.max(from.z(), to.z()) + (alongX ? half : 0);
            z++) {
          claims.column((int) x, (int) z, (int) from.y() - 1, 4);
        }
      }
      var bytes = new ByteArrayOutputStream();
      try {
        claims.writeTo(bytes);
      } catch (IOException unwritten) {
        throw new UncheckedIOException(unwritten);
      }
      saved.put("street", Map.of("formation", ByteBuffer.wrap(bytes.toByteArray())));
    }
    return this;
  }

  /// Fills the air and the water of the columns from x `from` to `to` with earth, over the beds and
  /// up to `top`.
  CulvertSite dam(long from, long to, long first, long last, long bed, long top) {
    for (long x = from; x <= to; x++) {
      for (long z = first; z <= last; z++) {
        for (long y = bed + 1; y <= top; y++) {
          blocks.put(new Position(x, y, z), DIRT);
        }
      }
    }
    return this;
  }

  Outcome solve() {
    return new StructureSolver(Culvert.KIND, CulvertStructure::read).solve(problem(), null);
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
              solution.data(), StructureRoles.ALL, Culvert.inputs(problem().element()), formation);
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

  /// Puts a block in a cell of the world as it now is, as an earthwork or a player does.
  void put(Position at, BlockState state) {
    built.put(at, state);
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
    Water wet = water.get(new Position(at.x(), 0, at.z()));
    if (wet != null) {
      if (at.y() <= wet.bed()) {
        return STONE;
      }
      return at.y() <= wet.level() ? WATER : AIR;
    }
    return at.y() <= ground.applyAsLong(at.x(), at.z()) ? STONE : AIR;
  }

  Problem problem() {
    Map<String, Element> named = TypeText.read(TypeSources.library() + types);
    Element structure = element(PIPE, culvert, files);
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
              case "namedBy" -> List.of();
              case "bounds" -> bounds;
              case "stranded", "protections" -> List.of();
              case "builders" -> among((List<?>) arguments[0], builders);
              // No block that a plan wrote stands where a test here drops a record.
              case "ownBlocks" -> Set.of();
              case "firstBlocks" -> among((List<?>) arguments[0], first);
              case "storeFile" ->
                  Optional.ofNullable(stores.get(((StoreName) arguments[0]).filename()))
                      .map(ByteBuffer::duplicate);
              case "setting" -> none;
              case "world" -> snapshot();
              case "lower" -> lowered(arguments[0]);
              case "defaultBlockState" ->
                  Optional.of(
                      new BlockState(
                          (String) arguments[0],
                          arguments[0].equals("minecraft:water")
                              ? Map.of("level", "0")
                              : Map.of()));
              default -> throw new AssertionError(name);
            });
  }

  private static <T> Map<Position, T> among(List<?> positions, Map<Position, T> all) {
    var found = new LinkedHashMap<Position, T>();
    for (Object position : positions) {
      var at = (Position) position;
      T there = all.get(at);
      if (there != null) {
        found.put(at, there);
      }
    }
    return found;
  }

  private Element other(String name, Map<String, Element> types) {
    Map<String, Object> members = others.get(name);
    if (members != null) {
      return element(new Name(name), members, saved.getOrDefault(name, Map.of()));
    }
    if (!types.containsKey(name)) {
      throw new IllegalArgumentException("Unknown element: " + name);
    }
    return name.equals("std_culvert") ? strict(types.get(name)) : types.get(name);
  }

  /// A culvert type that refuses to be asked for the members of other types, as the Engine does.
  /// The types that [TypeText] reads answer that the member is left out.
  private static Element strict(Element type) {
    return proxy(
        Element.class,
        (asked, arguments) -> {
          if (asked.equals("has")) {
            String member =
                arguments[0] instanceof Member declared
                    ? declared.name().text()
                    : ((Name) arguments[0]).text();
            if (member.equals("min_cover") || member.equals("gate_thick")) {
              throw new IllegalArgumentException("culvert_type declares no " + member);
            }
          }
          return switch (asked) {
            case "name" -> type.name();
            case "has" ->
                arguments[0] instanceof Member declared
                    ? type.has(declared.name())
                    : type.has((Name) arguments[0]);
            case "integer" ->
                arguments[0] instanceof Member declared
                    ? type.integer(declared.name())
                    : type.integer((Name) arguments[0]);
            default -> throw new AssertionError(asked);
          };
        });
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

  /// Cells are laid as they stand; a line, as a wall's headwall walks one, as [TypeSite] lays it.
  @SuppressWarnings("unchecked")
  private Lowering lowered(Object forms) {
    var cells = new LinkedHashMap<Position, LoweredCell>();
    for (Form form : (List<Form>) forms) {
      if (form instanceof Form.Cells laid) {
        laid.parts()
            .forEach(
                (at, part) -> cells.put(at, new LoweredCell(part.content(), Optional.of(part))));
        continue;
      }
      var line = (Lowered) TypeSite.engine().apply(List.of(form));
      if (!line.slots().isEmpty()) {
        return line;
      }
      cells.putAll(line.cells());
    }
    return relaid.apply(new Lowered(cells, Map.of()));
  }

  private Kit kit() {
    return proxy(
        Kit.class,
        (name, arguments) ->
            switch (name) {
              case "name" -> new Name("test");
              case "hasSection" -> ((Name) arguments[0]).text().equals(section);
              case "hasRole" -> true;
              case "role" -> new BlockState("minecraft:stone_bricks", Map.of());
              case "section" -> {
                var painter = (KitPainter) arguments[4];
                kit.forEach((role, block) ->
                    painter.paint(new Name(role), new BlockState(block, Map.of())));
                yield List.of();
              }
              default -> throw new AssertionError(name);
            });
  }

  private Element element(Name name, Map<String, Object> members, Map<String, ByteBuffer> files) {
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
          String member =
              arguments[0] instanceof Member declared
                  ? declared.name().text()
                  : ((Name) arguments[0]).text();
          if (asked.equals("has") && files.containsKey(member)) {
            return true;
          }
          if (asked.equals("dataFile")) {
            ByteBuffer file = files.get(member);
            if (file == null) {
              throw new IllegalStateException("nothing is saved");
            }
            return file.duplicate();
          }
          return answer(asked, members, member, arguments);
        });
  }

  private static Object answer(
      String asked, Map<String, Object> members, String member, Object[] arguments) {
    Object value = members.get(member);
    return switch (asked) {
      case "has" -> value != null;
      case "elementOrDefault" ->
          new Name(
              value != null
                  ? (String) value
                  : member.equals("type") ? "std_culvert" : "std_headwall");
      case "dataFileDigest" -> digest("kit");
      case "digestOf" -> digest(member + value);
      case "count" -> value == null ? 0 : ((List<?>) value).size();
      case "record" -> record(((List<?>) value).get((Integer) arguments[1]));
      default -> {
        if (value == null) {
          // As the Engine does for a declared member that the design leaves out.
          throw new IllegalStateException("the design left out " + member);
        }
        yield switch (asked) {
          case "positions", "integers", "integer", "choice" -> value;
          case "name" -> new Name((String) value);
          case "element" ->
              new Name(
                  (String)
                      (value instanceof List<?> many ? many.get((Integer) arguments[1]) : value));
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
