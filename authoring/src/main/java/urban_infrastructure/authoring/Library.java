package urban_infrastructure.authoring;

import java.util.List;
import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.Bridge;

/// The entry the isolated authoring worker loads. It offers the solver of a bridge and the tool
/// that draws one.
public final class Library implements Authoring {
  @Override
  public void register(AuthoringRegistry registry) {
    registry.solver(
        new SolverDeclaration(new Name("bridge"), List.of(Bridge.KIND), new BridgeSolver()));
    BridgeTool.register(registry);
  }
}
