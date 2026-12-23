package fixture.structure.authoring;

import fixture.structure.Engine;
import java.util.List;
import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.extension.api.Name;

/// The authoring entry of the test structure: one solver that lays its deck.
public final class Structures implements Authoring {
  @Override
  public void register(AuthoringRegistry registry) {
    registry.solver(
        new SolverDeclaration(new Name("deck"), List.of(Engine.KIND), new DeckSolver()));
  }
}
