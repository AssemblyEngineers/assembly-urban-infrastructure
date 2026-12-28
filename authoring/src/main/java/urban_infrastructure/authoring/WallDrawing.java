package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.function.IntFunction;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.space.Position;

/// What a wall draws: its top and its footing along the line, the ground in front of it and behind
/// it, and what it asks of an earthwork. The ground is the height at which the wall asks an
/// earthwork to hold the columns beside it, and is unknown on a side where it holds none. The
/// ground that the world has there now can change with nothing in the wall changing.
final class WallDrawing {
  private WallDrawing() {}

  static SolvedDrawing of(
      WallDesign design, TypeLayout layout, Lowered lowered, ByteBuffer formation) {
    StructureLine line = design.line();
    TypeSpec.Wall wall = design.type().spec().wall();
    Supports.Walked walk = Supports.walked(line, design.problem()::lower, design.request().roles());
    int coping = wall.coping().isPresent() ? 1 : 0;
    List<Long> tops = layout.wallTops();

    var own = new HashSet<>(layout.wallColumns());
    var blocks =
        lowered.cells().keySet().stream()
            .filter(at -> own.contains(new Position(at.x(), 0, at.z())))
            .toList();
    var heights =
        TunnelDrawing.heights(
            blocks, HostLine.firstStations(line.stations(), line.first(), line.last()));

    var held = new HashMap<Position, Long>();
    Formation.decode(formation.duplicate())
        .rows()
        .forEach(row -> held.put(new Position(row.x(), 0, row.z()), (long) row.topY()));
    var tracks =
        List.of(
            track(line, "wall_top", at -> OptionalLong.of(tops.get(at - line.first()) + coping)),
            track(
                line,
                "footing",
                at ->
                    heights.containsKey(at)
                        ? OptionalLong.of(heights.get(at).first())
                        : OptionalLong.empty()),
            track(line, "ground_front", at -> ground(held, walk, 1, at)),
            track(line, "ground_back", at -> ground(held, walk, -wall.thick(), at)));
    return new SolvedDrawing(
        line.first(),
        line.stations().subList(line.first(), line.last() + 1),
        tracks,
        List.of(),
        List.of(),
        FormationDrawing.of(formation));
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

  /// The highest held ground of the columns that are an offset across from the line at a station.
  private static OptionalLong ground(
      Map<Position, Long> held, Supports.Walked walk, long across, int station) {
    return walk.stretch(across, station).stream()
        .map(at -> held.get(new Position(at.x(), 0, at.z())))
        .filter(Objects::nonNull)
        .mapToLong(Long::longValue)
        .max();
  }
}
