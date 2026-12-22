package fixture.road;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.extension.api.Component;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleDeclaration;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// Registers the stand-in road: a host with a line, for the offline tests to carry and grade. It is
/// never published.
public final class Engine implements Component {
  private static final Name LINE = new Name("line");
  private static final Name RADIUS = new Name("radius");
  private static final Name WIDTH = new Name("width");
  private static final Name FORMATION = new Name("formation");

  @Override
  public void register(Registry registry) {
    Role surface =
        registry.role(new RoleDeclaration(new Name("deck"), SpatialClass.SURFACE, Scope.UNSCOPED));
    Role edge =
        registry.role(new RoleDeclaration(new Name("edge"), SpatialClass.EDGE, Scope.UNSCOPED));
    registry.elementKind(
        new ElementKind(
            new Name("test_road"),
            List.of(
                new Member(LINE, Member.Type.POSITIONS),
                Member.optional(RADIUS, Member.Type.INTEGERS),
                new Member(WIDTH, Member.Type.INTEGER),
                Member.solvedDataFile(FORMATION)),
            List.of(),
            List.of(),
            new Deck(surface, edge)));
  }

  /// Lays the deck as one walked sweep along the line. A walked path lies at one height, so the
  /// sweep climbs by a key at each station where the road's height changes.
  private static final class Deck implements Lowerer {
    private final Part surface;
    private final Part edge;

    Deck(Role surface, Role edge) {
      this.surface = Part.of(surface, "deck", new BlockState("minecraft:gray_concrete", Map.of()));
      this.edge = Part.of(edge, "edge", new BlockState("minecraft:smooth_stone", Map.of()));
    }

    @Override
    public List<Form> lower(Element road) throws LoweringRefusal {
      requireSolved(road);

      List<Position> corners = road.positions(LINE);
      boolean written = road.has(RADIUS);
      List<Long> inner = written ? road.integers(RADIUS) : List.<Long>of();
      long width = road.integer(WIDTH);
      if (!Profile.takes(corners, written, inner, width)) {
        throw unlayable();
      }

      long base = corners.get(0).y();
      List<Position> plan = Profile.level(corners, base);
      List<Long> radii = Profile.radii(corners.size(), inner);
      List<Path.Cell> walk = walk(plan, radii, width / 2);
      int[] stations = Profile.cornerStations(corners, radii, walk);
      if (Profile.folded(stations) >= 0) {
        throw unlayable();
      }
      long[] heights = Profile.heights(corners, stations, walk.size());

      var anchors = new ArrayList<Anchor>();
      for (Position corner : plan) {
        anchors.add(new Anchor.At(corner));
      }
      return List.of(
          new Form.Sweep(
              anchors,
              radii,
              Path.Laying.WALKED,
              List.of(),
              List.of(),
              keys(heights, base, width / 2),
              List.of()));
    }

    /// The cells of the line, once it can be laid at every offset the deck has.
    private static List<Path.Cell> walk(List<Position> plan, List<Long> radii, long half)
        throws LoweringRefusal {
      try {
        var path = new Path(plan, radii, Path.Laying.WALKED);
        for (long across = -half; across <= half; across++) {
          if (!path.fitsAt(across)) {
            throw unlayable();
          }
        }
        return path.cells(0);
      } catch (IllegalArgumentException unfit) {
        throw unlayable();
      }
    }

    /// The members are not ones this deck can be laid from. The Engine runs no solver on an element
    /// whose lowerer refuses in words of its own, so the refusal calls the saved solution stale,
    /// which lets the solve run and give the reason.
    private static LoweringRefusal unlayable() {
      return new LoweringRefusal("stale_solution");
    }

    /// The solved formation is what says the design passed the solver's checks. The refusal words
    /// are the ones the Engine takes as a reason to run the solver.
    private static void requireSolved(Element road) throws LoweringRefusal {
      try {
        road.dataFile(FORMATION);
      } catch (IllegalStateException unsolved) {
        throw new LoweringRefusal("missing_solution");
      }
    }

    /// One key for each station where the height changes. The section names alternate from one key
    /// to the next, so the profile steps at a key. Sections of one name would be moved between the
    /// keys and joined, which gives a column two cells.
    private List<Key> keys(long[] heights, long base, long half) {
      var keys = new ArrayList<Key>();
      for (int station = 0; station < heights.length; station++) {
        if (station > 0 && heights[station] == heights[station - 1]) {
          continue;
        }

        long up = heights[station] - base;
        var sections = new ArrayList<Section>();
        for (long across = -half; across <= half; across++) {
          Part part = across == -half || across == half ? edge : surface;
          var name = new Name("s" + (across + half) + "_" + keys.size() % 2);
          sections.add(new Section(across, up, up, part, Optional.of(name)));
        }
        keys.add(new Key(new Place.Station(station), sections));
      }
      return keys;
    }
  }
}
