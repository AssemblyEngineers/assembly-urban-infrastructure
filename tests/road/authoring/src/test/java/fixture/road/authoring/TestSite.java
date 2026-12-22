package fixture.road.authoring;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import earthworks.authoring.Formation;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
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
  private boolean captured = true;

  TestSite(List<Position> line, long width) {
    members.put("line", line);
    members.put("width", width);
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

  TestSite withoutCapture() {
    captured = false;
    return this;
  }

  Outcome solve() {
    Problem problem =
        proxy(
            Problem.class,
            (method, _) ->
                switch (method) {
                  case "element" -> element();
                  case "bounds" -> bounds;
                  case "world" -> world();
                  default -> throw new UnsupportedOperationException(method);
                });
    Job job = proxy(Job.class, (method, _) -> method.equals("cancelled") ? false : null);

    return new RoadSolver().solve(problem, job);
  }

  /// The one stop of a solve that was refused.
  Stop stop() {
    Stopped stopped = assertInstanceOf(Stopped.class, solve());
    return stopped.stops().getFirst();
  }

  /// The formation rows of a solve that was not refused.
  List<Formation.Row> rows() {
    Solution solution = assertInstanceOf(Solution.class, solve(), () -> solve().toString());
    return Formation.decode(solution.data()).rows();
  }

  private Element element() {
    return proxy(
        Element.class,
        (method, arguments) -> {
          if (method.equals("name")) {
            return new Name("road");
          }

          Object value = members.get(((Name) arguments[0]).text());
          return method.equals("has") ? value != null : value;
        });
  }

  private SnapshotWorld world() {
    return proxy(
        SnapshotWorld.class,
        (method, arguments) -> {
          if (!method.equals("blockState")) {
            throw new UnsupportedOperationException(method);
          }
          if (!captured) {
            throw new IllegalStateException("no captured cell");
          }

          var column = new Position((int) arguments[0], 0, (int) arguments[2]);
          int top = tops.getOrDefault(column, GROUND);
          String block = (int) arguments[1] <= top ? "minecraft:dirt" : "minecraft:air";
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
