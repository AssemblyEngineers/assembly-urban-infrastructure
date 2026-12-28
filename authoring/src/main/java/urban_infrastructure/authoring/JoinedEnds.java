package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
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
  /// How far from a joint, in blocks, a column can be given up or taken up, so that a road that
  /// turns back on itself does not count.
  private static final long NEAR = 32;

  /// How many stations before a tunnel's end its lines are read at. A column that they reach can be
  /// nearest to a station past the end: this many past it, and one more for each block that the
  /// column is from the line, since on a slant or a bend the nearest station moves along the line
  /// with that distance. A column farther along the line is not asked about, so no line is read for
  /// it.
  private static final int ABREAST = 4;

  private final List<TypeRequest.Joint> joints;

  /// Blocks of its own that the structure gives up because nothing would hold them.
  private final Set<Position> stranded = new HashSet<>();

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
  /// One that is being taken out counts for as long as it is declared, since its blocks still stand
  /// in the columns it took. The one that stays takes them in the plan after the declaration is
  /// gone.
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
        if (other.has(carries) && other.element(carries).equals(road)) {
          StretchEnds.asked(other, line.stations())
              .ifPresent(stretch ->
                  add(
                      joints,
                      line,
                      stretch,
                      kind.equals(Tunnel.KIND),
                      bored,
                      kind.text() + " " + other.name().text()));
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
      boolean bored,
      String named) {
    if (other.first() == line.last() + 1) {
      joints.add(
          new TypeRequest.Joint(
              line.first(), line.last(), other.last(), true, tunnel, bored, named));
    } else if (other.last() == line.first() - 1) {
      joints.add(
          new TypeRequest.Joint(
              other.first(), other.last(), line.last(), false, tunnel, bored, named));
    }
  }

  boolean isEmpty() {
    return joints.isEmpty();
  }

  /// What the reason of a stop that only its joints bring about adds: which structures it meets and
  /// where, and what helps.
  ///
  /// @param structure the solved structure, as a reason names it
  static String note(TypeRequest request, String structure) {
    var note = new StringBuilder();
    boolean askew = false;
    for (TypeRequest.Joint joint : request.joints()) {
      boolean straight = straight(request.line().stations(), joint.low());
      askew |= !straight;
      note.append(" The ")
          .append(structure)
          .append(" meets ")
          .append(joint.other())
          .append(" between stations ")
          .append(joint.low())
          .append(" and ")
          .append(joint.low() + 1)
          .append(straight ? "." : ", where the line is slanted or bent.");
    }
    note.append(" It stops because of the columns that it gives up there.");
    return note.append(
            askew
                ? " Meet on a straight piece along x or z, or take another type."
                : " Take another type, or meet elsewhere.")
        .toString();
  }

  /// Whether the line runs along x or along z for eight stations to either side of a joint.
  private static boolean straight(List<Position> stations, int low) {
    Position at = stations.get(low);
    List<Position> about =
        stations.subList(Math.max(0, low - 8), Math.min(stations.size(), low + 10));
    return about.stream().allMatch(near -> near.x() == at.x())
        || about.stream().allMatch(near -> near.z() == at.z());
  }

  /// Whether the column of a block goes to a structure that meets this one.
  boolean theirs(Position block) {
    if (stranded.contains(block)) {
      return true;
    }
    for (int i = 0; i < joints.size(); i++) {
      if (theirs(i, block)) {
        return true;
      }
    }
    return false;
  }

  /// Whether this structure meets another past its last station, or else before its first.
  boolean meets(boolean last) {
    return joints.stream().anyMatch(joint -> joint.lower() == last);
  }

  /// The legs of one support without the columns that go to a structure that this one meets. A
  /// rectangle that loses a column is no longer held to its size.
  List<LegShapes.Shape> cut(List<LegShapes.Shape> legs) {
    return joints.isEmpty() ? legs : legs.stream().map(this::cut).toList();
  }

  private LegShapes.Shape cut(LegShapes.Shape leg) {
    var pieces = new ArrayList<LegShapes.Piece>();
    boolean whole = true;
    for (LegShapes.Piece piece : leg.pieces()) {
      List<Position> own = piece.columns().stream().filter(at -> !theirs(at)).toList();
      whole &= own.size() == piece.columns().size();
      if (!own.isEmpty()) {
        pieces.add(new LegShapes.Piece(piece.across(), piece.station(), own, piece.stem()));
      }
    }
    return whole ? leg : new LegShapes.Shape(leg.offsets(), leg.move(), leg.turn(), false, pieces);
  }

  /// Whether a solved cell is one that this structure leaves to another. Gives up the pieces of a
  /// guide that its lost columns cut off, all but the largest. They would hang in the air, so from
  /// here on they count as the neighbor's.
  ///
  /// @param guides the blocks of each built guide
  void strand(Stream<Set<Position>> guides) {
    if (joints.isEmpty()) {
      return;
    }
    guides
        .toList()
        .forEach(guide -> {
          var own = new LinkedHashSet<>(guide);
          own.removeIf(this::theirs);
          if (own.size() < guide.size()) {
            pieces(own).stream().skip(1).forEach(stranded::addAll);
          }
        });
  }

  /// The face connected pieces of some blocks, the largest first.
  private static List<List<Position>> pieces(Set<Position> blocks) {
    var pieces = new ArrayList<List<Position>>();
    var left = new LinkedHashSet<>(blocks);
    while (!left.isEmpty()) {
      var piece = new ArrayList<Position>(List.of(left.getFirst()));
      left.removeFirst();
      for (int i = 0; i < piece.size(); i++) {
        Position at = piece.get(i);
        Stream.concat(
                beside(at),
                Stream.of(
                    new Position(at.x(), at.y() - 1, at.z()),
                    new Position(at.x(), at.y() + 1, at.z())))
            .filter(left::remove)
            .forEach(piece::add);
      }
      pieces.add(piece);
    }
    pieces.sort(Comparator.<List<Position>>comparingInt(List::size).reversed());
    return pieces;
  }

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
        && Math.abs(nearest - met.face()) <= ABREAST + Math.ceil(apart(column, nearest))
        && reached(joint, column)) {
      return !met.bored();
    }
    return goes;
  }

  /// Whether the lines of a tunnel reach a column at its end.
  private boolean reached(int joint, Position column) {
    TypeRequest.Joint met = joints.get(joint);
    return ends.computeIfAbsent(joint, _ -> new End(met))
        .holds(column, Math.min(NEAR, (long) Math.ceil(apart(column, met.face())) + 1));
  }

  /// How far a column is from a station.
  private double apart(Position column, int station) {
    Position at = stations.get(station);
    return Math.hypot(column.x() - at.x(), column.z() - at.z());
  }

  /// The columns at a tunnel's end. Each is kept with the narrowest reach to either side of the
  /// line that takes it in, so the answer for a column is the same whichever columns were asked
  /// before it. A line that leaves the site cannot be read and takes in no column. A tunnel that
  /// wide stops when it lays its own lines, so the one that meets it must not stop for it here.
  private final class End {
    private final int face;
    private final int sign;
    private final int first;
    private final int last;
    private final Walk walk;
    private final Map<Position, Long> narrowest = new HashMap<>();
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
      while (reach < out) {
        widen();
      }
      Long taken = narrowest.get(column);
      return taken != null && taken <= out;
    }

    /// One block farther to each side, with the face that a tunnel that wide would form: it fills
    /// rows that no single line reaches.
    private void widen() {
      reach++;
      add(reach);
      add(-reach);
      TunnelFace.columns(walk, face, sign, 0, 0, left, right)
          .keySet()
          .forEach(column -> narrowest.putIfAbsent(column, reach));
    }

    /// A side goes no wider past an offset that cannot be laid, at a bend anywhere along the line,
    /// so that the face is never asked to fill an offset that was passed over.
    private void add(long across) {
      long laid = across < 0 ? -left : right;
      if (Math.abs(across) > laid + 1 || !walk.fitsAt(across)) {
        return;
      }
      try {
        for (int station = first; station <= last; station++) {
          for (Position at : walk.stretch(across, station)) {
            narrowest.putIfAbsent(new Position(at.x(), 0, at.z()), reach);
          }
        }
      } catch (Refusal _) {
        return;
      }
      left = Math.min(left, across);
      right = Math.max(right, across);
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
    boolean tunnel = frame.spec.kind() == StructureType.Kind.TUNNEL;
    for (int joint = 0; joint < joints.size(); joint++) {
      int end = joints.get(joint).lower() ? frame.last() : frame.first;
      Set<Position> attached = tunnel ? attached(frame, joint) : Set.of();
      for (long across : frame.columns.offsets()) {
        for (Position at : past(frame, joint, across)) {
          if (tunnel && !attached.contains(new Position(at.x(), 0, at.z()))) {
            continue;
          }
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

  /// Which of the columns past a joined end touch one that the structure keeps, by themselves or
  /// over others past it, at height zero. A tunnel takes up only these: the portal would set any
  /// other to stand by itself in the air, where its neighbor went to the structure that it meets.
  private Set<Position> attached(Frame frame, int joint) {
    int end = joints.get(joint).lower() ? frame.last() : frame.first;
    var kept = new HashSet<Position>();
    var open = new LinkedHashSet<Position>();
    for (long across : frame.columns.offsets()) {
      int to = (int) Math.min(frame.last(), end + NEAR);
      for (int station = (int) Math.max(frame.first, end - NEAR); station <= to; station++) {
        if (!frame.columns.at(across, station).isEmpty()) {
          frame.walk.stretch(across, station).stream()
              .filter(at -> !theirs(at))
              .forEach(at -> kept.add(new Position(at.x(), 0, at.z())));
        }
      }
      past(frame, joint, across).forEach(at -> open.add(new Position(at.x(), 0, at.z())));
    }
    var attached = new HashSet<Position>();
    boolean grew = true;
    while (grew) {
      grew = false;
      for (Position at : open) {
        if (!attached.contains(at)
            && beside(at).anyMatch(next -> kept.contains(next) || attached.contains(next))) {
          attached.add(at);
          grew = true;
        }
      }
    }
    return attached;
  }

  private static Stream<Position> beside(Position at) {
    return Stream.of(
        at,
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x(), at.y(), at.z() - 1),
        new Position(at.x(), at.y(), at.z() + 1));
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
