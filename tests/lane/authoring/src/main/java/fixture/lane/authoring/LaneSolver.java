package fixture.lane.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import fixture.lane.Engine;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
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
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.Host;
import urban_infrastructure.authoring.StructureEdit;
import urban_infrastructure.authoring.StructureLine;

/// Finds where a lane stands on nothing and where the ground stands high over it, asks [Crossing]
/// whether a bridge of the lane's type fits, and proposes the bridge and the tunnel.
final class LaneSolver implements Solver {
  /// How far over the deck natural ground makes a station one to tunnel at.
  private static final int BURIED = 8;

  private static final int HUNG = 1;
  private static final int COVERED = 2;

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
    Host road = road(problem);
    if (road.width() < 5) {
      return stopped(problem, "A lane is 5 or more wide.");
    }
    List<Position> deck = road.deck();
    if (stacked(deck)) {
      return stopped(problem, "A lane does not come back within its width at another height.");
    }

    List<Position> stations = road.line().stations();
    List<Integer> found = found(problem, stations);
    Optional<Run> gap = Run.of(found, HUNG);
    Optional<Run> hill = lane.has(Engine.UNDER.name()) ? Run.of(found, COVERED) : Optional.empty();
    if (gap.isPresent() && !gap.get().inside(stations.size())) {
      return stopped(problem, "A lane takes one gap, with ground at both of its ends.");
    }
    if (hill.isPresent() && !hill.get().inside(stations.size())) {
      return stopped(problem, "A lane takes one hill, with open ground at both of its ends.");
    }

