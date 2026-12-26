package fixture.lane.authoring;

import earthworks.authoring.Line;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import fixture.lane.Engine;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.StructureEdit;
import urban_infrastructure.authoring.StructureLine;

/// Finds the stretch of a lane that stands on nothing, asks [Crossing] whether a bridge of the
/// lane's type fits there, and proposes it.
final class LaneSolver implements Solver {
  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      return solve(problem);
    } catch (Refusal refused) {
      // TypeLayout stops this way, as every library here does.
      return refused.stopped();
    }
  }

  private static Outcome solve(Problem problem) {
    Element lane = problem.element();
    List<Position> corners = lane.positions(Engine.LINE.name());
    long width = lane.integer(Engine.WIDTH.name());
    if (!straightEast(corners) || width < 5 || width % 2 == 0) {
      return stopped(problem, "A lane runs east in a straight level line, 5 or more wide and odd.");
    }

    List<Integer> hanging = hanging(problem, corners);
    if (hanging.isEmpty()) {
      return solved(problem, -1, -1, "The ground carries the whole lane.", List.of());
    }
    int first = hanging.getFirst();
    int last = hanging.getLast();
    long end = corners.get(1).x() - corners.get(0).x();
    if (first < 1 || last >= end || last - first + 1 != hanging.size()) {
      return stopped(problem, "A lane takes one gap, with ground at both of its ends.");
    }

    // The bridge starts and ends one station onto the ground, where its abutments stand.
    StructureLine stretch = line(problem, corners, first - 1, last + 1);
    Optional<Stopped> unfit = Crossing.fit(problem, stretch, width);
    if (unfit.isPresent()) {
      return unfit.get();
    }
    var name = new Name(lane.name().text() + "_bridge");
    DesignEdit.NewElement bridge =
        StructureEdit.of(
            StructureEdit.Kind.BRIDGE,
            name,
            List.of(
                Edit.word(StructureMembers.CARRIES.name(), lane.name()),
                Edit.word(StructureMembers.TYPE.name(), lane.element(Engine.OVER.name())),
                new Edit(StructureMembers.FROM.name(), Integer.toString(first - 1)),
                new Edit(StructureMembers.TO.name(), Integer.toString(last + 1))));
    String summary =
        "Stations " + first + " to " + last + " need " + name.text() + ", which is proposed.";
    return solved(problem, first, last, summary, List.of(bridge));
  }

  private static boolean straightEast(List<Position> corners) {
    if (corners.size() != 2) {
      return false;
    }
    Position start = corners.get(0);
    Position end = corners.get(1);
    return start.y() == end.y() && start.z() == end.z() && end.x() > start.x();
  }

  /// The stations of the line with no rock or soil directly under the deck.
  private static List<Integer> hanging(Problem problem, List<Position> corners) {
    NaturalGround ground = NaturalGround.read(problem);
    Position start = corners.get(0);
    var hanging = new ArrayList<Integer>();
    for (long x = start.x(); x <= corners.get(1).x(); x++) {
      var under =
          problem
              .world()
              .blockState(
                  Math.toIntExact(x), Math.toIntExact(start.y() - 1), Math.toIntExact(start.z()));
      if (ground.kindOf(under) == NaturalGround.Kind.NONE) {
        hanging.add(Math.toIntExact(x - start.x()));
      }
    }
    return hanging;
  }

  /// The lane's line as the libraries take a line, from one station to another. A lane is level, so
  /// every station has the height of its first corner.
  private static StructureLine line(Problem problem, List<Position> corners, int first, int last) {
    // One radius for each corner. The two ends of a line have none.
    List<Long> radii = List.of(0L, 0L);
    var walked = new Line(corners, radii);
    List<Position> stations = walked.stations().stream().map(Path.Cell::at).toList();
    var source =
        new StopSubject(
            problem.element().name(), Engine.LINE.name(), OptionalInt.empty(), Optional.empty());
    return new StructureLine(corners, radii, walked, stations, first, last, source);
  }

  private static Outcome stopped(Problem problem, String reason) {
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds())));
  }

  /// The solved file that [fixture.lane.Engine]'s lowerer reads, with the edits beside it.
  private static Solution solved(
      Problem problem, int first, int last, String summary, List<DesignEdit> edits) {
    ByteBuffer digest = problem.element().digest();
    var data = ByteBuffer.allocate(1 + digest.remaining() + 8);
    data.put((byte) 1).put(digest).putInt(first).putInt(last).flip();
    return new Solution(Engine.SOLVED.name(), data, summary, List.of(), List.of(), edits);
  }
}
