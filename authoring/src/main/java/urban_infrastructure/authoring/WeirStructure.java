package urban_infrastructure.authoring;

import earthworks.authoring.Line;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.VanillaTraits;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.LockForms;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Weir;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckMembers;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.CheckWeir;

/// What a weir gives the shared solve of [StructureSolver]. [WeirPlan] or [WeirDamPlan] lays every
/// block of it as a cell, so the weir has no type layout and no slots.
final class WeirStructure extends StructureDesign {
  private static final Name SILL = new Name("sill");
  private static final Name FITS = new Name("fits");

  private final WeirDesign design;

  /// The laid weir, null before it is laid.
  private @Nullable WeirLaid laid;

  /// What it keeps empty, null before it is asked.
  private @Nullable List<Position> emptied;

  /// Sources that the fitting earthwork will clear under the old outlet.
  private List<Position> formerSources = List.of();

  WeirStructure(WeirDesign design) {
    this.design = design;
  }

  /// Reads the weir that the solve is of, over the world as it was before it.
  ///
  /// @throws earthworks.authoring.Refusal when the design cannot be built from
  static WeirStructure read(Problem problem, SnapshotWorld before) {
    return new WeirStructure(WeirDesign.read(problem, before));
  }

  private WeirLaid laid() {
    if (laid == null) {
      laid = design.dam().isPresent() ? WeirDamPlan.lay(design) : WeirPlan.lay(design);
    }
    return laid;
  }

  @Override
  protected String word() {
    return "weir";
  }

  @Override
  protected SolvedInputs inputs() {
    return Weir.inputs(design.problem().element());
  }

  @Override
  protected StructureLine line() {
    List<Position> corners = laid().corners;
    List<Position> stations = stations();
    return new StructureLine(
        corners,
        List.of(0L, 0L),
        new Line(corners, List.of(0L, 0L)),
        stations,
        0,
        stations.size() - 1,
        new StopSubject(design.problem().element().name(), StructureMembers.PATH.name()));
  }

  private List<Position> stations() {
    List<Position> corners = laid().corners;
    long y = corners.getFirst().y();
    var stations = new ArrayList<Position>();
    new Line(corners, List.of(0L, 0L))
        .stations()
        .forEach(cell -> stations.add(new Position(cell.at().x(), y, cell.at().z())));
    return stations;
  }

  @Override
  protected KeepOut keepOut() {
    return design.keepOut();
  }

  @Override
  protected Box declared() {
    return StructureBlocks.around(laid().extent());
  }

  @Override
  protected TypeLayout lay() {
    return TypeLayout.of(saved(), laid().solved(), members(null));
  }

  /// The line of the solved file, which runs along the sill. The lowerer lays the cells and not the
  /// line.
  private SolvedLine saved() {
    var path = new ArrayList<Anchor>();
    laid().corners.forEach(at -> path.add(new Anchor.At(at)));
    var keys =
        List.of(
            new Key(
                new Place.Station(0),
                List.of(new Section(0, 0, 0, design.parts().sill(), Optional.of(SILL)))),
            new Key(new Place.Station(1), List.of()));
    var sweep =
        new Form.Sweep(
            path, List.of(0L, 0L), Path.Laying.WALKED, List.of(), List.of(), keys, List.of());
    int stations = stations().size();
    return new SolvedLine(stations, 0, stations - 1, sweep, List.of(), List.of());
  }

  @Override
  SolvedDrawing drawing(TypeLayout layout, Lowered lowered, ByteBuffer formation) {
    WeirEnds ends = design.ends();
    return WaterDrawing.weir(laid(), line(), ends.upper().level(), ends.lower().level(), formation);
  }

  /// Grass, flowers and snow over the channel and where the walls go. The record gives them back
  /// once the weir leaves their cells.
  @Override
  List<String> replaces() {
    return VanillaTraits.foliage().stream().sorted().toList();
  }

  /// Water falls through the structure once it is built.
  @Override
  boolean runsWater() {
    return true;
  }

  @Override
  boolean hasWaterway() {
    return true;
  }

  /// The dam's body. A first solve of the two, before the dam stands, still finds the lake's
  /// sources there, and would leave sources on the crest that the dam takes the feed from.
  @Override
  boolean filledByAnother(Position at) {
    return laid().dam.test(at);
  }

  /// Raising the lower channel can put a source where water used to run above it.
  @Override
  boolean takenByChannel(Position at) {
    WeirEnds.Water lower = design.ends().lower();
    return lower.body().isPresent() && lower.holds(design.world(), at);
  }

  /// The crest, the fall, the floor and the last row over the lower channel.
  @Override
  boolean waterway(Position at) {
    return laid().path.contains(at) || laid().outlet.contains(at);
  }

