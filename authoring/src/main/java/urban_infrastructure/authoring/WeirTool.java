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
import urban_infrastructure.Weir;

/// Places a weir: two points, from its crest at the upper water to the lower water. A weir carries
/// nothing, so the tool picks no road.
final class WeirTool implements Tool {
  private static final Name NAME = new Name("weir");

  private static final LinePlacing.Words WORDS = new LinePlacing.Words("weir", "path");

  static void register(AuthoringRegistry registry) {
    registry.tool(
        new ToolDeclaration(
            NAME,
            List.of(Weir.KIND),
            List.of(),
            new WeirTool(),
            List.of(),
            List.of(),
            Optional.of(new SequenceGesture(2, 2, false))));
  }

  @Override
  public Session scratch(Name kind, Name element) {
    return new LinePlacing(line(PlacingInputs.Forms.NEW));
  }

  @Override
  public Session begin(Element element) {
    return new LinePlacing(line(PlacingInputs.Forms.of(element)));
  }

  private static LinePlacing.Saved line(PlacingInputs.Forms forms) {
    return new LinePlacing.Saved(WORDS, false, false, false, forms, List.of(), -1, List.of());
  }
}
