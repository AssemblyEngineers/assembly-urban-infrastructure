package urban_infrastructure.authoring;

import java.util.List;
import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.Bridge;
import urban_infrastructure.Conduit;
import urban_infrastructure.Culvert;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Lock;
import urban_infrastructure.Tunnel;
import urban_infrastructure.Wall;
import urban_infrastructure.Weir;
import urban_infrastructure.authoring.copy.CopyStyle;

/// The entry the isolated authoring worker loads. It offers a solver for each kind of structure,
/// the tools that place them, and the survey that copies the style of something built.
public final class Library implements Authoring {
  /// Makes the entry, which holds nothing.
  public Library() {}

  @Override
  public void register(AuthoringRegistry registry) {
    registry.solver(
        new SolverDeclaration(
            new Name("bridge"),
            List.of(Bridge.KIND),
            new StructureSolver(Bridge.KIND, BridgeStructure::read)));
    registry.solver(
        new SolverDeclaration(
            new Name("wall"),
            List.of(Wall.KIND),
            new StructureSolver(Wall.KIND, WallStructure::read)));
    registry.solver(
        new SolverDeclaration(
            new Name("tunnel"),
            List.of(Tunnel.KIND),
            new StructureSolver(Tunnel.KIND, TunnelStructure::read)));
    registry.solver(
        new SolverDeclaration(new Name("fixtures"), List.of(Fixtures.KIND), new FixtureSolver()));
    registry.solver(
        new SolverDeclaration(
            new Name("lock"),
            List.of(Lock.KIND),
            new StructureSolver(Lock.KIND, LockStructure::read)));
    registry.solver(
        new SolverDeclaration(
            new Name("culvert"),
            List.of(Culvert.KIND),
            new StructureSolver(Culvert.KIND, CulvertStructure::read)));
    registry.solver(
        new SolverDeclaration(
            new Name("weir"),
            List.of(Weir.KIND),
            StructureSolver.ofRunningWater(Weir.KIND, WeirStructure::read)));
    registry.solver(
        new SolverDeclaration(
            new Name("conduit"),
            List.of(Conduit.KIND),
            new StructureSolver(Conduit.KIND, ConduitStructure::read)));
    BridgeTool.register(registry);
    WallTool.register(registry);
    TunnelTool.register(registry);
    FixturesTool.register(registry);
    LockTool.register(registry);
    CulvertTool.register(registry);
    WeirTool.register(registry);
    ConduitTool.register(registry);
    CopyStyle.register(registry);
  }
}
