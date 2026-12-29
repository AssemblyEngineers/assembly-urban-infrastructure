package fixture.road;

import java.nio.ByteBuffer;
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
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SteppedHeights;
import urban_infrastructure.StructureForms;

/// Registers the stand-in road: a host with a line, for the offline tests to carry and grade. It is
/// never published.
public final class Engine implements Component {
  private static final Name LINE = new Name("line");
  private static final Name RADIUS = new Name("radius");
  private static final Name WIDTH = new Name("width");
  private static final Name FILL = new Name("fill");
  private static final Name FORMATION = new Name("formation");
  private static final Name SOLVED = new Name("solved");

  /// The kit whose section draws the deck.
  public static final Name KIT = new Name("kit");

  /// Whether the road is a street, which saves the columns of its surface as its lanes: `no`, the
  /// word at 0, `yes`, [#TAKEN], [#RAISED], `slabs`, [#WALLED], [#SCREENED] or [#MOATED]. The kit
  /// draws the walks and the median of a street as its edge.
  public static final Name STREET = new Name("street");

  /// The word `taken` of [#STREET]: a crossing took the whole width, so the road lays no block.
  public static final int TAKEN = 2;

  /// The word `raised` of [#STREET]: a street with a second block on its walks and median, and a
  /// slot along each walk.
  public static final int RAISED = 3;

  /// The word `slabs` of [#STREET]: a bottom slab on the lower side of each step.
  public static final int SLABS = 4;

  /// The word `walled` of [#STREET]: a street with a wall one block high beside each long side of a
  /// road that runs north and south, off its width.
  public static final int WALLED = 5;

  /// The word `screened` of [#STREET]: the walls of [#WALLED] as high as [#SCREEN].
  public static final int SCREENED = 6;

  /// The height of the walls of a screened street, over its deck.
  public static final int SCREEN = 9;

  /// The word `moated` of [#STREET]: water in the ground where the walls of [#WALLED] would stand
  /// on it.
  public static final int MOATED = 7;

  /// The first and the last station of a street where another road wins, so that it lays nothing
  /// there.
  public static final Name CROSSED = new Name("crossed");

  /// The role of the surface of the deck.
  public static final Role SURFACE = role("deck", SpatialClass.SURFACE);

  /// The role of the edges of the deck.
  public static final Role EDGE = role("edge", SpatialClass.EDGE);

  @Override
  public void register(Registry registry) {
    declare(registry, "deck", SURFACE);
    declare(registry, "edge", EDGE);
    registry.elementKind(
        new ElementKind(
            new Name("road"),
            List.of(
                new Member(LINE, Member.Type.POSITIONS),
                Member.optional(RADIUS, Member.Type.INTEGERS),
                new Member(WIDTH, Member.Type.INTEGER),
                Member.optional(FILL, Member.Type.INTEGER),
                Member.kitFile(KIT),
                Member.optional(
                    Member.choice(
                        STREET,
                        "no",
                        "yes",
                        "taken",
                        "raised",
                        "slabs",
                        "walled",
                        "screened",
                        "moated")),
                Member.optional(CROSSED, Member.Type.INTEGERS),
                Member.solvedDataFile(FORMATION),
                Member.solvedDataFile(SOLVED)),
            List.of(),
            List.of(),
            new Deck()));
  }

  /// The form that lays the deck of a road whose members the solver has checked, without the solved
  /// files that the lowerer asks for.
  public static Form deck(Element road) throws LoweringRefusal {
    return Deck.deck(road);
  }

  /// Which word of [#STREET] the road writes, 0 for none.
  public static int street(Element road) {
    return road.has(STREET) ? road.choice(STREET) : 0;
  }

  /// What a street's solved file was solved from, as its solver saves it and its lowerer compares
  /// it.
  public static SolvedInputs inputs(Element road) {
    return new SolvedInputs(new Name("road"), road.digest()).with(KIT, road.dataFileDigest(KIT));
  }

  private static Role role(String name, SpatialClass spatial) {
    return new Role(new RoleName("roadfixture:" + name), spatial, Scope.UNSCOPED);
  }

  private static void declare(Registry registry, String name, Role role) {
    registry.role(new RoleDeclaration(new Name(name), role.spatialClass(), Scope.UNSCOPED));
  }

  /// Lays the deck as one walked sweep along the line. A walked path lies at one height, so the
  /// sweep climbs by a key at each station where the road's height changes. A road that climbs
  /// round a curve lays its deck cell by cell. Beside the deck it returns a span for each box of
  /// the deck that the solver found standing on nothing, and a removal for each half of a plant
  /// that the deck leaves. A street lays what its solver saved in this repository's format, and no
  /// span.
  private static final class Deck implements Lowerer {
    @Override
    public List<Form> lower(Element road) throws LoweringRefusal {
      if (street(road) > 0) {
        return lowerStreet(road);
      }
      List<Form> solved = requireSolved(road);
      var forms = new ArrayList<Form>();
      forms.add(deck(road));
      for (Form form : solved) {
        forms.add(form);
      }
      return forms;
    }

