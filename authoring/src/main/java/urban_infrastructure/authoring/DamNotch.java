package urban_infrastructure.authoring;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Wall;

/// The openings that a wall that holds water leaves for the weirs that name it in `dam`: every
/// block of it in their columns from its water level up. It seals everything else.
///
/// @param spillways the openings, one for each weir
/// @param level the y of the highest water that the dam holds
/// @param cells the blocks that the dam leaves out
record DamNotch(List<Spillway> spillways, long level, Set<Position> cells) {
  /// How far above the highest top of the wall its coping and what stands on it may reach.
  private static final int ABOVE = 2;

  /// The openings of a wall, none where no weir names it.
  ///
  /// @param whole the wall as it is laid with none
  /// @throws earthworks.authoring.Refusal where an opening cannot be cut where its weir runs
  static DamNotch of(WallDesign design, TypeLayout whole) {
    Element dam = design.problem().element();
    List<Spillway> spillways = Spillway.of(design.problem(), dam.name());
    if (spillways.isEmpty()) {
      return new DamNotch(spillways, 0, Set.of());
    }
    TypeSpec.Wall type = design.type().spec().requiredWall();
    if (WeirDam.topHeight(dam, type).isEmpty()) {
      throw design.refuse(Wall.TOP, WeirDam.followTheLine(dam.name()));
    }
    if (type.thick() > WeirDamPlan.CREST) {
      throw design.refuse(
          StructureMembers.TYPE,
          "The dam "
              + dam.name().text()
              + " is "
              + type.thick()
              + " blocks thick, and water gets over a crest of "
              + WeirDamPlan.CREST
              + " at the most. Give a dam with a spillway a thinner type.");
    }
    List<Position> path = Spillway.path(dam);
    List<Long> radii =
        dam.has(StructureMembers.RADIUS.name())
            ? dam.integers(StructureMembers.RADIUS.name())
            : List.of();
    for (Spillway spillway : spillways) {
      Spillway.Result result = spillway.crossing(path, radii, type.thick(), type.copingOut());
      if (result.crossing().isEmpty()) {
        throw design.refuse(
            StructureMembers.PATH,
            "The dam "
                + dam.name().text()
                + " cannot leave an opening for the weir "
                + spillway.weir().text()
                + ": "
                + result.why());
      }
    }
    Spillway.crowded(spillways)
        .ifPresent(why -> {
          throw design.refuse(StructureMembers.PATH, why);
        });
    long level = WallSeal.level(WallSite.of(design), whole.wallTops());
    long highest = whole.wallTops().stream().mapToLong(Long::longValue).max().orElseThrow();
    var cells = new TreeSet<Position>(WeirLaid.ORDER);
    for (Spillway spillway : spillways) {
      for (long along = Math.min(spillway.from(), spillway.to());
          along <= Math.max(spillway.from(), spillway.to());
          along++) {
        for (long across = spillway.first(); across <= spillway.last(); across++) {
          Position column = spillway.column(along, across);
          for (long y = level; y <= highest + ABOVE; y++) {
            cells.add(new Position(column.x(), y, column.z()));
          }
        }
      }
    }
    return new DamNotch(spillways, level, Collections.unmodifiableSet(cells));
  }

  /// The dam omits its opening from the plan. Remember it in the formation so a later closure knows
  /// where the water ran, including cells that were empty to begin with.
  void claim(StructureFormation formation, Lowered whole, Lowered lowered) {
    // The clipping prism reaches into the lake. Only the dam's omitted blocks are its opening.
    for (Position at : cells) {
      if (whole.cells().containsKey(at) && !lowered.cells().containsKey(at)) {
        formation.clearNotch(at);
      }
    }
  }

  /// The columns, at height 0, of the openings.
  Set<Position> columns() {
    var columns = new HashSet<Position>();
    cells.forEach(at -> columns.add(new Position(at.x(), 0, at.z())));
    return columns;
  }

  /// What the review says of the openings, each sentence with a space before it.
  String told() {
    var told = new StringBuilder();
    for (Spillway spillway : spillways) {
      told.append(" It leaves an opening ")
          .append(spillway.width())
          .append(" wide from Y ")
          .append(level)
          .append(" up for the spillway ")
          .append(spillway.weir().text())
          .append(". Apply the two together: without the weir, water at the dam's level runs out")
          .append(" through it.");
    }
    return told.toString();
  }
}
