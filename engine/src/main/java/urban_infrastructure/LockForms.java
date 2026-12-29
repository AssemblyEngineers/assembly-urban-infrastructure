package urban_infrastructure;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.jspecify.annotations.Nullable;

/// The forms of a lock: every block is a cell of its own, and each gate slot is a sweep without a
/// block that runs from one place of the slot to the next.
///
/// The line that the solved file holds is not laid. It is what holds the slots' places, which is
/// where `HostSlots` and a `fixtures` element read them.
public final class LockForms {
  /// The cells of a sweep from one place of a slot to the next: two along the facing to leave the
  /// place, four back and across to the next one, and two to come to it.
  private static final int EVERY = 8;

  private static final int LEAD = 2;

  private LockForms() {}

  /// @param line the line of the solved file, with the gates' slots and their places, or null for a
  ///   lock that is taken out
  /// @param cells the cells that the lock sets and clears
  public static List<Form> forms(@Nullable SolvedLine line, List<SolvedCell> cells) {
    List<Form> forms = new ArrayList<Form>();
    StructureForms.add(forms, cells);
    if (line == null) {
      return forms;
    }
    List<Slot> slots = line.sweep().slots();
    for (int i = 0; i < slots.size(); i++) {
      List<SolvedSlotPoint> points = line.points(i);
      if (points.size() > 0) {
        forms.add(places(slots.get(i), points));
      }
    }
    return forms;
  }

  /// A segmented sweep whose cell `8 n` is place `n`, running the way the places face. The places
  /// lie side by side across that way, so each leg along it keeps its direction.
  private static Form places(Slot slot, List<SolvedSlotPoint> points) {
    ArrayList<Anchor> path = new ArrayList<Anchor>();
    ArrayList<Long> radii = new ArrayList<Long>();
    for (int i = 0; i < points.size(); i++) {
      SolvedSlotPoint point = points.get(i);
      if (i > 0) {
        add(path, radii, along(point.at(), point.facing(), -LEAD));
      }
      add(path, radii, point.at());
      if (i < points.size() - 1 || points.size() == 1) {
        add(path, radii, along(point.at(), point.facing(), LEAD));
      }
    }
    ArrayList<Slot> one = new ArrayList<Slot>();
    one.add(new Slot(slot.name(), 0, 0, EVERY, Optional.empty()));
    return new Form.Sweep(path, radii, Path.Laying.SEGMENTED, List.of(), one, List.of(), List.of());
  }

  private static void add(ArrayList<Anchor> path, ArrayList<Long> radii, Position at) {
    path.add(new Anchor.At(at));
    radii.add(Long.valueOf(0));
  }

  private static Position along(Position at, Side facing, int blocks) {
    if (facing == Side.EAST) {
      return new Position(at.x() + blocks, at.y(), at.z());
    }
    if (facing == Side.WEST) {
      return new Position(at.x() - blocks, at.y(), at.z());
    }
    if (facing == Side.SOUTH) {
      return new Position(at.x(), at.y(), at.z() + blocks);
    }
    return new Position(at.x(), at.y(), at.z() - blocks);
  }
}
