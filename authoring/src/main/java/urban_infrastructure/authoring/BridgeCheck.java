package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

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
import urban_infrastructure.StructureRoles;

/// What a bridge holds its cells to beyond the independent check, and the water below it, which it
/// asks the check about: only its legs, footings and abutments displace water.
final class BridgeCheck {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private BridgeCheck() {}

  /// What somebody built that the laid bridge goes into, or leaves no natural ground over, where it
  /// lays something lower than its deck: a cap, a rib or a brace. The look under the deck stops at
  /// the deck's own lowest blocks, so it can let such a block be. A block that nothing natural lies
  /// over is at fault only where the bridge would take it: under the deck that look has stopped for
  /// it already, and beside the deck the bridge may pass over it. Each support has looked at its
  /// own columns, and what `crosses` names keeps its own rules. The blocks come in the order in
  /// which one of them is told.
  ///
  /// @param ground whether the block at a cell is natural ground itself
  static List<Position> builtUnder(
      BridgeDesign design,
      Supports.Question question,
      Predicate<Position> ground,
      Lowered lowered) {
    var lowest = new HashMap<Position, Long>();
    var passed = new HashSet<Position>();
    var laid = new HashSet<Position>();
    lowered
        .cells()
        .forEach((at, cell) ->
            cell.part()
                .ifPresent(part -> {
                  var column = new Position(at.x(), 0, at.z());
                  laid.add(at);
                  lowest.merge(column, at.y(), Math::min);
                  if (supportColumn(part)) {
                    passed.add(column);
                  }
                }));
    var named = new HashSet<Position>();
    for (Supports.Below below : design.crossed()) {
      if (below.kind() == Supports.Below.Kind.ROADWAY) {
        below.cells().forEach(at -> passed.add(SupportJudge.column(at)));
      } else {
        named.addAll(below.cells());
      }
    }

    var columns = new SupportColumns(design.supportWorld());
    var found = new ArrayList<Position>();
    lowest.forEach((column, low) -> {
      long deck = deckOver(question, column);
      if (low < deck && !passed.contains(column)) {
        columns.baredDownTo(column.x(), column.z(), deck - 1, low, ground, laid::contains).stream()
            .map(y -> new Position(column.x(), y, column.z()))
            .filter(at -> !named.contains(at))
            .forEach(found::add);
      }
    });
    found.sort(SupportJudge.FIRST);
    return found;
  }

  /// Whether a part of the bridge is laid in the cell. Ground that it gives back is none.
  static boolean sets(Lowered lowered, Position at) {
    LoweredCell cell = lowered.cells().get(at);
    return cell != null
        && cell.part().filter(part -> !part.role().equals(StructureRoles.GROUND)).isPresent();
  }

  /// The height of the deck's lowest block in a column, or beside the deck that of the line at the
  /// nearest station.
  private static long deckOver(Supports.Question question, Position column) {
    Long deck = question.lowest().get(column);
    if (deck != null) {
      return deck;
    }

    int station = question.first() + SupportPlacement.station(question, column);
    Position line = question.walk().stretch(0, station).getFirst();
    return question.lowest().getOrDefault(new Position(line.x(), 0, line.z()), line.y());
  }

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
  static Optional<Position> surfaceUnder(BridgeDesign design, Position column, long lowest) {
    long down = Math.max(design.declared().min().y(), lowest - design.clearOverWater());
    return StructureBlocks.waterUnder(design.world(), column, lowest, down);
  }

  /// Whether a part holds the deck up rather than hanging from it: a support, its cap or an
  /// abutment.
  static boolean holding(Part part) {
    if (part.role().spatialClass() != SpatialClass.BODY) {
      return false;
    }
    // A cap's tag ends in `c`, and a key of an odd station has tags one letter longer.
    String tag = part.tag().replaceAll("c?x?$", "");
    for (int rank = PartClasses.ABUTMENT; rank <= PartClasses.SUPPORT; rank++) {
      if (tag.equals(PartClasses.tag(rank))) {
        return true;
      }
    }
    return false;
  }

  /// The block at a cell, empty when the snapshot does not hold it.
  static Optional<BlockState> block(BridgeDesign design, Position at) {
    return StructureBlocks.block(design.world(), at);
  }

  /// An abutment's column may not stand over a tunnel. A brace may pass over it, but must leave its
  /// blocks alone. So must every part for the blocks that stand off a road. Check the finished
  /// layout, including the parts outside the deck.
  static void requireOffStructures(BridgeDesign design, Lowered lowered) {
    var abutments = new HashSet<Position>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(BridgeCheck::abutment).isPresent()) {
            abutments.add(SupportJudge.column(at));
          }
        });
    for (Supports.Below below : design.crossed()) {
      if (below.kind() == Supports.Below.Kind.BESIDE) {
        requireHoldingOff(design, below, lowered);
        continue;
      }
      if (below.kind() != Supports.Below.Kind.BUILT && below.kind() != Supports.Below.Kind.BLOCKS) {
        continue;
      }
      boolean wholeColumns = below.kind() == Supports.Below.Kind.BUILT;
      for (Position at : below.cells()) {
        if (lowered.cells().containsKey(at)
            || wholeColumns && abutments.contains(SupportJudge.column(at))) {
          String reason =
              "The bridge would stand in the way of "
                  + below.name().text()
                  + " at "
                  + told(at)
                  + ". Move the bridge or raise its line.";
          throw new Refusal(reason, new Box(at, at))
              .at(design.inCrosses(below.name()).orElseThrow());
        }
      }
    }
  }

  /// A support, cap, footing or abutment may not take a cell of a bridge beside. Where the other
  /// parts of two bridges want one cell, the plan refuses it.
  private static void requireHoldingOff(
      BridgeDesign design, Supports.Below beside, Lowered lowered) {
    for (Position at : beside.cells()) {
      LoweredCell cell = lowered.cells().get(at);
      if (cell != null && cell.part().filter(BridgeCheck::holding).isPresent()) {
        String reason =
            "A support of the bridge would stand in "
                + beside.name().text()
                + " at "
                + told(at)
                + ". Move the bridge or the support.";
        throw new Refusal(reason, new Box(at, at)).at(design.inBeside(beside.name()).orElseThrow());
      }
    }
  }

  /// Refuses an abutment in a roadway below, or in the clear height over it. The check would refuse
  /// its cells without saying what they are of.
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
        if (road.kind() != Supports.Below.Kind.ROADWAY) {
          continue;
        }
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
          boolean carried = design.carries(road.name());
          String reason =
              "The bridge "
                  + element.text()
                  + " has its abutment at station "
                  + station
                  + " in the way of "
                  + road.name().text()
                  + (carried ? ", which it carries, at " + told(at) : ", which crosses names")
                  + ": it stands in the roadway or in the clear height over"
                  + " it. Move that end of the bridge off the road.";
          throw new Refusal(reason, new Box(at, at))
              .at(carried ? line.source() : new StopSubject(element, Bridge.CROSSES.name(), i));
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
      LoweredCell cell = requireNonNull(lowered.cells().get(at));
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
