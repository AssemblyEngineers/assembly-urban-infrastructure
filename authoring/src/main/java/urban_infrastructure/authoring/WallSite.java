package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.Function;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The world and the choices that the water rules need. A trial has no later builders.
record WallSite(
    Name name,
    StructureType type,
    TypeRequest request,
    SnapshotWorld world,
    OptionalLong waterLevel,
    Function<BlockState, NaturalGround.Kind> natural,
    Function<List<Position>, List<Position>> followed) {
  /// A solve asks for later builders only where the water could get past an end.
  static WallSite of(WallDesign design) {
    var problem = design.problem();
    return new WallSite(
        problem.element().name(),
        design.type(),
        design.request(),
        design.world(),
        design.waterLevel(),
        NaturalGround.read(problem)::kindOf,
        open ->
            problem.builders(open).entrySet().stream()
                .filter(entry -> entry.getValue().followsTarget())
                .map(java.util.Map.Entry::getKey)
                .toList());
  }

  StructureLine line() {
    return request.line();
  }
}
