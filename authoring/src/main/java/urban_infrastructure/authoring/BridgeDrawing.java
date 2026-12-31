package urban_infrastructure.authoring;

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
            placed.question(),
            layout.line().supports(),
            support -> BridgeWords.station(BridgeWords.place(answer, support)));
    long width = design.asked().right() - design.asked().left() + 1;
    var bands =
        new ArrayList<SolvedDrawing.Band>(
            drawn.roads(
                design.roadways(),
                design.clearOverRoad(),
                lowered,
                design.carried().stretch(),
                width));
    bands.addAll(
        drawn.water(BridgeCheck.overWater(design, lowered), design.clearOverWater(), width));
    return drawn.drawing(tracks, marks, bands, faces(design, layout, lowered));
  }

  /// The sides that the abutments' faces are on, each straight run of them as one line at the top
  /// of the block that the earthwork holds there.
  private static List<SolvedDrawing.Line> faces(
      BridgeDesign design, TypeLayout layout, Lowered lowered) {
    Set<Position> alongX = new LinkedHashSet<>();
    Set<Position> alongZ = new LinkedHashSet<>();
    for (BridgeFormation.Face face : BridgeFormation.faces(design, lowered, layout.leftToRock())) {
      FormationDrawing.add(face.x(), face.top() + 1L, face.z(), face.side(), alongX, alongZ);
    }
    return FormationDrawing.joined(alongX, alongZ);
  }
}
