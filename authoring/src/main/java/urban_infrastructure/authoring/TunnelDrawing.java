package urban_infrastructure.authoring;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntFunction;
import java.util.regex.Pattern;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// What a tunnel and a conduit draw: the ground over the lining and the clear space along the line,
/// their portals, ribs, shafts and junctions, what they ask of an earthwork and the box of a
/// protection. It reads nothing of the world, so it adds nothing that makes a solve stale.
final class TunnelDrawing {
  private static final Pattern RIB =
      Pattern.compile("t(" + PartClasses.RIB + "|" + (PartClasses.RIB - 1) + ")c?x?");

  private final StructureLine line;
  private final Map<Position, Integer> stations;
  private final List<SolvedDrawing.Line> lines = new ArrayList<>();

  /// @param line the line with the stretch that is built
  TunnelDrawing(StructureLine line) {
    this.line = line;
    this.stations = HostLine.firstStations(line.stations(), line.first(), line.last());
  }

  /// The drawing with the lines that were added.
  ///
  /// @param profile the ground over the lining at each station of the stretch
  /// @param minCover the least ground over the lining
  /// @param clear the clear space
  SolvedDrawing drawing(TunnelProfile profile, long minCover, Collection<Position> clear) {
    Map<Integer, TreeSet<Long>> passage = heights(clear);
    List<SolvedDrawing.Track> tracks =
        List.of(
            over("roof", profile, at -> profile.roof(at).y()),
            over("cover", profile, at -> profile.roof(at).y() + profile.cover()[at]),
            over("cover_needed", profile, at -> profile.roof(at).y() + minCover),
            track(
                "clear_bottom",
                at -> passage.containsKey(at) ? of(passage.get(at).first()) : OptionalLong.empty()),
            track(
                "clear_top",
                at -> passage.containsKey(at) ? of(passage.get(at).last()) : OptionalLong.empty()));
    return new SolvedDrawing(
        line.first(),
        line.stations().subList(line.first(), line.last() + 1),
        tracks,
        List.of(),
        List.of(),
        lines);
  }

  private static OptionalLong of(long height) {
    return OptionalLong.of(height);
  }

  /// A track with a height for each station, as `height` gives it for the absolute station.
  private SolvedDrawing.Track track(String kind, IntFunction<OptionalLong> height) {
    var heights = new ArrayList<OptionalLong>();
    for (int at = line.first(); at <= line.last(); at++) {
      heights.add(height.apply(at));
    }
    return new SolvedDrawing.Track(kind, heights);
  }

  /// A track of the ground over the lining, not known where the profile has no column.
  private SolvedDrawing.Track over(String kind, TunnelProfile profile, IntFunction<Long> height) {
    return track(
        kind,
        station -> {
          int at = station - line.first();
          return profile.cover()[at] == TunnelProfile.NONE
              ? OptionalLong.empty()
              : of(height.apply(at));
        });
  }

  /// The heights of some blocks, by the station of their column.
  private Map<Integer, TreeSet<Long>> heights(Collection<Position> blocks) {
    return heights(blocks, stations);
  }

  /// The heights of some blocks, by the station of `stations` that is nearest to their column.
  static Map<Integer, TreeSet<Long>> heights(
      Collection<Position> blocks, Map<Position, Integer> stations) {
    var heights = new TreeMap<Integer, TreeSet<Long>>();
    for (Position at : blocks) {
      int station = HostLine.nearest(new Position(at.x(), 0, at.z()), stations);
      heights.computeIfAbsent(station, _ -> new TreeSet<>()).add(at.y());
    }
    return heights;
  }

  /// A `portal` line for each portal, up the headwall at its station.
  void portals(List<TunnelMouth> mouths) {
    for (TunnelMouth mouth : mouths) {
      Position at = line.stations().get(mouth.station());
      upright("portal", at.x(), at.z(), at.y(), at.y() + mouth.roof());
    }
  }

  /// A `rib` line for each rib, at the station in its middle.
  void ribs(Map<Position, LoweredCell> cells) {
    var ribs = new ArrayList<Position>();
    cells.forEach((at, cell) -> {
      if (cell.part().filter(part -> RIB.matcher(part.tag()).matches()).isPresent()) {
        ribs.add(at);
      }
    });
    stretches("rib", ribs);
  }

  /// A `junction` line for each stretch where the passage is open to another.
  void junctions(Collection<Position> open) {
    stretches("junction", open);
  }

  /// One line for each run of stations that have one of the blocks, at the station in the middle,
  /// from the lowest of the blocks to the highest.
  private void stretches(String kind, Collection<Position> blocks) {
    Map<Integer, TreeSet<Long>> heights = heights(blocks);
    int from = -1;
    long low = Long.MAX_VALUE;
    long high = Long.MIN_VALUE;
    for (var station : heights.entrySet()) {
      if (from < 0) {
        from = station.getKey();
      }
      low = Math.min(low, station.getValue().first());
      high = Math.max(high, station.getValue().last());
      if (!heights.containsKey(station.getKey() + 1)) {
        Position at = line.stations().get((from + station.getKey()) / 2);
        upright(kind, at.x(), at.z(), low, high);
        from = -1;
        low = Long.MAX_VALUE;
        high = Long.MIN_VALUE;
      }
    }
  }

  /// A `shaft` line up the middle of each shaft, from the floor to the highest block it keeps
  /// clear.
  void shafts(List<ConduitShape.Shaft> shafts, Collection<Position> clear) {
    for (ConduitShape.Shaft up : shafts) {
      long top = clear.stream().filter(up::clear).mapToLong(Position::y).max().orElse(up.bottom());
      long middle = (up.size() - 1) / 2;
      upright("shaft", up.minX() + middle, up.minZ() + middle, up.floor(), top);
    }
  }

  private void upright(String kind, long x, long z, long low, long high) {
    lines.add(
        new SolvedDrawing.Line(kind, List.of(new Position(x, low, z), new Position(x, high, z))));
  }

  /// The box of the protection, as two of its corners.
  void protection(Box box) {
    Position max = box.max();
    lines.add(
        new SolvedDrawing.Line(
            "protection", List.of(box.min(), new Position(max.x() + 1, max.y() + 1, max.z() + 1))));
  }

  /// The faces and openings that the structure asks of an earthwork.
  void formation(ByteBuffer formation) {
    lines.addAll(FormationDrawing.of(formation));
  }
}
