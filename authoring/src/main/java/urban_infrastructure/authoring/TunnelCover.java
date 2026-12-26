package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.stream.LongStream;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// Which stations of a tunnel are covered, and what the columns of those stretches ask of an
/// earthwork: the height of the ground over each, and the opening over its clear space. A covered
/// stretch is a box in the ground. The tunnel sets the box, and the earthwork that fits it puts the
/// ground over the roof.
///
/// A column whose cover is there already asks for its ground as it is, and has a face on each side,
/// so that the earthwork changes nothing beside it. One that lacks cover asks for as much over the
/// station's highest block as makes it up, and has no face, so that the fill slopes down from it.
/// Under the deck of a crossed road no ground is asked for at or above the deck: where the cover is
/// there the column asks nothing and is the road's, and where it lacks, the column asks for the
/// ground directly under the deck.
final class TunnelCover {
  private static final String COVERED = "covered";

  private static final String EITHER = "either";

  /// One column of a covered stretch.
  ///
  /// @param at the column, at height 0
  /// @param top the height of the ground it asks for
  /// @param faced whether the column is cut off from those beside it
  /// @param from the lowest clear cell, above `to` where the column has none
  /// @param to the highest clear cell
  /// @param refilled the heights over the roof that the earthwork fills again, as
  ///   [TunnelSurvey#refills] tells
  /// @param asks whether it asks anything of an earthwork. One that does not is still judged by the
  ///   check as a covered one, as it was here.
  record Column(
      Position at, long top, boolean faced, long from, long to, List<Long> refilled, boolean asks) {
    boolean open() {
      return from <= to;
    }
  }

  /// What one column of a covered stretch comes to.
  ///
  /// @param cover the solid blocks over it once the earthwork has run
  /// @param under the block that the count ends at, or null
  /// @param top the height of the ground it asks for, empty where it asks for none
  /// @param raised whether that is more than stands there
  private record Fit(long cover, String under, OptionalLong top, boolean raised) {}

  private final boolean[] covered;
  private final List<Column> columns;

  /// The lowest cell of each column of a covered station, by the column at height 0.
  private final Map<Position, Long> floors;

  /// The highest ground asked for at each station, [TunnelProfile#NONE] where none is.
  private final long[] tops;

  /// The cover of each covered station once the ground is where it is asked for.
  private final TunnelProfile fitted;

  private TunnelCover(
      boolean[] covered,
      List<Column> columns,
      Map<Position, Long> floors,
      long[] tops,
      TunnelProfile fitted) {
    this.covered = covered;
    this.columns = List.copyOf(columns);
    this.floors = floors;
    this.tops = tops;
    this.fitted = fitted;
  }

  /// What the tunnel's last solve asked of an earthwork, by the column at height 0.
  ///
  /// @param rows the height of the ground at each column
  /// @param openings the cells that the earthwork was to keep empty
  record Asked(Map<Position, Formation.Row> rows, Map<Position, Formation.Opening> openings) {}

  /// What the formation that the tunnel's last solve saved asks, nothing where there is no
  /// formation that reads.
  static Asked before(Element tunnel) {
    var rows = new HashMap<Position, Formation.Row>();
    var openings = new HashMap<Position, Formation.Opening>();
    var member = StructureMembers.FORMATION.name();
    if (!tunnel.has(member)) {
      return new Asked(rows, openings);
    }
    Formation.Decoded last;
    try {
      last = Formation.decode(tunnel.dataFile(member));
    } catch (IllegalArgumentException damaged) {
      return new Asked(rows, openings);
    }
    for (Formation.Row row : last.rows()) {
      rows.put(new Position(row.x(), 0, row.z()), row);
    }
    for (Formation.Opening opening : last.openings()) {
      openings.put(new Position(opening.x(), 0, opening.z()), opening);
    }
    return new Asked(rows, openings);
  }

  /// Sorts the stations of a tunnel into bored and covered ones and works out what each covered
  /// column asks. A type that is `covered` is covered all along, and one that is `either` is
  /// covered at each station with less cover than the tunnel needs. A station that the last solve
  /// covered stays so while its ground is no higher than that solve asked for, since what an
  /// earthwork put there reads as ground.
  static TunnelCover of(
      TunnelSurvey survey, TunnelProfile natural, String method, long minCover, Asked before) {
    survey.opened(before.openings());
    var covered = new boolean[natural.cover().length];
    if (method.equals(COVERED) || method.equals(EITHER)) {
      for (int station = 0; station < covered.length; station++) {
        covered[station] = method.equals(COVERED) || natural.cover()[station] < minCover;
      }
      keep(survey, before.rows(), covered);
    }
    return fit(survey, covered, minCover, before.rows());
  }

