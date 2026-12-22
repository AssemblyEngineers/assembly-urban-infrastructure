package urban_infrastructure;

import java.util.List;
import org.assemblyengine.extension.api.lowering.Form;

/// The line of a structure and everything laid along it.
///
/// A structure that carries another element has the whole line of that element, of which it covers
/// the stations from its first to its last. A line between the two cells where it starts and ends
/// would take other cells on its way than the host does. Every station here, in the sweep, the
/// slots and the supports, counts from the start of the line.
///
/// @see Solved#line()
public final class SolvedLine {
  private final int stations;
  private final int first;
  private final int last;
  private final Form.Sweep sweep;
  private final List<List<SolvedSlotPoint>> points;
  private final List<SolvedSupport> supports;

  /// Makes a line.
  ///
  /// @param stations how many stations the line has
  /// @param first the structure's first station, 0 when the line is its own
  /// @param last the structure's last station
  /// @param sweep the form the lowerer returns: walked, between fixed positions at one height, with
  ///   keys at stations and no section before `first` or after `last`
  /// @param points the places of each slot of the sweep, in the order of the slots
  /// @param supports the supports, in any order
  public SolvedLine(
      int stations,
      int first,
      int last,
      Form.Sweep sweep,
      List<List<SolvedSlotPoint>> points,
      List<SolvedSupport> supports) {
    this.stations = stations;
    this.first = first;
    this.last = last;
    this.sweep = sweep;
    this.points = points;
    this.supports = supports;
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

  /// @return the form the lowerer returns
  public Form.Sweep sweep() {
    return sweep;
  }

  /// @return the places of every slot, in the order of the sweep's slots
  public List<List<SolvedSlotPoint>> pointLists() {
    return points;
  }

  /// @param slot the place of a slot in the sweep's list
  /// @return the places of the slot, along the line
  public List<SolvedSlotPoint> points(int slot) {
    return points.get(slot);
  }

  /// @return the supports. Those of a file that was read are in order of their entry in the type,
  ///   then their planned station, then their side
  public List<SolvedSupport> supports() {
    return supports;
  }
}
