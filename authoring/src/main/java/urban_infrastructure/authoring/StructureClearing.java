package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import earthworks.authoring.VegetationClearing;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// The trees and plants that a bridge clears, by Earthworks' tree rules with the crowns cut: a tree
/// with a log where the bridge needs room is felled whole, and one whose leaves only reach in loses
/// those leaves and stays.
///
/// The room is the bridge's own cells and, on its own path, the columns that [SupportRows#lowest]
/// counts, up to [BridgeFormation#HEADROOM] blocks over the highest of what is there, outside the
/// keep boxes and the protections. Those are the columns of the deck and of the guides, sections
/// and braces between guides along it. Over a carried deck the room is the host's.
///
/// Logs that touch, by a face, an edge or a corner, are one tree here, as a branch steps. A tree
/// has a leaf that grew, one that is not persistent, against one of its logs. Logs without one are
/// what somebody built, or a trunk left standing, and stop the solve. So the bridge never cuts the
/// last such leaf from a trunk and leaves it: it fells that tree.
final class StructureClearing {
  private static final Comparator<Position> ROOT_FIRST =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  private StructureClearing() {}

  /// The cells that have to be free of vegetation: those the bridge sets and the headroom over its
  /// own deck.
  static Set<Position> room(BridgeDesign design, Lowered lowered) {
    var room = new HashSet<Position>();
    for (Map.Entry<Position, LoweredCell> cell : lowered.cells().entrySet()) {
      if (cell.getValue().part().isPresent()) {
        room.add(cell.getKey());
      }
    }
    if (design.problem().element().has(StructureMembers.CARRIES.name())) {
      return room;
    }

    Box site = design.problem().bounds();
    var boxes = new ArrayList<Box>(design.keepOut().keep());
    boxes.addAll(design.keepOut().protections());
    Map<Position, Long> highest = design.asked().highest();
    design
        .asked()
        .lowest()
        .forEach((column, low) -> {
          long top = Math.min(site.max().y(), highest.get(column) + BridgeFormation.HEADROOM);
          for (long y = Math.max(site.min().y(), low); y <= top; y++) {
            var at = new Position(column.x(), y, column.z());
            if (HostLine.contains(site, at)
                && boxes.stream().noneMatch(box -> HostLine.contains(box, at))) {
              room.add(at);
            }
          }
        });
    return room;
  }

  /// The blocks to clear so that the room holds no vegetation, with the plants that the removals
  /// would leave on nothing. A removal at a cell that the bridge sets is in the list too.
  ///
  /// @throws Refusal when a tree or a plant cannot be taken
  static List<VegetationClearing.Clear> clears(
      BridgeDesign design, StructureRecord record, Set<Position> room, Set<Position> set) {
    var cells = new HashSet<>(room);
    // The clearing takes no plant that stands in water. The bridge sees to one that it covers.
    cells.removeIf(at -> TwoBlockPlants.wet(design, at));
    while (true) {
      List<VegetationClearing.Clear> clears = plan(design, record, cells);
      List<Position> bare = bareTrunks(design, record, clears);
      List<Position> gone =
          clears.stream()
              .map(VegetationClearing.Clear::cell)
              .filter(at -> !set.contains(at))
              .toList();
      List<Position> left =
          gone.isEmpty()
              ? List.of()
              : design.problem().stranded(gone).stream().filter(at -> !set.contains(at)).toList();
      if (left.isEmpty() && bare.isEmpty()) {
        return clears;
      }
      cells.addAll(bare);
      for (Position at : left) {
        take(design, cells, at);
      }
    }
  }

  /// The trees that the clears fell, each by its lowest log.
  ///
  /// @throws Refusal at logs that no leaf has grown on
  static List<Position> felled(
      BridgeDesign design, StructureRecord record, List<VegetationClearing.Clear> clears) {
    var roots = new ArrayList<Position>();
    var seen = new HashSet<Position>();
    for (VegetationClearing.Clear clear : clears) {
      if (!VanillaTraits.logs().contains(clear.predecessor().block())
          || seen.contains(clear.cell())) {
        continue;
      }
      Set<Position> tree = tree(design, record, clear.cell());
      seen.addAll(tree);
      if (!grown(design, tree, Set.of())) {
        throw built(design, clear.cell(), clear.predecessor().block());
      }
      roots.add(tree.stream().min(ROOT_FIRST).orElseThrow());
    }
    return roots;
  }

  /// One log of each trunk that the clears would strip of every grown leaf and leave standing.
  private static List<Position> bareTrunks(
      BridgeDesign design, StructureRecord record, List<VegetationClearing.Clear> clears) {
    var cut = new HashSet<Position>();
    var leaves = new ArrayList<Position>();
    for (VegetationClearing.Clear clear : clears) {
      cut.add(clear.cell());
      if (grownLeaf(clear.predecessor())) {
        leaves.add(clear.cell());
      }
    }

    var bare = new ArrayList<Position>();
    var seen = new HashSet<Position>();
    for (Position leaf : leaves) {
      for (Position log : beside(leaf)) {
        if (cut.contains(log) || seen.contains(log) || !standsAsWood(design, record, log)) {
          continue;
        }
        Set<Position> tree = tree(design, record, log);
        seen.addAll(tree);
        if (!grown(design, tree, cut)) {
          bare.add(log);
        }
      }
    }
    return bare;
  }

