package urban_infrastructure.authoring;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.LoweredSlot;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.SlotPoint;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The cells that the Engine's lowering gives the forms of a structure on a level straight line
/// toward the east, which is all that a trial of a type needs. A survey has no `Problem.lower` to
/// ask. It takes no bend, climb or other heading and refuses them.
///
/// It follows what [TypeLayout] relies on: the sections of a station are those of the last key at
/// or before it; a brace is a segment of blocks between the highest blocks of two named sections,
/// with the part of its slope and joints where nothing else is; where two parts reach a cell, the
/// one of the higher class has it, then the later tag, then the later brace; and a later form takes
/// a cell from an earlier one.
final class StraightLowering {
  private final Map<Position, LoweredCell> cells = new LinkedHashMap<>();
  private final Map<Name, LoweredSlot> slots = new LinkedHashMap<>();

  private StraightLowering() {}

  static Lowering lower(List<Form> forms) {
    var lowering = new StraightLowering();
    for (Form form : forms) {
      switch (form) {
        case Form.Sweep sweep -> lowering.sweep(sweep);
        case Form.Cells set -> set.parts().forEach(lowering::set);
        default -> throw new IllegalStateException("a trial lays no " + form.getClass());
      }
    }
    return new Lowered(lowering.cells, lowering.slots);
  }

  private void set(Position at, Part part) {
    cells.put(at, new LoweredCell(part.content(), Optional.of(part)));
  }

  private void sweep(Form.Sweep sweep) {
    Position start = ((Anchor.At) sweep.path().getFirst()).position();
    Position end = ((Anchor.At) sweep.path().getLast()).position();
    if (end.z() != start.z() || end.y() != start.y() || end.x() < start.x()) {
      throw new IllegalStateException("a trial lays only a level line toward the east");
    }
    int last = Math.toIntExact(end.x() - start.x());

    var keys = new TreeMap<Integer, List<Section>>();
    for (Key key : sweep.keys()) {
      keys.put(Math.toIntExact(((Place.Station) key.at()).index()), key.sections());
    }
    var own = new LinkedHashMap<Position, Part>();
    for (int station = 0; station <= last; station++) {
      for (Section section : at(keys, station)) {
        for (long up = section.up(); up <= section.toUp(); up++) {
          keep(own, place(start, station, section.across(), up), section.part());
        }
      }
    }
    var joints = new LinkedHashMap<Position, Part>();
    for (Brace brace : sweep.braces()) {
      brace(start, last, keys, brace, own, joints);
    }
    joints.forEach(own::putIfAbsent);
    own.forEach(this::set);
    for (Slot slot : sweep.slots()) {
      slot(start, last, keys, slot);
    }
  }

  private static List<Section> at(TreeMap<Integer, List<Section>> keys, int station) {
    var key = keys.floorEntry(station);
    return key == null ? List.of() : key.getValue();
  }

  private static Position place(Position start, int station, long across, long up) {
    return new Position(start.x() + station, start.y() + up, start.z() + across);
  }

  private static void keep(Map<Position, Part> own, Position at, Part part) {
    own.merge(at, part, (held, next) -> ranks(next, held) ? next : held);
  }

  /// Whether a part takes a cell from one that has it.
  private static boolean ranks(Part next, Part held) {
    int by = next.role().spatialClass().compareTo(held.role().spatialClass());
    return by != 0 ? by > 0 : even(next.tag()).compareTo(even(held.tag())) >= 0;
  }

  /// A tag without the mark of an odd station.
  private static String even(String tag) {
    return tag.endsWith("x") ? tag.substring(0, tag.length() - 1) : tag;
  }

  private static Optional<Section> named(List<Section> sections, Name name) {
    return sections.stream()
        .filter(section -> section.name().filter(name::equals).isPresent())
        .findFirst();
  }

  private static void brace(
      Position start,
      int last,
      TreeMap<Integer, List<Section>> keys,
      Brace brace,
      Map<Position, Part> own,
      Map<Position, Part> joints) {
    for (long station = brace.start(); station <= last; station += brace.every()) {
      long other = station + brace.step();
      if (other < 0 || other > last) {
        continue;
      }
      var from = named(at(keys, (int) station), brace.from().section());
      var to = named(at(keys, (int) other), brace.to().section());
      if (from.isEmpty() || to.isEmpty()) {
        continue;
      }
      Position one = end(start, (int) station, from.get(), brace.from());
      Position two = end(start, (int) other, to.get(), brace.to());
      long rise = Math.abs(two.y() - one.y());
      long run = Math.max(Math.abs(two.x() - one.x()), Math.abs(two.z() - one.z()));
      BraceLayout.segment(one, two).forEach(at -> keep(own, at, band(brace.parts(), rise, run)));
      brace
          .joints()
          .ifPresent(parts ->
              BraceLayout.joints(one, two).forEach(at -> joints.put(at, band(parts, rise, run))));
    }
  }

  private static Position end(Position start, int station, Section section, Brace.End end) {
    return place(start, station, section.across() + end.across(), section.toUp() + end.up());
  }

  private static Part band(Brace.Parts parts, long rise, long run) {
    if (rise == 0) {
      return parts.flat();
    }
    if (2 * rise < run) {
      return parts.gentle();
    }
    return rise <= 2 * run ? parts.diagonal() : parts.steep();
  }

  private void slot(Position start, int last, TreeMap<Integer, List<Section>> keys, Slot slot) {
    var points = new java.util.ArrayList<SlotPoint>();
    for (int station = 0; station <= last; station++) {
      int here = station;
      slot.follows()
          .flatMap(name -> named(at(keys, here), name))
          .ifPresent(section ->
              points.add(
                  new SlotPoint(place(start, here, section.across(), section.toUp()), Side.EAST)));
    }
    slots.put(slot.name(), new LoweredSlot(false, points));
  }
}
