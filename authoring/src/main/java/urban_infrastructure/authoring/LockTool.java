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
import urban_infrastructure.Lock;

/// Places a lock: two points, from its upper gate to its lower one. A lock carries nothing, so the
/// tool picks no road.
final class LockTool implements Tool {
  private static final Name NAME = new Name("lock");

  private static final LinePlacing.Words WORDS = new LinePlacing.Words("lock", "path");

  static void register(AuthoringRegistry registry) {
    registry.tool(
        new ToolDeclaration(
            NAME,
            List.of(Lock.KIND),
            List.of(),
            new LockTool(),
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
