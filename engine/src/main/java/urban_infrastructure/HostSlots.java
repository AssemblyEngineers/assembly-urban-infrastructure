package urban_infrastructure;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// What an element reads of its host's solved file to stand something at the places of a slot or
/// beside the host's lanes: the line, the slots with their places, the lanes and the cells of the
/// host.
///
/// It does not ask what the file was made from, which only the host knows. An element that reads a
/// host declares a `Read.OfDigest` of it, saves that digest, and so is stale once the host's file
/// changes. The host has a member named `solved` that holds such a file:
///
/// ```java
/// HostSlots slots = HostSlots.read(problem.named(host).dataFile(new Name("solved")), myRoles);
/// for (int i = 0; i < slots.slots().size(); i++) {
///   for (SolvedSlotPoint point : slots.points(i)) { ... }
/// }
/// var cells = problem.lower(slots.forms());
/// ```
///
/// Give the roles of your own component to lower the forms in its solve. [#read(ByteBuffer)] uses
/// this component's roles, and [#read(ByteBuffer, List)] uses the roles you give it.
public final class HostSlots {
  private final @Nullable SolvedLine line;
  private final List<SolvedCell> cells;
  private final List<Box> carried;
  private final List<Position> waterway;

  private HostSlots(Solved solved) {
    line = solved.line();
    cells = withoutOpenWater(solved.cells());
    carried = solved.carried();
    waterway = new ArrayList<>();
    for (SolvedCell cell : solved.cells()) {
      if (StructureForms.openWater(cell)) {
        waterway.add(cell.at());
      }
    }
  }

  /// Reads a host's solved file.
  ///
  /// @param file the host's data file, as the Engine gives it
  /// @throws LoweringRefusal with the reason `stale_solution` when the bytes are not those of a
  ///   file of this version, and with a sentence when such a file breaks the format
  public static HostSlots read(ByteBuffer file) throws LoweringRefusal {
    return read(file, StructureRoles.ALL);
  }

  /// Reads a host's solved file in the roles of your own component, including the parts of its
  /// sweep and the cells beside it. An envelope role is needed only for a section or brace of that
  /// class. The individual cells of open water are in [#waterway] and never in [#forms].
  ///
  /// @param file the host's data file, as the Engine gives it
  /// @param callerRoles one role for each spatial class needed, in any order. The list is not kept
  /// @throws LoweringRefusal when the file cannot be read or the caller gives no role for a class
  ///   needed by the file
  /// @throws IllegalStateException when two roles have the same spatial class or a class has no
  ///   place in a structure
  public static HostSlots read(ByteBuffer file, List<Role> callerRoles) throws LoweringRefusal {
    var roles = new ArrayList<Role>();
    boolean envelope = false;
    for (Role role : callerRoles) {
      roles.add(role);
      if (role.spatialClass() == SpatialClass.ENVELOPE) envelope = true;
    }

    // The reader needs a role even for the open water that HostSlots leaves out of the forms.
    if (!envelope) roles.add(StructureRoles.WATERWAY);
    Solved solved = Solved.open(file, roles);
    SolvedLine line = solved.line();
    if (!envelope && line != null) checkSweep(line.sweep());
    return new HostSlots(solved);
  }

  /// The stand-in for open water must never reach the caller in the line or its forms.
  private static void checkSweep(Form.Sweep sweep) throws LoweringRefusal {
    for (var key : sweep.keys()) {
      for (var section : key.sections()) {
        if (section.part().role().spatialClass() == SpatialClass.ENVELOPE) {
          throw Solved.missingRole(SpatialClass.ENVELOPE);
        }
      }
    }
    for (Brace brace : sweep.braces()) {
      checkBrace(brace.parts());
      if (brace.joints().isPresent()) checkBrace(brace.joints().get());
    }
  }

  private static void checkBrace(Brace.Parts parts) throws LoweringRefusal {
    if (parts.flat().role().spatialClass() == SpatialClass.ENVELOPE
        || parts.gentle().role().spatialClass() == SpatialClass.ENVELOPE
        || parts.diagonal().role().spatialClass() == SpatialClass.ENVELOPE
        || parts.steep().role().spatialClass() == SpatialClass.ENVELOPE) {
      throw Solved.missingRole(SpatialClass.ENVELOPE);
    }
  }

  /// The open waterway in the saved file, including the cells the plan found empty.
  ///
  /// @return the positions in file order, including those omitted from [#cells]
  public List<Position> waterway() {
    var result = new ArrayList<Position>();
    for (Position at : waterway) {
      result.add(at);
    }
    return result;
  }

  /// The cells with the host's open water given as what it is to the element reading the host: a
  /// cell that the host clears, or nothing where no block has to go.
  private static List<SolvedCell> withoutOpenWater(List<SolvedCell> cells) {
    var dry = new ArrayList<SolvedCell>();
    for (SolvedCell cell : cells) {
      if (!StructureForms.openWater(cell)) {
        dry.add(cell);
      } else if (cell.expected() != null) {
        dry.add(new SolvedCell(cell.at(), cell.expected(), null));
      }
    }
    return dry;
  }

  /// @return the host's line and what is laid along it, or null for a host without one, which has
  ///   no slot
  public @Nullable SolvedLine line() {
    return line;
  }

  /// @return the slots, each with its name and its spacing, in the order of the file. One may
  ///   follow no section, whether it has places or none left
  public List<Slot> slots() {
    if (line == null) {
      return new ArrayList<Slot>();
    }
    return line.slots();
  }

  /// @param slot the place of a slot in [#slots]
  /// @return the places of the slot, along the line
  public List<SolvedSlotPoint> points(int slot) {
    if (line == null) throw new IllegalStateException("a host without a line has no slot");
    return line.points(slot);
  }

  /// The columns that traffic drives on, as the host saved them.
  ///
  /// @return the runs of [SolvedLine#lanes]: no value when the host says nothing about lanes, so
  ///   beside its line the whole `width` is roadway and at its slots the deck of [#forms], or the
  ///   boxes of [#carried]; no value for a host without a line; a value without runs when it has no
  ///   lanes; else the lanes and nothing more
  public Optional<List<Box>> lanes() {
    if (line == null) {
      return Optional.empty();
    }
    return line.lanes();
  }

  /// @return the forms that set the host's cells, for `Problem.lower`. A block that the host writes
  ///   only over another one is among them as a plain cell, since a solver's lowering sees no world
  public List<Form> forms() {
    var forms = new ArrayList<Form>();
    if (line != null) {
      forms.add(line.sweep());
    }
    var parts = new ArrayList<SolvedCell>();
    for (SolvedCell cell : cells) {
      if (cell.part() != null) {
        parts.add(cell);
      }
    }
    if (parts.size() > 0) {
      forms.add(StructureForms.cells(parts));
    }
    return forms;
  }

  /// @return the boxes in which the host holds up the element it carries, each a part of that
  ///   element's deck with its surface on top. Empty for a host that carries nothing
  public List<Box> carried() {
    return carried;
  }

  /// The cells that the host's plan sets or clears one by one, apart from what lies along its line.
  /// Each has the block that the solve expects there, or null where the cell may hold anything, and
  /// the part that it is given, or null where it is cleared. At least one of the two is not null.
  ///
  /// @return the cells, ordered by x, then z, then y, each once
  public List<SolvedCell> cells() {
    return cells;
  }

  /// @return the cells that the host's plan empties, which its forms do not show
  public List<Position> cleared() {
    var cleared = new ArrayList<Position>();
    for (SolvedCell cell : cells) {
      if (cell.part() == null) {
        cleared.add(cell.at());
      }
    }
    return cleared;
  }
}