  /// Keeps covered each station whose ground is no higher than the last solve asked for.
  private static void keep(
      TunnelSurvey survey, Map<Position, Formation.Row> before, boolean[] covered) {
    var asked = new boolean[covered.length];
    var higher = new boolean[covered.length];
    survey
        .columns()
        .forEach((column, ends) -> {
          Formation.Row row = before.get(column);
          if (row == null) {
            return;
          }
          int station = survey.stationFromFirst(column);
          asked[station] = true;
          OptionalLong ground = survey.ground(column, ends[1]);
          higher[station] |= ground.isPresent() && ground.getAsLong() > row.topY();
        });
    for (int station = 0; station < covered.length; station++) {
      covered[station] |= asked[station] && !higher[station];
    }
  }

  private static TunnelCover fit(
      TunnelSurvey survey, boolean[] covered, long minCover, Map<Position, Formation.Row> before) {
    var roofs = new HashMap<Position, Long>();
    var floors = new HashMap<Position, Long>();
    var highest = new long[covered.length];
    Arrays.fill(highest, Long.MIN_VALUE);
    survey
        .columns()
        .forEach((column, ends) -> {
          int station = survey.stationFromFirst(column);
          if (covered[station]) {
            floors.put(column, ends[0]);
            roofs.put(column, ends[1]);
            highest[station] = Math.max(highest[station], ends[1]);
          }
        });

    var tops = new long[covered.length];
    Arrays.fill(tops, TunnelProfile.NONE);
    var cover = new long[covered.length];
    Arrays.fill(cover, TunnelProfile.NONE);
    var at = new Position[covered.length];
    var under = new String[covered.length];
    var columns = new ArrayList<Column>();
    for (Position column : survey.columns().keySet()) {
      int station = survey.stationFromFirst(column);
      if (!covered[station]) {
        continue;
      }
      var roof = new Position(column.x(), roofs.get(column), column.z());
      Fit fit = fit(survey, roof, highest[station], minCover);
      if (fit.cover() < cover[station]) {
        cover[station] = fit.cover();
        at[station] = roof;
        under[station] = fit.under();
      }
      if (fit.top().isEmpty()) {
        columns.add(silent(survey, roof, minCover));
        continue;
      }
      long top = fit.top().getAsLong();
      columns.add(column(survey, roof, top, fit.raised(), before.get(column)));
      tops[station] = tops[station] == TunnelProfile.NONE ? top : Math.max(tops[station], top);
    }
    var fitted = new TunnelProfile(cover, at, under);
    return new TunnelCover(covered, columns, floors, tops, fitted);
  }

  /// What a column needs of an earthwork for its cover, with the highest cell of the column and of
  /// its station. An earthwork fills from the ground up, so it cannot make up cover where natural
  /// ground lies above the first cell that is not solid.
  private static Fit fit(TunnelSurvey survey, Position roof, long highest, long minCover) {
    var column = new Position(roof.x(), 0, roof.z());
    OptionalLong deck = survey.deckOver(column, roof.y());
    OptionalLong ground = survey.ground(column, roof.y());
    long highestGround = ground.orElse(roof.y());
    TunnelSurvey.Cover stands = survey.backfilled(roof, highestGround);
    long solid = survey.solidOver(column, roof.y(), highestGround);
    boolean fillable = ground.orElse(Long.MIN_VALUE) <= roof.y() + solid;
    // A column with a clear cell on top has no roof to put ground on.
    List<Long> clear = survey.clearAt(column);
    boolean unroofed = !clear.isEmpty() && clear.getLast() == roof.y();

    Fit asIs = new Fit(stands.blocks(), stands.under(), OptionalLong.empty(), false);
    if (unroofed) {
      return asIs;
    }
    if (deck.isPresent()) {
      long under = deck.getAsLong() - roof.y();
      boolean lacks = stands.blocks() < minCover && fillable && under >= minCover;
      return lacks ? new Fit(under, null, OptionalLong.of(deck.getAsLong() - 1), true) : asIs;
    }
    if (stands.blocks() >= minCover) {
      long top = ground.orElse(roof.y() + stands.blocks());
      return new Fit(stands.blocks(), stands.under(), OptionalLong.of(top), false);
    }
    if (!fillable) {
      return asIs;
    }
    long top = highest + minCover;
    return new Fit(top - roof.y(), null, OptionalLong.of(top), true);
  }

  private static Column column(
      TunnelSurvey survey, Position roof, long top, boolean raised, Formation.Row row) {
    var at = new Position(roof.x(), 0, roof.z());
    // A column that stays at its height keeps its faces, so that what an earthwork put there is not
    // taken for ground that may stand in a step. Under a deck the road says how the ground stands.
    boolean faced = row != null && row.topY() == top ? row.faceMask() != 0 : !raised;
    List<Long> clear = survey.clearAt(at);
    long from = clear.isEmpty() ? 1 : clear.getFirst();
    long to = clear.isEmpty() ? 0 : clear.getLast();
    return new Column(at, top, faced, from, to, refilled(survey, roof, top), true);
  }

