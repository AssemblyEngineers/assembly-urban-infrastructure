package urban_infrastructure.authoring;

import java.util.List;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.Tool;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.Wall;

/// Places a wall in one of the two forms of [LinePlacing]: a path of its own along the front of its
/// top, with the ground it holds on the left, or a road that it carries. What the height of a point
/// means is the wall's `top` and `top_height` to say, so the tool writes the points as they are
/// given and nothing beside them: a new wall has its kind's type and kit.
final class WallTool implements Tool {
  private static final Name NAME = new Name("wall");

  private static final LinePlacing.Words WORDS =
      new LinePlacing.Words("wall", "path, radius or top");

  static void register(AuthoringRegistry registry) {
    registry.tool(LinePlacing.declaration(NAME, Wall.KIND, new WallTool()));
  }

  @Override
  public Session scratch(Name kind, Name element) {
    return new LinePlacing(LinePlacing.Saved.nothing(WORDS, List.of()));
  }

  /// A saved wall that says how high it is takes no road, since a carried wall ends directly under
  /// the road's deck.
  @Override
  public Session begin(Element element) {
    boolean topless =
        !element.has(Wall.TOP.name())
            && !element.has(Wall.TOP_UP.name())
            && !element.has(Wall.TOP_HEIGHT.name());
    return new LinePlacing(LinePlacing.Saved.of(element, WORDS, topless, List.of(), List.of()));
  }
}
