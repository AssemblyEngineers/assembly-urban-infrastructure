package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;
import urban_infrastructure.Wall;

/// Who takes each column of blocks where a structure meets another of its road end to end.
///
/// A structure lays its stations along the line of each offset. On a slant or a bend the lines of
/// two offsets reach one column at different stations, so two structures that meet both reach it.
///
/// Where one of the two is a tunnel, it stays whole: a column that the line of some offset reaches
/// at the tunnel's end station or one just before it, or between those at its end face, is the
/// tunnel's. Any other column goes to the one whose stretch holds the column's nearest station, the
/// lower station at a tie. Each side comes to that from the line and the two stretches, and reads
/// nothing of the other's solution.
///
/// Giving columns up would leave holes on the other side of the same slant, so a structure also
/// takes the columns of its own that the lines of its offsets reach only past its end.
final class JoinedEnds {
  /// How many stations to either side of a joint are compared.
  private static final int COMPARED = 48;

  /// How far from a joint, in blocks, a column can be given up or taken up, so that a road that
  /// turns back on itself does not count.
  private static final long NEAR = 32;

  /// How many stations before a tunnel's end its lines are read at, and how many past it a column's
  /// nearest station can be for the column still to be one that they reach.
  private static final int ABREAST = 4;

  private final List<TypeRequest.Joint> joints;
  private final TypeRequest request;
  private final List<Position> stations;

  /// The ends of the tunnels at the joints, by joint, each made at the first column near it.
  private final Map<Integer, End> ends = new HashMap<>();

  /// For each joint, whether each column asked about so far goes to the other structure.
  private final List<Map<Position, Boolean>> asked;

  JoinedEnds(TypeRequest request) {
    this.joints = request.joints();
    this.request = request;
    this.stations = request.line().stations();
    this.asked = joints.stream().<Map<Position, Boolean>>map(_ -> new HashMap<>()).toList();
  }

  /// The joints of the solved structure with the bridges, tunnels and walls of its road that begin
  /// at the station after its last or end at the station before its first. The design says where
  /// each begins and ends, so the answer is the same before and after they are built.
  ///
  /// @param line the line of the solved structure, with the stretch its design asks for
  /// @param bored whether the solved structure is a tunnel
  static List<TypeRequest.Joint> of(Problem problem, StructureLine line, boolean bored) {
    Name carries = StructureMembers.CARRIES.name();
    Element structure = problem.element();
    boolean whole = line.first() == 0 && line.last() == line.stations().size() - 1;
    if (!structure.has(carries) || whole) {
      return List.of();
    }
    Name road = structure.element(carries);
    var joints = new ArrayList<TypeRequest.Joint>();
    for (Name kind : List.of(Bridge.KIND, Tunnel.KIND, Wall.KIND)) {
      for (Element other : problem.peers(kind)) {
        if (other.has(carries) && other.element(carries).equals(road) && !TakeOut.removed(other)) {
          StretchEnds.asked(other, line.stations())
              .ifPresent(stretch -> add(joints, line, stretch, kind.equals(Tunnel.KIND), bored));
        }
      }
    }
    return joints;
  }

  private static void add(
      List<TypeRequest.Joint> joints,
      StructureLine line,
      StretchEnds.Stations other,
      boolean tunnel,
      boolean bored) {
    if (other.first() == line.last() + 1) {
      int low = line.last();
      int from = Math.max(line.first(), low - COMPARED + 1);
      int to = Math.min(other.last(), low + COMPARED);
      joints.add(new TypeRequest.Joint(from, low, to, true, tunnel, bored));
    } else if (other.last() == line.first() - 1) {
      int low = other.last();
      int from = Math.max(other.first(), low - COMPARED + 1);
      int to = Math.min(line.last(), low + COMPARED);
      joints.add(new TypeRequest.Joint(from, low, to, false, tunnel, bored));
    }
  }

  boolean isEmpty() {
    return joints.isEmpty();
  }

