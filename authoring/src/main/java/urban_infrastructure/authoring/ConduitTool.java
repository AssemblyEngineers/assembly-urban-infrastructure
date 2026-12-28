package urban_infrastructure.authoring;

import java.util.List;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.Tool;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.Conduit;
import urban_infrastructure.Tunnel;

/// Places a conduit in one of the two forms of [LinePlacing]: a path of its own, each point at the
/// height of the floor there, the block walked on, or a road that it carries, whose line it
/// follows. Its type, `std_sewer` where it names none, gives its size.
final class ConduitTool implements Tool {
  private static final Name NAME = new Name("conduit");

  private static final LinePlacing.Words WORDS = new LinePlacing.Words("conduit", "path or radius");

  static void register(AuthoringRegistry registry) {
    registry.tool(LinePlacing.declaration(NAME, Conduit.KIND, new ConduitTool()));
  }

  @Override
  public Session scratch(Name kind, Name element) {
    return new LinePlacing(LinePlacing.Saved.nothing(WORDS, List.of()));
  }

  @Override
  public Session begin(Element element) {
    Name crosses = Tunnel.CROSSES.name();
    var crossed =
        IntStream.range(0, element.has(crosses) ? element.count(crosses) : 0)
            .mapToObj(i -> element.element(crosses, i))
            .toList();
    // Nothing of a conduit's own members keeps it off a road.
    return new LinePlacing(LinePlacing.Saved.of(element, WORDS, true, crossed, List.of()));
  }
}
