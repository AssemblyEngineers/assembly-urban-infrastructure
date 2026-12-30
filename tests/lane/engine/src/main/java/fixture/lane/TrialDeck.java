package fixture.lane;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Box;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureMembers;

/// The trial lane uses the shared solved format. Its deck binds the digests of the type, kit and
/// overhead lane that the solver reads, in addition to the lane's own members.
public final class TrialDeck implements Lowerer {
  /// The same inputs for the solver and the lowerer.
  public static SolvedInputs inputs(Element lane) {
    var inputs =
        new SolvedInputs(Engine.TUNNEL_TRIAL, lane.digest())
            .with(Engine.UNDER.name(), lane.digestOf(Engine.UNDER.name()))
            .with(Engine.TUNNEL_KIT.name(), lane.dataFileDigest(Engine.TUNNEL_KIT.name()));
    if (lane.has(Engine.CROSSING.name())) {
      inputs.with(Engine.CROSSING.name(), lane.digestOf(Engine.CROSSING.name()));
    }
    return inputs;
  }

  @Override
  public List<Form> lower(Element lane) throws LoweringRefusal {
    var solved =
        Solved.read(StructureMembers.solvedFile(lane), List.of(Engine.DECK), inputs(lane), null);
    var forms = new ArrayList<Form>();
    for (var cell : solved.cells()) {
      if (cell.part() == null) {
        throw new LoweringRefusal("stale_solution");
      }
      forms.add(new Form.Solid(new Box(cell.at(), cell.at()), cell.part()));
    }
    return forms;
  }
}
