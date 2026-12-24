package fixture.walltunnel.authoring;

import fixture.walltunnel.Engine;
import java.util.List;
import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.authoring.StructureType;

/// The authoring entry of the test wall and the test tunnel: one solver for each.
public final class WallsAndTunnels implements Authoring {
  @Override
  public void register(AuthoringRegistry registry) {
    var wall = new TypeSolver(StructureType.Kind.WALL, Engine.WALL);
    var tunnel = new TypeSolver(StructureType.Kind.TUNNEL, Engine.TUNNEL);
    registry.solver(new SolverDeclaration(new Name("wall"), List.of(Engine.WALL), wall));
    registry.solver(new SolverDeclaration(new Name("tunnel"), List.of(Engine.TUNNEL), tunnel));
  }
}
