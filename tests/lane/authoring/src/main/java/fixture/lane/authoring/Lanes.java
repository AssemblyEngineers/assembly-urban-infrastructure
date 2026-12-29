package fixture.lane.authoring;

import fixture.lane.Engine;
import java.util.List;
import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.extension.api.Name;

/// The authoring entry of the lane: its crossing solver and the independent host reader.
public final class Lanes implements Authoring {
  @Override
  public void register(AuthoringRegistry registry) {
    registry.solver(
        new SolverDeclaration(new Name("inspect"), List.of(Engine.PROBE), new InspectHost()));
    registry.solver(
        new SolverDeclaration(new Name("crossing"), List.of(Engine.KIND), new LaneSolver()));
  }
}
