package fixture.lane.authoring;

import fixture.lane.Engine;
import java.util.List;
import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.extension.api.Name;

/// The lane solver, its independent bridge trial and the host reader.
public final class Lanes implements Authoring {
  @Override
  public void register(AuthoringRegistry registry) {
    registry.solver(
        new SolverDeclaration(new Name("inspect"), List.of(Engine.PROBE), new InspectHost()));
    registry.solver(
        new SolverDeclaration(new Name("crossing"), List.of(Engine.KIND), new LaneSolver()));
    registry.solver(
        new SolverDeclaration(new Name("trial"), List.of(Engine.TRIAL), new SupportTrial()));
  }
}
