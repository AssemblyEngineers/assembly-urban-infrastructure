package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import earthworks.authoring.Refusal;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// A solve whose target is a structure called `arch`, over a site with a road called `road`. A
/// member is held exactly when the map names it, as the Engine answers for optional members.
final class TestStructure {
  static final Name ARCH = new Name("arch");
  static final Name ROAD = new Name("road");
  static final Box SITE = new Box(new Position(-64, 0, -64), new Position(63, 127, 63));

  private TestStructure() {}

  static Problem problem(Map<String, Object> structure) {
    return problem(structure, Map.of(), List.of());
  }

  static Problem problem(
      Map<String, Object> structure, Map<String, Object> road, List<Box> protections) {
    return problem(structure, road, protections, SITE);
  }

  static Problem problem(
      Map<String, Object> structure, Map<String, Object> road, List<Box> protections, Box bounds) {
    Element target = element(ARCH, structure);
    Element host = element(ROAD, road);
    return (Problem)
        Proxy.newProxyInstance(
            Problem.class.getClassLoader(),
            new Class<?>[] {Problem.class},
            (_, method, arguments) ->
                switch (method.getName()) {
                  case "element" -> target;
                  case "bounds" -> bounds;
                  case "protections" -> protections;
                  case "named" -> {
                    assertEquals(ROAD, arguments[0]);
                    yield host;
                  }
                  default -> throw new AssertionError(method.getName());
                });
  }

  static Element element(Name name, Map<String, Object> members) {
    return (Element)
        Proxy.newProxyInstance(
            Element.class.getClassLoader(),
            new Class<?>[] {Element.class},
            (_, method, arguments) -> {
              if (method.getName().equals("name")) {
                return name;
              }
              if (method.getName().equals("elementOrDefault")) {
                // No element member of this fake has a default, as for one that it leaves out.
                Object named = members.get(((Member) arguments[0]).name().text());
                if (named == null) {
                  throw new IllegalArgumentException("the member is unset and has no default");
                }
                return named;
              }
              if (method.getName().equals("numberOrDefault")) {
                // max_grade is the one number with a default.
                String member = ((Member) arguments[0]).name().text();
                return members.getOrDefault(member, new Rational(1, 6));
              }

              Object value = members.get(((Name) arguments[0]).text());
              if (method.getName().equals("has")) {
                return value != null;
              }
              if (value == null) {
                throw new IllegalStateException("the design left the member out");
              }
              return switch (method.getName()) {
                case "count" -> ((List<?>) value).size();
                case "record" -> record((Box) ((List<?>) value).get((int) arguments[1]));
                // A solve reads each saved file from its start.
                default -> value instanceof ByteBuffer file ? file.duplicate() : value;
              };
            });
  }

  private static RecordValue record(Box box) {
    return (RecordValue)
        Proxy.newProxyInstance(
            RecordValue.class.getClassLoader(),
            new Class<?>[] {RecordValue.class},
            (_, _, arguments) -> {
              assertEquals(new Name("box"), arguments[0]);
              return box;
            });
  }

  static Box box(long x, long y, long z, long toX, long toY, long toZ) {
    return new Box(new Position(x, y, z), new Position(toX, toY, toZ));
  }

  static StopSubject subject(String member) {
    return new StopSubject(ARCH, new Name(member));
  }

  static StopSubject subject(String member, int entry) {
    return new StopSubject(ARCH, new Name(member), entry);
  }

  /// Holds the whole outcome of a refusal: its reason, the box and the member it names.
  static void assertStop(Refusal refusal, String reason, Box box, Optional<StopSubject> subject) {
    Stopped stopped = refusal.stopped();

    assertEquals(reason, stopped.summary());
    assertEquals(List.of(new Stop(reason, box, subject)), stopped.stops());
  }
}
