package urban_infrastructure.authoring;

import earthworks.authoring.Line;
import earthworks.authoring.NaturalGround;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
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
  private LockPlan plan;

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

  /// Water runs through open gates, and past parts that do not close them.
  @Override
  boolean runsWater() {
    return true;
  }

  @Override
  List<Form> forms(TypeLayout layout, List<SolvedCell> cells) {
    return LockForms.forms(layout.line(), cells);
  }

  @Override
  List<Position> headroom() {
    return emptied();
  }

  /// What the lock keeps empty, but for a part's block in a gate, which stays where it is.
  @Override
  List<Position> emptied() {
    var emptied = new ArrayList<>(laid().emptied());
    var parted = parted(emptied);
    emptied.removeIf(parted::contains);
    return emptied;
  }

  /// The cells from a place of a gate slot up that hold a block no ground is made of, where an
  /// element is bound to the lock. What the lock built itself reads here as what was there before
  /// it, so such a block is a part's. What is bound is asked only where there is one.
  private Set<Position> parted(List<Position> cells) {
    var places = new ArrayList<SolvedSlotPoint>(laid().places(true));
    places.addAll(laid().places(false));
    var natural = SupportWorld.naturalBlocks(NaturalGround.read(design.problem()));
    var built =
        cells.stream()
            .filter(at -> places.stream().anyMatch(place -> over(at, place.at())))
            .filter(at ->
                StructureBlocks.block(design.world(), at)
                    .filter(there -> !SupportBlocks.AIR.contains(there.block()))
                    .filter(there -> !SupportBlocks.WATER.contains(there.block()))
                    .filter(there -> !natural.test(there.block()))
                    .isPresent())
            .collect(Collectors.toSet());
    return built.isEmpty() || design.problem().namedBy(ON).isEmpty() ? Set.of() : built;
  }

  private static boolean over(Position at, Position place) {
    return at.x() == place.x() && at.z() == place.z() && at.y() >= place.y();
  }

  @Override
  CheckKind check() {
    return CheckKind.LOCK;
  }

  @Override
  CheckMembers members(TypeLayout layout) {
    return CheckMembers.of(LockChecked.of(design, laid()));
  }

  @Override
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {
    LockFormation.claim(design, laid(), formation, new HashSet<>(emptied()));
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
  /// lock with nothing bound at all is said to be open.
  private String openGates() {
    var bound = design.problem().namedBy(ON).stream().map(Name::text).sorted().toList();
    if (bound.isEmpty()) {
      return " Warning: gates = none and nothing is bound, so both gates are open and the upper"
          + " water will run toward the lower. Empty slots: upper_gate, lower_gate.";
    }
    return " Its own gates are left out. Bound to it: "
        + String.join(", ", bound)
        + ". A gate slot that no part fills is open.";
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
