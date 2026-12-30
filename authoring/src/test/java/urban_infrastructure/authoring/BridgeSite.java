package urban_infrastructure.authoring;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.DesignLink;
import org.assemblyengine.authoring.api.DesignRow;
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
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;

/// A site with one bridge called `arch`, a road called `road` and the built-in types, for solving
/// the bridge whole. The world is rock under a height that a test gives, and a block it names
/// elsewhere. The deck of a line at height 64 is a row of blocks at that height.
final class BridgeSite {
  static final Box BOUNDS = new Box(new Position(-64, 0, -64), new Position(191, 127, 63));

  /// The members the design writes. A list of positions, a number as a `Long`, a name as text.
  final Map<String, Object> bridge = new HashMap<>();

  final Map<String, Object> road = new HashMap<>();

  /// A second element like the road, called `lane` unless a test calls it something else.
  final Map<String, Object> lane = new HashMap<>();

  String laneName = "lane";

  /// The members of the other elements of the structure's kind, by name.
  final Map<String, Map<String, Object>> peers = new java.util.TreeMap<>();

  /// Tunnel neighbors with their own design, or with the named lane's solved blocks.
  final Map<String, Map<String, Object>> tunnelPeers = new java.util.TreeMap<>();

  final List<String> tunnels = new ArrayList<>();

  /// How the forms of a solve become cells. The stand-in lays level straight lines only.
  Function<List<Form>, Lowering> engine = BridgeSite::lower;

  /// The design text of the types that the site has.
  String types = TypeSources.library();

  /// What the solve gets in place of what was lowered.
  java.util.function.UnaryOperator<Lowering> relaid = lowered -> lowered;

  final Map<String, Long> settings = new HashMap<>();

  /// The blocks that the site lists in `extra_natural`.
  final List<String> extraNatural = new ArrayList<>();

  final Map<Position, String> blocks = new HashMap<>();

  /// The blocks with states of their own, such as the halves of a tall plant.
  final Map<Position, BlockState> plants = new HashMap<>();

  /// What the kit's file is, so that a test can give another.
  String kitFile = "kit";

  /// What the carried element has saved, so that a test can have it solved again.
  String hostSaved = "";

  /// What the type has saved, so that a test can have it changed under the same name.
  String typeSaved = "";

  /// The blocks that accepted plans have written, with their states.
  private final Map<Position, BlockState> built = new HashMap<>();

  /// What accepted plans last wrote in each cell that they changed, as the Engine's index has it.
  private final Map<Position, BlockState> wrote = new HashMap<>();

  /// Whether the Engine has the receipts that it tells the bridge's own blocks from.
  boolean receipts = true;

  /// The cells asked about as the bridge's own, a list for each question.
  final List<List<Position>> askedOwn = new ArrayList<>();

  /// The properties that the Engine's lowering gives a block beyond what the kit says, by id. A
  /// part of such a block lowers to it, where the others lower to a stand-in.
  final Map<String, Map<String, String>> defaults = new HashMap<>();

  /// The sections and roles that the kit is without.
  String[] lacking = {};

  /// The solved files that the bridge has, by member.
  final Map<String, ByteBuffer> files = new HashMap<>();

  /// The blocks that the Engine says the cells taken and the blocks put would leave on nothing.
  BiFunction<List<Position>, Map<Position, BlockState>, List<Position>> stranded =
      (_, _) -> List.of();

  /// The bridge's own store, by file name.
  final Map<String, ByteBuffer> stores = new HashMap<>();

  /// The same for the road.
  final Map<String, ByteBuffer> roadFiles = new HashMap<>();

  /// And for the lane.
  final Map<String, ByteBuffer> laneFiles = new HashMap<>();

  final List<Box> protections = new ArrayList<>();

  /// The boxes that hold for a new element, even those that let the target through.
  final List<Box> newProtections = new ArrayList<>();

  /// The cells of the world that a solve has read.
  final Set<Position> read = new HashSet<>();

  /// The height of the highest ground in a column, by x and z.
  java.util.function.LongBinaryOperator ground = (_, _) -> 40;

  /// The block the ground is of.
  String rock = "minecraft:stone";

  /// The cells that another element of the design built, as the Engine answers for them.
  final Map<Position, Builder> builders = new HashMap<>();

