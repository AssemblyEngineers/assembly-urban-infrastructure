package urban_infrastructure.authoring;

import earthworks.authoring.Line;
import earthworks.authoring.VanillaTraits;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.Lock;
import urban_infrastructure.LockForms;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckMembers;
import urban_infrastructure.authoring.check.CheckReport;

/// What a lock gives the shared solve of [StructureSolver]. [LockPlan] lays every block of it as a
/// cell, so the lock has no type layout; the line it saves holds only the places of its gate slots.
final class LockStructure extends StructureDesign {
  private static final Name SILL = new Name("sill");

  /// The member of a part's element that names what it is bound to.
  private static final Name ON = new Name("on");

  private final LockDesign design;

  /// The laid lock, null before it is laid.
  private @Nullable LockPlan plan;

  /// The cells that the lock keeps empty, null before they are asked for.
  private @Nullable List<Position> emptied;

  LockStructure(LockDesign design) {
    this.design = design;
  }

  /// Reads the lock that the solve is of, over the world as it was before it.
  ///
  /// @throws earthworks.authoring.Refusal when the design cannot be built from
  static LockStructure read(Problem problem, SnapshotWorld before) {
    return new LockStructure(LockDesign.read(problem, before));
  }

  @Override
  protected String word() {
    return "lock";
  }

  /// A lock has its own rule for the parts bound to it, and their blocks in its floor stop it.
  @Override
  boolean takesFromFollowers() {
    return false;
  }

  @Override
  protected SolvedInputs inputs() {
    return Lock.inputs(design.problem().element());
  }

  @Override
  protected StructureLine line() {
    LockPlan laid = laid();
    List<Position> corners = laid.corners();
    List<Position> stations = laid.stations();
    return new StructureLine(
        corners,
        List.of(0L, 0L),
        new Line(corners, List.of(0L, 0L)),
        stations,
        0,
        stations.size() - 1,
        new StopSubject(design.problem().element().name(), StructureMembers.PATH.name()));
  }

  private LockPlan laid() {
    if (plan == null) {
      plan = LockPlan.lay(design);
    }
    return plan;
  }

  @Override
  protected KeepOut keepOut() {
    return design.keepOut();
  }

  @Override
  protected Box declared() {
    return laid().declared();
  }

  @Override
  protected TypeLayout lay() {
    LockPlan laid = laid();
    return TypeLayout.of(saved(laid), laid.solved(), members(null));
  }

  /// The line of the solved file. It runs over the upper sill, so that the one block its key draws
  /// is a sill, and the lowerer does not lay it: it holds where the parts of a gate go.
  private SolvedLine saved(LockPlan laid) {
    var path = new ArrayList<Anchor>();
    laid.corners().forEach(at -> path.add(new Anchor.At(at)));
    Part sill = design.parts().sill();
    var keys =
        List.of(
            new Key(new Place.Station(0), List.of(new Section(0, 0, 0, sill, Optional.of(SILL)))),
            new Key(new Place.Station(1), List.of()));
    var slots =
        List.of(
            new Slot(Lock.UPPER_GATE, 0, 0, 1, Optional.of(SILL)),
            new Slot(Lock.LOWER_GATE, 0, 0, 1, Optional.of(SILL)));
    var sweep =
        new Form.Sweep(
            path, List.of(0L, 0L), Path.Laying.WALKED, List.of(), slots, keys, List.of());
    List<List<SolvedSlotPoint>> points = List.of(laid.places(true), laid.places(false));
    int stations = laid.stations().size();
    return new SolvedLine(stations, 0, stations - 1, sweep, points, List.of());
  }

  @Override
  SolvedDrawing drawing(TypeLayout layout, Lowered lowered, ByteBuffer formation) {
    LockPlan laid = laid();
    StructureLine line = line();
    return WaterDrawing.of(
        line,
        at -> OptionalLong.of(laid.invert(line.stations().get(at))),
        at -> OptionalLong.of(laid.level(line.stations().get(at))),
        formation);
  }

  /// The plants that grow over the site, which the plan gives back when the lock goes.
  @Override
  List<String> replaces() {
    return VanillaTraits.foliage().stream().sorted().toList();
  }

  /// Water runs through open gates, and past parts that do not close them.
  @Override
  boolean runsWater() {
    return true;
  }

  @Override
  boolean hasWaterway() {
    return design.open();
  }

  /// The chamber and the gate openings of an open lock, up to the upper water, which runs down
  /// through them and never rises above its source. A solid lock holds its water.
  @Override
  boolean runsThrough(Position at) {
    return design.open()
        && at.y() <= design.ends().upper().level()
        && laid().emptied().contains(at);
  }

