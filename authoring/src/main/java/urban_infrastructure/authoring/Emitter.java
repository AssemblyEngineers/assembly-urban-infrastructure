package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.SolvedSupport;

/// Turns the cells of a layout into one walked sweep with keys.
///
/// The Engine moves a section between two keys that match and changes it in a step between two that
/// do not. A height therefore has a key at both stations beside each change, and every part in the
/// key of an odd station has a tag one character longer, so that no two neighboring keys match.
final class Emitter {
  private Emitter() {}

  static SolvedLine emit(
      Frame frame,
      List<Slot> slots,
      List<List<SolvedSlotPoint>> points,
      List<Brace> braces,
      List<SolvedSupport> supports) {
    Form.Sweep sweep = sweep(frame, frame.columns, slots, braces);
    return new SolvedLine(
        frame.walk.stations(), frame.first, frame.last(), sweep, points, supports);
  }

  /// The walked sweep that gives the cells of some columns, over the structure's stations.
  static Form.Sweep sweep(Frame frame, Columns columns, List<Slot> slots, List<Brace> braces) {
    return sweep(frame, columns, frame.first, frame.last(), slots, braces);
  }

  /// As [#sweep(Frame, Columns, List, List)], over the stations of the line from one to another.
  static Form.Sweep sweep(
      Frame frame, Columns columns, int from, int to, List<Slot> slots, List<Brace> braces) {
    // Nothing may have asked for the line of an offset yet, and asking is what stops the solve when
    // the Engine could not lay it.
    for (long across : columns.offsets()) {
      frame.walk.cell(across, frame.first);
    }
    int stations = frame.walk.stations();
    var sections = new ArrayList<List<Section>>(stations);
    for (int station = 0; station < stations; station++) {
      boolean inside = station >= from && station <= to;
      sections.add(inside ? checked(frame, columns.sections(station)) : List.of());
    }

    List<Key> keys = keys(sections, to);

    StructureLine line = frame.request.line();
    var path = new ArrayList<Anchor>();
    for (Position corner : line.corners()) {
      path.add(new Anchor.At(new Position(corner.x(), frame.base, corner.z())));
    }
    return new Form.Sweep(path, line.radii(), Path.Laying.WALKED, List.of(), slots, keys, braces);
  }

  /// The keys of a sweep whose stations hold these sections, `last` being the structure's last
  /// station.
  static List<Key> keys(List<List<Section>> sections, int last) {
    int stations = sections.size();
    var keyed = new boolean[stations];
    keyed[0] = true;
    for (int station = 1; station < stations; station++) {
      if (!sections.get(station).equals(sections.get(station - 1))) {
        keyed[station] = true;
        keyed[station - 1] = true;
      }
    }
    if (last < stations - 1) {
      keyed[last + 1] = true;
    }

    var keys = new ArrayList<Key>();
    for (int station = 0; station < stations; station++) {
      if (keyed[station]) {
        keys.add(new Key(new Place.Station(station), told(sections.get(station), station)));
      }
    }
    return keys;
  }

  private static List<Section> checked(Frame frame, List<Section> sections) {
    for (Section section : sections) {
      boolean fits =
          Math.abs(section.across()) <= Solved.MAX_OFFSET
              && Math.abs(section.up()) <= Solved.MAX_OFFSET
              && Math.abs(section.toUp()) <= Solved.MAX_OFFSET;
      if (!fits) {
        throw frame.stop(
            "guides",
            -1,
            "guides",
            "the structure reaches more than " + Solved.MAX_OFFSET + " blocks from its line");
      }
    }
    return sections;
  }

  /// The tag of a part in the key of an odd station. It is one character longer. Tags of two ranks
  /// differ before either of them ends, so it keeps the place of its rank among the others.
  static String odd(String tag) {
    return tag + "x";
  }

  /// The sections as a station's key holds them.
  private static List<Section> told(List<Section> sections, int station) {
    if (station % 2 == 0) {
      return sections;
    }
    return sections.stream()
        .map(section -> {
          Part part = section.part();
          Part odd = Part.of(part.role(), odd(part.tag()), part.content());
          return new Section(section.across(), section.up(), section.toUp(), odd, section.name());
        })
        .toList();
  }
}
