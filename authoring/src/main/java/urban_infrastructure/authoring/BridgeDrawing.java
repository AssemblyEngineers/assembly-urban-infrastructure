package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.space.Position;

/// What Studio draws of a solved bridge, gathered from what its solve worked out. It decides
/// nothing of the bridge. [StructureDrawing] gives the parts that any structure has, and this adds
/// the deck and the abutments' faces.
final class BridgeDrawing {
  private BridgeDrawing() {}

  static SolvedDrawing of(
      BridgeDesign design, SupportRounds.Outcome placed, TypeLayout layout, Lowered lowered) {
    var answer = (Supports.Answer.Placed) placed.answer();
    StructureLine line = design.line();
    var drawn =
        new StructureDrawing(
            line,
            design.request().choices().gaps(),
            design.world(),
            design.ground(),
            design.declared());
    var tracks =
        List.of(
            drawn.track(
                "deck_top",
                at ->
                    drawn.gapped(at)
                        ? OptionalLong.empty()
                        : OptionalLong.of(line.stations().get(at).y())),
            drawn.track(
                "soffit",
                at ->
                    drawn.gapped(at)
                        ? OptionalLong.empty()
                        : OptionalLong.of(design.asked().soffit(at))),
            drawn.ground());
    List<SolvedDrawing.Mark> marks =
        drawn.supports(
            Supports.walked(line, design.problem()::lower, design.request().roles()),
            placed.question().rows(),
            layout.line().supports(),
            support -> BridgeWords.station(BridgeWords.place(answer, support)));
    long width = design.asked().right() - design.asked().left() + 1;
    var bands =
        new ArrayList<SolvedDrawing.Band>(
            drawn.roads(
                design.crossed(),
                design.clearOverRoad(),
                lowered,
                design.carried().stretch(),
                width));
    bands.addAll(
        drawn.water(BridgeCheck.overWater(design, lowered), design.clearOverWater(), width));
    return drawn.drawing(tracks, marks, bands, faces(design));
  }

  /// The sides that the abutments' faces are on, each straight run of them as one line at the top
  /// of the block that the earthwork holds there.
  private static List<SolvedDrawing.Line> faces(BridgeDesign design) {
    Set<Position> alongX = new LinkedHashSet<>();
    Set<Position> alongZ = new LinkedHashSet<>();
    for (BridgeFormation.Face face : BridgeFormation.faces(design)) {
      long y = face.top() + 1L;
      Formation.Side side = face.side();
      if (side == Formation.Side.NORTH || side == Formation.Side.SOUTH) {
        long z = side == Formation.Side.NORTH ? face.z() : face.z() + 1L;
        alongX.add(new Position(face.x(), y, z));
      } else {
        long x = side == Formation.Side.WEST ? face.x() : face.x() + 1L;
        alongZ.add(new Position(x, y, face.z()));
      }
    }
    var lines = new ArrayList<SolvedDrawing.Line>(runs(alongX, 1, 0));
    lines.addAll(runs(alongZ, 0, 1));
    return lines;
  }

  /// Joins the sides that follow one another, each given by the corner it starts at.
  private static List<SolvedDrawing.Line> runs(Set<Position> starts, int x, int z) {
    var lines = new ArrayList<SolvedDrawing.Line>();
    for (Position start : starts) {
      if (starts.contains(new Position(start.x() - x, start.y(), start.z() - z))) {
        continue;
      }
      Position end = new Position(start.x() + x, start.y(), start.z() + z);
      while (starts.contains(end)) {
        end = new Position(end.x() + x, end.y(), end.z() + z);
      }
      lines.add(new SolvedDrawing.Line("face", List.of(start, end)));
    }
    return lines;
  }
}
