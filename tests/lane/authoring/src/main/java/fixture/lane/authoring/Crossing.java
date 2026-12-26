package fixture.lane.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import fixture.lane.Engine;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.StructureLine;
import urban_infrastructure.authoring.StructureType;
import urban_infrastructure.authoring.SupportWorld;
import urban_infrastructure.authoring.Supports;
import urban_infrastructure.authoring.TypeDeck;
import urban_infrastructure.authoring.TypeLayout;
import urban_infrastructure.authoring.TypeRequest;
import urban_infrastructure.authoring.TypeRoles;

/// Tries the bridge a lane is about to propose: whether its supports can stand, and whether its
/// type lays out along the stretch. The rows are those of `std_bents`, a bent every 12 stations,
/// which a caller writes itself since no library gives the rows of a type. So the lane takes no
/// other type: laying one over the answer for these rows can end the solve with an exception.
final class Crossing {
  private static final Name ROWS_OF = new Name("std_bents");

  private Crossing() {}

  /// Empty when a bridge of the lane's type fits the stretch.
  static Optional<Stopped> fit(Problem problem, StructureLine line, long width) {
    StructureType type = type(problem);
    if (!type.name().equals(ROWS_OF)) {
      return Optional.of(noRows(problem, type.name()));
    }
    var roles = new TypeRoles(Engine.BODY, Engine.DECK, Engine.EDGE, Engine.FIXTURE);
    Supports.Walked walk = Supports.walked(line, problem::lower, roles);
    Supports.Question question = question(problem, line, walk, width);
    return switch (Supports.place(question)) {
      case Supports.Answer.Refused refused -> Optional.of(stopped(refused));
      case Supports.Answer.Placed placed -> {
        TypeLayout.lay(
            type,
            new TypeRequest(
                    line,
                    problem::lower,
                    problem.element().kitOrDefault(Engine.BRIDGE_KIT),
                    Supports.ground(question, placed),
                    roles,
                    TypeDeck.carried(width, 1),
                    TypeRequest.Choices.none())
                .keeping(KeepOut.read(problem)));
        yield Optional.empty();
      }
    };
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

  private static Stopped noRows(Problem problem, Name type) {
    String reason =
        "The lane knows the support rows of "
            + ROWS_OF.text()
            + " only, so it can't try a bridge of "
            + type.text()
            + ". Set over to "
            + ROWS_OF.text()
            + ".";
    var subject = new StopSubject(problem.element().name(), Engine.OVER.name());
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds(), subject)));
  }

  private static Supports.Question question(
      Problem problem, StructureLine line, Supports.Walked walk, long width) {
    long half = width / 2;
    long deck = line.stations().getFirst().y();
    var columns = new HashMap<Position, Long>();
    for (int station = line.first(); station <= line.last(); station++) {
      for (long across = -half; across <= half; across++) {
        for (Position at : walk.stretch(across, station)) {
          columns.put(new Position(at.x(), 0, at.z()), deck);
        }
      }
    }
    var bent =
        new Supports.Row(
            List.of(new Supports.Across(-half, -half + 1), new Supports.Across(half - 1, half)),
            1,
            1,
            2,
            new Supports.Every(12, 6),
            station -> deck - 3,
            Optional.of(
                new Supports.Cap(new Supports.Across(-half, half), 2, station -> deck - 1)));
    return new Supports.Question(
        walk,
        line.first(),
        line.last(),
        List.of(bent),
        OptionalLong.empty(),
        OptionalLong.empty(),
        1,
        1,
        // The carried deck is one block thick, so its surface is its lowest and highest block.
        columns,
        columns,
        4,
        2,
        false,
        List.of(),
        KeepOut.read(problem),
        world(problem));
  }

  /// The ground as the trial sees it. The trial only asks whether a type fits the ground here, so
  /// it takes every block that is not natural for the site's own, and nothing built is in its way.
  /// The solve of the bridge itself judges what somebody built.
  private static SupportWorld world(Problem problem) {
    NaturalGround ground = NaturalGround.read(problem);
    Predicate<String> natural = SupportWorld.naturalBlocks(ground);
    Predicate<Position> built =
        at -> {
          BlockState state =
              problem
                  .world()
                  .blockState(
                      Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()));
          return !natural.test(state.block());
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
