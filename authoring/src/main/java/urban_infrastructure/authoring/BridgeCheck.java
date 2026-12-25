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
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;

/// What a bridge holds its cells to beyond the independent check, and the water below it, which it
/// asks the check about: only its legs, footings and abutments displace water.
final class BridgeCheck {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private BridgeCheck() {}

  /// The surface of any water within the clear height under the deck and what hangs from it, as the
  /// cells of the plan and the carried deck have them. What the solver asked of [Supports] is not
  /// read here, so that this can find it wrong.
  static Set<Position> water(BridgeDesign design, Lowered lowered) {
    var surfaces = new HashSet<Position>();
    for (Position under : overWater(design, lowered)) {
      surfaceUnder(design, under, under.y()).ifPresent(surfaces::add);
    }
    return surfaces;
  }

  /// The blocks that water is looked for under: in each column the lowest block of the deck or of
  /// what hangs from it, and the end of a column of a support that stands in no water, which may be
  /// where no deck is over it. A column can be given twice.
  static List<Position> overWater(BridgeDesign design, Lowered lowered) {
    var bottoms = new HashMap<Position, Long>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(part -> !holding(part)).isPresent()) {
            bottoms.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
          }
        });
    design
        .carried()
        .stretch()
        .forEach(at -> bottoms.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min));
    var legs = new HashMap<Position, Long>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(BridgeCheck::supportColumn).isPresent()) {
            legs.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
          }
        });
    var under = new ArrayList<Position>();
    bottoms.forEach((column, lowest) -> under.add(new Position(column.x(), lowest, column.z())));
    legs.forEach((column, lowest) -> {
      var end = new Position(column.x(), lowest, column.z());
      if (block(design, end).filter(SupportBlocks::holdsWater).isEmpty()) {
        under.add(end);
      }
    });
    return under;
  }

  /// The water under a height of a column with only air between, within the clear height and the
  /// declared box.
  private static Optional<Position> surfaceUnder(
      BridgeDesign design, Position column, long lowest) {
    long down = Math.max(design.declared().min().y(), lowest - design.clearOverWater());
    return StructureBlocks.waterUnder(design.world(), column, lowest, down);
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
    return StructureBlocks.block(design.world(), at);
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
  /// @param filled the cells of parts that the game would fill with water
  /// @throws Refusal at the first such cell in order of x, then z, then y
  static void requireReplaceable(BridgeDesign design, Lowered lowered, Set<Position> filled) {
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
      if (filled.contains(at) && !column(cell.part().orElseThrow())) {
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

  /// A cell as a reason names it.
  static String told(Position at) {
    return StructureBlocks.told(at);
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
