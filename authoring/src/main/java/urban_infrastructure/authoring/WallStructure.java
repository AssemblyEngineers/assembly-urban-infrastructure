package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Wall;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckMembers;
import urban_infrastructure.authoring.check.CheckReport;

/// What a wall gives the shared solve of [StructureSolver]. [TypeLayout] lays the type over the
/// ground of [WallTerrain], which gives every station its columns down to bearing. The solve stops
/// where the top would step further than the wall's `max_step`, where a wall that holds no water
/// would be all that holds some, or where [WallSeal] finds that one that holds water would leak.
final class WallStructure extends StructureDesign {
  private final WallDesign design;

  /// The most blocks of the wall that water may cross, and the columns of its returns, set when the
  /// wall is laid.
  private long across;

  private List<Position> returns = List.of();

  /// What holds the water of the laid wall, empty before it is laid and for a wall that holds none.
  private Optional<WallSeal> seal = Optional.empty();

  /// The columns of the wall's spillways, set when the wall is laid.
  private DamNotch notch = new DamNotch(List.of(), 0, Set.of());

  /// The wall as laid with no spillway cut. Set by [#lay].
  @SuppressWarnings("NullAway.Init")
  private TypeLayout whole;

  WallStructure(WallDesign design) {
    this.design = design;
  }

  /// Reads the wall that the solve is of, over the world as it was before it.
  ///
  /// @throws earthworks.authoring.Refusal when the design cannot be built from
  static WallStructure read(Problem problem, SnapshotWorld before) {
    return new WallStructure(WallDesign.read(problem, before));
  }

  @Override
  Set<Name> standingWithin() {
    return Spillway.naming(design.problem(), design.problem().element().name());
  }

  /// A spillway that is taken out leaves its walls where the dam closes over it. Over a shallow
  /// pool the dam has never set some of those cells, so no record of its own gives them to it.
  @Override
  Set<Name> leaving() {
    return Spillway.takenOut(design.problem(), design.problem().element().name());
  }

  @Override
  protected String word() {
    return "wall";
  }

  @Override
  protected SolvedInputs inputs() {
    return Wall.inputs(design.problem().element());
  }

  @Override
  protected StructureLine line() {
    return design.line();
  }

  @Override
  protected KeepOut keepOut() {
    return design.keepOut();
  }

  @Override
  protected Box declared() {
    return design.declared();
  }

  @Override
  protected TypeLayout lay() {
    whole = TypeLayout.lay(design.type(), design.request());
    if (!design.holds()) {
      return whole;
    }
    // Asked only of a wall that holds water, since a solve records what it asks about.
    notch = DamNotch.of(design, whole);
    return notch.cells().isEmpty()
        ? whole
        : TypeLayout.lay(design.type(), design.request(), notch.cells());
  }

  @Override
  void requireLaid(TypeLayout layout, Lowered lowered) {
    // A wall that runs on a slant is crossed along x or z in up to twice as many blocks as it is
    // wide.
    across = 2 * layout.wallWidth();
    returns = layout.wallReturns();
    List<Long> tops = layout.wallTops();
    long most = design.request().choices().maxStep();
    for (int i = 1; i < tops.size(); i++) {
      long step = tops.get(i) - tops.get(i - 1);
      if (Math.abs(step) <= most) {
        continue;
      }
      int station = design.line().first() + i;
      String reason =
          "The top of "
              + design.problem().element().name().text()
              + " would step "
              + Math.abs(step)
              + " blocks "
              + (step > 0 ? "up" : "down")
              + " from station "
              + (station - 1)
              + " to station "
              + station
              + ", and max_step is "
              + most
              + ". Write a larger max_step, set top = line or top_height, or move the line.";
      throw design.refuse(Wall.MAX_STEP, reason);
    }
    // A station's step says nothing of two stations side by side, as inside a sharp turn. A carried
    // line has its road's steps, which are not the wall's to place.
    if (design.followsLine() && !design.problem().element().has(StructureMembers.CARRIES.name())) {
      StructureLine line = design.line();
      Supports.Walked walk =
          Supports.walked(line, design.problem()::lower, design.request().roles());
      line.requireTopSteps(WallDesign.top(line, design.type().spec().requiredWall(), walk), most);
    }
  }

  @Override
  protected void require(TypeLayout layout, Lowered lowered) {
    if (design.holds()) {
      seal =
          Optional.of(
              WallSeal.of(
                  WallSite.of(design), layout, lowered, () -> dryStands(lowered), notch.columns()));
    }
  }

  /// Whether this wall, laid as it is, would stand under the rule for one that holds nothing.
  private boolean dryStands(Lowered lowered) {
    try {
      WallWater.requireNoDam(WallSite.of(design), returns, lowered, across);
      return true;
    } catch (Refusal _) {
      return false;
    }
  }

  @Override
  void requireWater(Lowered lowered, Set<Position> filled) {
    if (!design.holds()) {
      WallWater.requireNoDam(WallSite.of(design), returns, lowered, across);
    }
  }

  /// The columns of a spillway hold the waterway of the weir that takes it, which this solve does
  /// not lay. It goes on below the dam's level, down the face.
  @Override
  boolean carriesWater(Position at) {
    for (Spillway spillway : notch.spillways()) {
      if (spillway.takes(at)) {
        return true;
      }
    }
    return false;
  }

