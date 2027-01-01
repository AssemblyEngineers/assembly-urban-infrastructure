package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// The ends of a carried stretch that a design gives as positions, `from_at` in place of `from` and
/// `to_at` in place of `to`. Each stands for the station of the line nearest to it, found again at
/// every solve, so that the stretch stays over the same ground when the line before it grows or
/// shrinks. The reference's "A structure's line and stretch" states the rules.
final class StretchEnds {
  /// The farthest that a position may lie from the station nearest to it, in blocks along the
  /// ground. A position farther off names a place that the line does not pass any more, and the
  /// nearest station would then put the end of the stretch somewhere the design did not mean.
  static final long REACH = 16;

  private static final Name FROM = StructureMembers.FROM.name();
  private static final Name TO = StructureMembers.TO.name();
  private static final Name FROM_AT = StructureMembers.FROM_AT.name();
  private static final Name TO_AT = StructureMembers.TO_AT.name();

  private StretchEnds() {}

  /// Whether the design gives either end as a position.
  static boolean givesPosition(Element element) {
    return element.has(FROM_AT) || element.has(TO_AT);
  }

  /// Refuses an end that is given both as a station and as a position.
  static void requireOneWayEach(Problem problem) {
    requireOneWay(problem, FROM, FROM_AT);
    requireOneWay(problem, TO, TO_AT);
  }

  private static void requireOneWay(Problem problem, Name station, Name position) {
    Element element = problem.element();
    if (element.has(station) && element.has(position)) {
      throw new Refusal(
              "The element "
                  + element.name().text()
                  + " has both "
                  + station.text()
                  + " and "
                  + position.text()
                  + ". One end of a stretch is a station or a position, so keep one of the two.",
              problem.bounds())
          .at(new StopSubject(element.name(), position));
    }
  }

  /// The station of a line nearest to a position: the smallest distance along the ground, then the
  /// smallest difference in height, then the lower station.
  ///
  /// @param stations one cell for each station of the line, in station order
  static int nearest(Position at, List<Position> stations) {
    int nearest = 0;
    BigInteger along = squared(at, stations.getFirst());
    BigInteger up = difference(at.y(), stations.getFirst().y()).abs();
    for (int station = 1; station < stations.size(); station++) {
      Position cell = stations.get(station);
      BigInteger distance = squared(at, cell);
      BigInteger height = difference(at.y(), cell.y()).abs();
      int closer = distance.compareTo(along);
      if (closer < 0 || closer == 0 && height.compareTo(up) < 0) {
        nearest = station;
        along = distance;
        up = height;
      }
    }
    return nearest;
  }

  /// The station that an end given as a position stands for. Its height never refuses it.
  ///
  /// @param member `from_at` or `to_at`, which the design gives
  /// @throws Refusal when the member is not three numbers, or lies farther than [#REACH] from the
  ///   line along the ground
  static int station(Problem problem, Name member, Name host, List<Position> stations) {
    Element element = problem.element();
    Position at = position(problem, member);
    int station = nearest(at, stations);
    if (within(at, stations.get(station))) {
      return station;
    }

    BigInteger distance = squared(at, stations.get(station));
    throw new Refusal(
            "The "
                + member.text()
                + " of "
                + element.name().text()
                + ", ["
                + at.x()
                + ", "
                + at.y()
                + ", "
                + at.z()
                + "], is "
                + blocks(distance)
                + " blocks from "
                + host.text()
                + " along the ground, at its nearest station, "
                + station
                + ". A position may be "
                + REACH
                + " blocks from the line at most. Write a position that "
                + host.text()
                + " passes.",
            new Box(at, at))
        .at(new StopSubject(element.name(), member));
  }

  private static Position position(Problem problem, Name member) {
    Element element = problem.element();
    List<Long> numbers = element.integers(member);
    if (numbers.size() != 3) {
      throw new Refusal(
              "The "
                  + member.text()
                  + " of "
                  + element.name().text()
                  + " is a position, [x, y, z], and needs three numbers, not "
                  + numbers.size()
                  + ".",
              problem.bounds())
          .at(new StopSubject(element.name(), member));
    }
    return new Position(numbers.get(0), numbers.get(1), numbers.get(2));
  }

