package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// The ground a weir asks of an earthwork that fits it. Each column that stands on ground is held
/// by itself, with a face on all four sides, so that no slope leads from it: walls at their top,
/// the sill and the floor at theirs, both kept clear above. What holds water seals. The cells that
/// water may be in are a spill, so that the upper water body may stand against the crest and
/// nowhere else.
///
/// The weir's own cells are claimed by the solve, as every structure's are.
final class WeirFormation {
  private static final Formation.Side[] SIDES = {
    Formation.Side.WEST, Formation.Side.EAST, Formation.Side.NORTH, Formation.Side.SOUTH
  };

  private WeirFormation() {}

  /// @param emptied the cells that the weir keeps empty in this solve
  static void claim(
      WeirDesign design, WeirLaid laid, StructureFormation formation, List<Position> emptied) {
    laid.held.forEach((column, at) -> {
      int x = Math.toIntExact(column.x());
      int z = Math.toIntExact(column.z());
      int height = Math.toIntExact(at);
      long surface = design.terrain().surface(column.x(), column.z());
      for (Formation.Side side : SIDES) {
        formation.face(x, z, height, side);
      }
      formation.column(
          x, z, height, Math.toIntExact(Math.max(0, Math.max(laid.top, surface) - at)));
    });
    laid.sealed.forEach((column, run) -> {
      if (run.bottom() <= run.top()) {
        formation.seal(
            Math.toIntExact(column.x()),
            Math.toIntExact(column.z()),
            Math.toIntExact(run.bottom()),
            Math.toIntExact(run.top()));
      }
    });
    Set<Position> kept = new HashSet<>(emptied);
    Set<Position> opened = new HashSet<>(laid.emptied);
    laid.path.stream()
        .filter(opened::contains)
        .forEach(at -> spill(formation, at, !kept.contains(at)));
  }

  /// A water body stops beside a cell that nothing marks. The solve claims each cell that the weir
  /// keeps empty. One where the dam still stands is claimed here: the dam's own solve takes that
  /// block away, and the water body has to know by then that water leaves there.
  private static void spill(StructureFormation formation, Position at, boolean dams) {
    int x = Math.toIntExact(at.x());
    int y = Math.toIntExact(at.y());
    int z = Math.toIntExact(at.z());
    if (dams) {
      formation.holdAir(x, z, y);
    }
    formation.spill(x, z, y, y);
  }
}