  /// Whether the column of a block goes to a structure that meets this one.
  boolean theirs(Position block) {
    for (int i = 0; i < joints.size(); i++) {
      if (theirs(i, block)) {
        return true;
      }
    }
    return false;
  }

  /// Whether a solved cell is one that this structure leaves to another.
  boolean leaves(SolvedCell cell) {
    return theirs(cell.at());
  }

  private static boolean portal(Part part) {
    String portal = PartClasses.tag(PartClasses.PORTAL);
    return part.tag().equals(portal) || part.tag().equals(Emitter.odd(portal));
  }

  private boolean theirs(int joint, Position block) {
    TypeRequest.Joint met = joints.get(joint);
    return near(met, block)
        && asked
            .get(joint)
            .computeIfAbsent(new Position(block.x(), 0, block.z()), column -> goes(joint, column));
  }

  private boolean goes(int joint, Position column) {
    TypeRequest.Joint met = joints.get(joint);
    int nearest = nearest(met, column);
    boolean goes = nearest <= met.low() != met.lower();
    // Only a column that the nearest station gives to the one that is no tunnel is in question.
    if (met.mouth()
        && goes == met.bored()
        && Math.abs(nearest - met.face()) <= ABREAST
        && reached(joint, column)) {
      return !met.bored();
    }
    return goes;
  }

  /// Whether the lines of a tunnel reach a column at its end.
  private boolean reached(int joint, Position column) {
    TypeRequest.Joint met = joints.get(joint);
    Position at = stations.get(met.face());
    double out = Math.hypot(column.x() - at.x(), column.z() - at.z());
    return ends.computeIfAbsent(joint, _ -> new End(met))
        .holds(column, Math.min(NEAR, (long) Math.ceil(out) + 1));
  }

  /// The columns at a tunnel's end, as far to either side of its line as has been asked. A line is
  /// read no farther out than that, since one that leaves the site cannot be read.
  private final class End {
    private final int face;
    private final int sign;
    private final int first;
    private final int last;
    private final Walk walk;
    private final Set<Position> columns = new HashSet<>();
    private long reach = -1;
    private long left;
    private long right;

    private End(TypeRequest.Joint joint) {
      this.face = joint.face();
      boolean lower = face == joint.low();
      this.sign = lower ? 1 : -1;
      this.first = lower ? Math.max(joint.from(), face - ABREAST) : face;
      this.last = lower ? face : Math.min(joint.to(), face + ABREAST);
      this.walk = Walk.of(request.line(), request.lower(), request.roles(), first, last);
    }

    private boolean holds(Position column, long out) {
      if (out > reach) {
        for (long across = reach + 1; across <= out; across++) {
          add(across);
          add(-across);
        }
        reach = out;
        TunnelFace.gaps(walk, face, sign, 0, 0, left, right)
            .keySet()
            .forEach(between -> columns.add(new Position(between.x(), 0, between.z())));
      }
      return columns.contains(column);
    }

    private void add(long across) {
      if (walk.fitsAt(across)) {
        for (int station = first; station <= last; station++) {
          for (Position at : walk.stretch(across, station)) {
            columns.add(new Position(at.x(), 0, at.z()));
          }
        }
        left = Math.min(left, across);
        right = Math.max(right, across);
      }
    }
  }

  private boolean near(TypeRequest.Joint joint, Position block) {
    Position at = stations.get(joint.low());
    return Math.abs(block.x() - at.x()) <= NEAR && Math.abs(block.z() - at.z()) <= NEAR;
  }

  private int nearest(TypeRequest.Joint joint, Position column) {
    int found = joint.from();
    long least = Long.MAX_VALUE;
    for (int station = joint.from(); station <= joint.to(); station++) {
      Position at = stations.get(station);
      long dx = at.x() - column.x();
      long dz = at.z() - column.z();
      long distance = dx * dx + dz * dz;
      if (distance < least) {
        least = distance;
        found = station;
      }
    }
    return found;
  }

