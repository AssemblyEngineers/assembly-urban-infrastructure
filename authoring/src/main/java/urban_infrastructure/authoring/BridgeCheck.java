package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.authoring.check.CheckClearance;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;

/// What a bridge asks of the independent check, and what it holds its cells to beyond it: only its
/// legs, footings and abutments displace water.
final class BridgeCheck {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private BridgeCheck() {}

  static CheckRequest request(
      BridgeDesign design,
      BridgeRecord record,
      TypeLayout layout,
      Lowered lowered,
      BridgeChanges changes) {
    StructureLine line = design.line();
    var removed = new HashSet<Position>(changes.removed());
    for (SolvedCell cell : layout.cells()) {
      if (cell.part() == null) {
        removed.add(cell.at());
      }
    }
    var roads = new ArrayList<CheckClearance>();
    for (Supports.Below road : design.crossed()) {
      roads.add(new CheckClearance(Set.copyOf(road.cells()), design.clearOverRoad()));
    }
    var world =
        new CheckWorld(
            design.world(),
            SupportWorld.naturalBlocks(design.ground()),
            SupportWorld.bearingBlocks(design.ground()),
            BridgeSolver.WORLD_BOTTOM,
            SupportWorld.firmBlocks(design.ground()));
    var own = new HashSet<Position>();
    Stream.concat(lowered.cells().keySet().stream(), removed.stream())
        .filter(at -> block(design, at).isPresent() && record.owns(at))
        .forEach(own::add);
    return new CheckRequest(
        CheckKind.BRIDGE,
        design.keepOut(),
        lowered.cells(),
        removed,
        design.declared(),
        world,
        roads,
        List.of(new CheckClearance(water(design, lowered), design.clearOverWater())),
        deckColumns(design),
        design.carried(),
        design.stretch(),
        own,
        changes.cleared(),
        changes.flooded());
  }

  /// The station columns that the deck has to cover: those of the stretch that are in no gap.
  private static Set<Position> deckColumns(BridgeDesign design) {
    StructureLine line = design.line();
    var columns = new HashSet<Position>();
    for (int station = line.first(); station <= line.last(); station++) {
      int at = station;
      if (design.request().choices().gaps().stream()
          .noneMatch(gap -> at >= gap.from() && at <= gap.to())) {
        columns.add(line.stations().get(station));
      }
    }
    return columns;
  }

