package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import urban_infrastructure.words.SupportStations;

/// Where things stand along a stretch of stations, as the "Places along the line" and "Spacing" of
/// `docs/types.md` give it. Stations here count from 0 at the start of the stretch.
public final class Places {
  private Places() {}

  /// The first and last station of each stretch that nothing holds, between the first and the last
  /// station that something does.
  static List<long[]> unheld(BitSet held) {
    var stretches = new ArrayList<long[]>();
    for (int end = held.nextSetBit(0); end >= 0; end = held.nextSetBit(end + 1)) {
      int next = held.nextSetBit(end + 1);
      if (next > end + 1) {
        stretches.add(new long[] {end + 1, next - 1});
      }
    }
    return stretches;
  }

  /// The most stations in a row, after `from` and before `to`, that `held` does not have.
  static long longestUnheld(BitSet held, int from, int to) {
    long longest = 0;
    int at = from + 1;
    while (at < to) {
      int next = held.nextSetBit(at);
      int end = next < 0 || next > to ? to : next;
      longest = Math.max(longest, end - at);
      at = end + 1;
    }
    return longest;
  }

  /// Whether a support wanted at a fraction of the structure is at one of its ends, as an abutment
  /// is.
  static boolean atEnd(Ratio place) {
    return place.equals(Ratio.ZERO) || place.equals(Ratio.ONE);
  }

  /// The first station of a thing `long` stations thick whose middle is nearest a place. A thing as
  /// near on both sides goes toward the middle of the stretch, and at the middle it takes the
  /// earlier stations. What would reach past an end is moved in.
  ///
  /// @param place the place, in stations from the start of the stretch
  /// @param length the number of the stretch's last station
  /// @param thick how many stations the thing covers, at most `length + 1`
  static long block(Ratio place, long length, long thick) {
    Ratio half = Ratio.of(thick - 1, 2);
    Ratio start = place.minus(half);
    Ratio middle = Ratio.of(length, 2).minus(half);
    long first = start.halfToward(middle, false);
    return Math.max(0, Math.min(first, length + 1 - thick));
  }

  /// The middle station of a thing, which [SupportStations#middle] gives and Studio reads back.
  ///
  /// @param from its first station
  /// @param thick how many stations it covers
  /// @param length the number of the stretch's last station
  static int middle(int from, int thick, int length) {
    return SupportStations.middle(from, thick, length);
  }

  /// The station of one end of a stretch that lies at a fraction: the nearest, a half toward the
  /// middle, and at the middle itself the upper one for a start and the lower one for an end.
  static long end(Ratio fraction, long length, boolean start) {
    Ratio place = fraction.times(length);
    long station = place.halfToward(Ratio.of(length, 2), start);
    return Math.max(0, Math.min(station, length));
  }

  /// The number of bays that even spacing divides a stretch into.
  ///
  /// @param length the number of the stretch's last station
  /// @param every the spacing asked for
  /// @param thick how many stations a thing at a place covers
  static long bays(long length, long every, long thick) {
    Ratio asked = Ratio.of(length, every);
    long bays = Math.max(1, asked.halfDown());
    boolean fitsTheMiddle = (length % 2 == 0) == (thick % 2 == 1);
    if (bays % 2 != 0 || fitsTheMiddle) {
      return bays;
    }

    // The odd number on either side that is nearer to L / every, the lower one when both are.
    Ratio below = asked.minus(Ratio.of(bays - 1));
    Ratio above = Ratio.of(bays + 1).minus(asked);
    return abs(above).compareTo(abs(below)) < 0 ? bays + 1 : bays - 1;
  }

  private static Ratio abs(Ratio value) {
    return value.compareTo(Ratio.ZERO) < 0 ? Ratio.ZERO.minus(value) : value;
  }

  /// The first station of each thing of a row that counts from the start of a stretch, in order.
  /// The middle of the first is `start` stations along, for an even length the earlier of its two
  /// middle stations, and each next one exactly `every` further. A place where the whole thing does
  /// not lie on the stretch has none.
  ///
  /// @param length the number of the stretch's last station
  /// @param every the spacing
  /// @param start the station of the first one's middle
  /// @param thick how many stations each thing covers
  public static List<Long> fixed(long length, long every, long start, long thick) {
    // A spacing past the length leaves one place at most, and a far greater one would overflow.
    long step = Math.min(every, length + 1);
    var places = new ArrayList<Long>();
    for (long from = start - (thick - 1) / 2; from <= length + 1 - thick; from += step) {
      if (from >= 0) {
        places.add(from);
      }
    }
    return places;
  }

  /// The first station of each thing of a row with either spacing.
  static List<Long> spaced(long length, long every, boolean fixed, long start, long thick) {
    return fixed ? fixed(length, every, start, thick) : even(length, every, thick);
  }

  /// The first station of each thing of an even row over a stretch, in order.
  ///
  /// @param length the number of the stretch's last station
  /// @param every the spacing asked for
  /// @param thick how many stations each thing covers
  public static List<Long> even(long length, long every, long thick) {
    long bays = bays(length, every, thick);
    var places = new ArrayList<Long>();
    for (long k = 0; k <= bays; k++) {
      places.add(block(Ratio.of(length).times(k).over(bays), length, thick));
    }
    return places;
  }
}
