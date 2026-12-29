package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Culvert;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Wall;

/// The headwall at each end of a culvert, laid by the code of walls from the `wall_type` that the
/// culvert names. It stands across the last station of the path with its front out, and leaves the
/// mouth of the barrel open. On a slant the straight wall reaches into the channel where that goes
/// on past the end, and there it leaves the water open too.
final class CulvertHeadwalls {
  /// How far a headwall reaches past the clear width on each side.
  private static final long BESIDE = 2;

  private CulvertHeadwalls() {}

  /// @param open the clear space, which the headwalls leave clear and do not stand before
  static void lay(CulvertDesign design, CulvertPlan plan, List<Position> open) {
    var ends = new CulvertEnds(design.course());
    for (int station : new int[] {0, design.course().line().stations().size() - 1}) {
      Position out = ends.out(station);
      var mouth = new HashSet<Position>();
      for (Position at : open) {
        mouth.add(at);
        mouth.add(new Position(at.x() + out.x(), at.y(), at.z() + out.z()));
      }
      wall(design, plan, station, out, mouth);
    }
  }

  private static void wall(
      CulvertDesign design, CulvertPlan plan, int station, Position out, Set<Position> mouth) {
    Position at = design.course().line().stations().get(station);
    long floor = plan.water().floors().get(station);
    long half = (plan.width() + 1) / 2 + BESIDE;
    // The front of a wall is to the right of its path, so this way along it puts the front out.
    var from = new Position(at.x() - out.z() * half, floor, at.z() + out.x() * half);
    var to = new Position(at.x() + out.z() * half, floor, at.z() - out.x() * half);
    TypeLayout layout = layout(design, plan.height(), List.of(from, to));
    if (!(design.problem().lower(layout.forms()) instanceof Lowered lowered)) {
      throw design.refuse(
          Culvert.HEADWALL.name(), "The headwalls of " + design.name() + " cannot be laid.");
    }
    var cells = new TreeMap<Position, LoweredCell>(LockPlan.ORDER);
    cells.putAll(lowered.cells());
    cells.forEach((cell, laid) -> {
      Optional<Part> part = laid.part();
      if (part.isPresent() && !mouth.contains(cell) && !inOnwardWater(design, cell)) {
        plan.set().put(cell, Part.of(part.get().role(), part.get().tag(), laid.state()));
      }
    });
  }

  /// Whether a cell is water that the channel holds before the culvert or past it. Earthworks
  /// refuses a structure's block there.
  private static boolean inOnwardWater(CulvertDesign design, Position cell) {
    return design.course().onward().contains(new Position(cell.x(), 0, cell.z()))
        && design
            .channel()
            .map(body -> cell.y() > body.water().bed() && cell.y() <= body.water().level())
            .orElse(false);
  }

  private static TypeLayout layout(CulvertDesign design, long height, List<Position> corners) {
    Problem problem = design.problem();
    Element structure = problem.element();
    StructureType type =
        StructureType.read(
            problem, structure.elementOrDefault(Culvert.HEADWALL), StructureType.Kind.WALL);
    TypeSpec.Wall wall = type.spec().requiredWall();
    OptionalLong top =
        wall.topHeight().isPresent() ? OptionalLong.empty() : OptionalLong.of(height + 2);
    var choices =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            top,
            OptionalLong.empty(),
            Optional.empty(),
            1,
            List.of());
    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    Optional<String> kitPath =
        structure.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of(StructureMembers.DEFAULT_KIT);
    var roles = new TypeRoles(Wall.BODY, Wall.SURFACE, Wall.EDGE, Wall.FIXTURE);
    var request =
        new TypeRequest(
                line(design, corners),
                problem::lower,
                kit,
                terrain(design, WallLayout.above(wall, choices)),
                roles,
                TypeDeck.none(),
                choices,
                kitPath)
            .keeping(design.keepOut());
    return TypeLayout.lay(type, request);
  }

  static WallTerrain terrain(CulvertDesign design, long above) {
    // A water body may not be dug yet. Its bed and what stands over it never bear, so the footing
    // goes where it will have to once the bed is laid, and solving again moves nothing.
    Predicate<Position> remade =
        at ->
            design
                .channel()
                .map(body -> body.water().covers(at) && at.y() >= body.water().bed())
                .orElse(false);
    return new WallTerrain(
        SupportWorld.of(design.world(), design.natural(), remade, StructureBlocks.WORLD_BOTTOM),
        design.natural(),
        design.problem().bounds(),
        above,
        false,
        false,
        Map.of());
  }

  private static StructureLine line(CulvertDesign design, List<Position> corners) {
    var radii = List.of(0L, 0L);
    var source = new StopSubject(design.problem().element().name(), StructureMembers.PATH.name());
    try {
      LaidLine laid = LaidLine.of(corners, radii);
      return new StructureLine(
          laid.corners(),
          laid.radii(),
          laid.line(),
          laid.stations(),
          0,
          laid.stations().size() - 1,
          source);
    } catch (LaidLine.Unlayable unlayable) {
      throw new Refusal(unlayable.getMessage(), StructureBlocks.around(corners)).at(source);
    }
  }
}
