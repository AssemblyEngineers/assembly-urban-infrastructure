package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;

/// Shapes of conduits over the Engine's own lowering.
final class ConduitSite {
  private ConduitSite() {}

  /// A lining of one block, its floor of a part of its own, as the built-in conduit types have.
  static final List<TypeSpec.Layer> LAYERS =
      List.of(
          new TypeSpec.Layer(new Name("lining"), TypeSpec.Sides.WALLS),
          new TypeSpec.Layer(new Name("lining"), TypeSpec.Sides.ROOF),
          new TypeSpec.Layer(new Name("invert"), TypeSpec.Sides.FLOOR));

  static ConduitShape.Size size(long width, long height) {
    return new ConduitShape.Size(width, height, LAYERS, 0, 1);
  }

  static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  /// A line of straight legs.
  static StructureLine path(Position... corners) {
    var radii = new ArrayList<Long>();
    for (int i = 0; i < corners.length; i++) {
      radii.add(0L);
    }
    return EngineSite.line(List.of(corners), radii);
  }

  static ConduitShape shape(String name, StructureLine line, ConduitShape.Size size) {
    return shape(name, line, size, false, List.of());
  }

  static ConduitShape shape(
      String name,
      StructureLine line,
      ConduitShape.Size size,
      boolean drain,
      List<Integer> shafts) {
    return ConduitShape.of(
        new Name(name),
        drain,
        line,
        size,
        forms -> EngineLowering.lower(EngineSite.BOX, forms),
        shafts,
        1,
        false);
  }

  /// A conduit whose shafts are wider than a block and hold no ladder.
  static ConduitShape shafted(
      String name, StructureLine line, ConduitShape.Size size, long wide, List<Integer> shafts) {
    return ConduitShape.of(
        new Name(name),
        false,
        line,
        size,
        forms -> EngineLowering.lower(EngineSite.BOX, forms),
        shafts,
        wide,
        false);
  }

  /// A conduit whose shafts hold a ladder.
  static ConduitShape climbed(
      String name, StructureLine line, ConduitShape.Size size, long wide, List<Integer> shafts) {
    return ConduitShape.of(
        new Name(name),
        false,
        line,
        size,
        forms -> EngineLowering.lower(EngineSite.BOX, forms),
        shafts,
        wide,
        true);
  }
}
