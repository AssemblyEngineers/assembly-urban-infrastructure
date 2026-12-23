package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.Position;

/// The block of each cell of a sweep on a level line toward +x, where a station is a block of x and
/// an offset a block of z. It lays what the layout emits: each station has the sections of the last
/// key at or before it, and a brace runs between the first sections of its two names.
final class LaidCells {
  private LaidCells() {}

  static Map<Position, String> of(Form.Sweep sweep, long stations) {
    long base = base(sweep);
    var cells = new HashMap<Position, String>();
    for (long station = 0; station < stations; station++) {
      for (Section section : sections(sweep.keys(), station)) {
        for (long height = section.up(); height <= section.toUp(); height++) {
          cells.put(new Position(station, base + height, section.across()), told(section.part()));
        }
      }
    }
    for (Line line : lines(sweep, stations)) {
      for (Position at : BraceLayout.segment(line.from(), line.to())) {
        cells.putIfAbsent(at, line.block());
      }
    }
    return cells;
  }

  /// One instance of a brace: the cells its two ends are at and what its flat part holds.
  record Line(Position from, Position to, String block) {}

  /// The instances of the sweep's braces, in the order of the list and then of their stations.
  static List<Line> lines(Form.Sweep sweep, long stations) {
    var lines = new ArrayList<Line>();
    for (Brace brace : sweep.braces()) {
      lay(sweep, brace, stations, base(sweep), lines);
    }
    return lines;
  }

  private static long base(Form.Sweep sweep) {
    return ((org.assemblyengine.extension.api.lowering.Anchor.At) sweep.path().getFirst())
        .position()
        .y();
  }

  private static void lay(
      Form.Sweep sweep, Brace brace, long stations, long base, List<Line> lines) {
    for (long station = brace.start(); station < stations; station += brace.every()) {
      Optional<Position> from = end(sweep, brace.from(), station, base);
      Optional<Position> to = end(sweep, brace.to(), station + brace.step(), base);
      if (from.isEmpty() || to.isEmpty()) {
        continue;
      }
      lines.add(new Line(from.get(), to.get(), told(brace.parts().flat())));
    }
  }

  private static Optional<Position> end(Form.Sweep sweep, Brace.End end, long station, long base) {
    if (station < 0) {
      return Optional.empty();
    }
    return sections(sweep.keys(), station).stream()
        .filter(section -> section.name().equals(Optional.of(end.section())))
        .findFirst()
        .map(section ->
            new Position(
                station, base + section.toUp() + end.up(), section.across() + end.across()));
  }

  static List<Section> sections(List<Key> keys, long station) {
    List<Section> sections = List.of();
    for (Key key : keys) {
      if (((Place.Station) key.at()).index() <= station) {
        sections = key.sections();
      }
    }
    return sections;
  }

  /// What a cell holds: the class of its part's role and its block.
  private static String told(Part part) {
    return part.role().spatialClass() + " " + part.content().block();
  }
}
