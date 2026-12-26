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
  private final Map<Position, String> blocks = new LinkedHashMap<>();
  private final Set<String> unknown = new java.util.HashSet<>();
  private final Map<String, String> settings = new LinkedHashMap<>(Map.of("name", "made"));
  private final Set<String> elements = new java.util.HashSet<>();
  private final Box bounds = box(-32, -64, -32, 63, 64, 31);
  private Box surveyed = box(0, -8, -8, 40, 16, 8);

  static Box box(long x, long y, long z, long toX, long toY, long toZ) {
    return new Box(new Position(x, y, z), new Position(toX, toY, toZ));
  }

  SurveySite fill(Box box, String block) {
    for (long x = box.min().x(); x <= box.max().x(); x++) {
      for (long y = box.min().y(); y <= box.max().y(); y++) {
        for (long z = box.min().z(); z <= box.max().z(); z++) {
          blocks.put(new Position(x, y, z), "minecraft:" + block);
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

  SurveySite surveyed(Box box) {
    surveyed = box;
    return this;
  }

  /// Runs the registered survey over this site.
  SurveyOutcome survey() {
    var declared = new ArrayList<SurveyDeclaration>();
    CopyStyle.register(
        fake(
            AuthoringRegistry.class,
            (proxy, method, arguments) -> {
              declared.add((SurveyDeclaration) arguments[0]);
              return null;
            }));
    return declared.getFirst().surveyor().survey(problem(), job());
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
    Map<String, String> properties =
        block.endsWith("rail") ? Map.of("shape", "north_south") : Map.of();
    return Optional.of(new BlockState(block, properties));
  }

  private SnapshotWorld world() {
    return fake(
        SnapshotWorld.class,
        (proxy, method, arguments) -> {
          var at = new Position((int) arguments[0], (int) arguments[1], (int) arguments[2]);
          String block = blocks.getOrDefault(at, "minecraft:air");
          return method.getName().equals("block") ? block : usual(block).orElseThrow();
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
