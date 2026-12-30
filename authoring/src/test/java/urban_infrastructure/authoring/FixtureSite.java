package urban_infrastructure.authoring;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.StructureRoles;

/// A site with one `fixtures` element called `lamps`, a road called `road` and a structure called
/// `arch`, whose solved file a test gives. The world is rock up to height 40 and a block a test
/// names elsewhere. The default design is a bollard on a path of 48 stations along +x, one block
/// over the rock.
final class FixtureSite {
  static final Box BOUNDS = new Box(new Position(-64, 0, -64), new Position(191, 127, 63));

  /// The parts of the kit, by their offsets forward, up and right.
  private static final Map<String, List<Position>> PARTS =
      Map.ofEntries(
          Map.entry("bollard", List.of(new Position(0, 0, 0))),
          Map.entry("nose", List.of(new Position(0, 0, 0), new Position(1, 0, 0))),
          Map.entry(
              "pylon",
              List.of(
                  new Position(0, 0, 0),
                  new Position(0, 1, 0),
                  new Position(0, 2, 0),
                  new Position(0, 2, -1),
                  new Position(0, 2, 1))),
          // A base that reaches along the line, so two of them two apart touch.
          Map.entry(
              "shoe", List.of(new Position(0, 0, 0), new Position(1, 0, 0), new Position(0, 1, 0))),
          // A mast with a low arm along the line, under where a run leaves it.
          Map.entry(
              "jib",
              List.of(
                  new Position(0, 0, 0),
                  new Position(0, 1, 0),
                  new Position(0, 2, 0),
                  new Position(0, 3, 0),
                  new Position(1, 2, 0),
                  new Position(2, 2, 0),
                  new Position(3, 2, 0),
                  new Position(4, 2, 0))),
          // A block that floats over its foot.
          Map.entry("float", List.of(new Position(0, 0, 0), new Position(0, 2, 0))),
          Map.entry(
              "mast",
              List.of(
                  new Position(0, 0, 0),
                  new Position(0, 1, 0),
                  new Position(0, 2, 0),
                  new Position(0, 3, 0),
                  new Position(0, 4, 0),
                  new Position(0, 5, 0))),
          // A post with a board to the right, over the clear height of a road beside it.
          Map.entry("sign", post(new Position(0, 4, 1))),
          // A post with a board to the right, low enough to be in that clear height.
          Map.entry("flag", post(new Position(0, 2, 1))),
          // The same with a board to each side, which gives way to the sign.
          Map.entry("arms", post(new Position(0, 4, -1), new Position(0, 4, 1))),
          // Two such parts that give way to one another.
          Map.entry("seesaw", post(new Position(0, 4, -1), new Position(0, 4, 1))),
          Map.entry("swing", post(new Position(0, 4, -1), new Position(0, 4, 1))),
          // The same again, which gives way to nothing: its `else` has no blocks.
          Map.entry("lantern", post(new Position(0, 4, -1), new Position(0, 4, 1))),
          Map.entry("nothing", List.of()));

  /// The `else` of the parts of the kit that have one.
  private static final Map<String, String> ELSE =
      Map.of("arms", "sign", "seesaw", "swing", "swing", "seesaw", "lantern", "nothing");

  private static List<Position> post(Position... boards) {
    var cells = new ArrayList<Position>();
    for (long up = 0; up <= 4; up++) {
      cells.add(new Position(0, up, 0));
    }
    cells.addAll(List.of(boards));
    return cells;
  }

  final Map<String, Object> lamps = new HashMap<>();
  final Map<String, Object> road = new HashMap<>();
  final Map<Position, String> blocks = new HashMap<>();
  final Map<Position, BlockState> states = new HashMap<>();

  /// Blocks that only other blocks hold, each with the cells of those blocks.
  final Map<Position, List<Position>> hung = new HashMap<>();

  /// The blocks that the registry has as replaceable, which a block that falls goes into.
  final Set<String> replaceable = new HashSet<>();

  /// The blocks of those a solve asks after that the registry lacks.
  final Set<String> unlisted = new HashSet<>();

  /// The cells that nothing holds up, so any block put in one is left on nothing.
  final Set<Position> floating = new HashSet<>();

  /// The block that the kit's parts are made of.
  String painted = "minecraft:oak_fence";

  /// The blocks of the kit's cells at the offsets where they are not the painted one.
  final Map<Position, String> paintedAt = new HashMap<>();