    var edits = new ArrayList<DesignEdit>();
    var summary = new ArrayList<String>();
    if (gap.isPresent()) {
      // The bridge starts and ends one station onto the ground, where its abutments stand.
      int from = gap.get().first() - 1;
      int to = gap.get().last() + 1;
      Optional<Stopped> unfit =
          Crossing.fit(problem, stretch(road.line(), from, to), road.width(), road.claimed());
      if (unfit.isPresent()) {
        return unfit.get();
      }
      var name = new Name(lane.name().text() + "_bridge");
      edits.add(
          structure(
              StructureEdit.Kind.BRIDGE,
              name,
              lane,
              lane.element(Engine.OVER.name()),
              stations.get(from),
              stations.get(to)));
      summary.add(gap.get().told() + " need the bridge " + name.text() + ".");
    }
    if (hill.isPresent()) {
      var name = new Name(lane.name().text() + "_tunnel");
      edits.add(
          structure(
              StructureEdit.Kind.TUNNEL,
              name,
              lane,
              lane.element(Engine.UNDER.name()),
              stations.get(hill.get().first()),
              stations.get(hill.get().last())));
      summary.add(hill.get().told() + " need the tunnel " + name.text() + ".");
    }
    if (summary.isEmpty()) {
      summary.add("The ground carries the whole lane.");
    }
    return solved(problem, road, found, gap, String.join(" ", summary), edits);
  }

  /// Whether two blocks of a deck lie over one another, where a structure claims only one of them.
  private static boolean stacked(List<Position> deck) {
    var columns = new TreeSet<Position>();
    for (Position at : deck) {
      if (!columns.add(new Position(at.x(), 0, at.z()))) {
        return true;
      }
    }
    return false;
  }

  /// The lane's own line and deck. The library can't know which member of the caller gives them, so
  /// a refusal is given the member here.
  private static Host road(Problem problem) {
    Element lane = problem.element();
    try {
      return Host.read(problem, lane);
    } catch (Refusal refused) {
      throw refused.at(new StopSubject(lane.name(), Engine.LINE.name()));
    }
  }

  /// Places, not stations: the Engine leaves a structure it has as it is, and stations would move
  /// along the lane when its start does.
  private static DesignEdit structure(
      StructureEdit.Kind kind, Name name, Element lane, Name type, Position from, Position to) {
    return StructureEdit.of(
        kind,
        name,
        List.of(
            Edit.word(StructureMembers.CARRIES.name(), lane.name()),
            Edit.word(StructureMembers.TYPE.name(), type),
            new Edit(StructureMembers.FROM_AT.name(), written(from)),
            new Edit(StructureMembers.TO_AT.name(), written(to))));
  }

  private static String written(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }

  /// The lane's line from one station to another.
  private static StructureLine stretch(StructureLine line, int first, int last) {
    return new StructureLine(
        line.corners(), line.radii(), line.line(), line.stations(), first, last, line.source());
  }

  /// What each station has, as bits: [#HUNG] with no rock or soil directly under the deck, and
  /// [#COVERED] with rock or soil far over it. For a station that the lane held at its last
  /// accepted solve it takes what it found then, since the structures it asked for have taken
  /// ground from under it and put their own blocks over it.
  private static List<Integer> found(Problem problem, List<Position> stations) {
    NaturalGround ground = NaturalGround.read(problem);
    Map<Position, Integer> held = held(problem);
    long top = problem.bounds().max().y();
    var found = new ArrayList<Integer>();
    for (Position at : stations) {
      Integer known = held.get(at);
      if (known != null) {
        found.add(known);
        continue;
      }
      int bits = natural(problem, ground, at, -1) ? 0 : HUNG;
      if (at.y() + BURIED <= top && natural(problem, ground, at, BURIED)) {
        bits |= COVERED;
      }
      found.add(bits);
    }
    return found;
  }

  private static boolean natural(Problem problem, NaturalGround ground, Position at, long up) {
    var state =
        problem
            .world()
            .blockState(
                Math.toIntExact(at.x()), Math.toIntExact(at.y() + up), Math.toIntExact(at.z()));
    return ground.kindOf(state) != NaturalGround.Kind.NONE;
  }

  private static StoreName store(Problem problem) {
    return new StoreName(Optional.of(problem.element().name()), "stations.found");
  }

  /// What the last accepted solve found, by the place of each station.
  private static Map<Position, Integer> held(Problem problem) {
    var held = new TreeMap<Position, Integer>();
    problem
        .storeFile(store(problem))
        .ifPresent(file -> {
          while (file.hasRemaining()) {
            var at = new Position(file.getInt(), file.getInt(), file.getInt());
            held.put(at, file.getInt());
          }
        });
    return held;
  }

  private static Outcome stopped(Problem problem, String reason) {
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds())));
  }

  /// The trial lane spans its entire stretch. The caller may then solve the bridge that carries it.
  static Solution trial(Problem problem, Host road, String summary) {
    List<Integer> found = java.util.Collections.nCopies(road.line().stations().size(), HUNG);
    Element lane = problem.element();
    ByteBuffer type = lane.digestOf(Engine.OVER.name());
    ByteBuffer kit = lane.dataFileDigest(Engine.BRIDGE_KIT.name());
    boolean crosses = lane.has(Engine.UNDER.name());
    boolean beside = lane.has(Engine.BESIDE.name());
    ByteBuffer extra = ByteBuffer.allocate(64 + (crosses ? 32 : 0) + (beside ? 32 : 0));
    extra.put(type).put(kit);
    if (crosses) {
      extra.put(lane.digestOf(Engine.UNDER.name()));
    }
    if (beside) {
      extra.put(lane.digestOf(Engine.BESIDE.name()));
    }
    ByteBuffer data = deck(problem, road, found, Run.of(found, HUNG), extra.flip());
    return new Solution(Engine.SOLVED.name(), data, summary, List.of(), List.of(), List.of());
  }

  /// The solved file that [fixture.lane.Engine]'s lowerer reads, what the lane found along its line
  /// for its next solve, and the edits.
  private static Solution solved(
      Problem problem,
      Host road,
      List<Integer> found,
      Optional<Run> gap,
      String summary,
      List<DesignEdit> edits) {
    List<Position> stations = road.line().stations();
    ByteBuffer data = deck(problem, road, found, gap, ByteBuffer.allocate(0));
    var kept = ByteBuffer.allocate(16 * stations.size());
    for (int station = 0; station < stations.size(); station++) {
      put(kept, stations.get(station));
      kept.putInt(found.get(station));
    }
    return new Solution(
        Engine.SOLVED.name(),
        data,
        summary,
        List.of(),
        List.of(new StoreFile(store(problem), kept.flip())),
        edits);
  }

  /// The deck and the part of it that needs a bridge, in the format that the lowerer reads.
  private static ByteBuffer deck(
      Problem problem, Host road, List<Integer> found, Optional<Run> gap, ByteBuffer extra) {
    List<Position> stations = road.line().stations();
    ByteBuffer digest = problem.element().digest();
    List<Position> deck = road.deck();
    byte version = extra.hasRemaining() ? Engine.trialVersion(problem.element()) : (byte) 2;
    var data =
        ByteBuffer.allocate(1 + digest.remaining() + extra.remaining() + 12 + 16 * deck.size());
    data.put(version).put(digest).put(extra);
    data.putInt(gap.map(Run::first).orElse(-1)).putInt(gap.map(Run::last).orElse(-1));
    data.putInt(deck.size());
    for (Position cell : deck) {
      put(data, cell);
      data.putInt(found.get(nearest(stations, cell)) & HUNG);
    }
    return data.flip();
  }

  private static void put(ByteBuffer bytes, Position at) {
    bytes
        .putInt(Math.toIntExact(at.x()))
        .putInt(Math.toIntExact(at.y()))
        .putInt(Math.toIntExact(at.z()));
  }

  /// The station nearest to a cell of the deck in plan, the earlier of two as near.
  private static int nearest(List<Position> stations, Position cell) {
    int nearest = 0;
    long best = Long.MAX_VALUE;
    for (int station = 0; station < stations.size(); station++) {
      long dx = stations.get(station).x() - cell.x();
      long dz = stations.get(station).z() - cell.z();
      if (dx * dx + dz * dz < best) {
        best = dx * dx + dz * dz;
        nearest = station;
      }
    }
    return nearest;
  }

  /// The stations that have a bit, from the first to the last of them, and how many have it.
  private record Run(int first, int last, int count) {
    static Optional<Run> of(List<Integer> found, int bit) {
      int first = -1;
      int last = -1;
      int count = 0;
      for (int station = 0; station < found.size(); station++) {
        if ((found.get(station) & bit) != 0) {
          first = first < 0 ? station : first;
          last = station;
          count++;
        }
      }
      return count == 0 ? Optional.empty() : Optional.of(new Run(first, last, count));
    }

    /// One stretch, with a station of the lane before it and after it.
    boolean inside(int stations) {
      return first > 0 && last < stations - 1 && last - first + 1 == count;
    }

    String told() {
      return "Stations " + first + " to " + last;
    }
  }
}
