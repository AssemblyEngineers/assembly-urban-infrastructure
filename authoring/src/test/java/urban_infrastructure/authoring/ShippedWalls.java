package urban_infrastructure.authoring;

import org.assemblyengine.extension.api.Name;

/// Lay the library's own type with the wall trial, using the same type reader as the layout tests.
public final class ShippedWalls {
  private ShippedWalls() {}

  /// Read the type from the library files, including its guides, slots and defaults.
  public static WallTrial.Result lay(String kind, WallTrial.Proposal proposal) {
    var problem = TypeSite.problem(TypeLayoutTest.builtIn());
    var type = StructureType.read(problem, new Name("std_" + kind), StructureType.Kind.WALL);
    return WallTrial.build(proposal, type);
  }
}
