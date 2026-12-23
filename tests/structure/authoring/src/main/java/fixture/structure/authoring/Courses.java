package fixture.structure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.authoring.StructureLine;

/// Turns a line into the sweep of a flat deck.
final class Courses {
  private Courses() {}

  /// The deck over the stretch of a line, each of its sections one block high. A walked path lies
  /// at one height, so the sweep climbs by a key at each station where the line's height changes.
  /// The section names alternate from one key to the next, so the deck steps at a key. Sections of
  /// one name would be moved between the keys and joined, which gives columns a second cell along a
  /// straight climb. Beside a slant or a corner a climb can still put two cells in a column, since
  /// the Engine lays each offset at the height of the station it is walking.
  ///
  /// @param half how many columns the deck has on each side of the line
  /// @param drop how many blocks the deck lies below the line
  static SolvedLine lay(StructureLine line, long half, long drop, Part part) {
    List<Position> stations = line.stations();
    long base = line.corners().getFirst().y();
    var keys = new ArrayList<Key>();
    if (line.first() > 0) {
      keys.add(new Key(new Place.Station(0), List.of()));
    }
    for (int station = line.first(); station <= line.last(); station++) {
      long height = stations.get(station).y();
      if (station == line.first() || height != stations.get(station - 1).y()) {
        long up = height - drop - base;
        keys.add(new Key(new Place.Station(station), across(half, up, keys.size() % 2, part)));
      }
    }
    if (line.last() < stations.size() - 1) {
      keys.add(new Key(new Place.Station(line.last() + 1), List.of()));
    }

    var anchors = new ArrayList<Anchor>();
    for (Position corner : line.corners()) {
      anchors.add(new Anchor.At(new Position(corner.x(), base, corner.z())));
    }
    var sweep =
        new Form.Sweep(
            anchors, line.radii(), Path.Laying.WALKED, List.of(), List.of(), keys, List.of());
    return new SolvedLine(stations.size(), line.first(), line.last(), sweep, List.of(), List.of());
  }

  private static List<Section> across(long half, long up, int parity, Part part) {
    var sections = new ArrayList<Section>();
    for (long across = -half; across <= half; across++) {
      var name = new Name("s" + (across + half) + "_" + parity);
      sections.add(new Section(across, up, up, part, Optional.of(name)));
    }
    return sections;
  }
}
