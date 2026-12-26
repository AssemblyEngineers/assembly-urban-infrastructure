package fixture.road.authoring;

import earthworks.authoring.GroundHistory;
import fixture.road.Engine;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.authoring.SolvedWriter;

/// The `solved` member of a street, in this repository's format, so that `fixtures` reads its
/// lanes. The deck is saved cell by cell beside a line that lays nothing, and the lanes are the
/// columns it laid as surface. A road that a crossing took the whole width of saves no cell, no
/// lane, and the name of a slot with no place left.
final class StreetFile {
  private StreetFile() {}

  /// @param course the laid road
  /// @param deck the cells of the deck as the Engine lays them, none for a road that was taken
  /// @param cleared the upper halves of the plants whose lower half the deck covers
  static ByteBuffer of(
      Element road,
      Design design,
      Course course,
      ByteBuffer formation,
      Map<Position, LoweredCell> deck,
      List<Position> cleared,
      GroundHistory history) {
    var cells = new ArrayList<SolvedCell>();
    var lanes = new LinkedHashSet<Position>();
    deck.forEach((at, cell) ->
        cell.part()
            .ifPresent(part -> {
              cells.add(new SolvedCell(at, null, part));
              if (part.role().equals(Engine.SURFACE)) {
                lanes.add(at);
              }
            }));
    for (Position at : cleared) {
      var upper = new BlockState(history.originalBlock(at), Map.of());
      cells.add(new SolvedCell(at, upper, null));
    }
    return SolvedWriter.write(
        1, Engine.inputs(road), formation, line(design, course, lanes), cells);
  }

  private static SolvedLine line(Design design, Course course, Set<Position> lanes) {
    boolean taken = design.street() == Engine.TAKEN;
    List<Slot> slots = taken ? List.of(new Slot(new Name("lamps"), 0, 1, 8)) : List.of();
    List<List<SolvedSlotPoint>> points = taken ? List.of(List.of()) : List.of();
    long base = design.corners().getFirst().y();
    List<Anchor> path =
        design.corners().stream()
            .<Anchor>map(at -> new Anchor.At(new Position(at.x(), base, at.z())))
            .toList();
    var sweep =
        new Form.Sweep(
            path,
            design.radii(),
            Path.Laying.WALKED,
            List.of(),
            slots,
            List.of(new Key(new Place.Station(0), List.of())),
            List.of());
    int stations = course.stations().size();
    var line = new SolvedLine(stations, 0, stations - 1, sweep, points, List.of());
    return SolvedWriter.withLanes(line, lanes);
  }
}
