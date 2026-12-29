package fixture.road.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.GroundHistory;
import fixture.road.DeckSection;
import fixture.road.Engine;
import fixture.road.SolvedFrom;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Checks a road and publishes the ground it needs as an Earthworks formation: a column under the
/// whole width of the deck at each station that stands on the ground, and nothing elsewhere, since
/// a structure carries the rest, with a claim on every cell of the deck, so that an earthwork that
/// fits the road can be solved again once it is built. The road keeps the ground its deck covers in
/// its own store, and cannot move once built. It keeps the ground it found under each station there
/// too, as [FoundGround], since an earthwork that fits the road and a structure that carries it
/// both change that ground. Beside the formation it saves, in the road's `solved` member, what the
/// two were solved from and the [Spans] that a structure has to carry, so that one solve answers
/// for both.
final class RoadSolver implements Solver {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  /// Clear cells above the pinned ground: the deck and the eight blocks above its surface.
  private static final int CLEAR_ABOVE = 9;

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final Name FILL = new Name("fill");

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      Design design = Design.read(problem.element(), problem.bounds());
      Course course = Course.lay(design, problem.bounds());
      checkDeck(design, problem.element().kit(Engine.KIT));
      var ground =
          new Ground(
              problem.world(),
              problem.bounds(),
              design.line(),
              FoundGround.of(problem),
              problem.element().has(FILL) ? problem.element().integer(FILL) : Ground.FILL);
      return solution(course, ground, problem, design, job);
    } catch (Refusal refused) {
      return new Stopped(refused.getMessage(), List.of(refused.stop()));
    } catch (earthworks.authoring.Refusal refused) {
      return refused.stopped();
    }
  }

  /// The kit has to draw a deck that the formation can lie directly under.
  private static void checkDeck(Design design, Kit kit) {
    Name section = DeckSection.name(design.width());
    if (!kit.hasSection(section)) {
      throw design.refuseKit(
          "The kit "
              + kit.name().text()
              + " has no section "
              + section.text()
              + ", which the road's deck is drawn from.");
    }

    String drawn = "The section " + section.text() + " of the kit " + kit.name().text();
    try {
      if (DeckSection.cells(kit, design.width()).isEmpty()) {
        throw design.refuseKit(
            drawn
                + " is not one block thick under the whole width of "
                + design.width()
                + ", which the road's deck has to be.");
      }
    } catch (LoweringRefusal refused) {
      throw design.refuseKit(drawn + " cannot be drawn: " + refused.getMessage() + ".");
    }
  }

  private static Solution solution(
      Course course, Ground ground, Problem problem, Design design, Job job) {
    Element road = problem.element();
    List<Position> stations = course.stations();
    var stands = new boolean[stations.size()];
    int count = 0;
    for (int station = 0; station < stations.size() && !job.cancelled(); station++) {
      stands[station] = ground.carries(stations.get(station));
      count += stands[station] ? 1 : 0;
      job.progress(station + 1L, stations.size());
    }

    var formation = Formation.builder();
    var firstStations = course.firstStations();
    boolean taken = design.street() == Engine.TAKEN;
    for (Position column : taken ? List.<Position>of() : course.columns()) {
      int station = course.stationOf(column, firstStations);
      if (stands[station]) {
        // The pinned cell is the ground directly under the deck.
        formation.column(
            Math.toIntExact(column.x()),
            Math.toIntExact(column.z()),
            Math.toIntExact(stations.get(station).y() - 1),
            CLEAR_ABOVE);
      }
    }

    var cleared = new ArrayList<Position>();
    Map<Position, LoweredCell> deck = taken ? Map.of() : laidDeck(problem);
    if (design.street() > 0) {
      deck = streetDeck(design, course, deck);
    }
    GroundHistory history = claim(problem, design, formation, deck, cleared);
    ByteBuffer solved =
        design.street() > 0
            ? StreetFile.of(road, design, course, bytes(formation), deck, cleared, history)
            : solvedFrom(road, Spans.of(course, stands), cleared);
    String summary = count + " of " + stations.size() + " stations stand on the ground.";
    return new Solution(
        new Name("formation"),
        bytes(formation),
        summary,
        List.of(),
        List.of(history.encode(solved), ground.found().file()),
        List.of(),
        List.of(new SolvedMember(new Name("solved"), solved)));
  }

  /// What a street lays of its deck: nothing at the stations where another road wins, and with
  /// raised walks a second block on each cell of the walks and the median.
  private static Map<Position, LoweredCell> streetDeck(
      Design design, Course course, Map<Position, LoweredCell> deck) {
    var firstStations = course.firstStations();
    var cells = new LinkedHashMap<Position, LoweredCell>();
    deck.entrySet().stream()
        .sorted(Map.Entry.comparingByKey(ORDER))
        .forEach(cell -> {
          Position at = cell.getKey();
          var column = new Position(at.x(), 0, at.z());
          if (design.crossedAt(course.stationOf(column, firstStations))) return;

          cells.put(at, cell.getValue());
          boolean walk =
              cell.getValue().part().filter(part -> part.role().equals(Engine.EDGE)).isPresent();
          if (walk && design.street() == Engine.RAISED) {
            cells.put(new Position(at.x(), at.y() + 1, at.z()), cell.getValue());
          }
        });
    if (design.street() == Engine.SLABS) {
      slabSteps(cells);
    }
    if (design.street() == Engine.WALLED) {
      beside(cells, 1, 1, Optional.empty());
    }
    if (design.street() == Engine.SCREENED) {
      beside(cells, 1, Engine.SCREEN, Optional.empty());
    }
    if (design.street() == Engine.MOATED) {
      beside(cells, 0, 0, Optional.of(new BlockState("minecraft:water", Map.of("level", "0"))));
    }
    return cells;
  }

  /// Cells in the columns east and west of the deck, from `low` to `high` over it, of `state` or
  /// else of the edge block.
  private static void beside(
      Map<Position, LoweredCell> cells, int low, int high, Optional<BlockState> state) {
    var deck = new LinkedHashSet<Position>();
    cells.keySet().forEach(at -> deck.add(new Position(at.x(), 0, at.z())));
    var added = new LinkedHashMap<Position, LoweredCell>();
    cells.forEach((at, cell) -> {
      if (cell.part().filter(part -> part.role().equals(Engine.EDGE)).isEmpty()) return;

      LoweredCell laid = state.map(RoadSolver::edge).orElse(cell);
      for (long x : new long[] {at.x() - 1, at.x() + 1}) {
        if (deck.contains(new Position(x, 0, at.z()))) continue;

        for (int up = low; up <= high; up++) {
          added.put(new Position(x, at.y() + up, at.z()), laid);
        }
      }
    });
    cells.putAll(added);
  }

  private static LoweredCell edge(BlockState state) {
    return new LoweredCell(state, Optional.of(Part.of(Engine.EDGE, "edge", state)));
  }

  /// On a climb, each deck cell beside a higher one gets a bottom slab.
  private static void slabSteps(Map<Position, LoweredCell> cells) {
    var slab =
        new BlockState(
            "minecraft:smooth_stone_slab", Map.of("type", "bottom", "waterlogged", "false"));
    LoweredCell laid = edge(slab);
    // A slab laid on the lower side of a step must not start another step.
    var steps = new ArrayList<Position>();
    for (Position at : cells.keySet()) {
      var above = new Position(at.x(), at.y() + 1, at.z());
      if (cells.containsKey(new Position(at.x() + 1, above.y(), at.z()))
          || cells.containsKey(new Position(at.x() - 1, above.y(), at.z()))
          || cells.containsKey(new Position(at.x(), above.y(), at.z() + 1))
          || cells.containsKey(new Position(at.x(), above.y(), at.z() - 1))) {
        steps.add(above);
      }
    }
    for (Position at : steps) {
      cells.put(at, laid);
    }
  }

  /// The cells of the deck as the Engine lays them.
  private static Map<Position, LoweredCell> laidDeck(Problem problem) {
    try {
      Lowering deck = problem.lower(List.of(Engine.deck(problem.element())));
      return ((Lowered) deck).cells();
    } catch (LoweringRefusal impossible) {
      throw new IllegalStateException("The solver took a road that cannot be laid", impossible);
    }
  }

  /// Claims the deck's cells in the formation. A road that is built keeps them as its own, and the
  /// history says what each held before the road, which a claim has to name. Where the deck covers
  /// the lower half of a plant of two blocks, the upper is claimed too and added to `cleared`,
  /// since a history takes both halves or neither.
  private static GroundHistory claim(
      Problem problem,
      Design design,
      Formation.Builder formation,
      Map<Position, LoweredCell> cells,
      List<Position> cleared) {
    Element road = problem.element();
    var store = new StoreName(Optional.of(road.name()), "ground.aeground");
    GroundHistory history = GroundHistory.open(problem, new Name("solved"), store, SolvedFrom.TALL);
    cells.entrySet().stream()
        .filter(cell -> cell.getValue().part().isPresent())
        .sorted(Map.Entry.comparingByKey(ORDER))
        .forEach(cell -> {
          Position at = cell.getKey();
          String original = history.originalBlock(at);
          // What somebody built is left for the Engine's plan to refuse.
          if (!Ground.replaceable(original)) {
            return;
          }
          history.write(at, cell.getValue().state());
          // The history names a block without its properties, so the upper half of a plant is the
          // neighbor above of the same name. A half under the deck is in the ground that an
          // earthwork fills, so the road takes none there and the history refuses the plant.
          var above = new Position(at.x(), at.y() + 1, at.z());
          if (SolvedFrom.TALL.contains(original)
              && !cells.containsKey(above)
              && history.originalBlock(above).equals(original)) {
            history.write(above, AIR);
            cleared.add(above);
          }
        });
    if (!history.finish().restorations().isEmpty()) {
      var reason = "The stand-in road cannot move once it is built.";
      throw new Refusal(reason, design.around(0, design.cornerCount() - 1), design.line());
    }
    history.addClaimsTo(formation);
    return history;
  }

  /// The `solved` member, as [SolvedFrom] reads it.
  private static ByteBuffer solvedFrom(
      Element road, List<Spans.Stretch> stretches, List<Position> cleared) {
    ByteBuffer digest = road.digest();
    ByteBuffer kit = road.dataFileDigest(Engine.KIT);
    byte[] spans = Spans.bytes(stretches);
    ByteBuffer solved =
        ByteBuffer.allocate(
                1
                    + digest.remaining()
                    + kit.remaining()
                    + spans.length
                    + 4
                    + cleared.size() * SolvedFrom.CELL_BYTES)
            .put(SolvedFrom.VERSION)
            .put(digest)
            .put(kit)
            .put(spans)
            .putInt(cleared.size());
    for (Position at : cleared) {
      solved
          .putInt(Math.toIntExact(at.x()))
          .putInt(Math.toIntExact(at.y()))
          .putInt(Math.toIntExact(at.z()));
    }
    return solved.flip();
  }

  private static ByteBuffer bytes(Formation.Builder formation) {
    var payload = new ByteArrayOutputStream();
    try {
      formation.writeTo(payload);
    } catch (IOException impossible) {
      throw new UncheckedIOException("Unable to encode the road's formation", impossible);
    }
    return ByteBuffer.wrap(payload.toByteArray());
  }
}
