package fixture.lane.authoring;

import fixture.lane.Engine;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.HostSlots;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.Ground;
import urban_infrastructure.authoring.Host;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.StructureType;
import urban_infrastructure.authoring.Supports;
import urban_infrastructure.authoring.TypeDeck;
import urban_infrastructure.authoring.TypeRequest;
import urban_infrastructure.authoring.TypeRoles;
import urban_infrastructure.authoring.TypeSupports;

/// A dependent that asks about a bridge over its whole line. It records the result in the review of
/// the lane, even for a refusal, so both answers can be checked for staleness. For this solver
/// alone, the optional `under` names the lower road. Without it the fixture may instead see a lane
/// called `lower` only as a peer, whose solved file the caller cannot read.
final class SupportTrial implements Solver {
  @Override
  public Outcome solve(Problem problem, Job job) {
    Element lane = problem.element();
    Host host = Host.read(problem, lane);
    StructureType type =
        StructureType.read(problem, lane.element(Engine.OVER.name()), StructureType.Kind.BRIDGE);
    var roles = new TypeRoles(Engine.BODY, Engine.DECK, Engine.EDGE, Engine.FIXTURE);
    var request =
        new TypeRequest(
            host.line(),
            problem::lower,
            lane.kitOrDefault(Engine.BRIDGE_KIT),
            Ground.level(problem.bounds().min().y()),
            roles,
            TypeDeck.carried(host.width(), 1));
    request = request.keeping(new KeepOut(lane.name(), keeps(lane), List.of()));
    Optional<Name> candidate =
        lane.has(Engine.CANDIDATE.name())
            ? Optional.of(lane.element(Engine.CANDIDATE.name()))
            : Optional.empty();
    var supplies =
        new java.util.TreeMap<Name, TypeSupports.Supply>(
            java.util.Comparator.comparing(Name::text));
    var crossings = crossed(problem, lane, supplies);
    var result =
        TypeSupports.of(type, request)
            .settle(
                problem,
                problem.world(),
                host.claimed(),
                crossings,
                false,
                bridges(lane),
                candidate,
                supplies);
    String summary = report(result);
    if (!result.designOnly().isEmpty()) {
      summary +=
          " Design only: "
              + result.designOnly().stream().map(Name::text).collect(Collectors.joining(", "))
              + ".";
    }
    return LaneSolver.trial(problem, host, summary);
  }

  /// Only the prospective bridge’s own boxes, in written order.
  private static List<Box> keeps(Element lane) {
    var member = Engine.BRIDGE_KEEP.name();
    var boxes = new ArrayList<Box>();
    if (lane.has(member)) {
      for (int i = 0; i < lane.count(member); i++) {
        boxes.add(lane.record(member, i).box(StructureMembers.BOX.name()));
      }
    }
    return boxes;
  }

  /// Only names supplied by the lane count as bridges.
  private static Set<Name> bridges(Element lane) {
    var names = new LinkedHashSet<Name>();
    var member = Engine.BRIDGES.name();
    if (lane.has(member)) {
      for (int i = 0; i < lane.count(member); i++) {
        names.add(lane.element(member, i));
      }
    }
    return names;
  }

  /// Read both the lower road and the neighbor through the same solve as the candidate deck.
  private static List<Supports.Below> crossed(
      Problem problem, Element lane, Map<Name, TypeSupports.Supply> supplies) {
    var below = new ArrayList<Supports.Below>();
    if (lane.has(Engine.UNDER.name())) {
      var name = lane.element(Engine.UNDER.name());
      Host lower = Host.read(problem, problem.named(name));
      below.add(new Supports.Below(name, Supports.Below.Kind.ROADWAY, lower.surface()));
    } else {
      problem
          .peer(Engine.KIND, new Name("lower"))
          .ifPresent(peer -> {
            Host lower = Host.read(problem, peer);
            below.add(
                new Supports.Below(peer.name(), Supports.Below.Kind.ROADWAY, lower.surface()));
            supplies.put(peer.name(), new TypeSupports.Supply(Set.copyOf(lower.deck()), Map.of()));
          });
    }
    if (lane.has(Engine.BESIDE.name())) {
      var name = lane.element(Engine.BESIDE.name());
      below.add(new Supports.Below(name, Supports.Below.Kind.BESIDE, neighbor(problem, name)));
    }
    return below;
  }

  /// A neighbor gives back ground where it used to stand. Only its own blocks belong in beside.
  private static List<Position> neighbor(Problem problem, Name name) {
    try {
      var file =
          HostSlots.read(
              problem.named(name).dataFile(StructureMembers.SOLVED.name()),
              List.of(Engine.BODY, Engine.DECK, Engine.EDGE, Engine.FIXTURE, Engine.GROUND));
      var lowering = problem.lower(file.forms());
      if (lowering instanceof LoweringRefused refused) {
        throw new IllegalStateException("The neighbor could not be lowered: " + refused.causes());
      }
      var lowered = (Lowered) lowering;
      return lowered.cells().entrySet().stream()
          .filter(cell ->
              cell.getValue()
                  .part()
                  .filter(part -> part.role().spatialClass() == SpatialClass.EARTH)
                  .isEmpty())
          .map(Map.Entry::getKey)
          .toList();
    } catch (LoweringRefusal unreadable) {
      throw new IllegalStateException("The fixture needs a solved neighbor.", unreadable);
    }
  }

  /// The stations and moves in row order, or the reasons in bridge order. These are review text
  /// only. The trial makes no design edit and keeps no placement to use in another solve.
  private static String report(TypeSupports.Settled result) {
    return switch (result.answer()) {
      case Supports.Answer.Unknown unknown ->
          "Unknown "
              + unknown.element().text()
              + unknown.at().map(at -> " at " + position(at)).orElse("")
              + ".";
      case Supports.Answer.Placed placed -> {
        String positions =
            placed.places().stream()
                .map(place -> place.row() + "@" + place.station() + " (" + place.move() + ")")
                .collect(Collectors.joining(", "));
        String summary = "Placed " + positions + ". Longest span " + placed.longestSpan() + ".";
        yield summary + neighborCells(result.question());
      }
      case Supports.Answer.Refused refused -> {
        String reasons =
            refused.rejections().stream()
                .map(rejection ->
                    rejection.reason()
                        + " at "
                        + rejection.station()
                        + rejection.crossed().map(name -> " over " + name.text()).orElse("")
                        + " from "
                        + position(rejection.box().min())
                        + " to "
                        + position(rejection.box().max()))
                .collect(Collectors.joining(", "));
        yield "Refused " + reasons + ".";
      }
    };
  }

  /// Print the complete footprint used by the trial so the fixture can compare it with the plan.
  private static String neighborCells(Supports.Question question) {
    return question.below().stream()
        .filter(one -> one.kind() == Supports.Below.Kind.BESIDE)
        .map(one ->
            "\n"
                + one.name().text()
                + ": "
                + one.cells().stream()
                    .map(SupportTrial::position)
                    .collect(Collectors.joining(", ")))
        .collect(Collectors.joining());
  }

  private static String position(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }
}
