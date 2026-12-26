package urban_infrastructure.authoring;

import java.util.List;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.Tool;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.Bridge;
import urban_infrastructure.StructureMembers;

/// Places a bridge in one of the two forms of [LinePlacing]: a path of its own, each point at the
/// height of the deck there, or a road that it carries.
final class BridgeTool implements Tool {
  /// The narrowest deck that the default kit draws, which a new bridge on its own path starts with.
  private static final long NEW_WIDTH = 5;

  private static final Name NAME = new Name("bridge");

  private static final LinePlacing.Words WORDS =
      new LinePlacing.Words("bridge", "path, width, section or radius");

  /// A width for a path that would have no deck. A bridge on a road has the road's deck, and the
  /// solver refuses a width beside `carries`.
  private static final List<Edit> NEW_DECK =
      List.of(new Edit(Bridge.WIDTH.name(), Long.toString(NEW_WIDTH)));

  static void register(AuthoringRegistry registry) {
    registry.tool(LinePlacing.declaration(NAME, Bridge.KIND, new BridgeTool()));
  }

  @Override
  public Session scratch(Name kind, Name element) {
    return new LinePlacing(LinePlacing.Saved.nothing(WORDS, NEW_DECK));
  }

  @Override
  public Session begin(Element element) {
    boolean unsized =
        !element.has(Bridge.WIDTH.name()) && !element.has(StructureMembers.SECTION.name());
    Name crosses = Bridge.CROSSES.name();
    var crossed =
        IntStream.range(0, element.has(crosses) ? element.count(crosses) : 0)
            .mapToObj(i -> element.element(crosses, i))
            .toList();
    return new LinePlacing(
        LinePlacing.Saved.of(element, WORDS, unsized, crossed, unsized ? NEW_DECK : List.of()));
  }
}
