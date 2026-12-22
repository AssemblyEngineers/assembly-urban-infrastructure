package urban_infrastructure.studio;

import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.StudioModule;

/// The entry Studio loads for each open site. It contributes nothing yet, so it keeps no
/// registrations and has nothing to release.
public final class UrbanInfrastructureStudio implements StudioModule {
  @Override
  public void start(StudioContext context) {}

  @Override
  public void close() {}
}
