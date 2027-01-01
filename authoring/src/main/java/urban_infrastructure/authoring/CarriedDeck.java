package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// The boxes in which a structure holds up the deck of the element it carries. The reference's
/// "What a carried kind declares" states the rule that the host's spans and these boxes share.
///
/// A column of the host's band belongs to the station of the whole line nearest to it in plan, the
/// earlier one when two are as near, and has that station's height. The boxes hold the columns of
/// the structure's stretch, so a structure from one station to another claims exactly what a span
/// of the host over those stations asks for.
///
/// Where the line passes over itself, a column has this one height and no other, so the deck of the
/// other pass is in no box.
final class CarriedDeck {
  private static final Name WIDTH = new Name("width");

  private static final Comparator<Position> ALONG_X =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::x);

  private static final Comparator<Box> BESIDE_ALONG_Z =
      Comparator.comparingLong((Box box) -> box.min().y())
          .thenComparingLong(box -> box.min().x())
          .thenComparingLong(box -> box.max().x())
          .thenComparingLong(box -> box.min().z());

  private CarriedDeck() {}

  /// The surface blocks of the deck that a structure carries, which stay its host's.
  ///
  /// @param whole those of the host's whole line, with both heights where it passes over itself
  /// @param stretch those along the structure's own stretch, which are among `whole`
  record Cells(Set<Position> whole, Set<Position> stretch) {
    static final Cells NONE = new Cells(Set.of(), Set.of());
  }

  /// How many blocks wide the deck of a host is. Only for a host whose line has been read, which
  /// refuses one without a width.
  static long width(Problem problem, Name host) {
    return problem.named(host).integer(WIDTH);
  }

  /// The deck of the element that a structure carries.
  ///
  /// @param line the line of a structure with `carries`, as read from its host
  static Cells cells(Problem problem, StructureLine line) {
    long width = width(problem, problem.element().element(StructureMembers.CARRIES.name()));
    return cells(line, width);
  }

  /// The same deck for a proposed host whose width is given by the caller.
  static Cells cells(StructureLine line, long width) {
    return new Cells(whole(line, width), stretch(line, width));
  }

  /// The surface of just the stretch, independent of which cells the host has claimed.
  static Set<Position> stretch(StructureLine line, long width) {
    return new HashSet<>(
        surface(line.stations(), line.line().cells(width), line.first(), line.last()));
  }

  /// The surface blocks of the deck along the host's whole line.
  ///
  /// @param line the host's line, of which the stretch is not read
  /// @param width the columns of its deck
  static Set<Position> whole(StructureLine line, long width) {
    List<Position> stations = line.stations();
    List<Path.BandCell> band = line.line().cells(width);
    var whole = new HashSet<Position>(surface(stations, band, 0, stations.size() - 1));
    // A column that the line passes over twice keeps the deck at both heights.
    var laid = LaidLine.of(line.corners(), line.radii()).at(stations);
    whole.addAll(HostLine.crossings(laid, width));
    return whole;
  }

  /// @param line the host's whole line and the stretch of it that the structure covers
  /// @param band the columns under the deck of the whole line
  /// @param deep how many blocks thick the deck is
  static List<Box> boxes(StructureLine line, List<Path.BandCell> band, long deep) {
    List<Position> columns = surface(line.stations(), band, line.first(), line.last());
    return joinedAlongZ(runsAlongX(columns)).stream().map(box -> deepened(box, deep)).toList();
  }

  /// The surface block of each column whose station is from `first` to `last`: the deck that the
  /// host has there, which a structure over those stations claims.
  ///
  /// @param stations the stations of the host's whole line
  /// @param band the columns under the deck of the whole line
  static List<Position> surface(
      List<Position> stations, List<Path.BandCell> band, int first, int last) {
    Map<Position, Integer> firstStations = HostLine.firstStations(stations, 0, stations.size() - 1);
    var columns = new ArrayList<Position>();
    for (Path.BandCell cell : band) {
      Position at = cell.at();
      int nearest = HostLine.nearest(at, firstStations);
      if (nearest >= first && nearest <= last) {
        columns.add(new Position(at.x(), stations.get(nearest).y(), at.z()));
      }
    }
    return columns;
  }

  /// The cells that follow each other toward +x, as one box each.
  private static List<Box> runsAlongX(List<Position> cells) {
    var runs = new ArrayList<Box>();
    for (Position at : cells.stream().sorted(ALONG_X).toList()) {
      Box last = runs.isEmpty() ? null : runs.getLast();
      if (last != null
          && last.max().y() == at.y()
          && last.max().z() == at.z()
          && last.max().x() + 1 == at.x()) {
        runs.set(runs.size() - 1, new Box(last.min(), at));
      } else {
        runs.add(new Box(at, at));
      }
    }
    return runs;
  }

  /// Joins runs of one height and extent that lie beside each other along z.
  private static List<Box> joinedAlongZ(List<Box> runs) {
    var boxes = new ArrayList<Box>();
    for (Box run : runs.stream().sorted(BESIDE_ALONG_Z).toList()) {
      Box last = boxes.isEmpty() ? null : boxes.getLast();
      if (last != null
          && last.min().y() == run.min().y()
          && last.min().x() == run.min().x()
          && last.max().x() == run.max().x()
          && last.max().z() + 1 == run.min().z()) {
        boxes.set(boxes.size() - 1, new Box(last.min(), run.max()));
      } else {
        boxes.add(run);
      }
    }
    return boxes;
  }

  /// A box of surface columns, taken down to the underside of the deck.
  private static Box deepened(Box box, long deep) {
    Position min = box.min();
    return new Box(new Position(min.x(), min.y() - deep + 1, min.z()), box.max());
  }
}