  /// The surface of any water within the clear height under the deck and what hangs from it, as the
  /// cells of the plan and the carried deck have them. What the solver asked of [Supports] is not
  /// read here, so that this can find it wrong.
  private static Set<Position> water(BridgeDesign design, Lowered lowered) {
    var bottoms = new HashMap<Position, Long>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(part -> !holding(part)).isPresent()) {
            bottoms.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
          }
        });
    design
        .stretch()
        .forEach(at -> bottoms.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min));
    var surfaces = new HashSet<Position>();
    long bottom = design.declared().min().y();
    bottoms.forEach((column, lowest) -> {
      long down = Math.max(bottom, lowest - design.clearOverWater());
      for (long y = lowest - 1; y >= down; y--) {
        var at = new Position(column.x(), y, column.z());
        Optional<BlockState> block = block(design, at);
        if (block.isEmpty() || !SupportBlocks.AIR.contains(block.get().block())) {
          if (block.filter(SupportBlocks::holdsWater).isPresent()) {
            surfaces.add(at);
          }
          break;
        }
      }
    });
    return surfaces;
  }

  /// Whether a part holds the deck up rather than hanging from it: a support, its cap or an
  /// abutment.
  private static boolean holding(Part part) {
    for (int rank = PartClasses.ABUTMENT; rank <= PartClasses.SUPPORT; rank++) {
      // A cap's tag ends in `c`, and a key of an odd station has tags one letter longer.
      if (part.role().spatialClass() == SpatialClass.BODY
          && part.tag().replaceAll("c?x?$", "").equals(PartClasses.tag(rank))) {
        return true;
      }
    }
    return false;
  }

  /// The block at a cell, empty when the snapshot does not hold it.
  static Optional<BlockState> block(BridgeDesign design, Position at) {
    return block(design.world(), at);
  }

  /// The block at a cell of a world, empty when it does not hold the cell.
  static Optional<BlockState> block(SnapshotWorld world, Position at) {
    try {
      return Optional.of(
          world.blockState(
              Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z())));
    } catch (IllegalStateException uncaptured) {
      return Optional.empty();
    }
  }

  /// Refuses an abutment in a roadway that `crosses` names, or in the clear height over it. The
  /// check would refuse its cells without saying what they are of.
  ///
  /// @throws Refusal at the first such cell in order of x, then z, then y
  static void requireAbutmentsOffRoads(BridgeDesign design, Lowered lowered) {
    List<Position> abutments =
        lowered.cells().entrySet().stream()
            .filter(cell -> cell.getValue().part().filter(BridgeCheck::abutment).isPresent())
            .map(Map.Entry::getKey)
            .sorted(ORDER)
            .toList();
    StructureLine line = design.line();
    Name element = design.problem().element().name();
    for (Position at : abutments) {
      for (int i = 0; i < design.crossed().size(); i++) {
        Supports.Below road = design.crossed().get(i);
        for (Position deck : road.cells()) {
          if (deck.x() != at.x()
              || deck.z() != at.z()
              || at.y() < deck.y()
              || at.y() > deck.y() + design.clearOverRoad()) {
            continue;
          }
          int station =
              apart(at, line.stations().get(line.first()))
                      <= apart(at, line.stations().get(line.last()))
                  ? line.first()
                  : line.last();
          String reason =
              "The bridge "
                  + element.text()
                  + " has its abutment at station "
                  + station
                  + " in the way of "
                  + road.name().text()
                  + ", which crosses names: it stands in the roadway or in the clear height over"
                  + " it. Move that end of the bridge off the road.";
          throw new Refusal(reason, new Box(at, at))
              .at(new StopSubject(element, Bridge.CROSSES.name(), i));
        }
      }
    }
  }

  private static long apart(Position at, Position station) {
    return Math.abs(at.x() - station.x()) + Math.abs(at.z() - station.z());
  }

  private static boolean abutment(Part part) {
    return body(part, PartClasses.ABUTMENT);
  }

  /// Refuses a set cell that holds water that its part may not displace, or that the game would
  /// fill with water from beside it where its part may not stand in water. The check refuses the
  /// other blocks that a bridge may not replace.
  ///
  /// @param strays the cells that the game would fill where no leg, footing or abutment stands
  /// @throws Refusal at the first such cell in order of x, then z, then y
  static void requireReplaceable(BridgeDesign design, Lowered lowered, Set<Position> strays) {
    List<Position> set =
        lowered.cells().entrySet().stream()
            .filter(cell -> cell.getValue().part().isPresent())
            .map(Map.Entry::getKey)
            .sorted(ORDER)
            .toList();
    String name = design.problem().element().name().text();
    for (Position at : set) {
      Optional<BlockState> there = block(design, at);
      if (there.isEmpty()) {
        continue;
      }
      LoweredCell cell = lowered.cells().get(at);
      if (SupportBlocks.holdsWater(there.get())
          && !(design.inWater() && column(cell.part().orElseThrow()))) {
        String reason =
            "The bridge "
                + name
                + " would displace water at "
                + told(at)
                + ". Only its legs, footings and abutments may, with in_water = yes. Raise or move"
                + " the line otherwise.";
        var allow = new StopSubject(design.problem().element().name(), Bridge.IN_WATER.name());
        throw new Refusal(reason, new Box(at, at))
            .at(design.inWater() ? design.line().source() : allow);
      }
      if (strays.contains(at)) {
        String reason =
            "The bridge "
                + name
                + " would take water at "
                + told(at)
                + " from the water beside it. Only its legs, footings and abutments may stand in"
                + " water. Raise or move the line.";
        throw new Refusal(reason, new Box(at, at)).at(design.line().source());
      }
    }
  }

  /// Refuses a plan that would make a water source with a way out.
  ///
  /// @throws earthworks.authoring.Refusal always, at the source
  static void refuseSpill(BridgeDesign design, BridgeWater.Spill spill) {
    String reason =
        "The bridge "
            + design.problem().element().name().text()
            + " would make a water source at "
            + told(spill.at())
            + (spill.part() ? "" : ", where it clears a block,")
            + " that could pour out into "
            + told(spill.into())
            + ". Move the bridge or the support"
            + (spill.part() ? ", or use a kit whose supports are full blocks." : ".");
    throw new Refusal(reason, new Box(spill.at(), spill.at())).at(design.line().source());
  }

  /// A cell as a reason names it.
  static String told(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }

  /// Whether a part is of the column or footing of a support, or of an abutment.
  static boolean column(Part part) {
    return supportColumn(part) || abutment(part);
  }

  /// Whether a part is of the column or footing of a support.
  static boolean supportColumn(Part part) {
    for (int rank = PartClasses.ABUTMENT + 1; rank <= PartClasses.SUPPORT; rank++) {
      if (body(part, rank)) {
        return true;
      }
    }
    return false;
  }

  private static boolean body(Part part, int rank) {
    // A key of an odd station has tags one letter longer.
    return part.role().spatialClass() == SpatialClass.BODY
        && part.tag().replaceAll("x$", "").equals(PartClasses.tag(rank));
  }
}
