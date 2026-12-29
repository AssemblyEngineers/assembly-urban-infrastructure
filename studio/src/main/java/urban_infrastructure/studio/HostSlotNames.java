package urban_infrastructure.studio;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;
import org.assemblyengine.studio.api.SiteFiles;

/// What the Inspector reads of the structure that fixtures carry: the slots of its last solve.
///
/// @param state what became of the read
/// @param names the slots of the solve, in the order of its file, and none in any other state
record HostSlotNames(State state, List<String> names) {
  /// The most that is read of a solved file, as for the one that is drawn.
  private static final int MAX_BYTES = 512 << 20;

  enum State {
    SOLVED,
    UNSOLVED,
    UNREADABLE,
    /// The design and its libraries have no element of the name.
    MISSING,
    /// An element of another extension that has no solved file in this format. It may have slots
    /// that only its own extension knows, or none.
    UNKNOWN
  }

  private static HostSlotNames without(State state) {
    return new HostSlotNames(state, List.of());
  }

  /// Reads a structure. It throws nothing, since Studio tells the person of every background task
  /// that does.
  static HostSlotNames read(SiteFiles files, String name) {
    var site = SiteNames.read(files);
    String kind = site.kinds().get(name);
    if (kind == null) return without(State.MISSING);
    var structures =
        StructureTool.ALL.stream().map(StructureTool::kind).collect(Collectors.toSet());
    // An element of another extension, such as a road, may save its slots in this format too. When
    // it does not, that says nothing about the fixtures, which are solved without this section.
    boolean own = structures.contains(kind);
    if (!site.solved().contains(name)) return without(own ? State.UNSOLVED : State.UNKNOWN);
    try {
      var saved = files.readBytes("data/solved/" + name + ".solved", MAX_BYTES);
      var line = SolvedRecords.read(saved).line();
      if (line.isEmpty() && !own) return without(State.UNKNOWN);
      return new HostSlotNames(State.SOLVED, line.map(SolvedRecords.Line::slots).orElse(List.of()));
    } catch (Exception unread) {
      return without(own ? State.UNREADABLE : State.UNKNOWN);
    }
  }

  /// What can be chosen: each slot of the solve, and before the two sides of one the name that
  /// stands for both.
  List<String> offered() {
    var offered = new LinkedHashSet<String>();
    for (String name : names) {
      String both = name.replaceFirst("_(left|right)$", "");
      if (names.contains(both + "_left") && names.contains(both + "_right")) offered.add(both);
      offered.add(name);
    }
    return List.copyOf(offered);
  }

  /// Whether the solve of fixtures at this slot finds it: by its own name, or by either side.
  boolean has(String slot) {
    return names.contains(slot)
        || names.contains(slot + "_left")
        || names.contains(slot + "_right");
  }
}
