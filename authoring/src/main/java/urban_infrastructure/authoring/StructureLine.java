package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.CornerRadii;
import earthworks.authoring.Line;
import earthworks.authoring.Refusal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SteppedHeights;
import urban_infrastructure.StructureMembers;

/// The line a structure follows and the stretch of it the structure covers. The line is the
/// structure's own `path`, or the whole line of the element it `carries`. The reference's "A
/// structure's line and stretch" states the rules.
///
/// Every station here counts from the start of the line, as in a saved solution.
///
/// A solver of a structure reads it, checks its deck and lays its cells along [#stations], from
/// [#first] to [#last]. The deck is checked twice, along the line before anything is laid and then
/// in the cells the Engine gives it:
///
/// ```java
/// try {
///   StructureLine line = StructureLine.read(problem);
///   line.requireSteps(-1, 1);
///   ...
///   if (problem.lower(forms) instanceof Lowered lowered) {
///     line.requireDeckSteps(lowered.cells().keySet());
///   }
/// } catch (Refusal refused) {
///   return refused.stopped();
/// }
/// ```
///
/// @param corners the written corners, with their heights
/// @param radii the radius at each corner, 0 at both ends
/// @param line the corners laid in plan
/// @param stations one cell for each station of the whole line, in station order, at its surface
///   height
/// @param first the structure's first station
/// @param last the structure's last station
/// @param source the member that gives the line, which a stop about its shape names
public record StructureLine(
    List<Position> corners,
    List<Long> radii,
    Line line,
    List<Position> stations,
    int first,
    int last,
    StopSubject source) {
  private static final Name PATH = StructureMembers.PATH.name();
  private static final Name RADIUS = StructureMembers.RADIUS.name();
  private static final Name MAX_GRADE = StructureMembers.MAX_GRADE.name();
  private static final Name CARRIES = StructureMembers.CARRIES.name();
  private static final Name FROM = StructureMembers.FROM.name();
  private static final Name TO = StructureMembers.TO.name();
  private static final Name FROM_AT = StructureMembers.FROM_AT.name();
  private static final Name TO_AT = StructureMembers.TO_AT.name();

  /// The steps to the four columns that share a side with a column.
  private static final List<Position> SIDES =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  /// Copies the lists.
  public StructureLine {
    corners = List.copyOf(corners);
    radii = List.copyOf(radii);
    stations = List.copyOf(stations);
  }

  private record Stretch(LaidLine laid, int first, int last) {}

  /// Whether the line is a structure's, read from `path` or `carries`, so that the element it names
  /// declares [StructureMembers]. A line read some other way, such as a host's, may be of an
  /// element that does not.
  boolean ofStructure() {
    return source.member().equals(PATH) || source.member().equals(CARRIES);
  }

  /// Reads the line of the solve's target, which gives exactly one of `path` and `carries`. The
  /// target is of a kind declared with [StructureMembers].
  ///
  /// @throws Refusal when the line or the stretch cannot be built as written
  public static StructureLine read(Problem problem) {
    return read(problem, true);
  }

  /// Reads the line for a kind that may not build at its heights.
  ///
  /// @param graded whether `max_grade` holds the line, which it does where the heights of the line
  ///   set what is built
  static StructureLine read(Problem problem, boolean graded) {
    Element structure = problem.element();
    boolean own = structure.has(PATH);
    boolean carried = structure.has(CARRIES);
    if (own && carried) {
      throw new Refusal(
              "The element "
                  + structure.name().text()
                  + " has both a path and carries. Keep the path for a line of its own, or carries"
                  + " to follow another element.",
              problem.bounds())
          .at(subject(structure, CARRIES));
    }
    if (!own && !carried) {
      throw new Refusal(
              "The element "
                  + structure.name().text()
                  + " has no line. Give it a path, or name in carries the element it follows.",
              problem.bounds())
          .at(subject(structure, PATH));
    }

    requireMembersOfItsLine(problem, own);
    // A written max_grade is read also where it does not hold the line, so that one below 0 stops.
    Optional<Rational> limit =
        graded || structure.has(MAX_GRADE) ? Optional.of(maxGrade(problem)) : Optional.empty();

    Stretch stretch = own ? own(problem) : carried(problem);
    if (graded) {
      requireGrades(problem, own, stretch, limit.orElseThrow());
    }

    LaidLine laid = stretch.laid();
    return new StructureLine(
        laid.corners(),
        laid.radii(),
        laid.line(),
        laid.stations(),
        stretch.first(),
        stretch.last(),
        subject(structure, own ? PATH : CARRIES));
  }

  /// Refuses a member that has no meaning for the way the line is given, so that nothing written is
  /// dropped without a word.
  private static void requireMembersOfItsLine(Problem problem, boolean own) {
    if (own) {
      String cause = "A structure on its own path covers all of it";
      requireAbsent(problem, FROM, "path", cause);
      requireAbsent(problem, TO, "path", cause);
      requireAbsent(problem, FROM_AT, "path", cause);
      requireAbsent(problem, TO_AT, "path", cause);
    } else {
      requireAbsent(problem, RADIUS, "carries", "A carried line has the radii of its host");
      StretchEnds.requireOneWayEach(problem);
    }
  }

  private static void requireAbsent(Problem problem, Name member, String beside, String cause) {
    Element structure = problem.element();
    if (structure.has(member)) {
      throw new Refusal(
              "The element "
                  + structure.name().text()
                  + " has "
                  + member.text()
                  + " beside "
                  + beside
                  + ". "
                  + cause
                  + ", so leave "
                  + member.text()
                  + " out.",
              problem.bounds())
          .at(subject(structure, member));
    }
  }

  /// The steepest a run may be. A grade has no direction, so it is never below 0.
  private static Rational maxGrade(Problem problem) {
    Element structure = problem.element();
    return maxGrade(problem, structure.numberOrDefault(StructureMembers.MAX_GRADE));
  }

  private static Rational maxGrade(Problem problem, Rational limit) {
    Element structure = problem.element();
    if (limit.numerator() < 0) {
      throw new Refusal(
              "The max_grade of "
                  + structure.name().text()
                  + " is below 0. Write 0 for a line that stays level, or a grade such as 1/6.",
              problem.bounds())
          .at(subject(structure, MAX_GRADE));
    }
    return limit;
  }

  private static Stretch own(Problem problem) {
    Element structure = problem.element();
    List<Position> corners = corners(structure, problem.bounds());
    List<Long> radii = CornerRadii.read(structure, corners.size(), "path points", around(corners));
    LaidLine laid = lay(structure, corners, radii);
    return new Stretch(laid, 0, laid.stations().size() - 1);
  }

  /// The corners of `path`. They are held to the site before anything is laid, since laying costs
  /// as much as the line is long.
  private static List<Position> corners(Element structure, Box site) {
    String name = structure.name().text();
    List<Position> corners = structure.positions(PATH);
    if (corners.size() < 2 || corners.size() > LaidLine.MAX_CORNERS) {
      throw new Refusal(
              "The path of "
                  + name
                  + " needs from 2 to "
                  + LaidLine.MAX_CORNERS
                  + " corners, not "
                  + corners.size()
                  + ".",
              corners.isEmpty() ? site : around(corners))
          .at(subject(structure, PATH));
    }

    for (int i = 0; i < corners.size(); i++) {
      Position at = corners.get(i);
      if (!HostLine.contains(site, at)) {
        throw new Refusal(
                "Corner "
                    + (i + 1)
                    + " of the path of "
                    + name
                    + ", at ["
                    + at.x()
                    + ", "
                    + at.y()
                    + ", "
                    + at.z()
                    + "], is outside the assembly.",
                new Box(at, at))
            .at(subject(structure, PATH, i));
      }
    }

    for (int i = 1; i < corners.size(); i++) {
      Position before = corners.get(i - 1);
      Position at = corners.get(i);
      if (before.x() == at.x() && before.z() == at.z()) {
        throw new Refusal(
                "Corners "
                    + i
                    + " and "
                    + (i + 1)
                    + " of the path of "
                    + name
                    + " are in one column, so the line has no direction between them.",
                around(List.of(before, at)))
            .at(subject(structure, PATH, i));
      }
    }

    long length = LaidLine.length(corners);
    if (length > LaidLine.MAX_LENGTH) {
      throw new Refusal(
              "The path of "
                  + name
                  + " is "
                  + length
                  + " blocks long, measured along x and z, and a line has at most "
                  + LaidLine.MAX_LENGTH
                  + ".",
              around(corners))
          .at(subject(structure, PATH));
    }
    return corners;
  }

  private static LaidLine lay(Element structure, List<Position> corners, List<Long> radii) {
    try {
      return LaidLine.of(corners, radii);
    } catch (LaidLine.Unlayable unlayable) {
      String name = structure.name().text();
      int corner = unlayable.corner();
      throw switch (unlayable.fault()) {
        case UNFIT -> unfit(structure, corners, radii, unlayable.getMessage());
        case FOLDED ->
            new Refusal(
                    "The path of " + name + " folds back on itself at corner " + (corner + 1) + ".",
                    around(corners.subList(corner - 1, corner + 1)))
                .at(subject(structure, PATH, corner));
        case CROWDED ->
            new Refusal(
                    "The path of "
                        + name
                        + " has two corners on one station, at two heights, at corner "
                        + (corner + 1)
                        + ". Move the corners apart or give them one height.",
                    around(corners.subList(corner - 1, corner + 1)))
                .at(subject(structure, PATH, corner));
      };
    }
  }

  /// Names the member at fault where the Engine cannot lay a path, by trying a few corners at a
  /// time. A radius that helps one corner says nothing about the next, so each is tried on its own.
  /// When every few corners can be laid, the stop is for the whole path.
  private static Refusal unfit(
      Element structure, List<Position> corners, List<Long> radii, @Nullable String cause) {
    var fault = fault(corners, radii, Line::stations);
    if (fault.isEmpty()) {
      return new Refusal(
              "The path of " + structure.name().text() + " cannot be laid: " + cause + ".",
              around(corners))
          .at(subject(structure, PATH));
    }

    int first = fault.get().first();
    return first == fault.get().last()
        ? unfitCorner(structure, corners, radii, first)
        : unfitPair(structure, corners, radii, first);
  }

  /// The stop for two neighboring corners that can each be laid alone and not together. Only an arc
  /// has a radius to lower, so the member is the radius of one that is there.
  private static Refusal unfitPair(
      Element structure, List<Position> corners, List<Long> radii, int first) {
    String name = structure.name().text();
    int second = first + 1;
    Box box = around(corners.subList(first - 1, second + 2));
    boolean arcAtFirst = radii.get(first) > 0;
    boolean arcAtSecond = radii.get(second) > 0;

    if (arcAtFirst && arcAtSecond) {
      return new Refusal(
              "The arcs at corners "
                  + (first + 1)
                  + " and "
                  + (second + 1)
                  + " of "
                  + name
                  + " do not both fit on the leg between them. Lower a radius or move the corners"
                  + " apart.",
              box)
          .at(subject(structure, RADIUS, second - 1));
    }
    if (arcAtFirst || arcAtSecond) {
      int arc = arcAtFirst ? first : second;
      return new Refusal(
              "The arc at corner "
                  + (arc + 1)
                  + " of "
                  + name
                  + " does not fit beside the turn at corner "
                  + ((arcAtFirst ? second : first) + 1)
                  + ". Lower its radius or move the corners apart.",
              box)
          .at(subject(structure, RADIUS, arc - 1));
    }
    return new Refusal(
            "The turns of "
                + name
                + " at corners "
                + (first + 1)
                + " and "
                + (second + 1)
                + " do not both fit on the leg between them. Move the corners apart.",
            box)
        .at(
            structure.has(RADIUS)
                ? subject(structure, RADIUS, second - 1)
                : subject(structure, PATH, second));
  }

  /// The stop for a corner that cannot be laid with its two neighbors alone. A turn that cannot be
  /// laid sharp takes either a radius of 1 or none at all, so 0 and 1 tell the cases apart.
  private static Refusal unfitCorner(
      Element structure, List<Position> corners, List<Long> radii, int corner) {
    String name = structure.name().text();
    List<Position> few = corners.subList(corner - 1, corner + 2);
    long radius = radii.get(corner);

    if (goesStraightBack(few)) {
      return new Refusal(
              "The path of " + name + " folds back on itself at corner " + (corner + 1) + ".",
              around(few))
          .at(subject(structure, PATH, corner));
    }
    if (radius > 0 && lays(few, 0, Line::stations) || radius > 1 && lays(few, 1, Line::stations)) {
      return new Refusal(
              "The radius "
                  + radius
                  + " at corner "
                  + (corner + 1)
                  + " of "
                  + name
                  + " does not fit the line. Lower it or move the corners apart.",
              around(few))
          .at(subject(structure, RADIUS, corner - 1));
    }
    if (radius == 0 && lays(few, 1, Line::stations)) {
      return new Refusal(
              "The turn of "
                  + name
                  + " at corner "
                  + (corner + 1)
                  + " is too sharp for radius 0. Give the corner a radius or move the corners.",
              around(few))
          .at(
              structure.has(RADIUS)
                  ? subject(structure, RADIUS, corner - 1)
                  : subject(structure, PATH, corner));
    }
    return new Refusal(
            "The turn of "
                + name
                + " at corner "
                + (corner + 1)
                + " is too sharp between two straight legs. Move the corners or change a radius"
                + " beside it.",
            around(few))
        .at(subject(structure, PATH, corner));
  }

  /// Whether the second leg of three corners runs straight back along the first.
  private static boolean goesStraightBack(List<Position> few) {
    Position before = few.get(0);
    Position at = few.get(1);
    Position after = few.get(2);
    long inX = at.x() - before.x();
    long inZ = at.z() - before.z();
    long outX = after.x() - at.x();
    long outZ = after.z() - at.z();
    return inX * outZ == inZ * outX && inX * outX + inZ * outZ < 0;
  }

  /// The one or two inner corners where a line fails a use of it, and why those alone fail.
  private record Fault(int first, int last, String cause) {}

  /// Where a line fails a use of it, found by trying a few of its corners at a time, in line order:
  /// each inner corner with its two neighbors, then each two inner corners with the corners outside
  /// them.
  ///
  /// @param use lays what is asked of the line, and throws [IllegalArgumentException] when it
  ///   cannot
  /// @return the fault, or nothing when every few corners pass
  private static Optional<Fault> fault(
      List<Position> corners, List<Long> radii, Consumer<Line> use) {
    for (int inner = 1; inner <= 2; inner++) {
      for (int first = 1; first + inner < corners.size(); first++) {
        var few = corners.subList(first - 1, first + inner + 1);
        var rounded = new ArrayList<Long>();
        rounded.add(0L);
        rounded.addAll(radii.subList(first, first + inner));
        rounded.add(0L);
        Optional<String> failure = failure(few, rounded, use);
        if (failure.isPresent()) {
          return Optional.of(new Fault(first, first + inner - 1, failure.get()));
        }
      }
    }
    return Optional.empty();
  }

  /// Whether three corners can be used with a radius at the middle one.
  private static boolean lays(List<Position> few, long radius, Consumer<Line> use) {
    return failure(few, List.of(0L, radius, 0L), use).isEmpty();
  }

  /// Why the corners cannot be used with these radii, or nothing when they can.
  private static Optional<String> failure(
      List<Position> corners, List<Long> radii, Consumer<Line> use) {
    try {
      use.accept(new Line(corners, radii));
      return Optional.empty();
    } catch (IllegalArgumentException unfit) {
      return Optional.of(requireNonNull(unfit.getMessage()));
    }
  }

  private static Stretch carried(Problem problem) {
    Element structure = problem.element();
    Name host = structure.element(CARRIES);
    HostLine road;
    try {
      road = HostLine.read(problem, host);
    } catch (HostLine.Refusal refused) {
      // The host's refusal gives no place, so the stop covers the site.
      throw new Refusal(refused.getMessage(), problem.bounds()).at(subject(structure, CARRIES));
    }

    List<Position> stations = road.stations();
    int end = stations.size() - 1;
    int from =
        structure.has(FROM_AT)
            ? StretchEnds.station(problem, FROM_AT, host, stations)
            : station(structure, FROM, 0, host, stations);
    int to =
        structure.has(TO_AT)
            ? StretchEnds.station(problem, TO_AT, host, stations)
            : station(structure, TO, end, host, stations);
    return carried(problem, road.laid(), from, to);
  }

  /// Checks a trial's written stretch without reading the host's previous line or width.
  static void requireCarried(Problem problem, StructureLine line, Rational grade) {
    var structure = problem.element();
    var limit = maxGrade(problem, grade);
    var host = structure.element(CARRIES);
    var stations = line.stations();
    int from = checkedStation(structure, FROM, line.first(), host, stations);
    int to = checkedStation(structure, TO, line.last(), host, stations);
    var laid = LaidLine.of(line.corners(), line.radii()).at(stations);
    var stretch = carried(problem, laid, from, to);
    requireGrades(problem, false, stretch, limit);
  }

  /// Both ends are in range. A stretch must take at least one leg in the direction of the line.
  private static Stretch carried(Problem problem, LaidLine laid, int from, int to) {
    if (from < to) {
      return new Stretch(laid, from, to);
    }
    var structure = problem.element();
    var host = structure.element(CARRIES);
    var stations = laid.stations();
    String name = structure.name().text();
    Box between = around(stations.subList(Math.min(from, to), Math.max(from, to) + 1));
    if (StretchEnds.givesPosition(structure)) {
      throw StretchEnds.unordered(problem, host, from, to, between);
    }
    if (from > to) {
      throw new Refusal(
              "The from of "
                  + name
                  + ", "
                  + from
                  + ", is past its to, "
                  + to
                  + ". Write from = "
                  + to
                  + " and to = "
                  + from
                  + ".",
              between)
          .at(subject(structure, FROM));
    }
    throw new Refusal(
            "The from and to of "
                + name
                + " are both station "
                + from
                + ", and a structure has at least two stations. Write a from below its to.",
            between)
        .at(subject(structure, structure.has(TO) ? TO : FROM));
  }

  /// The station a member gives, or the one that stands for it when the member is left out.
  private static int station(
      Element structure, Name member, int otherwise, Name host, List<Position> stations) {
    if (!structure.has(member)) {
      return otherwise;
    }

    return checkedStation(structure, member, structure.integer(member), host, stations);
  }

  private static int checkedStation(
      Element structure, Name member, long station, Name host, List<Position> stations) {
    int end = stations.size() - 1;
    if (station >= 0 && station <= end) {
      return (int) station;
    }

    Position nearest = stations.get(station < 0 ? 0 : end);
    throw new Refusal(
            "The "
                + member.text()
                + " of "
                + structure.name().text()
                + " is station "
                + station
                + ", but the line of "
                + host.text()
                + " has stations 0 to "
                + end
                + ".",
            new Box(nearest, nearest))
        .at(subject(structure, member));
  }

  /// Refuses a run steeper than `max_grade` that has two neighboring stations in the stretch.
  private static void requireGrades(Problem problem, boolean own, Stretch stretch, Rational limit) {
    Element structure = problem.element();
    LaidLine laid = stretch.laid();
    var steep = laid.tooSteep(stretch.first(), stretch.last(), limit);
    if (steep.isEmpty()) {
      return;
    }
    LaidLine.Steep leg = steep.get();
    String name = structure.name().text();
    String line =
        own
            ? "The path of " + name
            : "The line of " + structure.element(CARRIES).text() + ", which " + name + " carries,";
    var refusal =
        new Refusal(
                gradeReason(line, leg, limit),
                around(laid.stations().subList(leg.enters(), leg.leaves() + 1)))
            .at(own ? subject(structure, PATH, leg.run().corner()) : subject(structure, CARRIES));
    throw TunnelProblem.atStation(problem, leg.enters(), refusal);
  }

  /// The wording of a grade stop, using the rise and run of the entire leg.
  static String gradeReason(String line, LaidLine.Steep leg, Rational limit) {
    String most =
        limit.numerator() > 0
            ? "the limit of "
                + grade(
                    BigInteger.valueOf(limit.numerator()), BigInteger.valueOf(limit.denominator()))
            : "the limit, which allows no climb";
    return line
        + (leg.climbed().signum() > 0 ? " climbs " : " falls ")
        + grade(leg.climbed().abs(), leg.length())
        + " from station "
        + leg.enters()
        + ", steeper than "
        + most
        + ".";
  }

  /// A grade as "1 in N" when it is one, and as the rise in the run otherwise.
  private static String grade(BigInteger rise, BigInteger run) {
    if (run.mod(rise).signum() == 0) {
      return "1 in " + run.divide(rise);
    }
    return rise + " in " + run;
  }

  /// What a solver's summary says of the ends of the stretch that the design gives as positions, in
  /// `from_at` and `to_at`: a sentence with a space before it that names the station each resolved
  /// to, or nothing when neither end is a position. A solver adds it to its summary, so that a
  /// review shows which stations were built.
  ///
  /// @param structure the element the line was read for
  public String positionsTold(Element structure) {
    return StretchEnds.told(structure, first, last);
  }

  /// This line with the heights of its stations placed so that a deck of its own climbs in steps of
  /// one block, as [urban_infrastructure.SteppedHeights] places them. A kind with a deck of its own
  /// asks for it before it lays anything, and measures every height from the line it gets. A road
  /// places its own steps with the same rule, so a carried line has its host's heights already and
  /// is given back as it is.
  ///
  /// The rule holds two sets of columns. Each column of the band takes the station nearest to it,
  /// as [#requireSteps] reads it. Each column that the walked line of an offset passes takes a
  /// station that covers it and has the height of its surface as the Engine lays the deck, which is
  /// not the highest one where what the section draws above the surface takes a block of it. So the
  /// deck is asked for as it is laid along each line that is tried. The line is also given back as
  /// it is when it is level, when the grade as drawn keeps the step, when no heights keep it and
  /// when the deck cannot be laid, so that [#requireSteps] and [#requireDeckSteps] stop there.
  ///
  /// @param left the lowest offset across the line, negative to its left
  /// @param right the highest offset
  /// @param most the largest step of the deck, 1 unless a kind's own `max_step` says more
  /// @param walked the walked line, as [Supports#walked] gives it
  /// @param surface the surface of the deck as `Problem.lower` gives it for the deck's own forms
  ///   along a line with other heights, as [#requireDeckSteps] takes it. It throws
  ///   `IllegalArgumentException` when the deck cannot be laid.
  public StructureLine stepped(
      long left,
      long right,
      long most,
      Supports.Walked walked,
      Function<StructureLine, ? extends Collection<Position>> surface) {
    if (source.member().equals(CARRIES)) {
      return this;
    }
    LaidLine laid = LaidLine.of(corners, radii).at(stations);
    if (laid.level()) {
      return this;
    }

    List<Position> placed;
    try {
      placed = placed(laid, left, right, most, walked, surface);
    } catch (IllegalArgumentException | Refusal unlaid) {
      return this;
    }
    return along(placed);
  }

  /// This line with other heights at its stations.
  private StructureLine along(List<Position> heights) {
    return new StructureLine(corners, radii, line, heights, first, last, source);
  }

  /// The stations with their steps placed under a deck of walked lines. Each column is held at the
  /// height of its nearest station, as [#requireSteps] has it, and at that of the station that its
  /// surface comes from. Which station that is can change as the steps are placed, so they are
  /// placed again, under each answer so far, until the deck as laid has no step or the answer
  /// stays.
  private List<Position> placed(
      LaidLine laid,
      long left,
      long right,
      long most,
      Supports.Walked walked,
      Function<StructureLine, ? extends Collection<Position>> surface) {
    List<Path.BandCell> band = line.path().band(left, right);
    Map<Position, List<Integer>> passing = passing(band, left, right, walked);
    var decks = new ArrayList<SteppedHeights.Deck>();
    decks.add(SteppedHeights.Deck.nearest(stations, band));

    Map<Position, Long> drawn = highest(surface.apply(this));
    Map<Position, Integer> tops = tops(passing, stations, drawn);
    while (true) {
      decks.add(
          new SteppedHeights.Deck(
              List.copyOf(tops.keySet()),
              tops.values().stream().mapToInt(Integer::intValue).toArray(),
              right - left + 1));
      List<Position> placed = laid.stepped(decks, most).stations();

      Map<Position, Long> heights =
          placed.equals(stations) ? drawn : highest(surface.apply(along(placed)));
      if (heights.keySet().stream()
          .allMatch(column -> stepBeside(column, heights, most).isEmpty())) {
        return placed;
      }
      Map<Position, Integer> next = tops(passing, placed, heights);
      if (next.equals(tops)) {
        return placed;
      }
      tops = next;
    }
  }

  /// The columns that a sweep of walked lines lays a deck on, each with the stations that it can
  /// take its height from, in order. Those are the columns that the lines pass, and those that the
  /// Engine fills between them beside a bend.
  private Map<Position, List<Integer>> passing(
      List<Path.BandCell> band, long left, long right, Supports.Walked walked) {
    var passing = new LinkedHashMap<Position, List<Integer>>();
    for (int station = first; station <= last; station++) {
      for (long across = left; across <= right; across++) {
        for (Position at : walked.stretch(across, station)) {
          var column = new Position(at.x(), 0, at.z());
          passing.computeIfAbsent(column, _ -> new ArrayList<>()).add(station);
        }
      }
    }
    addHoles(passing, band, left, right);
    return passing;
  }

  /// Adds the columns that no walked line passes and the Engine fills all the same, which are those
  /// of the deck's band that no offset of the line has a cell in. It takes them a group at a time,
  /// and gives each column of a group the cells of every station that has a cell beside one of
  /// them.
  private void addHoles(
      Map<Position, List<Integer>> passing, List<Path.BandCell> band, long left, long right) {
    var walkedOver = new HashSet<Position>();
    for (long across = left; across <= right; across++) {
      for (Path.Cell cell : line.path().cells(across)) {
        walkedOver.add(new Position(cell.at().x(), 0, cell.at().z()));
      }
    }
    var holes = new LinkedHashSet<Position>();
    for (Path.BandCell cell : band) {
      var column = new Position(cell.at().x(), 0, cell.at().z());
      if (!walkedOver.contains(column)) {
        holes.add(column);
      }
    }
    while (!holes.isEmpty()) {
      var group = new ArrayList<Position>(List.of(holes.removeFirst()));
      var beside = new TreeSet<Integer>();
      for (int i = 0; i < group.size(); i++) {
        for (Position side : SIDES) {
          var next = new Position(group.get(i).x() + side.x(), 0, group.get(i).z() + side.z());
          if (holes.remove(next)) {
            group.add(next);
          } else {
            beside.addAll(passing.getOrDefault(next, List.of()));
          }
        }
      }
      if (!beside.isEmpty()) {
        for (Position column : group) {
          passing.put(column, List.copyOf(beside));
        }
      }
    }
  }

  /// The station that each column's surface comes from: the first of those that pass it and lie at
  /// the surface's height. A column with no surface, or with none at the height of a station that
  /// passes it, is left out.
  private static Map<Position, Integer> tops(
      Map<Position, List<Integer>> passing, List<Position> heights, Map<Position, Long> surface) {
    var tops = new LinkedHashMap<Position, Integer>();
    passing.forEach((column, over) -> {
      Long top = surface.get(column);
      over.stream()
          .filter(station -> top != null && heights.get(station).y() == top)
          .findFirst()
          .ifPresent(station -> tops.put(column, station));
    });
    return tops;
  }

  /// The height of the highest of some cells in each column, by the column at y 0.
  private static Map<Position, Long> highest(Collection<Position> cells) {
    var tops = new HashMap<Position, Long>();
    for (Position at : cells) {
      tops.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max);
    }
    return tops;
  }

  /// Refuses a deck with a step of two blocks or more between two columns that share a side. The
  /// deck is the band of the line from one offset to another, and each column has the height of the
  /// station nearest to it in plan, the earlier one when two are as near. Only columns whose
  /// station lies in the structure's stretch count.
  ///
  /// The kind of the structure gives the offsets, so it makes this call. The time grows with the
  /// cube of the width, as the columns grow with it and the search for each one's station with its
  /// square, so a kind has to bound its width.
  ///
  /// This looks at the line before anything is laid, so it stops early. It cannot see what the
  /// Engine does with a sweep: beside a slant or a sharp corner a column can take its height from
  /// another station than the nearest one. So a solver also calls [#requireDeckSteps] on the cells
  /// it has lowered.
  ///
  /// @param left the lowest offset across the line, negative to its left
  /// @param right the highest offset
  /// @throws Refusal for the step at the earliest station, or when the band cannot be laid
  public void requireSteps(long left, long right) {
    requireSteps(left, right, 1, "");
  }

  /// As [#requireSteps(long, long)], for a deck that may step `most` blocks, as a kind's own
  /// `max_step` says.
  ///
  /// @throws Refusal for a larger step
  public void requireSteps(long left, long right, long most) {
    requireSteps(left, right, most, " Or set max_step higher.");
  }

  private void requireSteps(long left, long right, long most, String advice) {
    Map<Position, Integer> deck = deck(left, right);
    var columns =
        deck.keySet().stream()
            .sorted(
                Comparator.<Position>comparingInt(deck::get)
                    .thenComparingLong(Position::x)
                    .thenComparingLong(Position::z))
            .toList();

    for (Position column : columns) {
      for (Position side : SIDES) {
        var beside = new Position(column.x() + side.x(), 0, column.z() + side.z());
        Integer other = deck.get(beside);
        if (other != null) {
          requireStep(column, requireNonNull(deck.get(column)), beside, other, most, advice);
        }
      }
    }
  }

  /// Refuses a step of two blocks or more between the highest cells of two columns that share a
  /// side, in the cells the Engine gives a deck. [#requireSteps] works from the line, and this sees
  /// what was laid.
  ///
  /// The cells are those that `Problem.lower` gives for the deck's own forms. Leave out what stands
  /// on the deck or beside it, such as a parapet, which would read as a step.
  ///
  /// The stop is for the column whose station is earliest. A column's station is the one of the
  /// stretch nearest to it in plan.
  ///
  /// @param deck the cells of the deck, in any order
  /// @throws Refusal for the step
  public void requireDeckSteps(Collection<Position> deck) {
    requireDeckSteps(deck, 1, "");
  }

  /// As [#requireDeckSteps(Collection)], for a deck that may step `most` blocks.
  ///
  /// @throws Refusal for a larger step
  public void requireDeckSteps(Collection<Position> deck, long most) {
    requireDeckSteps(deck, most, " Or set max_step higher.");
  }

  /// As [#requireDeckSteps(Collection, long)], for the top of a wall that follows the line.
  void requireTopSteps(Collection<Position> top, long most) {
    requireSteps(
        top,
        most,
        "The top of the wall ",
        "turn less sharply or make the wall thinner. Or set max_step higher.");
  }

  private void requireDeckSteps(Collection<Position> deck, long most, String advice) {
    requireSteps(deck, most, "The deck of ", "turn less sharply or narrow the deck." + advice);
  }

  private void requireSteps(Collection<Position> deck, long most, String what, String remedy) {
    step(deck, most, what, remedy)
        .ifPresent(failure -> {
          throw failure.refusal();
        });
  }

  /// A lowered step has a station before its two cells are put into a box.
  record Step(int station, Refusal refusal) {}

  /// The same check for a proposed layout, preserving the station on the walked line.
  Optional<Step> deckStep(Collection<Position> deck, long most) {
    return step(
        deck,
        most,
        "The deck of ",
        "turn less sharply or narrow the deck. Or set max_step higher.");
  }

  private Optional<Step> step(Collection<Position> deck, long most, String what, String remedy) {
    Map<Position, Long> tops = highest(deck);

    Map<Position, Integer> passed = HostLine.firstStations(stations, first, last);
    Optional<Position> earliest =
        tops.keySet().stream()
            .filter(column -> stepBeside(column, tops, most).isPresent())
            .min(
                Comparator.<Position>comparingInt(column -> HostLine.nearest(column, passed))
                    .thenComparingLong(Position::x)
                    .thenComparingLong(Position::z));
    if (earliest.isEmpty()) {
      return Optional.empty();
    }

    Position column = earliest.get();
    Position beside = stepBeside(column, tops, most).orElseThrow();
    Position here = new Position(column.x(), requireNonNull(tops.get(column)), column.z());
    Position there = new Position(beside.x(), requireNonNull(tops.get(beside)), beside.z());
    int station = HostLine.nearest(column, passed);
    var refusal =
        new Refusal(
                what
                    + source.element().text()
                    + " steps "
                    + Math.abs(there.y() - here.y())
                    + " blocks at station "
                    + station
                    + ", from "
                    + described(here)
                    + " to "
                    + described(there)
                    + " beside it. Climb over a longer run, "
                    + remedy,
                around(List.of(here, there)))
            .at(source);
    return Optional.of(new Step(station, refusal));
  }

  /// The first column beside one whose highest cell is two blocks or more above or below its own.
  private static Optional<Position> stepBeside(
      Position column, Map<Position, Long> tops, long most) {
    long top = requireNonNull(tops.get(column));
    return SIDES.stream()
        .map(side -> new Position(column.x() + side.x(), 0, column.z() + side.z()))
        .filter(beside -> tops.containsKey(beside) && Math.abs(tops.get(beside) - top) > most)
        .findFirst();
  }

  private static String described(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }

  /// The station of each column of the band that counts toward the stretch, by the column at y 0.
  ///
  /// A column takes the nearest station of a window, looked for no farther along x and along z than
  /// the deck reaches. One with no station there is not part of this deck. The window is the
  /// stretch and a margin on either side, as long as the deck is wide or as the larger offset where
  /// that is more. No station outside the window is looked at. A line that turns back beside itself
  /// is another pass where it leaves the window.
  ///
  /// The reach is the larger offset, and one more for a column that lies that far out: stations are
  /// walked block by block, so such a column can be a cell farther from its station. Without the
  /// extra cell steps are missed, and with it for every column a deck beside another pass is
  /// refused.
  ///
  /// What stays: another pass of the line within the reach can add columns that the stretch alone
  /// does not have, at the stretch's heights, so a step can be reported that the stretch alone does
  /// not have, or named at another station. With offsets that differ on each side this also happens
  /// on the narrow side.
  ///
  /// The band is the whole line's, which gives a column to the pass nearest to it. A column of the
  /// stretch that another pass is nearer to lies at another offset there, and is not laid at all
  /// when that offset is outside the deck.
  Map<Position, Integer> deck(long left, long right) {
    List<Path.BandCell> band;
    try {
      band = line.path().band(left, right);
    } catch (IllegalArgumentException unfit) {
      throw unfitDeck(left, right, unfit.getMessage());
    }

    // A band that was laid has offsets the Engine takes, which an int holds.
    int wider = (int) Math.max(Math.abs(left), Math.abs(right));
    int margin = (int) Math.max(right - left + 1, wider);
    int from = Math.max(0, first - margin);
    int to = Math.min(stations.size() - 1, last + margin);
    Map<Position, Integer> window = HostLine.firstStations(stations, from, to);
    Box box = around(stations.subList(from, to + 1));

    var deck = new HashMap<Position, Integer>();
    for (Path.BandCell cell : band) {
      Position column = cell.at();
      int reach = Math.abs(cell.across()) == wider ? wider + 1 : wider;
      if (column.x() < box.min().x() - reach
          || column.x() > box.max().x() + reach
          || column.z() < box.min().z() - reach
          || column.z() > box.max().z() + reach) {
        continue;
      }

      // Below every station when none is within reach.
      int station = HostLine.nearest(column, window, reach);
      if (station >= first && station <= last) {
        deck.put(column, station);
      }
    }
    return deck;
  }

  /// The stop for a band that cannot be laid. The cause can be anywhere on the line, the stretch or
  /// not, so it names the corners where a few of them alone cannot carry the band, and gives their
  /// reason.
  private Refusal unfitDeck(long left, long right, @Nullable String cause) {
    var fault = fault(corners, radii, few -> few.path().band(left, right));
    String where = "";
    Box box = around(stations.subList(first, last + 1));
    @Nullable String reason = cause;
    if (fault.isPresent()) {
      int start = fault.get().first();
      int end = fault.get().last();
      where =
          start == end
              ? " at corner " + (start + 1) + " of the line"
              : " at corners " + (start + 1) + " and " + (end + 1) + " of the line";
      box = around(corners.subList(start - 1, end + 2));
      reason = fault.get().cause();
    }

    return new Refusal(
            "A deck from "
                + left
                + " to "
                + right
                + " across cannot be laid along the line of "
                + source.element().text()
                + where
                + ": "
                + reason
                + ".",
            box)
        .at(source);
  }

  private void requireStep(
      Position column, int station, Position beside, int other, long most, String advice) {
    Position here = new Position(column.x(), stations.get(station).y(), column.z());
    Position there = new Position(beside.x(), stations.get(other).y(), beside.z());
    long step = Math.abs(there.y() - here.y());
    if (step <= most) {
      return;
    }

    throw new Refusal(
            "The deck of "
                + source.element().text()
                + " steps "
                + step
                + " blocks at station "
                + station
                + ", to the column beside it at station "
                + other
                + ". Climb over a longer run, turn less sharply or narrow the deck."
                + advice,
            around(List.of(here, there)))
        .at(source);
  }

  /// The smallest box that holds some cells.
  private static Box around(List<Position> cells) {
    Position min = cells.getFirst();
    Position max = min;
    for (Position at : cells) {
      min =
          new Position(
              Math.min(min.x(), at.x()), Math.min(min.y(), at.y()), Math.min(min.z(), at.z()));
      max =
          new Position(
              Math.max(max.x(), at.x()), Math.max(max.y(), at.y()), Math.max(max.z(), at.z()));
    }
    return new Box(min, max);
  }

  private static StopSubject subject(Element structure, Name member) {
    return new StopSubject(structure.name(), member);
  }

  private static StopSubject subject(Element structure, Name member, int entry) {
    return new StopSubject(structure.name(), member, entry);
  }
}
