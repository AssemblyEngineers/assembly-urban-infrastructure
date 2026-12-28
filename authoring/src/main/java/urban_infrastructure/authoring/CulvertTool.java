package urban_infrastructure.authoring;

import java.util.List;
import java.util.Optional;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SequenceGesture;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.Tool;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.Culvert;

/// Places a culvert: an open path along the water, from one side of an embankment to the other. A
/// culvert carries nothing, so the tool picks no road.
final class CulvertTool implements Tool {
  private static final Name NAME = new Name("culvert");

  private static final LinePlacing.Words WORDS = new LinePlacing.Words("culvert", "path or radius");

  static void register(AuthoringRegistry registry) {
    registry.tool(
        new ToolDeclaration(
            NAME,
            List.of(Culvert.KIND),
            List.of(),
            new CulvertTool(),
            List.of(),
            List.of(),
            Optional.of(new SequenceGesture(2, LaidLine.MAX_CORNERS, false))));
  }

  @Override
  public Session scratch(Name kind, Name element) {
    return new LinePlacing(
        new LinePlacing.Saved(
            WORDS, false, false, false, PlacingInputs.Forms.NEW, List.of(), -1, List.of()));
  }

  @Override
  public Session begin(Element element) {
    return new LinePlacing(LinePlacing.Saved.of(element, WORDS, false, List.of(), List.of()));
  }
}
