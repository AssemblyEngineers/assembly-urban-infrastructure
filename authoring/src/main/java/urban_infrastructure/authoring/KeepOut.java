package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// The boxes a structure may not touch: the ones its `keep` member gives and the ones the site
/// protects.
///
/// A solver asks it about the cells the structure would set or clear:
///
/// ```java
/// Optional<Refusal> met = KeepOut.read(problem).met(cells);
/// if (met.isPresent()) {
///   return met.get().stopped();
/// }
/// ```
///
/// @param structure the name of the structure
/// @param keep the boxes of `keep`, in written order
/// @param protections the boxes the site protects
public record KeepOut(Name structure, List<Box> keep, List<Box> protections) {
  private static final Name KEEP = StructureMembers.KEEP.name();
  private static final Name BOX = StructureMembers.BOX.name();

  /// Copies the lists.
  public KeepOut {
    keep = List.copyOf(keep);
    protections = List.copyOf(protections);
  }

  /// Reads the boxes of the solve's target and of its site. A target of a kind that declares no
  /// `keep`, which is [StructureMembers#KEEP], has no boxes of its own, and the site's protections
  /// hold for it as for any other. The solve is stale once those change.
  public static KeepOut read(Problem problem) {
    Element structure = problem.element();
    var keep = new ArrayList<Box>();
    if (written(structure)) {
      for (int entry = 0; entry < structure.count(KEEP); entry++) {
        keep.add(structure.record(KEEP, entry).box(BOX));
      }
    }
    return new KeepOut(structure.name(), keep, problem.protections());
  }

  /// Whether the element has a `keep`. The Engine refuses the question for an element whose kind
  /// declares no such member.
  private static boolean written(Element element) {
    try {
      return element.has(KEEP);
    } catch (IllegalArgumentException undeclared) {
      return false;
    }
  }

  /// Whether a cell is in a keep box.
  boolean keeps(Position at) {
    return keep.stream().anyMatch(box -> HostLine.contains(box, at));
  }

  /// Whether a cell is in a box that the site protects.
  boolean protects(Position at) {
    return protections.stream().anyMatch(box -> HostLine.contains(box, at));
  }

  /// The stop for cells that meet a box the structure may not touch. It is for the first such box:
  /// those of `keep` come first, in written order, and then those the site protects. So ask about
  /// all the cells at once: asked one by one, the first cell would decide the box.
  ///
  /// @param cells the cells the structure would use, in any order
  /// @return the stop, or empty when the cells meet no box
  public Optional<Refusal> met(Collection<Position> cells) {
    return first(box -> cells.stream().anyMatch(at -> HostLine.contains(box, at)));
  }

  /// As [#met(Collection)], for cells that fill a box.
  Optional<Refusal> met(Box cells) {
    return first(box -> meets(box, cells));
  }

  private Optional<Refusal> first(Predicate<Box> touched) {
    for (int entry = 0; entry < keep.size(); entry++) {
      Box box = keep.get(entry);
      if (touched.test(box)) {
        String reason =
            "The structure "
                + structure.text()
                + " would touch keep box "
                + (entry + 1)
                + ", "
                + described(box)
                + ".";
        return Optional.of(new Refusal(reason, box).at(new StopSubject(structure, KEEP, entry)));
      }
    }

    for (Box box : protections) {
      if (touched.test(box)) {
        String reason =
            "The assembly protects the box "
                + described(box)
                + ", which the structure "
                + structure.text()
                + " would touch. If "
                + structure.text()
                + " belongs there, it can be listed in the allows of that protection.";
        return Optional.of(new Refusal(reason, box));
      }
    }
    return Optional.empty();
  }

  private static boolean meets(Box first, Box second) {
    return first.min().x() <= second.max().x()
        && second.min().x() <= first.max().x()
        && first.min().y() <= second.max().y()
        && second.min().y() <= first.max().y()
        && first.min().z() <= second.max().z()
        && second.min().z() <= first.max().z();
  }

  private static String described(Box box) {
    return "from " + described(box.min()) + " to " + described(box.max());
  }

  private static String described(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }
}