  /// The logs of one kind that touch the log at a cell, that one included. The bridge's own are no
  /// part of a tree.
  private static Set<Position> tree(BridgeDesign design, StructureRecord record, Position log) {
    String kind = block(design, log);
    var tree = new HashSet<Position>();
    var frontier = new ArrayList<Position>(List.of(log));
    tree.add(log);
    while (!frontier.isEmpty()) {
      Position from = frontier.removeLast();
      for (long x = -1; x <= 1; x++) {
        for (long y = -1; y <= 1; y++) {
          for (long z = -1; z <= 1; z++) {
            var next = new Position(from.x() + x, from.y() + y, from.z() + z);
            if (!tree.contains(next)
                && captured(design, next).filter(state -> state.block().equals(kind)).isPresent()
                && !record.owns(next)) {
              tree.add(next);
              frontier.add(next);
            }
          }
        }
      }
    }
    return tree;
  }

  /// Whether the log at a cell is part of a tree that grew, and not one that somebody built.
  static boolean grew(BridgeDesign design, StructureRecord record, Position log) {
    return grown(design, tree(design, record, log), Set.of());
  }

  /// Whether a leaf that grew, and that is not among those gone, is against one of the logs.
  private static boolean grown(BridgeDesign design, Set<Position> logs, Set<Position> gone) {
    return logs.stream()
        .flatMap(log -> beside(log).stream())
        .filter(at -> !gone.contains(at))
        .anyMatch(at -> captured(design, at).filter(StructureClearing::grownLeaf).isPresent());
  }

  private static boolean grownLeaf(BlockState state) {
    return VanillaTraits.leaves().contains(state.block())
        && !state.property("persistent", "false").equals("true");
  }

  private static boolean standsAsWood(BridgeDesign design, StructureRecord record, Position at) {
    return captured(design, at)
            .filter(state -> VanillaTraits.logs().contains(state.block()))
            .isPresent()
        && !record.owns(at);
  }

  private static List<Position> beside(Position at) {
    return List.of(
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x(), at.y() - 1, at.z()),
        new Position(at.x(), at.y() + 1, at.z()),
        new Position(at.x(), at.y(), at.z() - 1),
        new Position(at.x(), at.y(), at.z() + 1));
  }

  private static Optional<BlockState> captured(BridgeDesign design, Position at) {
    return BridgeCheck.block(design.problem().world(), at);
  }

  private static Refusal built(BridgeDesign design, Position at, String block) {
    String reason =
        "The bridge "
            + design.problem().element().name().text()
            + " would take the "
            + block
            + " at "
            + BridgeCheck.told(at)
            + ", which no grown leaf touches, so it counts as built. Take those logs away or move"
            + " the line.";
    return new Refusal(reason, new Box(at, at)).at(design.line().source());
  }

  private static List<VegetationClearing.Clear> plan(
      BridgeDesign design, StructureRecord record, Set<Position> cells) {
    try {
      // Only the logs and leaves of a kit are the bridge's own vegetation. A plant or snow that
      // has come to stand on one of its blocks reads as if it were in the record too.
      return VegetationClearing.plan(
          design.problem(),
          cells,
          at -> wood(block(design, at)) && record.owns(at),
          VegetationClearing.Crowns.CUT);
    } catch (Refusal refused) {
      // The line is what a builder moves to leave a tree alone.
      throw refused.at(design.line().source());
    }
  }

  /// Adds a plant, or a leaf or vine, that a removal leaves on nothing. Taking one of those fells
  /// no tree, and nothing else can be taken so.
  private static void take(BridgeDesign design, Set<Position> cells, Position at) {
    String block = block(design, at);
    boolean loose =
        VanillaTraits.foliage().contains(block)
            || VanillaTraits.leaves().contains(block)
            || block.equals("minecraft:vine");
    if (loose && cells.add(at)) {
      return;
    }
    String reason =
        "The bridge "
            + design.problem().element().name().text()
            + " cannot clear its trees: the "
            + block
            + " at "
            + BridgeCheck.told(at)
            + " would be left on nothing.";
    throw new Refusal(reason, new Box(at, at)).at(design.line().source());
  }

  private static boolean wood(String block) {
    return VanillaTraits.logs().contains(block) || VanillaTraits.leaves().contains(block);
  }

  /// The captured block at a cell, which vegetation is told by.
  private static String block(BridgeDesign design, Position at) {
    return design
        .problem()
        .world()
        .block(Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()));
  }
}