  /// The cells that putting sand somewhere also leaves on nothing, away from the sand.
  final List<Position> alsoLeft = new ArrayList<>();

  /// What each question of what a plan would leave on nothing put in place.
  final List<Map<Position, BlockState>> queries = new ArrayList<>();

  final List<Box> protections = new ArrayList<>();

  /// Why the Engine refuses to lower the cells of parts, or none where it does.
  List<String> refusal = List.of();

  final Map<String, ByteBuffer> files = new HashMap<>();
  final Map<String, ByteBuffer> stores = new HashMap<>();

  /// The cells that an element of the design built, as the Engine answers for them.
  final Map<Position, Builder> builders = new HashMap<>();

  /// The cells asked about, a list for each question.
  final List<List<Position>> asked = new ArrayList<>();

  /// The solved file of `arch`, or null when it has not been solved.
  ByteBuffer arch;

  /// The solved file of `road`, or null where it has none. A road without one has no member for it,
  /// and one with no bytes is not solved.
  ByteBuffer roadFile;

  /// What makes the digest of the carried element.
  String hosted = "as written";

  /// What makes the digest of the kit.
  String kitted = "as written";

  /// The height of the highest rock in a column, by x and z.
  java.util.function.LongBinaryOperator ground = (_, _) -> 40;

  /// The blocks that accepted plans have written.
  private final Map<Position, BlockState> built = new HashMap<>();

  /// What accepted plans last wrote in each cell, as the Engine's index has it.
  private final Map<Position, BlockState> wrote = new HashMap<>();

  static FixtureSite path(long length) {
    var site = new FixtureSite();
    site.lamps.put("path", List.of(new Position(0, 40, 0), new Position(length, 40, 0)));
    site.lamps.put("part", "bollard");
    return site;
  }

  /// Fixtures that carry an element, with no path of their own.
  static FixtureSite carrying(String host) {
    var site = new FixtureSite();
    site.lamps.put("carries", host);
    site.lamps.put("part", "bollard");
    site.road.put("line", List.of(new Position(0, 40, 0), new Position(48L, 40, 0)));
    site.road.put("width", 5L);
    return site;
  }