  /// A column that asks nothing, with what an earthwork refills of the cover that it needs.
  private static Column silent(TunnelSurvey survey, Position roof, long minCover) {
    var at = new Position(roof.x(), 0, roof.z());
    List<Long> refilled = refilled(survey, roof, roof.y() + minCover);
    return new Column(at, roof.y(), false, 1, 0, refilled, false);
  }

  /// The heights over a roof, up to a height, that an earthwork fills again.
  private static List<Long> refilled(TunnelSurvey survey, Position roof, long upTo) {
    long ground = survey.ground(new Position(roof.x(), 0, roof.z()), roof.y()).orElse(roof.y());
    return LongStream.rangeClosed(roof.y() + 1, upTo)
        .filter(y -> survey.refills(new Position(roof.x(), y, roof.z()), ground))
        .boxed()
        .toList();
  }

  /// Whether a station, counted from the first, is covered.
  boolean covered(int station) {
    return covered[station];
  }

  /// Whether any station is covered.
  boolean any() {
    for (boolean station : covered) {
      if (station) {
        return true;
      }
    }
    return false;
  }

  /// Whether the tunnel gives up the plant that has a half in a cell which it does not set. In a
  /// column of a covered station it does, but for a half under the floor. A half over the roof is
  /// where an earthwork puts the ground. A half in the clear space has the other one in the floor
  /// or the roof, and an earthwork takes no plant into an opening of which the tunnel claims a
  /// part.
  boolean givesUp(Position half) {
    Long floor = floors.get(new Position(half.x(), 0, half.z()));
    return floor != null && half.y() > floor;
  }

  /// The columns of the covered stations.
  List<Column> columns() {
    return columns;
  }

  /// The cover of each station: of a covered one, what it has once an earthwork has put the ground
  /// where it is asked for, and of a bored one, what is there.
  TunnelProfile after(TunnelProfile natural) {
    long[] cover = natural.cover().clone();
    Position[] at = natural.at().clone();
    String[] under = natural.under().clone();
    for (int station = 0; station < cover.length; station++) {
      if (covered[station]) {
        cover[station] = fitted.cover()[station];
        at[station] = fitted.at()[station];
        under[station] = fitted.under()[station];
      }
    }
    return new TunnelProfile(cover, at, under);
  }

  /// Stops where a column needs more than one opening, which Earthworks does not keep, or ground
  /// above the top of the site.
  ///
  /// @throws Refusal naming the column
  void require(String subject, TunnelSurvey survey, StructureLine line) {
    for (Column column : columns) {
      List<Long> clear = survey.clearAt(column.at());
      if (column.open() && clear.size() != column.to() - column.from() + 1) {
        var at = new Position(column.at().x(), column.from(), column.at().z());
        String reason =
            subject
                + " is clear twice in the column at "
                + StructureBlocks.told(at)
                + ", with something of its own between the two, and an earthwork keeps one opening"
                + " in a column. Move the line so that it does not pass over itself.";
        throw new Refusal(reason, new Box(at, at)).at(line.source());
      }
      if (column.top() > survey.top()) {
        var at = new Position(column.at().x(), survey.top(), column.at().z());
        String reason =
            subject
                + " needs the ground over its roof up to Y "
                + column.top()
                + " at "
                + StructureBlocks.told(at)
                + ", above the top of the site. Move the line deeper.";
        throw new Refusal(reason, new Box(at, at)).at(line.source());
      }
    }
  }

  /// Asks the earthwork for each column that needs something of it.
  void claim(StructureFormation formation) {
    for (Column column : columns.stream().filter(Column::asks).toList()) {
      int x = Math.toIntExact(column.at().x());
      int z = Math.toIntExact(column.at().z());
      int top = Math.toIntExact(column.top());
      formation.column(x, z, top, 0);
      if (column.faced()) {
        formation.face(x, z, top, Formation.Side.WEST);
        formation.face(x, z, top, Formation.Side.EAST);
        formation.face(x, z, top, Formation.Side.NORTH);
        formation.face(x, z, top, Formation.Side.SOUTH);
      }
      if (column.open()) {
        formation.opening(x, z, Math.toIntExact(column.from()), Math.toIntExact(column.to()));
      }
    }
  }

  /// The method of each stretch, such as `0 to 3: bored, 4 to 9: covered`.
  String methods() {
    var told = new StringBuilder();
    int from = 0;
    for (int station = 1; station <= covered.length; station++) {
      if (station < covered.length && covered[station] == covered[from]) {
        continue;
      }
      told.append(told.isEmpty() ? "" : ", ").append(from);
      if (station - 1 > from) {
        told.append(" to ").append(station - 1);
      }
      told.append(covered[from] ? ": covered" : ": bored");
      from = station;
    }
    return told.toString();
  }

  /// The height that the ground has to reach over the covered stations, as runs of one height,
  /// empty where no column asks for any.
  String needed() {
    return new TunnelProfile(tops, null, null).told();
  }
}
