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
import java.util.function.BiFunction;
import java.util.function.LongBinaryOperator;
import java.util.function.UnaryOperator;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.DesignLink;
import org.assemblyengine.authoring.api.DesignRow;
import org.assemblyengine.authoring.api.DesignValue;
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
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Wall;
import urban_infrastructure.Weir;

/// A site with one weir called `spill`, the channels `head_water` and `tail_water` and, where a
/// test asks for it, a dam called `dyke`, for solving either of them whole. The world is rock up to
/// a height that a test gives, the water of the channels that are dug, and the blocks a test puts.
/// The weir's cells all reach the lowerer as cells. A dam has a sweep, which [BridgeSite] lays.
final class WeirSite {
  static final Name SPILL = new Name("spill");
  static final Name DYKE = new Name("dyke");
  static final Box BOUNDS = new Box(new Position(-64, 0, -64), new Position(127, 127, 63));
  static final BlockState AIR = new BlockState("minecraft:air", Map.of());
  static final BlockState STONE = new BlockState("minecraft:stone", Map.of());
  static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  /// The block of the kit's `weir` section by role.
  static final Map<String, String> KIT =
      Map.of(
          "wall", "minecraft:stone_bricks",
          "floor", "minecraft:cobblestone",
          "sill", "minecraft:polished_andesite");

  /// One element that is solved, with what its last accepted solve saved.
  private static final class Subject {
    final Name name;
    final Map<String, Object> members = new LinkedHashMap<>();
    final Map<String, ByteBuffer> files = new HashMap<>();
    final Map<String, ByteBuffer> stores = new HashMap<>();

    Subject(Name name) {
      this.name = name;
    }
  }

  private final Subject weirSubject = new Subject(SPILL);
  private final Subject damSubject = new Subject(DYKE);

  /// The members that the weir's design writes.
  final Map<String, Object> weir = weirSubject.members;

  /// The members that the dam's design writes, none where the site has no dam.
  final Map<String, Object> dam = damSubject.members;

  /// The members of other weirs of the design, by name.
  final Map<String, Map<String, Object>> others = new LinkedHashMap<>();

  final Map<String, LockSite.Channel> channels = new LinkedHashMap<>();

  /// The blocks that are not rock, water or air by the rules of the site.
  final Map<Position, BlockState> blocks = new HashMap<>();

  /// The height of the highest rock of a column, by x and z.
  LongBinaryOperator ground = (_, _) -> 60;

  /// What the kit's section draws.
  final Map<String, String> kit = new HashMap<>(KIT);

  /// Types of the site's own.
  String types = "";

  /// The blocks that another element of the design built, as the Engine answers for them.
  final Map<Position, Builder> builders = new HashMap<>();

  /// What the solve gets in place of what was lowered.
  UnaryOperator<Lowering> relaid = lowered -> lowered;

  final List<Box> protections = new ArrayList<>();
  private final Map<Position, BlockState> built = new HashMap<>();

  Box bounds = BOUNDS;

  /// A weir along +x from x 0 at z 0, between a channel at Y 64 that ends at x -1 and one at Y 60
  /// that starts at x 1, both 3 wide and 2 deep, on ground that each channel's bank is level with.
  static WeirSite straight() {
    var site = new WeirSite();
    site.weir.put("path", List.of(new Position(0, 64, 0), new Position(6, 64, 0)));
    site.weir.put("upper", "head_water");
    site.weir.put("lower", "tail_water");
    site.channel("head_water", -20, -1, 64, false);
    site.channel("tail_water", 1, 30, 60, false);
    site.ground = (x, _) -> x <= 0 ? 64 : 60;
    return site;
  }

  /// A dam of type `std_dam` along z from -12 to 12 at x 0, its top at Y 64, across ground at Y 58,
  /// with water at Y 64 before it in a lake and at Y 60 past it, and a weir over it at z 0. The
  /// dam's front, which its batter of 1 in 2 widens, is toward low x, so the water falls down its
  /// back toward high x.
  static WeirSite dammed() {
    var site = new WeirSite();
    site.dam.put("path", List.of(new Position(0, 64, -12), new Position(0, 64, 12)));
    site.dam.put("type", "std_dam");
    site.weir.put("path", List.of(new Position(-14, 64, 0), new Position(14, 64, 0)));
    site.weir.put("dam", "dyke");
    site.weir.put("upper", "head_water");
    site.weir.put("lower", "tail_water");
    site.lake("head_water", -20, -1, 25, 64, 8, false);
    site.lake("tail_water", 1, 20, 9, 60, 4, false);
    // The banks of the valley stand past both ends of the dam.
    site.ground = (_, z) -> Math.abs(z) >= 12 ? 66 : 55;
    return site;
  }

