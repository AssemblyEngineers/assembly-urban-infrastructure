package urban_infrastructure.authoring;

import java.util.List;
import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.Bridge;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Tunnel;

/// The entry the isolated authoring worker loads. It offers the solvers of a bridge, of a tunnel
/// and of fixtures, and the tools that place each of the three.
public final class Library implements Authoring {
  @Override
  public void register(AuthoringRegistry registry) {
    registry.solver(
        new SolverDeclaration(
            new Name("bridge"), List.of(Bridge.KIND), new StructureSolver(BridgeStructure::read)));
    registry.solver(
        new SolverDeclaration(
            new Name("tunnel"), List.of(Tunnel.KIND), new StructureSolver(TunnelStructure::read)));
    registry.solver(
        new SolverDeclaration(new Name("fixtures"), List.of(Fixtures.KIND), new FixtureSolver()));
    BridgeTool.register(registry);
    TunnelTool.register(registry);
    FixturesTool.register(registry);
  }
}
