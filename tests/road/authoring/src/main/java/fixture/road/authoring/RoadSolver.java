package fixture.road.authoring;

import earthworks.authoring.Formation;
import fixture.road.DeckSection;
import fixture.road.Engine;
import fixture.road.SolvedFrom;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.List;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Position;

/// Checks a road and publishes the ground it needs as an Earthworks formation: a column under the
/// whole width of the deck at each station that stands on the ground, and nothing elsewhere, since
/// a structure carries the rest. Beside the formation it saves, in the road's `solved` member, what
/// the two were solved from and the [Spans] that a structure has to carry, so that one solve
/// answers for both.
final class RoadSolver implements Solver {
  /// Clear cells above the pinned ground: the deck and the eight blocks above its surface.
  private static final int CLEAR_ABOVE = 9;

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      Design design = Design.read(problem.element(), problem.bounds());
      Course course = Course.lay(design, problem.bounds());
      checkDeck(design, problem.element().kit(Engine.KIT));
      var ground = new Ground(problem.world(), problem.bounds(), design.line());
      return solution(course, ground, problem.element(), job);
    } catch (Refusal refused) {
      return new Stopped(refused.getMessage(), List.of(refused.stop()));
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

  private static Solution solution(Course course, Ground ground, Element road, Job job) {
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
    for (Position column : course.columns()) {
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

    String summary = count + " of " + stations.size() + " stations stand on the ground.";
    return new Solution(
        new Name("formation"),
        bytes(formation),
        summary,
        List.of(),
        List.of(),
        List.of(),
        List.of(new SolvedMember(new Name("solved"), solvedFrom(road, Spans.of(course, stands)))));
  }

  /// The `solved` member, as [SolvedFrom] reads it.
  private static ByteBuffer solvedFrom(Element road, List<Spans.Stretch> stretches) {
    ByteBuffer digest = road.digest();
    ByteBuffer kit = road.dataFileDigest(Engine.KIT);
    byte[] spans = Spans.bytes(stretches);
    return ByteBuffer.allocate(1 + digest.remaining() + kit.remaining() + spans.length)
        .put(SolvedFrom.VERSION)
        .put(digest)
        .put(kit)
        .put(spans)
        .flip();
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
