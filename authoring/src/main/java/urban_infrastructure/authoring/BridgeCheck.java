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
import java.util.function.Predicate;
import java.util.stream.Collectors;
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
import org.assemblyengine.extension.api.space.Path;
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
      StructureRecord record,
      TypeLayout layout,
      Lowered lowered,
      StructureChanges changes) {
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
            StructureSolver.WORLD_BOTTOM,
            SupportWorld.firmBlocks(design.ground()));
    var own = new HashSet<Position>();
    Stream.concat(lowered.cells().keySet().stream(), removed.stream())
        .filter(at -> block(design, at).isPresent() && record.owns(at))
        .forEach(own::add);
    DeckColumns deck = deckColumns(design, layout.surfaceReach(), lowered);
    return new CheckRequest(
        CheckKind.BRIDGE,
        design.keepOut(),
        lowered.cells(),
        removed,
        design.declared(),
        world,
        roads,
        List.of(new CheckClearance(water(design, lowered), design.clearOverWater())),
        deck.covered(),
        design.carried(),
        design.stretch(),
        own,
        changes.cleared(),
        changes.flooded(),
        Set.of(),
        deck.open());
  }

  /// The columns that the deck has to cover, and those that no deck may be in.
  private record DeckColumns(Set<Position> covered, Set<Position> open) {}

  /// A deck without a gap has to cover the column of every station of the stretch. With gaps, every
  /// column of the line's band belongs to a station, as [Abreast] says, and is judged by it: a deck
  /// has to be there, or in a gap may not be. What the layout left out is not read here, so that
  /// this can find it wrong.
  ///
  /// @param reach how far to either side of the line the deck has a surface in every column
  private static DeckColumns deckColumns(BridgeDesign design, long reach, Lowered lowered) {
    StructureLine line = design.line();
    var stations = line.stations().subList(line.first(), line.last() + 1);
    List<TypeRequest.Gap> gaps = design.request().choices().gaps();
    if (gaps.isEmpty()) {
      return new DeckColumns(Set.copyOf(stations), Set.of());
    }

    var abreast =
        new Abreast(line.corners(), line.radii(), line.stations(), line.first(), line.last());
    Predicate<Position> gapped =
        column -> {
          int station = abreast.station(column);
          return gaps.stream().anyMatch(gap -> station >= gap.from() && station <= gap.to());
        };
    var covered = new HashSet<Position>(stations);
    if (reach >= 0) {
      for (Path.BandCell cell : band(line, reach)) {
        Position at = cell.at();
        int station = abreast.station(at);
        covered.add(new Position(at.x(), line.stations().get(station).y(), at.z()));
      }
    }
    covered.removeIf(gapped);
    var open =
        lowered.cells().entrySet().stream()
            .filter(cell -> cell.getValue().part().filter(BridgeCheck::deck).isPresent())
            .map(cell -> new Position(cell.getKey().x(), 0, cell.getKey().z()))
            .collect(Collectors.toCollection(HashSet::new));
    // One column past the deck, where the line can be laid that wide.
    band(line, reach + 1).forEach(cell -> open.add(new Position(cell.at().x(), 0, cell.at().z())));
    open.removeIf(gapped.negate());
    return new DeckColumns(covered, open);
  }

  /// The columns of the widest band of a line that can be laid, of at most so many to either side.
  private static List<Path.BandCell> band(StructureLine line, long side) {
    try {
      return line.line().cells(2 * side + 1);
    } catch (IllegalArgumentException unfit) {
      return side == 0 ? List.of() : band(line, side - 1);
    }
  }

  /// Whether a part is of a deck.
  private static boolean deck(Part part) {
    return part.tag().replaceAll("x$", "").equals(PartClasses.tag(PartClasses.DECK));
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
    bottoms.forEach(
        (column, lowest) -> surfaceUnder(design, column, lowest).ifPresent(surfaces::add));
    // A column of a support that ends in the air may stand where no deck is over it.
    var legs = new HashMap<Position, Long>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(BridgeCheck::supportColumn).isPresent()) {
            legs.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
          }
        });
    legs.forEach((column, lowest) -> {
      var end = new Position(column.x(), lowest, column.z());
      if (block(design, end).filter(SupportBlocks::holdsWater).isEmpty()) {
        surfaceUnder(design, column, lowest).ifPresent(surfaces::add);
      }
    });
    return surfaces;
  }

  /// The water under a height of a column with only air between, within the clear height.
  private static Optional<Position> surfaceUnder(
      BridgeDesign design, Position column, long lowest) {
    long down = Math.max(design.declared().min().y(), lowest - design.clearOverWater());
    for (long y = lowest - 1; y >= down; y--) {
      var at = new Position(column.x(), y, column.z());
      Optional<BlockState> block = block(design, at);
      if (block.isEmpty() || !SupportBlocks.AIR.contains(block.get().block())) {
        return block.filter(SupportBlocks::holdsWater).map(_ -> at);
      }
    }
    return Optional.empty();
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
  static void refuseSpill(BridgeDesign design, StructureWater.Spill spill) {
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
