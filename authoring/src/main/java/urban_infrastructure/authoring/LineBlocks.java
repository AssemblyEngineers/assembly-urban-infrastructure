package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The blocks of lines that the structure's sweep does not lay, as the Engine's lowering gives
/// them.
///
/// The Engine lays a brace from its two ends and, for the turning of a level or an upright one,
/// from the way its first station faces. So each line is lowered on a short straight path of its
/// own that faces that way, with its ends on two sections there. That takes a time that grows with
/// the length of the lines. As braces of the structure's sweep they would take one that grows with
/// the square of their number.
final class LineBlocks {
  private static final Name FROM = new Name("from");
  private static final Name TO = new Name("to");

  /// The tag of the sections that the ends are placed from, which every part of a line outranks.
  private static final String ANCHOR = "a";

  /// The Engine's cause for forms that reach outside the assembly, and what a stop says for it.
  private static final String OUTSIDE = "outside_bounds";

  private static final String OUTSIDE_SAID = "a line reaches outside the assembly";

  private final Frame frame;

  /// Whether the Engine lays the joints of the lines with their blocks.
  private final boolean closing;

  private LineBlocks(Frame frame, boolean closing) {
    this.frame = frame;
    this.closing = closing;
  }

  /// The part of each block of the lines. Where two lines reach one block, the Engine gives it as
  /// it would between two braces in the order of the list: by the tag of the part, then to the
  /// later.
  ///
  /// @throws Refusal when the Engine does not lower a line, as one that leaves the assembly
  static Map<Position, Part> lower(Frame frame, List<BraceLine> lines) {
    return new LineBlocks(frame, false).blocks(lines);
  }

  /// The part of each joint of the lines, as [#lower] gives those of their blocks. The result has
  /// blocks of the lines too, which the caller drops.
  static Map<Position, Part> joints(Frame frame, List<BraceLine> lines) {
    return new LineBlocks(frame, true)
        .blocks(lines.stream().filter(line -> !line.jointBlocks().isEmpty()).toList());
  }

  private Map<Position, Part> blocks(List<BraceLine> lines) {
    var blocks = new LinkedHashMap<Position, Part>();
    if (lines.isEmpty()) {
      return blocks;
    }

    List<Form> sweeps = lines.stream().<Form>map(this::sweep).toList();
    Lowering lowering = frame.request.lower().apply(sweeps);
    if (lowering instanceof LoweringRefused refused) {
      throw stop(lines, refused);
    }

    // Everything a sweep sets but its two anchors is its line.
    ((Lowered) lowering)
        .cells()
        .forEach((at, cell) ->
            cell.part()
                .filter(part -> !part.tag().equals(ANCHOR))
                .ifPresent(part -> blocks.put(at, part)));
    requireAll(lines, blocks);
    return blocks;
  }

  /// The stop for lines that the Engine refuses to lower. It does not say which line it refuses, so
  /// each is lowered again by itself, and the stop is at the record of the first that is refused.
  private Refusal stop(List<BraceLine> lines, LoweringRefused together) {
    for (BraceLine line : lines) {
      if (frame.request.lower().apply(List.of(sweep(line))) instanceof LoweringRefused alone) {
        return frame.stop("braces", line.row(), "from", cause(alone));
      }
    }
    return frame.stop("braces", -1, "from", cause(together));
  }

  private static String cause(LoweringRefused refused) {
    return refused.causes().equals(List.of(OUTSIDE))
        ? OUTSIDE_SAID
        : "a line cannot be planned: " + String.join(", ", refused.causes());
  }

  /// No end of a line may be left out of what was lowered, and nothing may drop it silently.
  private void requireAll(List<BraceLine> lines, Map<Position, Part> blocks) {
    for (BraceLine line : lines) {
      if (!blocks.containsKey(line.from().at()) || !blocks.containsKey(line.to().at())) {
        throw frame.stop("braces", line.row(), "from", OUTSIDE_SAID);
      }
    }
  }

  /// The brace of one line on a path that runs the way its first station faces.
  private Form.Sweep sweep(BraceLine line) {
    Position from = line.from().at();
    Position to = line.to().at();
    Side facing = frame.walk.station(line.from().station()).facing();
    Position ahead = Walk.step(facing);
    Position right = new Position(-ahead.z(), 0, ahead.x());

    long along = (to.x() - from.x()) * ahead.x() + (to.z() - from.z()) * ahead.z();
    long across = (to.x() - from.x()) * right.x() + (to.z() - from.z()) * right.z();
    long back = Math.min(0, along);
    long length = Math.max(1, Math.abs(along));
    var start = new Position(from.x() + back * ahead.x(), from.y(), from.z() + back * ahead.z());
    var end =
        new Position(start.x() + length * ahead.x(), from.y(), start.z() + length * ahead.z());
    int first = Math.toIntExact(-back);
    int second = Math.toIntExact(along - back);

    var keys = new ArrayList<Key>();
    for (int station = 0; station <= length; station++) {
      var sections = new ArrayList<Section>();
      if (station == first) {
        sections.add(anchor(FROM));
      }
      if (station == second) {
        sections.add(anchor(TO));
      }
      keys.add(new Key(new Place.Station(station), sections));
    }
    var brace =
        new Brace(
            new Brace.End(FROM),
            new Brace.End(TO, across, to.y() - from.y()),
            second - first,
            length + 1,
            first,
            line.parts(),
            closing ? line.joints() : Optional.empty());

    return new Form.Sweep(
        List.of(new Anchor.At(start), new Anchor.At(end)),
        List.of(0L, 0L),
        Path.Laying.WALKED,
        List.of(),
        List.of(),
        keys,
        List.of(brace));
  }

  private Section anchor(Name name) {
    // Air, so that a joint in the same block is still laid: a joint gives way to any other block.
    var air = new BlockState("minecraft:air", Map.of());
    Part part = Part.of(frame.request.roles().body(), ANCHOR, air);
    return new Section(0, 0, 0, part, Optional.of(name));
  }
}