  /// The first and the last station of a stretch.
  record Stations(int first, int last) {
    boolean cover(int station) {
      return first <= station && station <= last;
    }
  }

  /// The stretch that another structure is asked to cover of the line that it carries, as its own
  /// design has it. Empty where its ends are ones that its own solve refuses.
  ///
  /// @param stations one cell for each station of that line, in station order
  static Optional<Stations> asked(Element structure, List<Position> stations) {
    int last = stations.size() - 1;
    OptionalLong from = end(structure, FROM, FROM_AT, 0, stations);
    OptionalLong to = end(structure, TO, TO_AT, last, stations);
    if (from.isEmpty()
        || to.isEmpty()
        || from.getAsLong() < 0
        || to.getAsLong() > last
        || from.getAsLong() >= to.getAsLong()) {
      return Optional.empty();
    }
    return Optional.of(
        new Stations(Math.toIntExact(from.getAsLong()), Math.toIntExact(to.getAsLong())));
  }

  private static OptionalLong end(
      Element structure, Name member, Name position, long otherwise, List<Position> stations) {
    if (!structure.has(position)) {
      return OptionalLong.of(structure.has(member) ? structure.integer(member) : otherwise);
    }
    List<Long> numbers = structure.integers(position);
    if (structure.has(member) || numbers.size() != 3) {
      return OptionalLong.empty();
    }
    var at = new Position(numbers.get(0), numbers.get(1), numbers.get(2));
    int station = nearest(at, stations);
    return within(at, stations.get(station)) ? OptionalLong.of(station) : OptionalLong.empty();
  }

  /// Whether a position is near enough to its station to stand for it.
  private static boolean within(Position at, Position station) {
    return squared(at, station).compareTo(BigInteger.valueOf(REACH * REACH)) <= 0;
  }

  /// The refusal for two ends that leave no stretch, where at least one is a position: the first
  /// does not resolve to a lower station than the last. It names both stations.
  static Refusal unordered(Problem problem, Name host, int first, int last, Box box) {
    Element element = problem.element();
    Name member = element.has(FROM_AT) ? FROM_AT : TO_AT;
    return new Refusal(
            "The ends of "
                + element.name().text()
                + " leave no stretch of "
                + host.text()
                + ": "
                + end(element, FROM, FROM_AT, first)
                + " and "
                + end(element, TO, TO_AT, last)
                + ". The first has to be a lower station than the last.",
            box)
        .at(new StopSubject(element.name(), member));
  }

  private static String end(Element element, Name station, Name position, int resolved) {
    if (element.has(position)) {
      return position.text() + " resolves to station " + resolved;
    }
    String left = element.has(station) ? "" : ", left out,";
    return station.text() + left + " is station " + resolved;
  }

  /// What a summary says of the ends given as positions: a sentence with a space before it that
  /// names the station of each, or nothing when neither end is a position.
  static String told(Element element, int first, int last) {
    var ends = new ArrayList<String>();
    if (element.has(FROM_AT)) {
      ends.add(FROM_AT.text() + " " + first);
    }
    if (element.has(TO_AT)) {
      ends.add(TO_AT.text() + " " + last);
    }
    return ends.isEmpty() ? "" : " Stations from positions: " + String.join(", ", ends) + ".";
  }

  /// The distance along the ground between two cells, squared. It is exact for any position that a
  /// design can write.
  private static BigInteger squared(Position at, Position cell) {
    BigInteger east = difference(at.x(), cell.x());
    BigInteger south = difference(at.z(), cell.z());
    return east.multiply(east).add(south.multiply(south));
  }

  private static BigInteger difference(long from, long to) {
    return BigInteger.valueOf(from).subtract(BigInteger.valueOf(to));
  }

  /// The distance whose square this is, rounded up to a tenth of a block, so that one just past the
  /// reach never reads as the reach.
  private static String blocks(BigInteger squared) {
    BigInteger[] root = squared.multiply(BigInteger.valueOf(100)).sqrtAndRemainder();
    BigInteger tenths = root[1].signum() == 0 ? root[0] : root[0].add(BigInteger.ONE);
    return new BigDecimal(tenths, 1).stripTrailingZeros().toPlainString();
  }
}
