package fixture.road.authoring;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.List;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;

/// Checks a road and publishes the ground it needs as an Earthworks formation: a column under the
/// whole width of the deck at each station that stands on the ground, and nothing elsewhere, since
/// a structure carries the rest.
final class RoadSolver implements Solver {
  /// Clear cells above the pinned ground: the deck and the eight blocks above its surface.
  private static final int CLEAR_ABOVE = 9;

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      Design design = Design.read(problem.element(), problem.bounds());
      Course course = Course.lay(design, problem.bounds());
      return formation(course, new Ground(problem.world(), problem.bounds(), design.line()), job);
    } catch (Refusal refused) {
      return new Stopped(refused.getMessage(), List.of(refused.stop()));
    }
  }

  private static Solution formation(Course course, Ground ground, Job job) {
    List<Position> stations = course.stations();
    var carried = new boolean[stations.size()];
    int count = 0;
    for (int station = 0; station < stations.size() && !job.cancelled(); station++) {
      carried[station] = ground.carries(stations.get(station));
      count += carried[station] ? 1 : 0;
      job.progress(station + 1L, stations.size());
    }

    var formation = Formation.builder();
    var firstStations = course.firstStations();
    for (Position column : course.columns()) {
      int station = course.stationOf(column, firstStations);
      if (carried[station]) {
        // The pinned cell is the ground directly under the deck.
        formation.column(
            Math.toIntExact(column.x()),
            Math.toIntExact(column.z()),
            Math.toIntExact(stations.get(station).y() - 1),
            CLEAR_ABOVE);
      }
    }

    String summary = count + " of " + stations.size() + " stations stand on the ground.";
    return new Solution(new Name("formation"), bytes(formation), summary, List.of());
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
