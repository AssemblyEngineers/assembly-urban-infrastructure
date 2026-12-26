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
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.authoring.SolvedWriter;

/// The `solved` member of a street, in this repository's format, so that `fixtures` reads its
/// lanes. The deck is saved cell by cell beside a line that lays nothing, and the lanes are the
/// columns it laid as surface. A street with raised walks has a slot along each, which follows no
/// section. A road that a crossing took the whole width of saves no cell, no lane, and the name of
/// a slot with no place left.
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
    var slots = new ArrayList<Slot>();
    var points = new ArrayList<List<SolvedSlotPoint>>();
    if (design.street() == Engine.TAKEN) {
      slots.add(new Slot(new Name("lamps"), 0, 1, 8));
      points.add(List.of());
    }
    long base = design.corners().getFirst().y();
    List<Position> plan =
        design.corners().stream().map(at -> new Position(at.x(), base, at.z())).toList();
    if (design.street() == Engine.RAISED) {
      List<Path.Cell> walk = new Path(plan, design.radii(), Path.Laying.WALKED).cells(0);
      long across = design.width() / 2 - 1;
      slots.add(new Slot(new Name("lamps_left"), -across, 1, 8));
      points.add(places(design, course, walk, -across));
      slots.add(new Slot(new Name("lamps_right"), across, 1, 8));
      points.add(places(design, course, walk, across));
    }
    var sweep =
        new Form.Sweep(
            plan.stream().<Anchor>map(Anchor.At::new).toList(),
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

  /// The places of a slot along a walk, at every 8 stations that the road has: the block over the
  /// deck there, which the raised walk fills.
  private static List<SolvedSlotPoint> places(
      Design design, Course course, List<Path.Cell> walk, long across) {
    var places = new ArrayList<SolvedSlotPoint>();
    for (int station = 0; station < walk.size(); station += 8) {
      if (design.crossedAt(station)) continue;

      Position at = walk.get(station).at();
      Side facing = walk.get(station).facing();
      long east = facing == Side.EAST ? 1 : facing == Side.WEST ? -1 : 0;
      long south = facing == Side.SOUTH ? 1 : facing == Side.NORTH ? -1 : 0;
      var place =
          new Position(
              at.x() - across * south,
              course.stations().get(station).y() + 1,
              at.z() + across * east);
      places.add(new SolvedSlotPoint(station, place, facing));
    }
    return places;
  }
}
