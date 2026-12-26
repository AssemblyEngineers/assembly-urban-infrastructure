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
  private final Map<String, String> settings = new LinkedHashMap<>(Map.of("name", "made"));
  private final Set<String> elements = new java.util.HashSet<>();
  private Box bounds = box(-32, -64, -32, 63, 64, 31);
  private Box surveyed = box(0, -8, -8, 40, 16, 8);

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

  SurveySite surveyed(Box box) {
    surveyed = box;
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

  static Job job() {
    return fake(Job.class, (proxy, method, arguments) -> false);
  }

  SurveyProblem problem() {
    return fake(
        SurveyProblem.class,
        (proxy, method, arguments) ->
            switch (method.getName()) {
              case "boxes" -> List.of(surveyed);
              case "bounds" -> bounds;
              case "settings" -> record();
              case "world" -> world();
              case "setting" -> unwritten();
              case "hasElement" -> elements.contains(((Name) arguments[0]).text());
              case "hasDataFile" -> false;
              case "defaultBlockState" -> usual((String) arguments[0]);
              default -> throw new UnsupportedOperationException(method.getName());
            });
  }

  private Optional<BlockState> usual(String block) {
    if (unknown.contains(block)) {
      return Optional.empty();
    }
    return Optional.of(new BlockState(block, properties(block)));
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
          BlockState state = blocks.getOrDefault(at, new BlockState("minecraft:air", Map.of()));
          return method.getName().equals("block") ? state.block() : state;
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

  private static Setting unwritten() {
    return fake(Setting.class, (proxy, method, arguments) -> false);
  }

  private static <T> T fake(Class<T> type, InvocationHandler handler) {
    return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
  }
}