  @Override
  List<Form> forms(TypeLayout layout, List<SolvedCell> cells) {
    return LockForms.forms(layout.line(), cells);
  }

  @Override
  List<Position> headroom() {
    return emptied();
  }

  /// What the weir keeps empty, but for the blocks of its dam that stand in the opening until the
  /// dam is applied without them.
  @Override
  List<Position> emptied() {
    if (emptied == null) {
      var cells = new ArrayList<>(laid().emptied);
      Set<Position> dams = standing(cells, design.world());
      cells.removeIf(dams::contains);
      formerSources = oldSources();
      cells.removeAll(formerSources);
      cells.addAll(upperHalves(cells));
      emptied = cells;
    }
    return emptied;
  }

  /// At the outlet a lowered channel leaves its old sources where water is to run. The earthwork
  /// that wrote them clears them itself. A source without its receipt still stops the weir.
  private List<Position> oldSources() {
    Problem problem = design.problem();
    List<Position> sources =
        laid().outlet.stream()
            .filter(at ->
                StructureBlocks.block(problem.world(), at)
                    .filter(state -> state.block().equals("minecraft:water"))
                    .filter(StructureWater::source)
                    .isPresent())
            .toList();
    if (sources.isEmpty()) {
      return List.of();
    }
    var builders = problem.builders(sources);
    var earthworks = problem.namedBy(FITS);
    return sources.stream()
        .filter(at -> builders.containsKey(at) && earthworks.contains(builders.get(at).element()))
        .toList();
  }

  /// The cells just over some cells that hold the upper half of a plant whose lower half is in one
  /// of them, since a plan takes both halves of a plant or neither.
  private List<Position> upperHalves(List<Position> cells) {
    Set<Position> taken = new HashSet<>(cells);
    return cells.stream()
        .map(at -> new Position(at.x(), at.y() + 1, at.z()))
        .filter(over -> !taken.contains(over) && upperHalf(over))
        .toList();
  }

  private boolean upperHalf(Position at) {
    Position under = new Position(at.x(), at.y() - 1, at.z());
    Optional<String> plant = name(at).filter(TwoBlockPlants.DRY::contains);
    return plant.isPresent() && name(under).equals(plant);
  }

  private Optional<String> name(Position at) {
    return StructureBlocks.block(design.world(), at).map(BlockState::block);
  }

  /// The whole waterway, air or not. The record then knows each of its cells from the first solve
  /// on, so a block that somebody puts there stops the next one. Natural ground in a cell that
  /// nothing knows would be cleared away.
  @Override
  List<Position> heldEmpty() {
    return emptied();
  }

  /// The dam's footing in the cells that the weir takes in the columns of a planned pool. Without
  /// this weir the dam has its footing higher there than with it, and its next solve takes it down
  /// in the plan that builds the weir. So the weir reads those cells as they were before the dam: a
  /// cell that it claimed as air would not agree with the dam on what stood there.
  @Override
  Map<Position, BlockState> givesWayTo() {
    if (design.dam().isEmpty()) {
      return Map.of();
    }
    Set<Position> footing = standing(openCells(), design.problem().world());
    if (footing.isEmpty()) {
      return Map.of();
    }
    Map<Position, BlockState> first =
        design.problem().firstBlocks(footing.stream().sorted(FixtureChanges.ORDER).toList());
    // Where water ran into the weir's opening before the dam laid its footing there again, the
    // Engine knows that water as the first block. The dam still knows the ground.
    Map<Position, BlockState> dams =
        first.values().stream().anyMatch(StructureRecord::flows)
            ? StructureRecord.claimsOf(design.problem(), design.dam().get().name())
            : Map.of();
    NaturalGround natural = NaturalGround.read(design.problem());
    var before = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
    first.forEach((at, was) -> {
      BlockState ground =
          StructureRecord.flows(was) ? dams.getOrDefault(at, StructureRecord.AIR) : was;
      // Only where the dam took the place of rock or soil is its footing. What stands higher is
      // the dam's wall, which stays in the weir's opening until the dam's own solve takes it out.
      NaturalGround.Kind kind = natural.kindOf(ground);
      if (kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL) {
        before.put(at, ground);
      }
    });
    return before;
  }

  /// The cells of the side walls and of what the weir keeps empty, over a planned pool, but for
  /// those that hold what the weir built.
  private List<Position> openCells() {
    var cells = new ArrayList<Position>(laid().emptied);
    laid()
        .solid
        .forEach((column, run) -> {
          for (long y = run.bottom(); y <= run.top(); y++) {
            cells.add(new Position(column.x(), y, column.z()));
          }
        });
    StructureRecord record = StructureRecord.open(design.problem());
    cells.removeIf(at ->
        !design.terrain().toBeDug(at.x(), at.z())
            || record.claimedAt(at) != null && record.accountsFor(at));
    return cells;
  }

