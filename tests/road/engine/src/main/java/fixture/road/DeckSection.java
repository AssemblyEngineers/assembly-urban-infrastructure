package fixture.road;

import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Side;

/// The deck of the stand-in road as its kit draws it, in the section `deck_` and the width. The
/// solver and the lowerer both read it here.
public final class DeckSection {
  private static final Name SURFACE = new Name("deck");

  private DeckSection() {}

  /// The name of the section that draws a deck of a width.
  public static Name name(long width) {
    return new Name("deck_" + width);
  }

  /// The cells of the deck from left to right, or an empty list when the section is not one block
  /// thick under the whole width, which is what the road's formation is worked out for.
  ///
  /// The road is a stand-in, so it takes the blocks as the kit writes them and turns none with the
  /// line. A kit for it holds blocks that look the same from every side.
  ///
  /// @param kit a kit that has the section [#name]
  public static List<Section> cells(Kit kit, long width) throws LoweringRefusal {
    List<Section> cells = kit.section(name(width), Side.EAST, 0, 1, new Paint());
    if (cells.size() != width) {
      return List.of();
    }

    long across = -(width / 2);
    for (Section cell : cells) {
      if (cell.across() != across || cell.up() != 0 || cell.toUp() != 0) {
        return List.of();
      }
      across++;
    }
    return cells;
  }

  /// The paint `deck` is the road's surface and every other paint is its edge.
  private static final class Paint implements KitPainter {
    @Override
    public Optional<Part> paint(Name paint, BlockState block) {
      boolean surface = paint.equals(SURFACE);
      return Optional.of(
          Part.of(surface ? Engine.SURFACE : Engine.EDGE, surface ? "deck" : "edge", block));
    }
  }
}
