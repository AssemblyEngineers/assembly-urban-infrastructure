package urban_infrastructure;

import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Box;

/// The line of a structure and everything laid along it.
///
/// A structure that carries another element has the whole line of that element, of which it covers
/// the stations from its first to its last. A line between the two cells where it starts and ends
/// would take other cells on its way than the host does. Every station here, in the sweep, the
/// slots and the supports, counts from the start of the line.
///
/// A slot may follow no section: one of a host that lays its deck cell by cell, which works its
/// places out itself, or one that has no place left. It keeps its name and its places in the file,
/// and [#slots] has it, but [#sweep] of a line that was read does not: the Engine would give a slot
/// that follows nothing a place at every station.
///
/// @see Solved#line()
public final class SolvedLine {
  private final int stations;
  private final int first;
  private final int last;
  private final Form.Sweep sweep;
  private final List<Slot> slots;
  private final List<List<SolvedSlotPoint>> points;
  private final List<SolvedSupport> supports;
  private final Optional<List<Box>> lanes;

  /// Makes a line whose slots are those of its sweep, and which says nothing about lanes.
  ///
  /// @param stations how many stations the line has
  /// @param first the structure's first station, 0 when the line is its own
  /// @param last the structure's last station
  /// @param sweep the form the lowerer returns: walked, between fixed positions at one height, with
  ///   keys at stations and no section before `first` or after `last`
  /// @param points the places of each slot of the sweep, in the order of the slots, an empty list
  ///   for one that has no place left
  /// @param supports the supports, in any order
  public SolvedLine(
      int stations,
      int first,
      int last,
      Form.Sweep sweep,
      List<List<SolvedSlotPoint>> points,
      List<SolvedSupport> supports) {
    this(stations, first, last, sweep, sweep.slots(), points, supports, Optional.empty());
  }

  /// Makes a line with every slot and the lanes given apart from the sweep, as a line that was read
  /// has them.
  ///
  /// @param slots every slot of the structure, in the order of `points`. Those that follow a
  ///   section are the slots of the sweep that follow one, in the same order. The sweep has no slot
  ///   that this list leaves out, or [the
  ///   writer](../urban_infrastructure/authoring/SolvedWriter.html) refuses the line
  /// @param lanes the runs of the lanes, as [#lanes] gives them
  /// @see #SolvedLine(int, int, int, Form.Sweep, List, List)
  public SolvedLine(
      int stations,
      int first,
      int last,
      Form.Sweep sweep,
      List<Slot> slots,
      List<List<SolvedSlotPoint>> points,
      List<SolvedSupport> supports,
      Optional<List<Box>> lanes) {
    this.stations = stations;
    this.first = first;
    this.last = last;
    this.sweep = sweep;
    this.slots = slots;
    this.points = points;
    this.supports = supports;
    this.lanes = lanes;
  }

  /// @return how many stations the line has
  public int stations() {
    return stations;
  }

  /// @return the structure's first station
  public int first() {
    return first;
  }

  /// @return the structure's last station
  public int last() {
    return last;
  }

  /// @return the form the lowerer returns. For a line that was read, its slots are those of
  ///   [#slots] that follow a section
  public Form.Sweep sweep() {
    return sweep;
  }

  /// @return every slot of the structure, in the order of [#pointLists]
  public List<Slot> slots() {
    return slots;
  }

  /// @return the places of every slot, in the order of [#slots]
  public List<List<SolvedSlotPoint>> pointLists() {
    return points;
  }

  /// @param slot the place of a slot in [#slots]
  /// @return the places of the slot, along the line
  public List<SolvedSlotPoint> points(int slot) {
    return points.get(slot);
  }

  /// @return the supports. Those of a file that was read are in order of their entry in the type,
  ///   then their planned station, then their side
  public List<SolvedSupport> supports() {
    return supports;
  }

  /// The columns that traffic drives on, as runs of columns beside each other along x. A run is a
  /// box one row deep and one block high, at the height of the block that is driven on.
  ///
  /// The three answers differ. No value says nothing about lanes: beside its line the whole `width`
  /// about it is roadway, and at its slots the deck that the file lays, or the carried boxes where
  /// it has any. A value without runs says that there are no lanes, as on a towpath. Otherwise the
  /// columns of the runs are the lanes, and no other column of the host is.
  ///
  /// @return the runs in order of z and then of their first x, or no value
  public Optional<List<Box>> lanes() {
    return lanes;
  }
}
