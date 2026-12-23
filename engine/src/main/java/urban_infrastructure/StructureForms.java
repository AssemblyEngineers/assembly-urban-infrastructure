package urban_infrastructure;

import java.nio.ByteBuffer;
import java.util.List;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;

/// The forms of a structure that a type was laid out for, as its solver saved them. The lowerer of
/// each kind of structure returns them, and decides nothing.
///
/// The roles are those the solver gave the layout as its `TypeRoles`:
///
/// ```java
/// public List<Form> lower(Element structure) throws LoweringRefusal {
///   return StructureForms.lower(KIND, structure, List.of(BODY, SURFACE, EDGE, LAMP));
/// }
/// ```
public final class StructureForms {
  private StructureForms() {}

  /// Reads the structure's solved file and gives its sweep.
  ///
  /// @param kind the name of the structure's kind
  /// @param structure an element of a kind declared with [StructureMembers]
  /// @param roles the roles the kind gives its parts, as [Solved#read] takes them
  /// @throws LoweringRefusal when nothing is saved, when what it was made from has changed or when
  ///   the file is damaged
  public static List<Form> lower(Name kind, Element structure, List<Role> roles)
      throws LoweringRefusal {
    ByteBuffer file = StructureMembers.solvedFile(structure);
    Solved solved = Solved.read(file, roles, StructureMembers.inputs(kind, structure), null);
    return List.of(solved.line().sweep());
  }
}
