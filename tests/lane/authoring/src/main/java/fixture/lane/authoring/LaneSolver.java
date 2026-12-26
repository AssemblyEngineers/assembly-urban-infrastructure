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
import org.assemblyengine.authoring.api.StoreFile;
import org.assemblyengine.authoring.api.StoreName;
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
    if (lane.has(Engine.BRIDGE_KIT.name())) {
      return stopped(
          problem,
          "A solver can't read the path of a kit member, so a lane can't hand bridge_kit to its "
              + "bridge. Leave it out, and name a kit on the bridge.");
    }
    List<Position> corners = lane.positions(Engine.LINE.name());
    long width = lane.integer(Engine.WIDTH.name());
    if (!straightEast(corners) || width < 5 || width % 2 == 0) {
      return stopped(problem, "A lane runs east in a straight level line, 5 or more wide and odd.");
    }

    List<Integer> hanging = hanging(problem, corners);
    if (hanging.isEmpty()) {
      return solved(problem, corners, -1, -1, "The ground carries the whole lane.", List.of());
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
    // Places, not stations: the Engine leaves a bridge it has as it is, and stations would move
    // along the lane when its start does.
    Position from = stretch.stations().get(first - 1);
    Position to = stretch.stations().get(last + 1);
    DesignEdit.NewElement bridge =
        StructureEdit.of(
            StructureEdit.Kind.BRIDGE,
            name,
            List.of(
                Edit.word(StructureMembers.CARRIES.name(), lane.name()),
                Edit.word(StructureMembers.TYPE.name(), lane.element(Engine.OVER.name())),
                new Edit(StructureMembers.FROM_AT.name(), written(from)),
                new Edit(StructureMembers.TO_AT.name(), written(to))));
    String summary = "Stations " + first + " to " + last + " need the bridge " + name.text() + ".";
    return solved(problem, corners, first, last, summary, List.of(bridge));
  }

  private static String written(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }

  private static boolean straightEast(List<Position> corners) {
    if (corners.size() != 2) {
      return false;
    }
    Position start = corners.get(0);
    Position end = corners.get(1);
    return start.y() == end.y() && start.z() == end.z() && end.x() > start.x();
  }

  /// The stations of the line with no rock or soil directly under the deck. For a column that the
  /// lane held at its last accepted solve it takes what it found then, since an abutment of its
  /// bridge takes ground that the lane stood on.
  private static List<Integer> hanging(Problem problem, List<Position> corners) {
    NaturalGround ground = NaturalGround.read(problem);
    Optional<Found> held = Found.of(problem, corners.get(0));
    Position start = corners.get(0);
    var hanging = new ArrayList<Integer>();
    for (long x = start.x(); x <= corners.get(1).x(); x++) {
      boolean hangs;
      if (held.isPresent() && held.get().holds(x)) {
        hangs = held.get().hung(x);
      } else {
        var under =
            problem
                .world()
                .blockState(
                    Math.toIntExact(x), Math.toIntExact(start.y() - 1), Math.toIntExact(start.z()));
        hangs = ground.kindOf(under) == NaturalGround.Kind.NONE;
      }
      if (hangs) {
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
    // The line is laid in plan, so each station gets the lane's height.
    long height = corners.getFirst().y();
    List<Position> stations =
        walked.stations().stream()
            .map(Path.Cell::at)
            .map(at -> new Position(at.x(), height, at.z()))
            .toList();
    var source =
        new StopSubject(
            problem.element().name(), Engine.LINE.name(), OptionalInt.empty(), Optional.empty());
    return new StructureLine(corners, radii, walked, stations, first, last, source);
  }

  private static Outcome stopped(Problem problem, String reason) {
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds())));
  }

  /// The solved file that [fixture.lane.Engine]'s lowerer reads, what the lane found under its line
  /// for its next solve, and the edits.
  private static Solution solved(
      Problem problem,
      List<Position> corners,
      int first,
      int last,
      String summary,
      List<DesignEdit> edits) {
    ByteBuffer digest = problem.element().digest();
    var data = ByteBuffer.allocate(1 + digest.remaining() + 8);
    data.put((byte) 1).put(digest).putInt(first).putInt(last).flip();
    long start = corners.get(0).x();
    Found found =
        new Found(
            corners.get(0),
            corners.get(1).x(),
            // Nothing hangs: a range that holds no column.
            first < 0 ? 1 : start + first,
            first < 0 ? 0 : start + last);
    return new Solution(
        Engine.SOLVED.name(),
        data,
        summary,
        List.of(),
        List.of(found.file(problem.element().name())),
        edits);
  }

  /// The line the lane had at a solve and the columns of it that hung, kept in the lane's store.
  private record Found(Position start, long end, long firstHanging, long lastHanging) {
    private static StoreName name(Name lane) {
      return new StoreName(Optional.of(lane), "stations.found");
    }

    /// What the last accepted solve found, if the lane still runs where it did.
    static Optional<Found> of(Problem problem, Position start) {
      return problem
          .storeFile(name(problem.element().name()))
          .map(file -> {
            var from = new Position(file.getInt(), file.getInt(), file.getInt());
            return new Found(from, file.getInt(), file.getInt(), file.getInt());
          })
          .filter(found -> found.start.y() == start.y() && found.start.z() == start.z());
    }

    boolean holds(long x) {
      return x >= start.x() && x <= end;
    }

    boolean hung(long x) {
      return x >= firstHanging && x <= lastHanging;
    }

    StoreFile file(Name lane) {
      var bytes = ByteBuffer.allocate(6 * Integer.BYTES);
      for (long value :
          new long[] {start.x(), start.y(), start.z(), end, firstHanging, lastHanging}) {
        bytes.putInt(Math.toIntExact(value));
      }
      return new StoreFile(name(lane), bytes.flip());
    }
  }
}
