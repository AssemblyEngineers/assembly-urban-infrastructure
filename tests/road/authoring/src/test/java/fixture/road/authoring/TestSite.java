package fixture.road.authoring;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import earthworks.authoring.Formation;
import fixture.road.SolvedFrom;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// One road over flat ground, as the solver sees it. The top of the ground is at Y 63 unless a
/// column is given another, and every test changes only what it is about.
final class TestSite {
  static final int GROUND = 63;

  Box bounds = new Box(new Position(-8, 0, -8), new Position(63, 127, 63));
  private final Map<String, Object> members = new HashMap<>();
  private final Map<Position, Integer> tops = new HashMap<>();
  private final Set<Position> built = new HashSet<>();
  private boolean captured = true;

  /// The solved member of the last solve that was accepted, or null before any.
  private ByteBuffer saved;

  /// The store files of the last solve that was accepted.
  private final Map<StoreName, ByteBuffer> stores = new HashMap<>();

  /// The rows of the deck's section at and above the surface, and the columns it is short of the
  /// road's width. A kit with no rows has no section.
  private int deckRows = 1;

  private int columnsShort;
  private final long width;

  TestSite(List<Position> line, long width) {
    this.width = width;
    members.put("line", line);
    members.put("width", width);
  }

  /// Moves the road to another line.
  TestSite line(List<Position> line) {
    members.put("line", line);
    return this;
  }

  static Position corner(long x, long y, long z) {
    return new Position(x, y, z);
  }

  TestSite radius(Long... radius) {
    members.put("radius", List.of(radius));
    return this;
  }

  /// Takes a site of another size.
  TestSite bounds(Position min, Position max) {
    bounds = new Box(min, max);
    return this;
  }

  /// Puts the top of one column's ground at another height.
  TestSite ground(int x, int z, int top) {
    tops.put(new Position(x, 0, z), top);
    return this;
  }

  /// Sets a block that somebody built, which is no ground.
  TestSite built(long x, long y, long z) {
    built.add(new Position(x, y, z));
    return this;
  }

  /// Gives the kit a deck section of so many rows, or none with 0.
  TestSite deckRows(int rows) {
    deckRows = rows;
    return this;
  }

  /// Makes the kit's deck section this many columns narrower than the road.
  TestSite columnsShort(int columns) {
    columnsShort = columns;
    return this;
  }

  TestSite withoutCapture() {
    captured = false;
    return this;
  }

  Outcome solve() {
    Problem problem =
        proxy(
            Problem.class,
            (method, arguments) ->
                switch (method) {
                  case "element" -> element();
                  case "bounds" -> bounds;
                  case "world" -> world();
                  // The history of the deck's ground: nothing is saved, and the kit is not laid.
                  case "lower" -> new Lowered(Map.of(), Map.of());
                  case "storeFile" ->
                      Optional.ofNullable(stores.get((StoreName) arguments[0]))
                          .map(ByteBuffer::asReadOnlyBuffer);
                  case "protections" -> List.of();
                  case "stranded" -> List.of();
                  // No block is added to the natural ones.
                  case "setting" ->
                      proxy(
                          Setting.class,
                          (asked, _) ->
                              switch (asked) {
                                case "has" -> false;
                                case "count" -> 0;
                                default -> throw new UnsupportedOperationException(asked);
                              });
                  case "defaultBlockState" -> throw new UnsupportedOperationException(method);
                  default -> throw new UnsupportedOperationException(method);
                });
    Job job = proxy(Job.class, (method, _) -> method.equals("cancelled") ? false : null);

    return new RoadSolver().solve(problem, job);
  }

  /// Accepts the solve, so that the next one reads what it saved.
  TestSite accept() {
    Solution accepted = solution();
    accepted.storeFiles().forEach(file -> stores.put(file.name(), file.data()));
    saved = accepted.others().getFirst().data();
    return this;
  }

  /// The one stop of a solve that was refused.
  Stop stop() {
    Stopped stopped = assertInstanceOf(Stopped.class, solve());
    return stopped.stops().getFirst();
  }

  /// The formation rows of a solve that was not refused.
  List<Formation.Row> rows() {
    return Formation.decode(solution().data()).rows();
  }

  /// The spans of a solve that was not refused, as the road's lowerer reads them.
  List<Form.Span> spans() {
    SolvedMember solved = solution().others().getFirst();
    List<Form> spans = SolvedFrom.spans(solved.data(), element());
    return spans.stream().map(Form.Span.class::cast).toList();
  }

  private Solution solution() {
    return assertInstanceOf(Solution.class, solve(), () -> solve().toString());
  }

  Element element() {
    return proxy(
        Element.class,
        (method, arguments) -> {
          if (method.equals("name")) {
            return new Name("road");
          }
          if (method.equals("digest")) {
            return digest(1);
          }
          if (method.equals("dataFileDigest")) {
            return digest(2);
          }
          if (method.equals("kit")) {
            return kit();
          }
          if (method.equals("dataFile")) {
            return saved.asReadOnlyBuffer();
          }
          if (method.equals("has") && ((Name) arguments[0]).text().equals("solved")) {
            return saved != null;
          }

          Object value = members.get(((Name) arguments[0]).text());
          return method.equals("has") ? value != null : value;
        });
  }

  /// A digest of 32 equal bytes, which stands for that of the members or of the kit.
  private static ByteBuffer digest(int of) {
    var bytes = new byte[32];
    Arrays.fill(bytes, (byte) of);
    return ByteBuffer.wrap(bytes);
  }

  /// A kit that has a deck section of the road's width, or of the shape a test asks for.
  private Kit kit() {
    return proxy(
        Kit.class,
        (method, arguments) ->
            switch (method) {
              case "name" -> new Name("plain");
              case "hasSection" -> deckRows > 0;
              case "section" -> section((KitPainter) arguments[4]);
              default -> throw new UnsupportedOperationException(method);
            });
  }

  private List<Section> section(KitPainter painter) {
    var block = new BlockState("minecraft:stone", Map.of());
    Part part = painter.paint(new Name("deck"), block).orElseThrow();
    var cells = new ArrayList<Section>();
    long half = width / 2;
    for (long across = -half; across <= half - columnsShort; across++) {
      cells.add(new Section(across, 0, deckRows - 1, part, Optional.empty()));
    }
    return cells;
  }

  private SnapshotWorld world() {
    return proxy(
        SnapshotWorld.class,
        (method, arguments) -> {
          if (method.equals("hasBlockEntity")) {
            return false;
          }
          if (!method.equals("blockState")) {
            throw new UnsupportedOperationException(method);
          }
          if (!captured) {
            throw new IllegalStateException("no captured cell");
          }

          var column = new Position((int) arguments[0], 0, (int) arguments[2]);
          var at = new Position((int) arguments[0], (int) arguments[1], (int) arguments[2]);
          int top = tops.getOrDefault(column, GROUND);
          String block = (int) arguments[1] <= top ? "minecraft:dirt" : "minecraft:air";
          if (built.contains(at)) {
            block = "minecraft:stone_bricks";
          }
          return new BlockState(block, Map.of());
        });
  }

  /// What a proxy does with a call, by the method's name.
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
