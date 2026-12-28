package urban_infrastructure.authoring;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.IntFunction;
import org.assemblyengine.extension.api.space.Position;

/// What a culvert, a lock and a weir draw: the top of their floor and the water along the line, and
/// what they ask of an earthwork. All of it comes from what the solve has laid, so it reads nothing
/// of the world and adds nothing that makes a solve stale.
final class WaterDrawing {
  private WaterDrawing() {}

  /// @param invert the highest block of the floor or sill at a station
  /// @param water the water block at the top at a station
  /// @param formation the bytes of what the solve asks of an earthwork
  static SolvedDrawing of(
      StructureLine line,
      IntFunction<OptionalLong> invert,
      IntFunction<OptionalLong> water,
      ByteBuffer formation) {
    return new SolvedDrawing(
        line.first(),
        line.stations().subList(line.first(), line.last() + 1),
        List.of(track(line, "invert", invert), track(line, "water", water)),
        List.of(),
        List.of(),
        FormationDrawing.of(formation));
  }

  /// A weir's floor and water, by what it laid in the column of each station. Where it laid no
  /// water, the water is the named level of the side of the crest that the station is on.
  ///
  /// @param upper the level of the water above the weir
  /// @param lower the level of the water below it
  static SolvedDrawing weir(
      WeirLaid weir, StructureLine line, long upper, long lower, ByteBuffer formation) {
    var water = new HashMap<Position, Long>();
    weir.path.forEach(at -> water.merge(column(at), at.y(), Math::max));
    var lip = new HashSet<Position>();
    weir.crest.forEach(at -> lip.add(column(at)));
    int crest = 0;
    while (crest < line.last() && !lip.contains(column(line.stations().get(crest)))) {
      crest++;
    }
    int first = crest;
    // On a slant the line can pass through a column of a side wall, which has no water over it.
    return of(
        line,
        at -> {
          Position column = column(line.stations().get(at));
          WeirLaid.Run run = weir.solid.get(column);
          return run == null || !water.containsKey(column)
              ? OptionalLong.empty()
              : OptionalLong.of(run.top());
        },
        at -> {
          long side = at < first ? upper : lower;
          return OptionalLong.of(water.getOrDefault(column(line.stations().get(at)), side));
        },
        formation);
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// A track with a height for each station of the stretch, as `height` gives it.
  private static SolvedDrawing.Track track(
      StructureLine line, String kind, IntFunction<OptionalLong> height) {
    var heights = new ArrayList<OptionalLong>();
    for (int at = line.first(); at <= line.last(); at++) {
      heights.add(height.apply(at));
    }
    return new SolvedDrawing.Track(kind, heights);
  }
}