  @Override
  List<Form> forms(TypeLayout layout, List<SolvedCell> cells) {
    return LockForms.forms(layout.line(), cells);
  }

  @Override
  List<Position> headroom() {
    return emptied();
  }

  /// The cells of the lock's cut, the cell of a plant on ground that the lock takes at or over the
  /// walls' top, and the upper halves of the plants of two blocks that reach out of these.
  @Override
  List<Position> emptied() {
    if (emptied == null) {
      var cells = new TreeSet<Position>(LockPlan.ORDER);
      cells.addAll(laid().emptied());
      cells.addAll(plantsOnTakenGround());
      cells.addAll(TwoBlockPlants.upperHalves(design.world(), cells));
      emptied = List.copyOf(cells);
    }
    return emptied;
  }

  /// The plants on the highest ground of a column where the lock takes that ground.
  private List<Position> plantsOnTakenGround() {
    var plants = new ArrayList<Position>();
    laid()
        .columns()
        .forEach((column, held) -> {
          Position ground = new Position(column.x(), held.surface(), column.z());
          Position over = new Position(column.x(), held.surface() + 1, column.z());
          boolean taken = laid().cells().containsKey(ground) || laid().emptied().contains(ground);
          if (held.surface() >= design.top()
              && taken
              && StructureBlocks.block(design.world(), over)
                  .filter(state -> VanillaTraits.foliage().contains(state.block()))
                  .isPresent()) {
            plants.add(over);
          }
        });
    return plants;
  }

  /// The whole waterway, air or not. The record then knows each of its cells from the first solve
  /// on, so a block that somebody puts there stops the next one, and an earthwork that fits the
  /// lock takes a part's block there for the lock's own.
  @Override
  List<Position> heldEmpty() {
    return emptied();
  }

  @Override
  CheckKind check() {
    return CheckKind.LOCK;
  }

  @Override
  CheckMembers members(@Nullable TypeLayout layout) {
    return CheckMembers.of(LockChecked.of(design, laid()));
  }

  @Override
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {
    LockFormation.claim(design, laid(), formation);
  }

  @Override
  String spillAdvice(boolean part) {
    return "Move the lock.";
  }

  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    LockEnds ends = design.ends();
    LockShape shape = design.shape();
    var summary = new StringBuilder("Planned lock ");
    summary
        .append(design.problem().element().name().text())
        .append(": it steps water from Y ")
        .append(ends.upper().level())
        .append(of(ends.upper()))
        .append(" down to Y ")
        .append(ends.lower().level())
        .append(of(ends.lower()))
        .append(". Its chamber is ")
        .append(shape.width())
        .append(" wide and ")
        .append(shape.chamberLength())
        .append(" long, its floor at Y ")
        .append(design.floor())
        .append(", and holds the ")
        .append(design.upperChamber() ? "upper" : "lower")
        .append(" level. Its walls reach Y ")
        .append(design.top())
        .append('.');
    if (design.open()) {
      summary.append(openGates());
    }
    if (!felled.isEmpty()) {
      summary
          .append(" It fells ")
          .append(felled.size())
          .append(felled.size() == 1 ? " tree." : " trees.");
    }
    return summary.toString();
  }

  private static String of(LockEnds.Water water) {
    return water.body().map(body -> " (water_body " + body.name().text() + ")").orElse("");
  }

  /// The warning of a lock without gates of its own. A part that is bound to a slot closes it or
  /// not as it likes, and the Engine does not let the lock read which slot a part names, so only a
  /// lock with nothing bound at all is said to be open. From another file a part does not take the
  /// lock's cells, and no solve reads where a part stands, so where it has to be is told as a
  /// condition.
  private String openGates() {
    var bound = design.problem().namedBy(ON).stream().map(Name::text).sorted().toList();
    if (bound.isEmpty()) {
      return " Warning: gates = none and nothing is bound, so both gates are open and the upper"
          + " water will run toward the lower. Empty slots: upper_gate, lower_gate.";
    }
    return " Its own gates are left out. Bound to it: "
        + String.join(", ", bound)
        + ". A gate slot that no part fills is open. A part that fills one has to be in the lock's"
        + " file, below the lock.";
  }

  @Override
  protected String checked(CheckReport report) {
    var ran = new ArrayList<>(report.ran());
    if (!design.open()) {
      return " Checked: " + String.join(", ", ran) + ".";
    }
    Set<String> gates = Set.of("upper_gate_seals", "lower_gate_seals");
    ran.removeIf(gates::contains);
    return " Checked: "
        + String.join(", ", ran)
        + ". Skipped, the gates being open: upper_gate_seals, lower_gate_seals.";
  }
}
