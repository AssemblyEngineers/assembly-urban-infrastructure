package urban_infrastructure;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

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

  /// Reads the structure's solved file and gives its forms.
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
    return forms(structure, solved);
  }

  /// The forms of a solved file that a kind has read itself, such as one with a formation: those of
  /// [#forms(Form.Sweep, List)], and a `Form.Carrier` for each box in which the structure holds up
  /// the element its member `carries` names.
  ///
  /// The file of a structure that is taken out has no line, and its forms are its cells alone.
  ///
  /// @param structure the element the file was read for
  /// @param solved its solved file
  public static List<Form> forms(Element structure, Solved solved) {
    if (solved.line() == null) {
      var forms = new ArrayList<Form>();
      add(forms, solved.cells());
      return forms;
    }
    List<Form> forms = forms(solved.line().sweep(), solved.cells());
    if (solved.carried().size() > 0) {
      // The reader takes boxes only beside an input of this member, so the structure writes it.
      Name carried = structure.element(StructureMembers.CARRIES.name());
      for (Box box : solved.carried()) {
        forms.add(new Form.Carrier(carried, box));
      }
    }
    return forms;
  }

  /// The forms of a sweep and of the cells set one by one beside it. A cell without a part removes
  /// the block it expects, and a cell with both writes its part over that block alone. Open water,
  /// a part of the envelope class, is laid whatever the cell expects: once the cell is built, the
  /// block to expect is gone and the cell still needs its owner. What the structure carries has no
  /// form here. A solver gives these to the Engine's lowering, and a lowerer returns
  /// [#forms(Element, Solved)].
  ///
  /// @param sweep the structure's one walked sweep
  /// @param cells the solved file's cells, each block once
  public static List<Form> forms(Form.Sweep sweep, List<SolvedCell> cells) {
    var forms = new ArrayList<Form>();
    forms.add(sweep);
    add(forms, cells);
    return forms;
  }

  /// Adds the forms of the cells set one by one: those of a structure beside its sweep, and all of
  /// an element that has no sweep, such as `fixtures`.
  static void add(List<Form> forms, List<SolvedCell> cells) {
    var parts = new ArrayList<SolvedCell>();
    var exact = new ArrayList<Form>();
    for (SolvedCell cell : cells) {
      BlockState expected = cell.expected();
      if (expected == null || openWater(cell)) {
        parts.add(cell);
      } else if (cell.part() == null) {
        exact.add(new Form.Removal(box(cell), List.of(expected.block())));
      } else {
        exact.add(new Form.GuardedSolid(box(cell), cell.part(), List.of(expected.block())));
      }
    }
    if (parts.size() > 0) {
      forms.add(cells(parts));
    }
    for (Form form : exact) {
      forms.add(form);
    }
  }

  static boolean openWater(SolvedCell cell) {
    return cell.part() != null && cell.part().role().spatialClass() == SpatialClass.ENVELOPE;
  }

  private static Box box(SolvedCell cell) {
    return new Box(cell.at(), cell.at());
  }

  /// One form for all the cells. The entries are handed over in an array since that is the factory
  /// of a map that a lowerer is allowed, and the form sorts them.
  @SuppressWarnings({"unchecked", "rawtypes"})
  static Form cells(ArrayList<SolvedCell> cells) {
    Map.Entry<Position, Part>[] entries = new Map.Entry[cells.size()];
    for (int i = 0; i < entries.length; i++) {
      SolvedCell cell = cells.get(i);
      Part part = cell.part();
      if (part == null) throw new IllegalStateException("a cell with no part has no block to lay");
      entries[i] = Map.entry(cell.at(), part);
    }
    return new Form.Cells(Map.ofEntries(entries));
  }
}
