package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.IntToLongFunction;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;

/// The wall under each end of a bridge's deck that the type gives one, and the check of the spans
/// between what holds the deck up. What hangs past the last of these at an end without one is no
/// span.
final class AbutmentLayout {
  private final Frame frame;
  private final IntToLongFunction soffit;

  AbutmentLayout(Frame frame, IntToLongFunction soffit) {
    this.frame = frame;
    this.soffit = soffit;
  }

  /// Builds the abutments and refuses a span that is longer than the type allows.
  void lay(List<Placement> supports, boolean fell) {
    var held = new ArrayList<long[]>();
    TypeSpec.Ends ends = frame.spec.abutments();
    if (ends != TypeSpec.Ends.NONE) {
      Part part =
          frame.structural(
              frame.spec.abutment().orElseThrow(),
              PartClasses.ABUTMENT,
              "abutment",
              -1,
              "abutment");
      if (ends.atStart()) {
        held.add(build(true, part));
      }
      if (ends.atEnd()) {
        held.add(build(false, part));
      }
    }
    for (Placement support : supports) {
      if (!support.leftOut()) {
        held.add(new long[] {support.from(), support.to()});
      }
    }
    requireSpans(held, fell);
  }

  /// The structure stations of one abutment.
  private long[] build(boolean start, Part part) {
    int asked = frame.request.ground().abutment(start);
    if (asked < 1) {
      throw new IllegalArgumentException("an abutment is at least 1 station long, not " + asked);
    }
    int thick = Math.min(asked, frame.length + 1);
    int from = start ? 0 : frame.length + 1 - thick;
    boolean bears = false;
    for (int k = from; k < from + thick; k++) {
      bears |= column(frame.first + k, part);
    }
    if (!bears) {
      throw frame.ground("the abutment", frame.first + from);
    }
    return new long[] {from, from + thick - 1};
  }

  /// Builds the columns of one station and says whether any of them finds bearing.
  private boolean column(int station, Part part) {
    long top = soffit.applyAsLong(station) - 1;
    boolean bears = false;
    for (long across = frame.left; across <= frame.right; across++) {
      long bottom = Long.MIN_VALUE;
      for (Position at : frame.walk.stretch(across, station)) {
        OptionalLong found =
            frame.request.ground().bearing(at.x(), at.z(), frame.spec.abutmentBearing());
        if (found.isPresent()) {
          long height = found.getAsLong() - frame.base + 1;
          bottom = bottom == Long.MIN_VALUE ? height : Math.min(bottom, height);
        }
      }
      bears |= bottom != Long.MIN_VALUE;
      if (bottom != Long.MIN_VALUE && bottom <= top) {
        frame.columns.claim(
            across,
            station,
            Math.toIntExact(bottom),
            Math.toIntExact(top),
            part,
            PartClasses.ABUTMENT,
            null);
        frame.share(across, station, bottom, top);
      }
    }
    return bears;
  }

  /// Refuses a span longer than max_span between two things that hold the deck. Where a support
  /// fell away at a joint, the structure that this one meets counts as one of them.
  private void requireSpans(List<long[]> held, boolean fell) {
    if (frame.spec.maxSpan().isEmpty()) {
      return;
    }
    long most = frame.spec.maxSpan().getAsLong();
    // A station is one bit up, so that one before the first station has a bit too.
    var holds = new BitSet();
    held.forEach(stations -> holds.set((int) stations[0] + 1, (int) stations[1] + 2));
    for (int k = 0; k <= frame.length; k++) {
      if (frame.request.ground().liesUnder(frame.first + k)) {
        holds.set(k + 1);
      }
    }
    if (fell && frame.joined.meets(false)) {
      holds.set(0);
    }
    if (fell && frame.joined.meets(true)) {
      holds.set(Math.toIntExact(frame.length) + 2);
    }
    for (long[] shifted : Places.unheld(holds)) {
      long[] gap = {shifted[0] - 1, shifted[1] - 1};
      long span = gap[1] - gap[0] + 1;
      if (span > most) {
        throw frame.stop(
            "max_span",
            -1,
            "max_span",
            "the span from station "
                + (frame.first + gap[0])
                + " to station "
                + (frame.first + gap[1])
                + " is "
                + span
                + " stations, more than max_span, "
                + most);
      }
    }
  }
}
