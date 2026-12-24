package urban_infrastructure.authoring;

import java.util.List;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.space.Position;

/// One line of a brace where it is laid.
///
/// @param row the place of its record among the type's `braces`, from 0
/// @param parts the part of each slope band
/// @param from its end at its own station
/// @param to its other end
/// @param saved whether its blocks are saved one by one, since the sweep cannot lay it
record BraceLine(int row, Brace.Parts parts, End from, End to, boolean saved) {
  /// One end of a line.
  ///
  /// @param at its block
  /// @param station its line station
  /// @param column the offset of the column it is placed from
  /// @param across how far it is to the right of the line, negative to the left
  /// @param moved whether it was moved off a host's deck
  record End(Position at, int station, long column, long across, boolean moved) {}

  /// The blocks of the line, from one end to the other.
  List<Position> blocks() {
    return BraceLayout.segment(from.at(), to.at());
  }
}