  /// The cells among some that hold a block of the dam. Who built is asked only where something
  /// stands that no ground is made of.
  private Set<Position> standing(List<Position> cells, SnapshotWorld world) {
    if (design.dam().isEmpty()) {
      return Set.of();
    }
    Predicate<String> natural = SupportWorld.naturalBlocks(NaturalGround.read(design.problem()));
    List<Position> built =
        cells.stream()
            .filter(at ->
                StructureBlocks.block(world, at)
                    .filter(there -> !SupportBlocks.AIR.contains(there.block()))
                    .filter(there -> !SupportBlocks.WATER.contains(there.block()))
                    .filter(there -> !natural.test(there.block()))
                    .isPresent())
            .toList();
    if (built.isEmpty()) {
      return Set.of();
    }
    Name dam = design.dam().get().name();
    return design.problem().builders(built).entrySet().stream()
        .filter(entry -> entry.getValue().element().equals(dam))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  @Override
  CheckKind check() {
    return CheckKind.WEIR;
  }

  @Override
  CheckMembers members(@Nullable TypeLayout layout) {
    WeirLaid weir = laid();
    var walls = new LinkedHashMap<Position, CheckWeir.Run>();
    weir.solid.forEach(
        (column, run) -> walls.put(column, new CheckWeir.Run(run.bottom(), run.top())));
    return CheckMembers.of(
        new CheckWeir(
            weir.path,
            weir.crest,
            weir.forward,
            walls,
            weir.upstream,
            weir.around,
            weir.downstream,
            weir.depth,
            weir.dam,
            at -> design.ends().upper().holds(design.world(), at),
            at -> design.ends().lower().holds(design.world(), at),
            state -> WallSealBlocks.full(state) && !WallSealBlocks.falls(state),
            WeirPlan.tight(design)));
  }

  /// The old outlet can still hold running water one block above the former source.
  @Override
  boolean dugChannelSource(Position at) {
    return formerSources.contains(at);
  }

  @Override
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {
    WeirFormation.claim(design, laid(), formation, emptied());
    // The receipt says who wrote the source, but not which water body the earthwork fits now.
    // A spill makes it refuse a body that still covers the outlet and guard the old source it
    // clears.
    for (Position at : formerSources) {
      int x = Math.toIntExact(at.x());
      int y = Math.toIntExact(at.y());
      int z = Math.toIntExact(at.z());
      formation.holdAir(x, z, y);
      formation.spill(x, z, y, y);
    }
  }

  @Override
  String spillAdvice(boolean part) {
    return "Move the weir.";
  }

  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    WeirLaid weir = laid();
    WeirEnds ends = design.ends();
    var summary = new StringBuilder("Planned weir ");
    summary
        .append(design.name())
        .append(": water goes from Y ")
        .append(ends.upper().level())
        .append(of(ends.upper()))
        .append(" over a crest ")
        .append(weir.width)
        .append(" wide and ")
        .append(weir.crestLength)
        .append(" long and down to Y ")
        .append(ends.lower().level())
        .append(of(ends.lower()))
        .append(". Its sill is at Y ")
        .append(ends.upper().level() - 1)
        .append(" and its walls reach Y ")
        .append(weir.top)
        .append('.');
    if (design.dam().isEmpty() && weir.landing > 0) {
      summary
          .append(" A floor ")
          .append(weir.landing)
          .append(" long leads to the lower water")
          .append(weir.steps > 0 ? ", in " + weir.steps + " steps" : "")
          .append('.');
    }
    design
        .dam()
        .ifPresent(dam -> {
          summary
              .append(" It is the spillway of ")
              .append(dam.name().text())
              .append(", whose solve leaves its opening.");
          if (weir.dry != null) {
            summary
                .append(" No water reaches the opening now, at ")
                .append(StructureBlocks.told(weir.dry))
                .append(", and the spillway stays dry until it does.");
          }
          if (!new HashSet<>(emptied()).containsAll(weir.emptied)) {
            summary
                .append(" Blocks of ")
                .append(dam.name().text())
                .append(" still stand in the opening: solve and apply it too.");
          }
        });
    if (!felled.isEmpty()) {
      summary
          .append(" It fells ")
          .append(felled.size())
          .append(felled.size() == 1 ? " tree." : " trees.");
    }
    return summary.toString();
  }

  private static String of(WeirEnds.Water water) {
    return water.body().map(body -> " (water_body " + body.name().text() + ")").orElse("");
  }

  @Override
  protected String checked(CheckReport report) {
    boolean dry = laid().dry != null;
    var rows = report.ran().stream().filter(row -> !dry || !row.equals("water_as_stated")).toList();
    return " Checked: " + String.join(", ", rows) + ".";
  }
}
