package urban_infrastructure.authoring;

import earthworks.authoring.VanillaTraits;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.Culvert;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckMembers;
import urban_infrastructure.authoring.check.CheckReport;

/// What a culvert gives the shared solve of [StructureSolver]. [CulvertPlan] lays every block of it
/// as a cell, so the culvert has no type layout.
final class CulvertStructure extends StructureDesign {
  private static final Name INVERT = new Name("invert");

  private final CulvertDesign design;

  /// The laid culvert, null before it is laid.
  private @Nullable CulvertPlan plan;

  /// The cells that the culvert keeps empty, null before they are asked for.
  private @Nullable List<Position> emptied;

  CulvertStructure(CulvertDesign design) {
    this.design = design;
  }

  /// Reads the culvert that the solve is of, over the world as it was before it.
  ///
  /// @throws earthworks.authoring.Refusal when the design cannot be built from
  static CulvertStructure read(Problem problem, SnapshotWorld before) {
    return new CulvertStructure(CulvertDesign.read(problem, before));
  }

  @Override
  protected String word() {
    return "culvert";
  }

  /// A part bound to a culvert that stands in its barrel stops it.
  @Override
  boolean takesFromFollowers() {
    return false;
  }

  @Override
  protected SolvedInputs inputs() {
    return Culvert.inputs(design.problem().element());
  }

  @Override
  protected StructureLine line() {
    return design.line();
  }

  private CulvertPlan laid() {
    if (plan == null) {
      plan = CulvertPlan.lay(design);
    }
    return plan;
  }

  @Override
  protected KeepOut keepOut() {
    return design.keepOut();
  }

  @Override
  protected Box declared() {
    return laid().declared(design);
  }

  @Override
  protected TypeLayout lay() {
    CulvertPlan laid = laid();
    return TypeLayout.of(saved(), laid.solved(), members(null));
  }

  /// The line of the solved file, the culvert's path. The lowerer lays the cells and not the sweep.
  private SolvedLine saved() {
    StructureLine line = design.line();
    var path = new ArrayList<Anchor>();
    line.corners().forEach(at -> path.add(new Anchor.At(at)));
    var keys =
        List.of(
            new Key(
                new Place.Station(0),
                List.of(new Section(0, 0, 0, design.invert(), Optional.of(INVERT)))),
            new Key(new Place.Station(1), List.of()));
    var sweep =
        new Form.Sweep(
            path, line.radii(), Path.Laying.WALKED, List.of(), List.of(), keys, List.of());
    int stations = line.stations().size();
    return new SolvedLine(stations, 0, stations - 1, sweep, List.of(), List.of());
  }

  @Override
  SolvedDrawing drawing(TypeLayout layout, Lowered lowered, ByteBuffer formation) {
    CulvertWater water = laid().water();
    return WaterDrawing.of(
        design.line(),
        at -> OptionalLong.of(water.floors().get(at)),
        at -> OptionalLong.of(water.levels().get(at)),
        formation);
  }

  /// The plants that grow over the site, which the plan gives back when the culvert goes.
  @Override
  List<String> replaces() {
    return VanillaTraits.foliage().stream().sorted().toList();
  }

  @Override
  boolean runsWater() {
    return true;
  }

  @Override
  List<Form> forms(TypeLayout layout, List<SolvedCell> cells) {
    return Culvert.forms(cells);
  }

  @Override
  List<Position> headroom() {
    return emptied();
  }

  /// The clear space that holds no water, and the upper halves of the plants of two blocks that
  /// reach out of it.
  @Override
  List<Position> emptied() {
    if (emptied == null) {
      var cells = new TreeSet<Position>(LockPlan.ORDER);
      cells.addAll(laid().emptied());
      cells.addAll(TwoBlockPlants.upperHalves(design.world(), cells));
      emptied = List.copyOf(cells);
    }
    return emptied;
  }

  @Override
  List<Position> heldEmpty() {
    return emptied();
  }

  @Override
  List<Position> keptWater() {
    return laid().kept();
  }

  @Override
  boolean floodsPlants() {
    return true;
  }

  @Override
  CheckKind check() {
    return CheckKind.CULVERT;
  }

  @Override
  CheckMembers members(@Nullable TypeLayout layout) {
    return CheckMembers.of(CulvertChecked.of(design, laid()));
  }

  @Override
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {
    CulvertFormation.claim(design, laid(), formation);
  }

  /// A source that the barrel's water forms runs on through the barrel.
  @Override
  boolean waterway(Position into) {
    return laid().wet().contains(into);
  }

  @Override
  String spillAdvice(boolean part) {
    return "Move the culvert.";
  }

  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    CulvertWater water = laid().water();
    long first = water.floors().getFirst();
    long last = water.floors().getLast();
    var summary = new StringBuilder("Planned culvert ");
    summary
        .append(design.name())
        .append(": a barrel ")
        .append(laid().width())
        .append(" wide and ")
        .append(laid().height())
        .append(" high with its floor at Y ")
        .append(first);
    if (first != last) {
      summary.append(" falling to Y ").append(last);
    }
    summary.append(", carrying water at Y ").append(water.levels().getFirst());
    design
        .channel()
        .ifPresent(body -> summary.append(" of water_body ").append(body.water().name().text()));
    summary.append('.');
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
}
