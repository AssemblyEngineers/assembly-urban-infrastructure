package urban_infrastructure.authoring;

import java.util.List;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.Tool;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;

/// Places a tunnel in one of the two forms of [LinePlacing]: a path of its own, each point at the
/// height of the floor there, the block walked on, or a road that it carries, whose line it
/// follows. A tunnel on a path of its own stops without a width, so a new one is given a
/// `clear_width`, since `std_bored` names none. A saved one is given it only where it writes
/// neither a width nor a type that might name one.
final class TunnelTool implements Tool {
  private static final long NEW_CLEAR_WIDTH = 5;

  private static final Name NAME = new Name("tunnel");

  private static final LinePlacing.Words WORDS = new LinePlacing.Words("tunnel", "path or radius");

  private static final List<Edit> NEW_WIDTH =
      List.of(new Edit(Tunnel.CLEAR_WIDTH.name(), Long.toString(NEW_CLEAR_WIDTH)));

  static void register(AuthoringRegistry registry) {
    registry.tool(LinePlacing.declaration(NAME, Tunnel.KIND, new TunnelTool()));
  }

  @Override
  public Session scratch(Name kind, Name element) {
    return new LinePlacing(LinePlacing.Saved.nothing(WORDS, NEW_WIDTH));
  }

  @Override
  public Session begin(Element element) {
    boolean unsized =
        !element.has(Tunnel.CLEAR_WIDTH.name()) && !element.has(StructureMembers.TYPE.name());
    Name crosses = Tunnel.CROSSES.name();
    var crossed =
        IntStream.range(0, element.has(crosses) ? element.count(crosses) : 0)
            .mapToObj(i -> element.element(crosses, i))
            .toList();
    // Nothing of a tunnel's own members keeps it off a road: a width and a section stand beside
    // `carries`.
    return new LinePlacing(
        LinePlacing.Saved.of(element, WORDS, true, crossed, unsized ? NEW_WIDTH : List.of()));
  }
}
