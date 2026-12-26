package urban_infrastructure.authoring.copy;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.SurveyDeclaration;
import org.assemblyengine.authoring.api.SurveyOutcome;
import org.assemblyengine.authoring.api.SurveyProblem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// A site as a survey sees one: the blocks of its world, air elsewhere, and the box surveyed.
final class SurveySite {
  private final Map<Position, BlockState> blocks = new LinkedHashMap<>();
  private final Set<String> unknown = new java.util.HashSet<>();
  private final Set<String> undescribed = new java.util.HashSet<>();
  private final Set<Position> holding = new java.util.HashSet<>();
  private final List<String> extraNatural = new ArrayList<>();
  private final Map<String, Long> clearances =
      new java.util.HashMap<>(Map.of("clear_over_water", 6L, "clear_over_road", 4L));
  private final Map<String, String> settings = new LinkedHashMap<>(Map.of("name", "made"));
  private final Set<String> elements = new java.util.HashSet<>();
  private Box bounds = box(-32, -64, -32, 63, 64, 31);
  private List<Box> surveyed = List.of(box(0, -8, -8, 40, 16, 8));
  private Box missing;

  static Box box(long x, long y, long z, long toX, long toY, long toZ) {
    return new Box(new Position(x, y, z), new Position(toX, toY, toZ));
  }

  SurveySite fill(Box box, String block) {
    return fill(box, block, Map.of());
  }

  /// Fills a box with a block that has the given values in place of its default ones.
  SurveySite fill(Box box, String block, Map<String, String> values) {
    var state = new java.util.TreeMap<>(properties("minecraft:" + block));
    state.putAll(values);
    for (long x = box.min().x(); x <= box.max().x(); x++) {
      for (long y = box.min().y(); y <= box.max().y(); y++) {
        for (long z = box.min().z(); z <= box.max().z(); z++) {
          blocks.put(new Position(x, y, z), new BlockState("minecraft:" + block, state));
        }
      }
    }
    return this;
  }

  /// A block that the site's registry does not have.
  SurveySite unknown(String block) {
    unknown.add("minecraft:" + block);
    return this;
  }

  /// A block that no block pack of the site describes.
  SurveySite undescribed(String block) {
    undescribed.add("minecraft:" + block);
    return this;
  }

  /// A place whose block holds data.
  SurveySite holding(Position at) {
    holding.add(at);
    return this;
  }

  /// A block that the site adds to the natural ones.
  SurveySite extraNatural(String block) {
    extraNatural.add("minecraft:" + block);
    return this;
  }

  /// A clear height of the site, `clear_over_water` or `clear_over_road`.
  SurveySite clearance(String name, long blocks) {
    clearances.put(name, blocks);
    return this;
  }

  SurveySite element(String name) {
    elements.add(name);
    return this;
  }

  SurveySite setting(String name, String value) {
    settings.put(name, value);
    return this;
  }

  SurveySite bounded(Box box) {
    bounds = box;
    return this;
  }

  SurveySite surveyed(Box... boxes) {
    surveyed = List.of(boxes);
    return this;
  }

  /// A part of the site that the snapshot does not hold.
  SurveySite without(Box box) {
    missing = box;
    return this;
  }

  /// Runs the registered survey over this site.
  SurveyOutcome survey() {
    return survey(job());
  }

  SurveyOutcome survey(Job job) {
    var declared = new ArrayList<SurveyDeclaration>();
    CopyStyle.register(
        fake(
            AuthoringRegistry.class,
            (proxy, method, arguments) -> {
              declared.add((SurveyDeclaration) arguments[0]);
              return null;
            }));
    return declared.getFirst().surveyor().survey(problem(), job);
  }

  private static boolean within(Box box, Position at) {
    return at.x() >= box.min().x()
        && at.x() <= box.max().x()
        && at.y() >= box.min().y()
        && at.y() <= box.max().y()
        && at.z() >= box.min().z()
        && at.z() <= box.max().z();
  }

  static Job job() {
    return fake(Job.class, (proxy, method, arguments) -> false);
  }

  SurveyProblem problem() {
    return fake(
        SurveyProblem.class,
        (proxy, method, arguments) ->
            switch (method.getName()) {
              case "boxes" -> surveyed;
              case "bounds" -> bounds;
              case "settings" -> record();
              case "world" -> world();
              case "setting" -> setting(((Name) arguments[1]).text());
              case "hasElement" -> elements.contains(((Name) arguments[0]).text());
              case "hasDataFile" -> false;
              case "defaultBlockState" -> usual((String) arguments[0]);
              case "kitTakes" -> takes((BlockState) arguments[0]);
              default -> throw new UnsupportedOperationException(method.getName());
            });
  }

  private Optional<BlockState> usual(String block) {
    if (unknown.contains(block)) {
      return Optional.empty();
    }
    return Optional.of(new BlockState(block, properties(block)));
  }

  /// As the Engine answers: a block that follows its neighbors and that no pack describes is
  /// refused only of a state that leaves such a property out.
  private boolean takes(BlockState state) {
    return !undescribed.contains(state.block())
        || !properties(state.block()).containsKey("shape")
        || state.properties().containsKey("shape");
  }

  /// The default values of the blocks that the tests give some.
  private static Map<String, String> properties(String block) {
    if (block.endsWith("rail")) {
      return Map.of("shape", "north_south");
    }
    if (block.endsWith("_log") || block.endsWith("basalt")) {
      return Map.of("axis", "y");
    }
    return block.endsWith("_stairs")
        ? Map.of("facing", "north", "half", "bottom", "shape", "straight", "waterlogged", "false")
        : Map.of();
  }

  private SnapshotWorld world() {
    return fake(
        SnapshotWorld.class,
        (proxy, method, arguments) -> {
          var at = new Position((int) arguments[0], (int) arguments[1], (int) arguments[2]);
          if (missing != null && within(missing, at)) {
            throw new IllegalStateException("the snapshot does not hold " + at);
          }
          BlockState state = blocks.getOrDefault(at, new BlockState("minecraft:air", Map.of()));
          return switch (method.getName()) {
            case "block" -> state.block();
            case "blockState" -> state;
            case "hasBlockEntity" -> holding.contains(at);
            default -> throw new UnsupportedOperationException(method.getName());
          };
        });
  }

  private RecordValue record() {
    return fake(
        RecordValue.class,
        (proxy, method, arguments) -> {
          String field = ((Name) arguments[0]).text();
          return switch (method.getName()) {
            case "has" -> settings.containsKey(field);
            case "name" -> new Name(settings.get(field));
            case "choice" -> List.of("bridge", "wall", "tunnel").indexOf(settings.get(field));
            default -> throw new UnsupportedOperationException(method.getName());
          };
        });
  }

  private Setting setting(String name) {
    return fake(
        Setting.class,
        (proxy, method, arguments) ->
            switch (method.getName()) {
              case "has" -> name.equals("extra_natural") && !extraNatural.isEmpty();
              case "count" -> extraNatural.size();
              case "record" -> listed(extraNatural.get((int) arguments[0]));
              case "integerOrDefault" -> clearances.get(name);
              default -> throw new UnsupportedOperationException(method.getName());
            });
  }

  private static RecordValue listed(String block) {
    return fake(RecordValue.class, (proxy, method, arguments) -> block);
  }

  private static <T> T fake(Class<T> type, InvocationHandler handler) {
    return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
  }
}
