package readme;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import fixture.lane.Engine;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.StructureEdit;
import urban_infrastructure.authoring.StructureLine;
import urban_infrastructure.authoring.StructureType;
import urban_infrastructure.authoring.SupportWorld;
import urban_infrastructure.authoring.Supports;
import urban_infrastructure.authoring.TypeDeck;
import urban_infrastructure.authoring.TypeLayout;
import urban_infrastructure.authoring.TypeRequest;
import urban_infrastructure.authoring.TypeRoles;

final class ReadmeExample {
  private static final Name LINE = Engine.LINE.name();
  private static final Name OVER = Engine.OVER.name();
  private static final Name SOLVED = Engine.SOLVED.name();
  private static final Member BRIDGE_KIT = Engine.BRIDGE_KIT;
  private static final Role BODY = Engine.BODY;
  private static final Role DECK = Engine.DECK;
  private static final Role EDGE = Engine.EDGE;
  private static final Role FIXTURE = Engine.FIXTURE;

  static Outcome propose(
      Problem problem,
      Element lane,
      List<Position> corners,
      int first,
      int last,
      Supports.Row bent,
      Map<Position, Long> columns,
      long width,
      Outcome stopped,
      ByteBuffer data,
      String summary) {
// The example.
  }
}
