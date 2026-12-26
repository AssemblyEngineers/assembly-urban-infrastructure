package fixture.lane.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import fixture.lane.Engine;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.Ground;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.StructureLine;
import urban_infrastructure.authoring.StructureType;
import urban_infrastructure.authoring.SupportWorld;
import urban_infrastructure.authoring.Supports;
import urban_infrastructure.authoring.TypeDeck;
import urban_infrastructure.authoring.TypeLayout;
import urban_infrastructure.authoring.TypeRequest;
import urban_infrastructure.authoring.TypeRoles;
import urban_infrastructure.authoring.TypeSupports;

/// Tries the bridge a lane is about to propose: whether the supports of its type can stand, and
/// whether the type lays out along the stretch.
final class Crossing {
  private Crossing() {}

  /// Empty when a bridge of the lane's type fits the stretch.
  ///
  /// @param claimed the cells of the lane's deck that its formation claims to hold
  static Optional<Stopped> fit(
      Problem problem, StructureLine line, long width, Set<Position> claimed) {
    StructureType type = type(problem);
    var roles = new TypeRoles(Engine.BODY, Engine.DECK, Engine.EDGE, Engine.FIXTURE);
    // The rows don't depend on the ground, which is known once the supports are placed.
    Ground level = Ground.level(problem.bounds().min().y());
    TypeSupports asked = TypeSupports.of(type, request(problem, line, width, roles, level));
    var question =
        new Supports.Question(
            Supports.walked(line, problem::lower, roles),
            line.first(),
            line.last(),
            asked.rows(),
            asked.maxSpan(),
            OptionalLong.empty(),
            asked.startAbutment(),
            asked.endAbutment(),
            asked.lowest(),
            asked.highest(),
            4,
            6,
            false,
            List.of(),
            KeepOut.read(problem),
            world(problem, claimed));
    return switch (Supports.place(question)) {
      case Supports.Answer.Refused refused -> Optional.of(stopped(refused));
      case Supports.Answer.Placed placed -> {
        Ground under = Supports.ground(question, placed);
        TypeLayout.lay(type, request(problem, line, width, roles, under));
        yield Optional.empty();
      }
    };
  }

  private static TypeRequest request(
      Problem problem, StructureLine line, long width, TypeRoles roles, Ground ground) {
    var kit = problem.element().kitOrDefault(Engine.BRIDGE_KIT);
    return new TypeRequest(line, problem::lower, kit, ground, roles, TypeDeck.carried(width, 1))
        .keeping(KeepOut.read(problem));
  }

  /// The type the lane names. The library can't know which member of the lane named it, so a
  /// refusal is given the member here.
  private static StructureType type(Problem problem) {
    Element lane = problem.element();
    try {
      return StructureType.read(
          problem, lane.element(Engine.OVER.name()), StructureType.Kind.BRIDGE);
    } catch (Refusal refused) {
      throw refused.at(new StopSubject(lane.name(), Engine.OVER.name()));
    }
  }

  /// The ground as the trial sees it. The trial only asks whether a type fits the ground here, so
  /// it takes every block that is not natural for the site's own, and nothing built is in its way.
  /// The solve of the bridge itself judges what somebody built. A claimed cell is the lane's too,
  /// whatever stands there now.
  private static SupportWorld world(Problem problem, Set<Position> claimed) {
    NaturalGround ground = NaturalGround.read(problem);
    Predicate<String> natural = SupportWorld.naturalBlocks(ground);
    Predicate<Position> built =
        at -> {
          BlockState state =
              problem
                  .world()
                  .blockState(
                      Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()));
          return claimed.contains(at) || !natural.test(state.block());
        };
    return SupportWorld.of(problem.world(), ground, built, -64);
  }

  private static Stopped stopped(Supports.Answer.Refused refused) {
    var stops = new ArrayList<Stop>();
    for (Supports.Rejection rejection : refused.rejections()) {
      String reason =
          "No bridge fits: " + rejection.reason() + " at station " + rejection.station() + ".";
      stops.add(new Stop(reason, rejection.box()));
    }
    return new Stopped("No bridge of this type can stand here.", stops);
  }
}
