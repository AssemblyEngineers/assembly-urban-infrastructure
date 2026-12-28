package urban_infrastructure.authoring;

import org.assemblyengine.extension.api.Name;

/// Read the library type through the same reader as the layout tests.
public final class ShippedTunnels {
  private ShippedTunnels() {}

  /// Lay an unmodified library type with the given palette and path.
  public static TunnelTrial.Result lay(String kind, TunnelTrial.Proposal proposal) {
    var problem = TypeSite.problem(TypeLayoutTest.builtIn());
    var type = StructureType.read(problem, new Name("std_" + kind), StructureType.Kind.TUNNEL);
    return TunnelTrial.build(proposal, type.forTunnel(java.util.OptionalLong.of(7)));
  }
}