  /// Gives a channel along x at z 0, 3 wide and 2 deep.
  WeirSite channel(String name, long from, long to, long level, boolean dug) {
    return lake(name, from, to, 3, level, 2, dug);
  }

  /// Gives a water body along x around z 0.
  WeirSite lake(String name, long from, long to, long width, long level, long depth, boolean dug) {
    channels.put(
        name,
        new LockSite.Channel(
            List.of(new Position(from, 0, 0), new Position(to, 0, 0)), width, level, depth, dug));
    return this;
  }

  Outcome solve() {
    return StructureSolver.ofRunningWater(Weir.KIND, WeirStructure::read)
        .solve(problem(weirSubject), null);
  }

  Outcome solveDam() {
    return new StructureSolver(Wall.KIND, WallStructure::read).solve(problem(damSubject), null);
  }

  Solution solved() {
    return passed(solve());
  }

  Solution solvedDam() {
    return passed(solveDam());
  }

  private static Solution passed(Outcome outcome) {
    if (outcome instanceof Stopped stopped) {
      throw new AssertionError(stopped.summary());
    }
    return (Solution) outcome;
  }

  Stopped stopped() {
    return refused(solve());
  }

  Stopped stoppedDam() {
    return refused(solveDam());
  }

  private static Stopped refused(Outcome outcome) {
    if (outcome instanceof Solution solution) {
      throw new AssertionError("solved: " + solution.summary());
    }
    return (Stopped) outcome;
  }

  /// Takes a solve of the weir as an editor does, and gives the solved file.
  Solved accept(Solution solution) {
    return accept(weirSubject, solution);
  }

  Solved acceptDam(Solution solution) {
    return accept(damSubject, solution);
  }