  /// The columns of this structure that the line of an offset reaches only past a joined end. A
  /// stretch that the structure leaves short of its design's end takes none there.
  private List<Position> past(Frame frame, int joint, long across) {
    TypeRequest.Joint met = joints.get(joint);
    int end = met.lower() ? met.low() : met.low() + 1;
    if (end != (met.lower() ? frame.last() : frame.first)) {
      return List.of();
    }
    int reach = Math.toIntExact(2 * Math.abs(across) + 4);
    return frame.walk.past(across, end, met.lower(), reach).stream()
        .filter(at -> near(met, at) && !theirs(at))
        .toList();
  }

  /// Sets, block by block, what an end has at its last station in the columns that the lines of its
  /// offsets reach only past it.
  void takeUp(Frame frame) {
    for (int joint = 0; joint < joints.size(); joint++) {
      int end = joints.get(joint).lower() ? frame.last() : frame.first;
      for (long across : frame.columns.offsets()) {
        for (Position at : past(frame, joint, across)) {
          for (Columns.Span span : frame.columns.at(across, end)) {
            var held = new Spare.Held(span.rank(), across, span.part());
            for (int height = span.bottom(); height <= span.top(); height++) {
              var block = new Position(at.x(), frame.world(height), at.z());
              frame.loose.merge(block, held, Spare::winner);
            }
          }
        }
      }
    }
  }

  /// A tunnel's clear space with the columns that it takes up. It leaves to a tunnel that it meets
  /// what that one clears, and keeps the rest beside any other structure, since nothing else would
  /// empty it.
  List<Position> clear(Frame frame, TunnelLayout tunnel, List<Position> clear) {
    if (joints.isEmpty()) {
      return clear;
    }
    var space = new LinkedHashSet<>(clear);
    for (int joint = 0; joint < joints.size(); joint++) {
      int met = joint;
      if (joints.get(joint).tunnel()) {
        space.removeIf(block -> theirs(met, block));
      }
      int end = joints.get(joint).lower() ? frame.last() : frame.first;
      for (long across = frame.left; across <= frame.right; across++) {
        for (Position at : past(frame, joint, across)) {
          for (long height = tunnel.floor(end); height <= tunnel.crown(end); height++) {
            var block = new Position(at.x(), frame.world(height), at.z());
            Spare.Held held = frame.loose.get(block);
            if (held == null || !portal(held.part())) {
              space.add(block);
            }
          }
        }
      }
    }
    return List.copyOf(space);
  }

  /// The cells beside a tunnel's own clear space that are in the columns of a structure that it
  /// meets at an end, `out` being -1 at the near one and 1 at the far one. The clear space goes on
  /// into these.
  static List<Position> beyond(TypeRequest request, int station, int out, List<Position> clear) {
    List<TypeRequest.Joint> met =
        request.joints().stream()
            .filter(joint -> joint.lower() == out > 0)
            .filter(joint -> station == (joint.lower() ? joint.low() : joint.low() + 1))
            .toList();
    if (met.isEmpty()) {
      return List.of();
    }
    var joined = new JoinedEnds(request.beside(met));
    var beyond = new ArrayList<Position>();
    for (Position at : own(request, clear)) {
      for (Position next : faces(at)) {
        if (joined.theirs(next)) {
          beyond.add(next);
        }
      }
    }
    return beyond;
  }

  private static List<Position> faces(Position at) {
    return List.of(
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x(), at.y() - 1, at.z()),
        new Position(at.x(), at.y() + 1, at.z()),
        new Position(at.x(), at.y(), at.z() - 1),
        new Position(at.x(), at.y(), at.z() + 1));
  }

  /// The cells of a tunnel's clear space in the columns that are its own, which are the ones that
  /// it lines and whose cover it answers for.
  static List<Position> own(TypeRequest request, List<Position> clear) {
    var joined = new JoinedEnds(request);
    return clear.stream().filter(block -> !joined.theirs(block)).toList();
  }
}
