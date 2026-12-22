package urban_infrastructure;

import java.util.List;
import org.assemblyengine.extension.api.lowering.Form;

/// The line of a structure and everything laid along it.
///
/// @see Solved#line()
public final class SolvedLine {
  /// The host station of a structure that stands on a path of its own.
  public static final int NO_HOST = -1;

  private final int hostStation;
  private final int stations;
  private final Form.Sweep sweep;
  private final List<List<SolvedSlotPoint>> points;
  private final List<SolvedSupport> supports;

  /// Makes a line.
  ///
  /// @param hostStation the station of the carried element that is the structure's first, or
  ///   [#NO_HOST]
  /// @param stations how many stations the line has
  /// @param sweep the form the lowerer returns: walked, between fixed positions at one height, with
  ///   keys at stations
  /// @param points the places of each slot of the sweep, in the order of the slots
  /// @param supports the supports, by their entry in the type and then their planned station
  public SolvedLine(
      int hostStation,
      int stations,
      Form.Sweep sweep,
      List<List<SolvedSlotPoint>> points,
      List<SolvedSupport> supports) {
    this.hostStation = hostStation;
    this.stations = stations;
    this.sweep = sweep;
    this.points = points;
    this.supports = supports;
  }

  /// @return the station of the carried element that is the structure's first, or [#NO_HOST]
  public int hostStation() {
    return hostStation;
  }

  /// @return how many stations the line has
  public int stations() {
    return stations;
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

  /// @return the supports, by their entry in the type and then their planned station
  public List<SolvedSupport> supports() {
    return supports;
  }
}