  @Override
  String spillAdvice(boolean part) {
    return "Move the wall" + (part ? ", or use a kit of full blocks." : ".");
  }

  @Override
  CheckKind check() {
    return design.holds() ? CheckKind.HOLDING_WALL : CheckKind.WALL;
  }

  @Override
  CheckMembers members(TypeLayout layout) {
    return seal.map(held -> held.checked(layout.members())).orElseGet(layout::members);
  }

  @Override
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {
    WallFormation.claim(design, layout, lowered, formation);
    if (!notch.cells().isEmpty()) {
      var uncut = design.problem().lower(forms(whole, whole.cells()));
      if (!(uncut instanceof Lowered closed)) {
        throw design.refuse(
            StructureMembers.PATH, "The dam cannot be planned without its opening.");
      }
      notch.claim(formation, closed, lowered);
    }
    seal.ifPresent(held ->
        held.runs()
            .forEach((column, bottom) ->
                formation.seal(
                    Math.toIntExact(column.x()),
                    Math.toIntExact(column.z()),
                    Math.toIntExact(bottom),
                    Math.toIntExact(held.upTo(column)))));
  }

  @Override
  SolvedDrawing drawing(TypeLayout layout, Lowered lowered, ByteBuffer formation) {
    return WallDrawing.of(design, layout, lowered, formation);
  }

  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    List<Long> tops = layout.wallTops();
    long lowest = tops.stream().mapToLong(Long::longValue).min().orElseThrow();
    long highest = tops.stream().mapToLong(Long::longValue).max().orElseThrow();
    var summary = new StringBuilder("Planned wall ");
    summary
        .append(design.problem().element().name().text())
        .append(": ")
        .append(tops.size())
        .append(tops.size() == 1 ? " station" : " stations")
        .append(", its top ")
        .append(lowest == highest ? "at Y " + lowest : "from Y " + lowest + " to Y " + highest)
        .append('.');
    seal.ifPresent(held -> summary.append(held.told()));
    summary.append(notch.told());
    for (String hollow : hollows(tops)) {
      summary.append(' ').append(hollow);
    }
    summary.append(buried(tops));
    if (!felled.isEmpty()) {
      summary
          .append(" It fells ")
          .append(felled.size())
          .append(felled.size() == 1 ? " tree." : " trees.");
    }
    return summary.toString();
  }

  @Override
  protected String checked(CheckReport report) {
    return " Checked: " + String.join(", ", report.ran()) + ".";
  }

  /// A sentence that says where the wall is under the ground, or nothing where it is nowhere: where
  /// the ground of every column under its top stands higher than its top, the coping included.
  private String buried(List<Long> tops) {
    StructureLine line = design.line();
    Supports.Walked walk = Supports.walked(line, design.problem()::lower, design.request().roles());
    TypeSpec.Wall wall = design.type().spec().requiredWall();
    int coping = wall.coping().isPresent() ? 1 : 0;
    var stretches = new ArrayList<String>();
    int from = -1;
    for (int station = line.first(); station <= line.last() + 1; station++) {
      boolean under =
          station <= line.last() && under(walk, station, tops.get(station - line.first()) + coping);
      if (under && from < 0) {
        from = station;
      } else if (!under && from >= 0) {
        stretches.add(from == station - 1 ? String.valueOf(from) : from + " to " + (station - 1));
        from = -1;
      }
    }
    if (stretches.isEmpty()) {
      return "";
    }
    String all = String.join(", ", stretches);
    // One number alone is one station.
    return " It is under the ground at "
        + (all.matches("\\d+") ? "station " : "stations ")
        + all
        + ".";
  }

  private boolean under(Supports.Walked walk, int station, long highest) {
    for (long across = 1 - design.type().spec().requiredWall().thick(); across <= 0; across++) {
      for (Position at : walk.stretch(across, station)) {
        if (design.terrain().surface(at.x(), at.z()) <= highest) {
          return false;
        }
      }
    }
    return true;
  }

  /// A sentence for each end of a wall that holds ground, behind which the ground stays below its
  /// top: past its return, or right behind it where it has none.
  private List<String> hollows(List<Long> tops) {
    var hollows = new ArrayList<String>();
    if (!design.faces()) {
      return hollows;
    }
    TypeSpec.Wall wall = design.type().spec().requiredWall();
    long reach = design.request().choices().returns().orElse(wall.returns());
    StructureLine line = design.line();
    Supports.Walked walk = Supports.walked(line, design.problem()::lower, design.request().roles());
    for (boolean start : new boolean[] {true, false}) {
      int station = start ? line.first() : line.last();
      long top = tops.get(start ? 0 : tops.size() - 1);
      Position behind = walk.stretch(-wall.thick(), station).getFirst();
      Position past = walk.stretch(-wall.thick() - reach, station).getFirst();
      if (design.terrain().fallsAway(behind.x(), behind.z(), top)
          && design.terrain().fallsAway(past.x(), past.z(), top)) {
        hollows.add(
            "The ground behind its "
                + (start ? "start" : "end")
                + " stays below its top"
                + (reach == 0 ? "" : " past the return")
                + ", so a hollow stays open there.");
      }
    }
    return hollows;
  }
}
