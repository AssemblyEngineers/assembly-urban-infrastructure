package urban_infrastructure.authoring;

import org.assemblyengine.authoring.api.Authoring;
import org.assemblyengine.authoring.api.AuthoringRegistry;

/// The entry the isolated authoring worker loads. It offers no solvers or tools yet.
public final class Library implements Authoring {
  @Override
  public void register(AuthoringRegistry registry) {}
}
