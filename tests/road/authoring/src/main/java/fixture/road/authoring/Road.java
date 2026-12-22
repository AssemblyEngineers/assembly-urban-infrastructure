package fixture.road.authoring;

import java.util.List;
import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.extension.api.Name;

/// The authoring entry of the stand-in road: one solver that checks a road's line and publishes the
/// ground it needs.
public final class Road implements Authoring {
  @Override
  public void register(AuthoringRegistry registry) {
    registry.solver(
        new SolverDeclaration(
            new Name("formation"), List.of(new Name("test_road")), new RoadSolver()));
  }
}