    /// The forms of a street's solved file.
    private static List<Form> lowerStreet(Element road) throws LoweringRefusal {
      ByteBuffer saved;
      ByteBuffer formation;
      try {
        formation = road.dataFile(FORMATION);
        saved = road.dataFile(SOLVED);
      } catch (IllegalStateException unsolved) {
        throw new LoweringRefusal("missing_solution");
      }
      Solved solved = Solved.read(saved, List.of(SURFACE, EDGE), inputs(road), formation);
      return StructureForms.forms(road, solved);
    }

    /// The deck's form from the members alone, which the solver lays too.
    private static Form deck(Element road) throws LoweringRefusal {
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
      var cells = new ArrayList<Position>();
      for (Path.Cell cell : walk) {
        cells.add(cell.at());
      }
      long half = width / 2;
      List<Path.BandCell> band = new Path(plan, radii, Path.Laying.WALKED).band(-half, half);
      int[] knots = Profile.knots(stations, corners, radii, cells);
      long[] heights = Profile.stepped(corners, knots, cells, band);
      if (heights == null) {
        throw unlayable();
      }
      List<Section> deck = section(road, width);
      // A street saves its cells and lanes, which a climb on a slant gives one height only this
      // way.
      if (Profile.climbsRound(corners, radii) || street(road) > 0) {
        return columns(cells, heights, band, deck, half);
      }

      var anchors = new ArrayList<Anchor>();
      for (Position corner : plan) {
        anchors.add(new Anchor.At(corner));
      }
      return new Form.Sweep(
          anchors,
          radii,
          Path.Laying.WALKED,
          List.of(),
          List.of(),
          keys(heights, base, deck),
          List.of());
    }

    /// The deck as one cell in each column of the band, at the height of the station nearest to it.
    /// The entries are handed over in an array since that is the factory of a map that a lowerer is
    /// allowed.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Form columns(
        List<Position> walk,
        long[] heights,
        List<Path.BandCell> band,
        List<Section> deck,
        long half) {
      var columns = new ArrayList<Position>();
      for (Path.BandCell cell : band) {
        columns.add(cell.at());
      }
      int[] stations = SteppedHeights.stationsOf(walk, columns);

      Map.Entry<Position, Part>[] entries = new Map.Entry[band.size()];
      for (int i = 0; i < entries.length; i++) {
        Position column = columns.get(i);
        var at = new Position(column.x(), heights[stations[i]], column.z());
        entries[i] = Map.entry(at, deck.get((int) (band.get(i).across() + half)).part());
      }
      return new Form.Cells(Map.ofEntries(entries));
    }

    /// The deck's section, once the kit has one that the road can be built of. A road whose kit has
    /// none asks to be solved, and the solve gives the reason.
    private static List<Section> section(Element road, long width) throws LoweringRefusal {
      Kit kit = road.kit(KIT);
      if (!kit.hasSection(DeckSection.name(width))) {
        throw unlayable();
      }
      List<Section> deck = DeckSection.cells(kit, width);
      if (deck.size() == 0) {
        throw unlayable();
      }
      return deck;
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

    /// The solved files are what say the design passed the solver's checks, and `solved` says which
    /// members and which kit they were checked for, what has to be carried and what to clear. Gives
    /// the forms it adds. The refusal words are the ones the Engine takes as a reason to run the
    /// solver.
    private static List<Form> requireSolved(Element road) throws LoweringRefusal {
      ByteBuffer saved;
      try {
        road.dataFile(FORMATION);
        saved = road.dataFile(SOLVED);
      } catch (IllegalStateException unsolved) {
        throw new LoweringRefusal("missing_solution");
      }
      List<Form> forms = SolvedFrom.forms(saved, road);
      if (forms == null) {
        throw new LoweringRefusal("stale_solution");
      }
      return forms;
    }

    /// One key for each station where the height changes. The section names alternate from one key
    /// to the next, so the profile steps at a key. Sections of one name would be moved between the
    /// keys and joined, which gives a column two cells.
    private static List<Key> keys(long[] heights, long base, List<Section> deck) {
      var keys = new ArrayList<Key>();
      for (int station = 0; station < heights.length; station++) {
        if (station > 0 && heights[station] == heights[station - 1]) {
          continue;
        }

        long up = heights[station] - base;
        var sections = new ArrayList<Section>();
        for (int column = 0; column < deck.size(); column++) {
          Section cell = deck.get(column);
          var name = new Name("s" + column + "_" + keys.size() % 2);
          sections.add(new Section(cell.across(), up, up, cell.part(), Optional.of(name)));
        }
        keys.add(new Key(new Place.Station(station), sections));
      }
      return keys;
    }
  }
}