  /// The block that stood in a cell before the design first built there, as the Engine tells it.
  final Map<Position, BlockState> firstBlocks = new HashMap<>();

  /// The cells asked about, a list for each question.
  final List<List<Position>> asked = new ArrayList<>();

  /// The elements that name this one in a member, by the member.
  final Map<String, List<Name>> namers = new HashMap<>();

  /// The members that a solve asked for the namers of.
  final Set<String> namersAsked = new HashSet<>();

  /// Elements visible only through the caller's peer queries, not by direct reference.
  final Set<Name> hidden = new HashSet<>();

  /// The site's bounds, which are also what the snapshot holds unless `captured` is given.
  Box bounds = BOUNDS;

  /// What the snapshot holds where it is more than the site, or null.
  Box captured;

  /// A bridge 3 wide on a straight path at height 64 toward +x.
  static BridgeSite straight(String type, long length) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(length, 64, 0)));
    site.bridge.put("width", 3L);
    site.bridge.put("type", type);
    return site;
  }

  /// Rock that falls 1 for each block from both ends of a line, down to a floor at 40.
  BridgeSite valley(long length) {
    ground = (x, _) -> Math.max(40, Math.max(63 - x, 63 - (length - x)));
    return this;
  }

  Outcome solve() {
    return new StructureSolver(Bridge.KIND, BridgeStructure::read).solve(problem(), null);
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

  /// Takes a solve as an editor does: its solved files and its store are the bridge's from now on.
  /// Returns the solved file.
  Solved accept(Solution solution) {
    ByteBuffer formation = solution.others().getFirst().data();
    Solved solved;
    try {
      solved =
          Solved.read(
              solution.data(), StructureRoles.ALL, Bridge.inputs(problem().element()), formation);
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

  /// Writes into the world what the plan of an accepted solve writes.
  void build(Solved solved) {
    build(solved, _ -> true);
  }

  /// Writes what a plan writes in the cells that `applied` takes, as a plan applied in part.
  void build(Solved solved, Predicate<Position> applied) {
    var laid = solved.cells().stream().filter(cell -> cell.expected() == null).toList();
    // A bridge that is taken out has no line, and lays nothing.
    if (solved.line() != null) {
      var lowered = (Lowered) asLowered(StructureForms.forms(solved.line().sweep(), laid));
      lowered
          .cells()
          .forEach((at, cell) -> {
            if (applied.test(at)) {
              cell.part().ifPresent(part -> write(at, cell.state()));
            }
          });
    }
    for (SolvedCell cell : solved.cells()) {
      if (cell.expected() == null || !applied.test(cell.at())) {
        continue;
      }
      assert state(cell.at()).block().equals(cell.expected().block()) : cell.at();
      write(
          cell.at(),
          cell.part() == null ? new BlockState("minecraft:air", Map.of()) : cell.part().content());
    }
  }

  private void write(Position at, BlockState state) {
    if (!state(at).equals(state)) {
      wrote.put(at, state);
    }
    built.put(at, state);
  }

  /// Puts a block in a cell of the world as it now is, as the game or a player does.
  void put(Position at, BlockState state) {
    built.put(at, state);
  }

  /// Puts a block in a cell as one that the last applied plan wrote there.
  void wroteAs(Position at, BlockState state) {
    built.put(at, state);
    wrote.put(at, state);
  }

  /// Gives every cell back to the world as it was made.
  void rollBack() {
    built.clear();
  }

  /// The block in a cell of the world as it now is.
  BlockState now(Position at) {
    return state(at);
  }

  /// Forgets what a plan wrote in a cell, as when somebody breaks it and puts another there.
  void demolish(Position at) {
    built.remove(at);
  }

  /// The block of every cell that differs from the world as it was made, by its position.
  Map<Position, String> changes() {
    var changes = new HashMap<Position, String>();
    built.forEach((at, state) -> {
      BlockState plant = plants.get(at);
      String was = plant != null ? plant.block() : made(at.x(), at.y(), at.z());
      if (!state.block().equals(was)) {
        changes.put(at, state.block());
      }
    });
    return changes;
  }

  private BlockState state(Position at) {
    BlockState written = built.getOrDefault(at, plants.get(at));
    return written != null ? written : new BlockState(made(at.x(), at.y(), at.z()), Map.of());
  }

  String block(long x, long y, long z) {
    return state(new Position(x, y, z)).block();
  }

  private String made(long x, long y, long z) {
    String named = blocks.get(new Position(x, y, z));
    if (named != null) {
      return named;
    }
    return y <= ground.applyAsLong(x, z) ? rock : "minecraft:air";
  }

  /// The design as the solver reads it before the bridge is ever built.
  BridgeDesign design() {
    Problem problem = problem();
    return BridgeDesign.read(problem, problem.world());
  }

  /// A crossing whose roadway is known but which writes no blocks off it.
  static ByteBuffer emptyRoadway(String name) {
    var inputs = new SolvedInputs(new Name(name), SolvedExample.digest(1));
    return SolvedWriter.write(1, inputs, null, null, List.of());
  }

  /// Try the same design as a new bridge, with its own keep boxes supplied by the caller.
  TypeSupports.Settled trial() {
    BridgeDesign design = design();
    var named =
        design.crossed().stream()
            .filter(one -> !design.carries(one.name()) && one.kind() != Supports.Below.Kind.BLOCKS)
            .toList();
    return TypeSupports.of(design.type(), design.request())
        .settle(
            design.problem(),
            design.problem().world(),
            design.hostSet(),
            named,
            design.inWater(),
            peers.keySet().stream().map(Name::new).collect(Collectors.toSet()),
            Optional.empty());
  }

  Problem problem() {
    return problem(false, false);
  }

  /// The road can name a bridge but cannot ask for its kind's peers.
  Problem roadProblem() {
    return problem(true, false);
  }

  /// The road's own problem, with independent protection and incoming-link reads.
  Problem hostProblem() {
    return problem(true, true);
  }

  final List<DesignLink> incoming = new ArrayList<>();
  final List<DesignRow> neighbors = new ArrayList<>();

  private Problem problem(boolean roadCaller, boolean hideOverhead) {
    Map<String, Element> named = TypeText.read(types);
    Element structure = element("arch", bridge, files);
    Element host = element("road", road, roadFiles);
    Element other = element(laneName, lane, laneFiles);
    Setting none = setting(null);
    return proxy(
        Problem.class,
        (name, arguments) ->
            switch (name) {
              case "element" -> roadCaller ? host : structure;
              case "incoming" -> {
                var link = (DesignLink) arguments[0];
                incoming.add(link);
                yield neighbors.stream().filter(row -> row.kind().equals(link.kind())).toList();
              }
              case "named" -> {
                Name requested = (Name) arguments[0];
                if (hidden.contains(requested)) {
                  throw new IllegalArgumentException("Unknown element: " + requested.text());
                }
                String wanted = requested.text();
                if (hideOverhead && wanted.equals(laneName)) {
                  throw new AssertionError("The host cannot read the overhead element.");
                }
                yield switch (wanted) {
                  case "road" -> host;
                  default -> wanted.equals(laneName) ? other : named.get(wanted);
                };
              }
              case "peers" -> {
                if (roadCaller) {
                  throw new AssertionError("The road cannot ask for structure peers");
                }
                yield switch (((Name) arguments[0]).text()) {
                  case "tunnel_type" -> List.copyOf(named.values());
                  case "tunnel" -> {
                    var elements = new ArrayList<Element>();
                    tunnelPeers.forEach(
                        (key, members) -> elements.add(element(key, members, Map.of())));
                    for (String tunnel : tunnels) {
                      elements.add(tunnel.equals("road") ? host : other);
                    }
                    yield elements;
                  }
                  default -> peerElements().toList();
                };
              }
              case "bounds" -> bounds;
              case "stranded" ->
                  stranded.apply(
                      ((List<?>) arguments[0]).stream().map(Position.class::cast).toList(),
                      arguments.length > 1 ? states(arguments[1]) : Map.of());
              case "storeFile" ->
                  java.util.Optional.ofNullable(stores.get(((StoreName) arguments[0]).filename()))
                      .map(ByteBuffer::duplicate);
              // As on a host without a registry, which Earthworks' history allows.
              case "defaultBlockState" -> throw new UnsupportedOperationException(name);
              case "protections" -> protections;
              case "protectionsForNewElement" -> newProtections;
              case "setting" -> {
                String asked = ((Name) arguments[1]).text();
                if (asked.equals("extra_natural")) {
                  yield listed();
                }
                // A solver of any kind asks for a setting of this component by the name of its
                // group.
                yield ((Name) arguments[0]).text().equals("urban_infrastructure")
                    ? setting(cleared(asked))
                    : none;
              }
              case "world" -> snapshot();
              case "lower" -> asLowered(forms(arguments[0]));
              case "namedBy" -> named((Name) arguments[0]);
              case "builders" -> answered((List<?>) arguments[0]);
              case "ownBlocks" -> own((List<?>) arguments[0]);
              case "firstBlocks" -> first((List<?>) arguments[0]);
              default -> throw new AssertionError(name);
            });
  }

  private long cleared(String setting) {
    return settings.getOrDefault(setting, setting.equals("clear_over_road") ? 4L : 6L);
  }

  private List<Name> named(Name member) {
    namersAsked.add(member.text());
    return namers.getOrDefault(member.text(), List.of());
  }

  private Map<Position, Builder> answered(List<?> positions) {
    List<Position> cells = positions.stream().map(Position.class::cast).toList();
    asked.add(cells);
    var answered = new LinkedHashMap<Position, Builder>();
    cells.stream().filter(builders::containsKey).forEach(at -> answered.put(at, builders.get(at)));
    return answered;
  }

  private Map<Position, BlockState> first(List<?> positions) {
    var first = new LinkedHashMap<Position, BlockState>();
    positions.stream()
        .map(Position.class::cast)
        .filter(firstBlocks::containsKey)
        .forEach(at -> first.put(at, firstBlocks.get(at)));
    return first;
  }

  private Set<Position> own(List<?> positions) {
    List<Position> cells = positions.stream().map(Position.class::cast).toList();
    askedOwn.add(cells);
    return cells.stream()
        .filter(at -> receipts && state(at).equals(wrote.get(at)))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private Stream<Element> peerElements() {
    return peers.entrySet().stream().map(peer -> element(peer.getKey(), peer.getValue(), Map.of()));
  }

  @SuppressWarnings("unchecked")
  private static Map<Position, BlockState> states(Object argument) {
    return (Map<Position, BlockState>) argument;
  }

  @SuppressWarnings("unchecked")
  private static List<Form> forms(Object argument) {
    return (List<Form>) argument;
  }

  private SnapshotWorld snapshot() {
    return proxy(
        SnapshotWorld.class,
        (name, arguments) -> {
          var at =
              new Position((Integer) arguments[0], (Integer) arguments[1], (Integer) arguments[2]);
          if (!HostLine.contains(captured == null ? bounds : captured, at)) {
            throw new IllegalStateException("not captured");
          }
          read.add(at);
          BlockState state = state(at);
          return switch (name) {
            case "blockState" -> state;
            case "block" -> state.block();
            case "hasBlockEntity" -> false;
            default -> throw new AssertionError(name);
          };
        });
  }

  /// What this site's lowering gives for forms.
  Lowering asLowered(List<Form> forms) {
    Lowering lowering = engine.apply(forms);
    if (lowering instanceof Lowered lowered) {
      var cells = new LinkedHashMap<Position, LoweredCell>(lowered.cells());
      cells.replaceAll((_, cell) -> withDefaults(cell));
      lowering = new Lowered(cells, lowered.slots());
    }
    return relaid.apply(lowering);
  }

  private LoweredCell withDefaults(LoweredCell cell) {
    BlockState content = cell.part().map(part -> part.content()).orElse(null);
    if (content == null || !defaults.containsKey(content.block())) {
      return cell;
    }
    var properties = new HashMap<String, String>(defaults.get(content.block()));
    properties.putAll(content.properties());
    return new LoweredCell(new BlockState(content.block(), properties), cell.part());
  }

  /// The cells of the sweep's sections and of the cells beside it, and the points of its slots.
  static Lowering lower(List<Form> forms) {
    // A stamp alone turns a part of the kit, as a conduit does for a shaft.
    if (forms.getFirst() instanceof Form.Stamp stamp
        && stamp.origin() instanceof Anchor.At anchor) {
      Part part = stamp.parts().values().iterator().next();
      return new Lowered(
          Map.of(anchor.position(), new LoweredCell(part.content(), java.util.Optional.of(part))),
          Map.of());
    }
    if (forms.getFirst() instanceof Form.Cells cells) {
      var lowered = new LinkedHashMap<Position, LoweredCell>();
      cells
          .parts()
          .forEach((at, part) ->
              lowered.put(at, new LoweredCell(part.content(), java.util.Optional.of(part))));
      return new Lowered(lowered, Map.of());
    }
    var sweep = (Form.Sweep) forms.getFirst();
    Function<List<Form>, Lowering> engine = TypeSite.engine();
    var bare =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            sweep.profile(),
            List.of(),
            sweep.keys(),
            sweep.braces());
    var cells =
        new LinkedHashMap<Position, LoweredCell>(((Lowered) engine.apply(List.of(bare))).cells());
    for (Form form : forms.subList(1, forms.size())) {
      ((Form.Cells) form)
          .parts()
          .forEach((at, part) ->
              cells.put(at, new LoweredCell(part.content(), java.util.Optional.of(part))));
    }
    var slots =
        sweep.slots().isEmpty()
            ? Map.<Name, org.assemblyengine.authoring.api.LoweredSlot>of()
            : ((Lowered) engine.apply(forms)).slots();
    return new Lowered(cells, slots);
  }

  private Element element(String name, Map<String, Object> members, Map<String, ByteBuffer> saved) {
    return proxy(
        Element.class,
        (asked, arguments) -> {
          if (asked.equals("name") && arguments == null) {
            return new Name(name);
          }
          if (asked.equals("digest")) {
            return digest(members.toString());
          }
          if (asked.equals("kitOrDefault")) {
            return TypeSite.kit(lacking);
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
          if (asked.equals("setting")) {
            return setting(cleared(((Name) arguments[0]).text()));
          }
          if (asked.equals("numberOrDefault")) {
            return members.getOrDefault("max_grade", StructureMembers.DEFAULT_MAX_GRADE);
          }
          if (asked.equals("record")) {
            var records = (List<?>) members.get(((Name) arguments[0]).text());
            return record(records.get((Integer) arguments[1]));
          }
          String member =
              arguments[0] instanceof Member declared
                  ? declared.name().text()
                  : ((Name) arguments[0]).text();
          return answer(asked, members, member, arguments);
        });
  }

  /// A record that is a box, or the fields of a record by name.
  private static RecordValue record(Object record) {
    return proxy(
        RecordValue.class,
        (_, field) ->
            record instanceof Map<?, ?> fields ? fields.get(((Name) field[0]).text()) : record);
  }

  @SuppressWarnings("unchecked")
  private Object answer(
      String asked, Map<String, Object> members, String member, Object[] arguments) {
    Object value = members.get(member);
    return switch (asked) {
      case "has" -> value != null;
      case "elementOrDefault" -> new Name(value == null ? "std_piers" : (String) value);
      case "dataFileDigest" -> digest(kitFile);
      case "digestOf" ->
          digest(
              member
                  + members.get(member)
                  + arguments.length
                  + (member.equals("carries") ? hostSaved : "")
                  + (member.equals("type") ? typeSaved : ""));
      case "count" -> value == null ? 0 : ((List<?>) value).size();
      default -> {
        if (value == null) {
          throw new IllegalStateException("the design left out " + member);
        }
        yield switch (asked) {
          case "positions", "integers" -> value;
          case "integer" -> value;
          case "choice" -> (Integer) value;
          case "name" -> new Name((String) value);
          case "element" ->
              new Name(
                  arguments.length == 2
                      ? ((List<String>) value).get((Integer) arguments[1])
                      : (String) value);
          default -> throw new AssertionError(asked);
        };
      }
    };
  }

  private Setting listed() {
    return proxy(
        Setting.class,
        (name, arguments) ->
            switch (name) {
              case "has" -> !extraNatural.isEmpty();
              case "count" -> extraNatural.size();
              case "record" ->
                  proxy(RecordValue.class, (_, _) -> extraNatural.get((Integer) arguments[0]));
              default -> throw new AssertionError(name);
            });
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
      var sha = java.security.MessageDigest.getInstance("SHA-256");
      return ByteBuffer.wrap(sha.digest(of.getBytes(StandardCharsets.UTF_8))).asReadOnlyBuffer();
    } catch (java.security.NoSuchAlgorithmException missing) {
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
