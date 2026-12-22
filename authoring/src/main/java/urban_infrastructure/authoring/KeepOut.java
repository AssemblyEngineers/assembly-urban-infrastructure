package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The boxes a structure may not touch: the ones its `keep` member gives and the ones the site
/// protects.
///
/// @param structure the name of the structure
/// @param keep the boxes of `keep`, in written order
/// @param protections the boxes the site protects
record KeepOut(Name structure, List<Box> keep, List<Box> protections) {
  private static final Name KEEP = new Name("keep");
  private static final Name BOX = new Name("box");

  KeepOut {
    keep = List.copyOf(keep);
    protections = List.copyOf(protections);
  }

  /// Reads the boxes of the solve's target and of its site.
  static KeepOut read(Problem problem) {
    Element structure = problem.element();
    var keep = new ArrayList<Box>();
    if (structure.has(KEEP)) {
      for (int entry = 0; entry < structure.count(KEEP); entry++) {
        keep.add(structure.record(KEEP, entry).box(BOX));
      }
    }
    return new KeepOut(structure.name(), keep, problem.protections());
  }

  /// The stop for cells that meet a box the structure may not touch. It is for the first such box:
  /// those of `keep` come first, in written order, and then those the site protects.
  ///
  /// @param cells the cells the structure would use
  /// @return the stop, or empty when the cells meet no box
  Optional<Refusal> met(Box cells) {
    for (int entry = 0; entry < keep.size(); entry++) {
      Box box = keep.get(entry);
      if (meets(box, cells)) {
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
      if (meets(box, cells)) {
        String reason =
            "The site protects the box "
                + described(box)
                + ", which the structure "
                + structure.text()
                + " would touch.";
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