  private Solved accept(Subject subject, Solution solution) {
    ByteBuffer formation = solution.others().getFirst().data();
    Element element = element(subject.name, subject.members, subject.files);
    Solved solved;
    try {
      solved =
          Solved.read(
              solution.data(),
              StructureRoles.ALL,
              subject == weirSubject ? Weir.inputs(element) : Wall.inputs(element),
              formation);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
    subject.files.put("solved", solution.data());
    subject.files.put("formation", formation);
    for (var store : solution.storeFiles()) {
      subject.stores.put(store.name().filename(), store.data());
    }
    return solved;
  }

  /// The cells that the plan of a weir's solve writes, each with its block, air for one it empties.
  static Map<Position, BlockState> planned(Solved solved) {
    return LockSite.planned(solved);
  }

  /// The cells that the plan of a dam's solve writes: those of its sweep and those set one by one.
  Map<Position, BlockState> plannedDam(Solved solved) {
    var planned = new LinkedHashMap<Position, BlockState>();
    List<SolvedCell> set = solved.cells().stream().filter(cell -> cell.part() != null).toList();
    // A solve that takes the dam out has no line, and sets every cell one by one.
    var line = solved.line();
    if (line != null) {
      var lowered =
          (Lowered)
              lowered(
                  StructureForms.forms(
                      line.sweep(), set.stream().filter(cell -> cell.expected() == null).toList()));
      lowered.cells().forEach((at, cell) -> planned.put(at, cell.state()));
    }
    // A guarded cell is a form of its own, which the stand-in does not lower.
    set.stream()
        .filter(cell -> line == null || cell.expected() != null)
        .forEach(cell -> planned.put(cell.at(), cell.part().content()));
    solved.cells().stream()
        .filter(cell -> cell.part() == null)
        .forEach(cell -> planned.put(cell.at(), AIR));
    return planned;
  }

  /// Writes into the world what the plan of an accepted solve writes.
  void build(Solved solved) {
    built.putAll(planned(solved));
  }

  /// Writes the dam of an accepted solve into the world, and says that the dam built it.
  void buildDam(Solved solved) {
    plannedDam(solved)
        .forEach((at, state) -> {
          built.put(at, state);
          if (state.equals(AIR)) {
            builders.remove(at);
          } else {
            builders.put(at, new Builder(DYKE, false));
          }
        });
  }

  /// What the Engine says loses its support, whatever a plan takes.
  List<Position> stranded = List.of();

  /// Puts a block in a cell of the world as it now is, as the game or a player does.
  void put(Position at, BlockState state) {
    built.put(at, state);
  }

  /// Digs the channels that the design has and the world does not, as an earthwork does.
  void dig() {
    channels.replaceAll((_, one) ->
        new LockSite.Channel(one.points(), one.width(), one.level(), one.depth(), true));
  }

  /// The water of the box from one corner to the other once it has run, by the game's rules.
  GameWater flooded(Position from, Position to) {
    return GameWater.run(this::now, from, to);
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
    for (LockSite.Channel channel : channels.values()) {
      if (channel.dug()
          && channel.covers(at.x(), at.z())
          && at.y() > channel.level() - channel.depth()) {
        return at.y() <= channel.level() ? WATER : AIR;
      }
    }
    return at.y() <= ground.applyAsLong(at.x(), at.z()) ? STONE : AIR;
  }

  /// What the weir is solved from, as the solver and the lowerer take it.
  SolvedInputs inputs() {
    return Weir.inputs(element(SPILL, weir, weirSubject.files));
  }

  /// The record of the weir as it has never been built.
  StructureRecord record() {
    return StructureRecord.open(problem(weirSubject));
  }

  private Problem problem(Subject subject) {
    Map<String, Element> named = TypeText.read(TypeSources.library() + types);
    Element structure = element(subject.name, subject.members, subject.files);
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
              case "peers" -> peers(((Name) arguments[0]).text(), named);
              case "namedBy" -> List.of();
              case "outgoing" -> outgoing((DesignLink) arguments[0]);
              case "bounds" -> bounds;
              case "stranded" -> stranded;
              case "builders" -> builtBy((List<?>) arguments[0]);
              case "firstBlocks" -> asMade((List<?>) arguments[0]);
              case "storeFile" -> storeFile(subject, (StoreName) arguments[0]);
              case "defaultBlockState" -> throw new UnsupportedOperationException(name);
              case "protections" -> protections;
              case "setting" -> none;
              case "world" -> snapshot();
              case "lower" -> relaid.apply(lowered(arguments[0]));
              default -> throw new AssertionError(name);
            });
  }

  /// A store of the element that asks, or of the weir where the store's name says so, which a dam
  /// reads to take back the weir's cells.
  private Optional<ByteBuffer> storeFile(Subject asking, StoreName store) {
    Subject owner = store.owner().filter(SPILL::equals).isPresent() ? weirSubject : asking;
    return Optional.ofNullable(owner.stores.get(store.filename())).map(ByteBuffer::duplicate);
  }

  /// The channel that an element names, as the Engine gives what the design writes of it.
  private List<DesignRow> outgoing(DesignLink link) {
    if (!link.subject().has(link.reference())) {
      return List.of();
    }
    Name named = link.subject().element(link.reference());
    LockSite.Channel channel = channels.get(named.text());
    if (channel == null) {
      return List.of();
    }
    Map<Name, DesignValue> written =
        Map.of(
            new Name("shape"), new DesignValue.Word(new Name("channel")),
            new Name("points"), new DesignValue.Positions(channel.points()),
            new Name("width"), new DesignValue.IntegerValue(channel.width()),
            new Name("level"), new DesignValue.IntegerValue(channel.level()),
            new Name("depth"), new DesignValue.IntegerValue(channel.depth()));
    return List.of(
        new DesignRow(
            link.component(), link.kind(), named, link.reference(), List.of(), false, written));
  }

  private Map<Position, Builder> builtBy(List<?> positions) {
    var answered = new LinkedHashMap<Position, Builder>();
    positions.stream()
        .map(Position.class::cast)
        .filter(builders::containsKey)
        .forEach(at -> answered.put(at, builders.get(at)));
    return answered;
  }

  /// The first block of a cell is the one that the site makes there.
  private Map<Position, BlockState> asMade(List<?> positions) {
    var answered = new LinkedHashMap<Position, BlockState>();
    positions.stream().map(Position.class::cast).forEach(at -> answered.put(at, made(at)));
    return answered;
  }

  /// The elements of a kind as the Engine gives them to a solver: all of them but the target.
  private List<Element> peers(String kind, Map<String, Element> types) {
    return switch (kind) {
      case "weir" -> weirs();
      case "wall" -> dam.isEmpty() ? List.of() : List.of(element(DYKE, dam, Map.of()));
      case "wall_type", "weir_type" -> List.copyOf(types.values());
      default -> throw new AssertionError(kind);
    };
  }

  private List<Element> weirs() {
    var found = new ArrayList<Element>();
    if (!weir.isEmpty()) {
      found.add(element(SPILL, weir, Map.of()));
    }
    others.forEach((name, members) -> found.add(element(new Name(name), members, Map.of())));
    return found;
  }

  private Element other(String name, Map<String, Element> types) {
    LockSite.Channel channel = channels.get(name);
    if (channel != null) {
      var members = new HashMap<String, Object>();
      members.put("shape", 1);
      members.put("points", channel.points());
      members.put("width", channel.width());
      members.put("level", channel.level());
      members.put("depth", channel.depth());
      return element(new Name(name), members, Map.of());
    }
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
  private Lowering lowered(Object argument) {
    var forms = (List<Form>) argument;
    if (!forms.isEmpty() && forms.getFirst() instanceof Form.Sweep) {
      var lowered = (Lowered) BridgeSite.lower(forms);
      var cells = new LinkedHashMap<Position, LoweredCell>(lowered.cells());
      // The stand-in's own lowering keeps the block of a part.
      cells.replaceAll((_, cell) ->
          cell.part().map(part -> new LoweredCell(part.content(), cell.part())).orElse(cell));
      return new Lowered(cells, lowered.slots());
    }
    var cells = new LinkedHashMap<Position, LoweredCell>();
    for (Form form : forms) {
      if (form instanceof Form.Cells laid) {
        laid.parts()
            .forEach(
                (at, part) -> cells.put(at, new LoweredCell(part.content(), Optional.of(part))));
      }
    }
    return new Lowered(cells, Map.of());
  }

  private Kit kit() {
    return proxy(
        Kit.class,
        (name, arguments) ->
            switch (name) {
              case "name" -> new Name("test");
              case "hasSection" -> ((Name) arguments[0]).text().equals("weir");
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
            return name.equals(DYKE) ? TypeSite.kit() : kit();
          }
          Optional<Object> file = fileAnswer(asked, arguments, saved);
          if (file.isPresent()) {
            return file.get();
          }
          if (asked.equals("numberOrDefault")) {
            return members.getOrDefault("max_grade", new Rational(1, 6));
          }
          String member =
              arguments[0] instanceof Member declared
                  ? declared.name().text()
                  : ((Name) arguments[0]).text();
          if (asked.equals("elementOrDefault") && !members.containsKey(member)) {
            return new Name(name.equals(DYKE) ? "std_retaining" : "std_weir");
          }
          return answer(asked, members, member, arguments);
        });
  }

  /// What an element says of its saved files, empty where the question is of something else.
  private static Optional<Object> fileAnswer(
      String asked, Object[] arguments, Map<String, ByteBuffer> saved) {
    if (asked.equals("has")
        && arguments[0] instanceof Name file
        && saved.containsKey(file.text())) {
      return Optional.of(true);
    }
    if (!asked.equals("dataFile")) {
      return Optional.empty();
    }
    ByteBuffer file = saved.get(((Name) arguments[0]).text());
    if (file == null) {
      throw new IllegalStateException("nothing is saved");
    }
    return Optional.of(file.duplicate());
  }

  private static Object answer(
      String asked, Map<String, Object> members, String member, Object[] arguments) {
    Object value = members.get(member);
    return switch (asked) {
      case "has" -> value != null;
      case "elementOrDefault" -> new Name((String) value);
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
