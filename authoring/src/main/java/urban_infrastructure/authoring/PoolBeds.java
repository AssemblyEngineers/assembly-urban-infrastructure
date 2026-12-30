package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.BiPredicate;
import org.assemblyengine.authoring.api.DesignLink;
import org.assemblyengine.authoring.api.DesignRow;
import org.assemblyengine.authoring.api.DesignValue;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.Weir;

/// The planned beds of the water bodies that the spillways of a dam fall into: the `lower` of each
/// weir that names it, as the design writes it, whether it is dug or not.
///
/// No part of a bed lies below `level - depth`. A dam that ends under that height in the columns of
/// a body so leaves its water open, and reads the same before the body is dug and after it.
///
/// A body that gives no bed or no footprint is left out. The weir that names it says what is wrong.
final class PoolBeds {
  private static final String COMPONENT = "earthworks";
  private static final Name BODY = new Name("water_body");
  private static final Name LEVEL = new Name("level");
  private static final Name DEPTH = new Name("depth");
  private static final Name SHAPE = new Name("shape");
  private static final Name POINTS = new Name("points");
  private static final Name WIDTH = new Name("width");
  private static final Name RADIUS = new Name("radius");

  /// @param bed the y of the highest block of the bed where it is deepest
  private record Pool(long bed, BiPredicate<Long, Long> covers) {}

  private final List<Pool> pools;

  private PoolBeds(List<Pool> pools) {
    this.pools = pools;
  }

  /// The pools under the spillways of one dam. The questions are recorded with the solve, so it
  /// goes stale when a weir or a pool that it read changes.
  ///
  /// @param weirs the weirs of the design, the target too where it is one
  /// @param dam the name of the wall
  static PoolBeds of(Problem problem, List<Element> weirs, Name dam) {
    var pools = new ArrayList<Pool>();
    for (Element weir : weirs) {
      if (!weir.has(Weir.DAM.name())
          || !weir.element(Weir.DAM.name()).equals(dam)
          || !weir.has(Weir.LOWER.name())
          || TakeOut.removed(weir)) {
        continue;
      }
      for (DesignRow row : lower(problem, weir)) {
        add(row.written(), pools);
      }
    }
    return new PoolBeds(Collections.unmodifiableList(pools));
  }

  /// What the design writes of the water body below a weir, empty where `lower` names none. The
  /// weir's own solve says so, and the dam must not fail for it.
  private static List<DesignRow> lower(Problem problem, Element weir) {
    var link =
        new DesignLink(
            weir,
            COMPONENT,
            BODY,
            Weir.LOWER.name(),
            List.of(DEPTH, LEVEL, POINTS, RADIUS, SHAPE, WIDTH));
    try {
      return problem.outgoing(link);
    } catch (IllegalArgumentException other) {
      return List.of();
    }
  }

  /// The bed that the pools over a column are to be dug to, empty where none lies over it.
  OptionalLong bed(long x, long z) {
    return pools.stream().filter(pool -> pool.covers().test(x, z)).mapToLong(Pool::bed).min();
  }

  private static void add(Map<Name, DesignValue> written, List<Pool> pools) {
    if (!(written.get(LEVEL) instanceof DesignValue.IntegerValue level)
        || !(written.get(DEPTH) instanceof DesignValue.IntegerValue depth)
        || !(written.get(SHAPE) instanceof DesignValue.Word shape)
        || !(written.get(POINTS) instanceof DesignValue.Positions points)
        || depth.value() < 1) {
      return;
    }
    OptionalLong width = OptionalLong.empty();
    List<Long> radii = List.of();
    if (shape.value().text().equals("channel")) {
      if (!(written.get(WIDTH) instanceof DesignValue.IntegerValue wide)
          || points.values().size() < 2) {
        return;
      }
      width = OptionalLong.of(wide.value());
      radii = radii(written, points.values().size());
    }
    WaterAt.footprint(points.values(), width, radii)
        .ifPresent(covers -> pools.add(new Pool(level.value() - depth.value(), covers)));
  }

  /// A radius for each point, as Earthworks reads `radius`: none at either end. A list of another
  /// length is Earthworks' to refuse, and rounds nothing here.
  private static List<Long> radii(Map<Name, DesignValue> written, int points) {
    var radii = new ArrayList<Long>(Collections.nCopies(points, 0L));
    if (written.get(RADIUS) instanceof DesignValue.Integers entries
        && entries.values().size() == points - 2) {
      for (int corner = 0; corner < entries.values().size(); corner++) {
        radii.set(corner + 1, entries.values().get(corner));
      }
    }
    return radii;
  }
}
