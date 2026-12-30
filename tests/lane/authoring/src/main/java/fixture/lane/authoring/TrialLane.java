package fixture.lane.authoring;

import earthworks.authoring.Refusal;
import fixture.lane.Engine;
import fixture.lane.TrialDeck;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.authoring.Host;
import urban_infrastructure.authoring.SolvedWriter;
import urban_infrastructure.authoring.StructureEdit;
import urban_infrastructure.authoring.StructureType;
import urban_infrastructure.authoring.Supports;
import urban_infrastructure.authoring.TypeRoles;
import urban_infrastructure.authoring.TypeTunnel;

/// A lane for the tunnel trials. The fixture gives it a straight line with 55 stations. It asks
/// about one stretch alone, or two adjoining stretches with the bridge or tunnel second.
final class TrialLane implements Solver {
  private static final int BRIDGE = 1;
  private static final int TUNNEL = 2;

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      return check(problem);
    } catch (Refusal refusal) {
      return refusal.stopped();
    }
  }

  /// A refusal is saved as an answer too, so the fixture can test its recorded inputs.
  private static Outcome check(Problem problem) {
    var lane = problem.element();
    var host = Host.read(problem, lane);
    var stations = host.line().stations();
    var type =
        StructureType.read(problem, lane.element(Engine.UNDER.name()), StructureType.Kind.TUNNEL);
    var held = new LinkedHashSet<>(host.deck());
    int join = lane.has(Engine.JOIN.name()) ? lane.choice(Engine.JOIN.name()) : 0;
    int end = join == 0 ? 38 : 25;
    var first = trial(problem, host, type, held, 12, end);
    if (first instanceof TypeTunnel.Refused refused) {
      return answer(lane, host, refused.reason(), List.of());
    }
    var fit = (TypeTunnel.Fits) first;
    String summary =
        "Fits " + fit.first() + " to " + fit.last() + ", " + fit.clear().size() + " clear.";
    if (join == 0) {
      return answer(lane, host, summary, List.of());
    }

    var edits = new ArrayList<DesignEdit>();
    edits.add(
        LaneSolver.structure(
            StructureEdit.Kind.TUNNEL,
            new Name("first"),
            lane,
            type.name(),
            stations.get(12),
            stations.get(25)));
    if (join == TUNNEL) {
      var second = trial(problem, host, type, held, 26, 38);
      if (second instanceof TypeTunnel.Refused refused) {
        return answer(lane, host, refused.reason(), List.of());
      }
      edits.add(
          LaneSolver.structure(
              StructureEdit.Kind.TUNNEL,
              new Name("second"),
              lane,
              type.name(),
              stations.get(26),
              stations.get(38)));
    } else if (join == BRIDGE) {
      var stopped =
          Crossing.fit(problem, LaneSolver.stretch(host.line(), 26, 38), host.width(), held);
      if (stopped.isPresent()) {
        return stopped.get();
      }
      edits.add(
          LaneSolver.structure(
              StructureEdit.Kind.BRIDGE,
              new Name("span"),
              lane,
              lane.element(Engine.OVER.name()),
              stations.get(26),
              stations.get(38)));
    }
    predict(problem, edits);
    return answer(lane, host, summary, edits);
  }

  private static TypeTunnel.Answer trial(
      Problem problem, Host host, StructureType type, Set<Position> held, int first, int last) {
    var lane = problem.element();
    var crossings = new ArrayList<TypeTunnel.Crossing>();
    if (lane.has(Engine.CROSSING.name())) {
      var name = lane.element(Engine.CROSSING.name());
      var other = Host.read(problem, problem.named(name));
      // The fixture knows the lane has no formation unless the design withholds that answer.
      var below = new Supports.Below(name, Supports.Below.Kind.ROADWAY, other.surface());
      boolean unknown =
          lane.has(Engine.CROSSING_GROUND.name())
              && lane.choice(Engine.CROSSING_GROUND.name()) == 1;
      crossings.add(
          new TypeTunnel.Crossing(below, unknown ? Optional.empty() : Optional.of(Set.of())));
    }
    var roles = new TypeRoles(Engine.BODY, Engine.DECK, Engine.EDGE, Engine.FIXTURE);
    var stretch = LaneSolver.stretch(host.line(), first, last);
    var question =
        new TypeTunnel.Question(
            type,
            stretch,
            lane.kit(Engine.TUNNEL_KIT.name()),
            problem.world(),
            held,
            crossings,
            host.width(),
            roles);
    return TypeTunnel.check(problem, question);
  }

  /// Each question gets one prediction for the whole proposal, even after two checks.
  private static void predict(Problem problem, List<DesignEdit> edits) {
    for (var link : TypeTunnel.neighbors(problem.element())) {
      var added =
          edits.stream()
              .map(DesignEdit.NewElement.class::cast)
              .filter(edit -> edit.kind().equals(link.kind()))
              .map(DesignEdit.NewElement::name)
              .toList();
      if (!added.isEmpty()) {
        problem.predictLinks(link, added);
      }
    }
  }

  private static Solution answer(Element lane, Host host, String summary, List<DesignEdit> edits) {
    var deck = Part.of(Engine.DECK, "deck", new BlockState("minecraft:stone_bricks", Map.of()));
    var cells = host.deck().stream().map(at -> new SolvedCell(at, null, deck)).toList();
    var file = SolvedWriter.write(1, TrialDeck.inputs(lane), null, null, cells);
    return new Solution(Engine.SOLVED.name(), file, summary, List.of(), List.of(), edits);
  }
}