  Outcome solve() {
    return new FixtureSolver().solve(problem(), null);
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

  /// The solved file of a solve, as its lowerer reads it.
  Solved read(Solution solution) {
    try {
      return Solved.read(
          solution.data(),
          StructureRoles.ALL,
          Fixtures.inputs(problem().element()),
          formation(solution));
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
  }

  Solved solvedFile() {
    return read(solved());
  }

  /// Takes a solve as an editor does, with no plan of it applied.
  Solved accept(Solution solution) {
    Solved solved = read(solution);
    save(solution);
    for (var store : solution.storeFiles()) {
      stores.put(store.name().filename(), store.data());
    }
    return solved;
  }

  /// Takes a solve and writes into the world what its plan writes, as far as the Engine's guard
  /// lets it.
  Solved build(Solution solution) {
    Solved solved = accept(solution);
    for (SolvedCell cell : solved.cells()) {
      if (cell.expected() != null && !cell.expected().block().equals(block(cell.at()))) {
        continue;
      }
      wroteAs(
          cell.at(),
          cell.part() == null
              ? new BlockState("minecraft:air", Map.of())
              : withDefaults(cell.part().content()));
    }
    return solved;
  }

  /// Puts a block in a cell as one that the last applied plan wrote there.
  void wroteAs(Position at, BlockState state) {
    built.put(at, state);
    wrote.put(at, state);
  }

  private Set<Position> own(List<?> positions) {
    return positions.stream()
        .map(Position.class::cast)
        .filter(at -> state(at).equals(wrote.get(at)))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /// The blocks of the cells that differ from the world as it was made, by their positions.
  Map<Position, String> changes() {
    var changes = new HashMap<Position, String>();
    var as = new HashMap<>(built);
    built.clear();
    as.forEach((at, state) -> {
      if (!state.block().equals(block(at))) {
        changes.put(at, state.block());
      }
    });
    built.putAll(as);
    return changes;
  }

  /// Puts a block at a cell, in place of what a plan or the design of the world had there.
  void put(Position at, BlockState block) {
    built.remove(at);
    states.put(at, block);
  }

  /// A kit's block with the properties that the Engine's lowering gives it beyond them: a fence and
  /// bars can be waterlogged, and are dry.
  private static BlockState withDefaults(BlockState block) {
    boolean holds =
        block.block().equals("minecraft:oak_fence") || block.block().equals("minecraft:iron_bars");
    if (!holds) {
      return block;
    }
    var properties = new HashMap<>(block.properties());
    properties.putIfAbsent("waterlogged", "false");
    return new BlockState(block.block(), properties);
  }

  private Map<Position, Builder> answered(List<?> positions) {
    List<Position> cells = positions.stream().map(Position.class::cast).toList();
    asked.add(cells);
    var answered = new LinkedHashMap<Position, Builder>();
    cells.stream().filter(builders::containsKey).forEach(at -> answered.put(at, builders.get(at)));
    return answered;
  }

  /// Keeps the files that an editor saves of a solve.
  void save(Solution solution) {
    files.put("solved", solution.data());
    files.put("formation", formation(solution));
  }

  static ByteBuffer formation(Solution solution) {
    return solution.others().getFirst().data();
  }

  /// The cells that a solved file sets a part of a tag in.
  static List<Position> set(Solved solved, String tag) {
    return solved.cells().stream()
        .filter(cell -> cell.part() != null && cell.part().tag().equals(tag))
        .map(SolvedCell::at)
        .toList();
  }

  /// The records of the places that were skipped or of the runs left out, as `station side reason`.
  static List<String> skips(Solved solved, int entry) {
    return solved.line().supports().stream()
        .filter(record -> record.entry() == entry && record.outcome() == SolvedSupport.SKIPPED)
        .map(record -> record.planned() + " " + record.side() + " " + record.reason())
        .toList();
  }

  String block(Position at) {
    return state(at).block();
  }

  BlockState state(Position at) {
    BlockState written = built.getOrDefault(at, states.get(at));
    if (written != null) {
      return written;
    }
    String named = blocks.get(at);
    if (named != null) {
      return new BlockState(named, Map.of());
    }
    boolean rock = at.y() <= ground.applyAsLong(at.x(), at.z());
    return new BlockState(rock ? "minecraft:stone" : "minecraft:air", Map.of());
  }

  Problem problem() {
    Element fixtures = element("lamps", lamps, files);
    Element host = element("road", road, saved(roadFile));
    Element structure = element("arch", Map.of(), arch == null ? Map.of() : Map.of("solved", arch));
    Setting none = setting(null);
    return proxy(
        Problem.class,
        (name, arguments) ->
            switch (name) {
              case "element" -> fixtures;
              case "named" -> ((Name) arguments[0]).text().equals("arch") ? structure : host;
              case "bounds" -> BOUNDS;
              case "protections" -> protections;
              case "setting" -> none;
              case "world" -> snapshot();
              case "builders" -> answered((List<?>) arguments[0]);
              case "ownBlocks" -> own((List<?>) arguments[0]);
              case "stranded" ->
                  arguments.length > 1
                      ? stranded((List<?>) arguments[0], replacements(arguments[1]))
                      : stranded((List<?>) arguments[0], Map.of());
              case "storeFile" ->
                  Optional.ofNullable(stores.get(((StoreName) arguments[0]).filename()))
                      .map(ByteBuffer::duplicate);
              // Only the blocks that a solve asks after. The rest is as on a host without a
              // registry, which Earthworks' history allows.
              case "defaultBlockState" -> defaultState((String) arguments[0]);
              case "lower" -> lowering(forms(arguments[0]));
              default -> throw new AssertionError(name);
            });
  }

  private static Map<String, ByteBuffer> saved(ByteBuffer file) {
    if (file == null) {
      return null;
    }
    return file.hasRemaining() ? Map.of("solved", file) : Map.of();
  }

  private Optional<BlockState> defaultState(String block) {
    if (!block.equals("minecraft:sand") && !block.equals("minecraft:stone")) {
      throw new UnsupportedOperationException(block);
    }
    return Optional.of(new BlockState(block, Map.of())).filter(_ -> !unlisted.contains(block));
  }

  @SuppressWarnings("unchecked")
  private Map<Position, BlockState> replacements(Object argument) {
    var put = (Map<Position, BlockState>) argument;
    queries.add(put);
    return put;
  }

  /// A block is left on nothing where something that held it is taken and no other cell that holds
  /// it keeps a block, the old one or one that is put there.
  private List<Position> stranded(List<?> gone, Map<Position, BlockState> put) {
    if (gone.isEmpty()) {
      var sand = new BlockState("minecraft:sand", Map.of());
      var left = new ArrayList<>(put.keySet().stream().filter(at -> left(at, put)).toList());
      if (put.containsValue(sand)) {
        left.addAll(alsoLeft);
      }
      return left;
    }
    return hung.entrySet().stream()
        .filter(block -> block.getValue().stream().anyMatch(gone::contains))
        .filter(block ->
            block.getValue().stream()
                .noneMatch(at ->
                    put.containsKey(at)
                        || !gone.contains(at) && !block(at).equals("minecraft:air")))
        .filter(block -> !gone.contains(block.getKey()))
        .map(Map.Entry::getKey)
        .toList();
  }

  /// Whether a block put at a cell would be left with nothing to hold it: as sand over a block that
  /// gives way, or in a cell that nothing holds up, which the Engine counts only where one of the
  /// blocks put takes the place of air.
  private boolean left(Position at, Map<Position, BlockState> put) {
    if (floating.contains(at)
        && put.keySet().stream().anyMatch(cell -> block(cell).equals("minecraft:air"))) {
      return true;
    }
    String under = block(new Position(at.x(), at.y() - 1, at.z()));
    return put.get(at).block().equals("minecraft:sand")
        && (replaceable.contains(under) || under.equals("minecraft:air"));
  }

  private Lowering lowering(List<Form> forms) {
    boolean refused = forms.getFirst() instanceof Form.Cells && !refusal.isEmpty();
    return refused ? new LoweringRefused(refusal) : lower(forms);
  }

  @SuppressWarnings("unchecked")
  private static List<Form> forms(Object argument) {
    return (List<Form>) argument;
  }

  /// The cells of a sweep with the blocks of their parts, and stone bricks for a part whose block
  /// is a stand-in that no table knows.
  private static Lowering built(Lowered laid) {
    var cells = new LinkedHashMap<Position, LoweredCell>();
    laid.cells()
        .forEach((at, cell) -> {
          BlockState of = cell.part().map(Part::content).orElse(cell.state());
          boolean standIn = of.block().startsWith("test:");
          var block = standIn ? new BlockState("minecraft:stone_bricks", Map.of()) : of;
          cells.put(at, new LoweredCell(block, cell.part()));
        });
    return new Lowered(cells, laid.slots());
  }

  /// Sweeps as [BridgeSite] lowers them, cells as they are, and a stamp turned a quarter turn at a
  /// time.
  private static Lowering lower(List<Form> forms) {
    if (forms.getFirst() instanceof Form.Cells set) {
      var cells = new LinkedHashMap<Position, LoweredCell>();
      set.parts()
          .forEach((at, part) ->
              cells.put(at, new LoweredCell(withDefaults(part.content()), Optional.of(part))));
      return new Lowered(cells, Map.of());
    }
    if (forms.getFirst() instanceof Form.Sweep) {
      // As the Engine does, a sweep that leaves the site is refused.
      var laid = (Lowered) BridgeSite.lower(forms);
      boolean inside = laid.cells().keySet().stream().allMatch(at -> HostLine.contains(BOUNDS, at));
      return inside ? built(laid) : new LoweringRefused(List.of("outside_bounds"));
    }
    var cells = new LinkedHashMap<Position, LoweredCell>();
    var stamp = (Form.Stamp) forms.getFirst();
    Position origin = ((Anchor.At) stamp.origin()).position();
    stamp
        .parts()
        .forEach((offset, part) -> {
          long x = offset.x();
          long z = offset.z();
          for (int turn = 0; turn < stamp.turns(); turn++) {
            long turned = -z;
            z = x;
            x = turned;
          }
          var at = new Position(origin.x() + x, origin.y() + offset.y(), origin.z() + z);
          cells.put(at, new LoweredCell(part.content(), Optional.of(part)));
        });
    return new Lowered(cells, Map.of());
  }

  private SnapshotWorld snapshot() {
    return proxy(
        SnapshotWorld.class,
        (name, arguments) -> {
          var at =
              new Position((Integer) arguments[0], (Integer) arguments[1], (Integer) arguments[2]);
          if (!HostLine.contains(BOUNDS, at)) {
            throw new IllegalStateException("not captured");
          }
          return switch (name) {
            case "blockState" -> state(at);
            case "block" -> state(at).block();
            case "hasBlockEntity" -> false;
            default -> throw new AssertionError(name);
          };
        });
  }

  /// A kit with the parts of [#PARTS], each block the painted one, and the role `cable`.
  private Kit kit() {
    return proxy(
        Kit.class,
        (name, arguments) ->
            switch (name) {
              case "name" -> new Name("test");
              case "parts" -> PARTS.keySet().stream().sorted().map(Name::new).toList();
              case "hasPart" -> PARTS.containsKey(((Name) arguments[0]).text());
              case "part" -> part((Name) arguments[0], (KitPainter) arguments[1]);
              case "hasElse" -> {
                String part = ((Name) arguments[0]).text();
                if (!PARTS.containsKey(part)) {
                  throw new IllegalStateException("no part " + part);
                }
                yield ELSE.containsKey(part);
              }
              case "elsePart" -> new Name(ELSE.get(((Name) arguments[0]).text()));
              case "hasRole" -> ((Name) arguments[0]).text().equals("cable");
              case "role" -> new BlockState("minecraft:iron_bars", Map.of());
              default -> throw new AssertionError(name);
            });
  }

  private Map<Position, Part> part(Name name, KitPainter painter) {
    var cells = new LinkedHashMap<Position, Part>();
    for (Position at : PARTS.get(name.text())) {
      var block = new BlockState(paintedAt.getOrDefault(at, painted), Map.of());
      cells.put(at, painter.paint(new Name("post"), block).orElseThrow());
    }
    return cells;
  }

  private Element element(String name, Map<String, Object> members, Map<String, ByteBuffer> saved) {
    return proxy(
        Element.class,
        (asked, arguments) -> {
          if (asked.equals("name") && arguments == null) {
            return new Name(name);
          }
          return switch (asked) {
            case "digest" -> digest(members.toString());
            case "digestOf" -> digest(hosted);
            case "dataFileDigest" -> digest(kitted);
            case "kitOrDefault" -> kit();
            case "setting" -> setting(4L);
            case "numberOrDefault" -> members.getOrDefault("max_grade", new Rational(1, 6));
            default -> member(asked, members, saved, arguments);
          };
        });
  }

  private static Object member(
      String asked,
      Map<String, Object> members,
      Map<String, ByteBuffer> saved,
      Object[] arguments) {
    String member =
        arguments[0] instanceof org.assemblyengine.extension.api.Member declared
            ? declared.name().text()
            : ((Name) arguments[0]).text();
    if (member.equals("solved") || member.equals("formation")) {
      // The road has no such member, which is what an undeclared one gives.
      if (saved == null) {
        throw new IllegalArgumentException("no member solved");
      }
      if (asked.equals("has")) {
        return saved.containsKey(member);
      }
      ByteBuffer file = saved.get(member);
      if (file == null) {
        throw new IllegalStateException("nothing is saved");
      }
      return file.duplicate();
    }
    Object value = members.get(member);
    if (asked.equals("has")) {
      return value != null;
    }
    if (asked.equals("count")) {
      return value == null ? 0 : ((List<?>) value).size();
    }
    if (value == null) {
      throw new IllegalStateException("the design left out " + member);
    }
    return switch (asked) {
      case "positions", "integers", "integer", "choice" -> value;
      case "name", "element" -> new Name((String) value);
      case "record" -> {
        var box = ((List<?>) value).get((Integer) arguments[1]);
        yield proxy(RecordValue.class, (_, _) -> box);
      }
      default -> throw new AssertionError(asked);
    };
  }

  private static Setting setting(Long blocks) {
    return proxy(
        Setting.class,
        (name, _) ->
            switch (name) {
              case "has" -> false;
              case "count" -> 0;
              case "integerOrDefault" -> blocks;
              default -> throw new AssertionError(name);
            });
  }

  private static ByteBuffer digest(String of) {
    try {
      var sha = MessageDigest.getInstance("SHA-256");
      return ByteBuffer.wrap(sha.digest(of.getBytes(StandardCharsets.UTF_8))).asReadOnlyBuffer();
    } catch (NoSuchAlgorithmException missing) {
      throw new AssertionError(missing);
    }
  }

  private interface Answer {
    Object to(String method, Object[] arguments);
  }

  private static <T> T proxy(Class<T> type, Answer answer) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (_, method, arguments) -> answer.to(method.getName(), arguments)));
  }
}
