package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import earthworks.authoring.VegetationClearing;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The trees and plants that a structure clears, by Earthworks' tree rules with the crowns cut: a
/// tree with a log where the structure needs room is felled whole, and one whose leaves only reach
/// in loses those leaves and stays.
///
/// The room is the structure's own cells and the headroom that its kind asks for.
///
/// Logs that touch, by a face, an edge or a corner, are one tree here, as a branch steps. A tree
/// has a leaf that grew, one that is not persistent, against one of its logs. Logs without one are
/// what somebody built, or a trunk left standing, and stop the solve. So the structure never cuts
/// the last such leaf from a trunk and leaves it: it fells that tree.
final class StructureClearing {
  private static final Comparator<Position> ROOT_FIRST =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  private StructureClearing() {}

  /// The cells that have to be free of vegetation: those the structure sets and its headroom.
  static Set<Position> room(StructureContext context, Lowered lowered) {
    var room = new HashSet<Position>();
    for (Map.Entry<Position, LoweredCell> cell : lowered.cells().entrySet()) {
      if (cell.getValue().part().isPresent()) {
        room.add(cell.getKey());
      }
    }
    room.addAll(context.design().headroom());
    return room;
  }

  /// The blocks to clear so that the room holds no vegetation, with the plants that the removals
  /// would leave on nothing. A removal at a cell that the structure sets is in the list too.
  ///
  /// @throws Refusal when a tree or a plant cannot be taken
  static List<VegetationClearing.Clear> clears(
      StructureContext context, StructureRecord record, Set<Position> room, Set<Position> set) {
    var cells = new HashSet<>(room);
    // The clearing takes no plant that stands in water. The structure sees to one that it covers.
    cells.removeIf(at -> TwoBlockPlants.wet(context, at));
    while (true) {
      List<VegetationClearing.Clear> clears = plan(context, record, cells);
      List<Position> bare = bareTrunks(context, record, clears);
      List<Position> gone =
          clears.stream()
              .map(VegetationClearing.Clear::cell)
              .filter(at -> !set.contains(at))
              .toList();
      List<Position> left =
          gone.isEmpty()
              ? List.of()
              : context.problem().stranded(gone).stream().filter(at -> !set.contains(at)).toList();
      if (left.isEmpty() && bare.isEmpty()) {
        return clears;
      }
      cells.addAll(bare);
      for (Position at : left) {
        take(context, cells, gone, at);
      }
    }
  }

  /// The trees that the clears fell, each by its lowest log.
  ///
  /// @throws Refusal at logs that no leaf has grown on
  static List<Position> felled(
      StructureContext context, StructureRecord record, List<VegetationClearing.Clear> clears) {
    var roots = new ArrayList<Position>();
    var seen = new HashSet<Position>();
    for (VegetationClearing.Clear clear : clears) {
      if (!VanillaTraits.logs().contains(clear.predecessor().block())
          || seen.contains(clear.cell())) {
        continue;
      }
      Set<Position> tree = tree(context, record, clear.cell());
      seen.addAll(tree);
      if (!grown(context, tree, Set.of())) {
        throw built(context, clear.cell(), clear.predecessor().block());
      }
      roots.add(tree.stream().min(ROOT_FIRST).orElseThrow());
    }
    return roots;
  }

  /// One log of each trunk that the clears would strip of every grown leaf and leave standing.
  private static List<Position> bareTrunks(
      StructureContext context, StructureRecord record, List<VegetationClearing.Clear> clears) {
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
        if (cut.contains(log) || seen.contains(log) || !standsAsWood(context, record, log)) {
          continue;
        }
        Set<Position> tree = tree(context, record, log);
        seen.addAll(tree);
        if (!grown(context, tree, cut)) {
          bare.add(log);
        }
      }
    }
    return bare;
  }

  /// The logs of one kind that touch the log at a cell, that one included. The structure's own are
  /// no part of a tree.
  private static Set<Position> tree(
      StructureContext context, StructureRecord record, Position log) {
    String kind = block(context, log);
    return tree(
        next ->
            context.captured(next).filter(state -> state.block().equals(kind)).isPresent()
                && !record.owns(next),
        log);
  }

  private static Set<Position> tree(Predicate<Position> same, Position log) {
    var tree = new HashSet<Position>();
    var frontier = new ArrayList<Position>(List.of(log));
    tree.add(log);
    while (!frontier.isEmpty()) {
      Position from = frontier.removeLast();
      for (long x = -1; x <= 1; x++) {
        for (long y = -1; y <= 1; y++) {
          for (long z = -1; z <= 1; z++) {
            var next = new Position(from.x() + x, from.y() + y, from.z() + z);
            if (!tree.contains(next) && same.test(next)) {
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
  static boolean grew(StructureContext context, StructureRecord record, Position log) {
    return grown(context, tree(context, record, log), Set.of());
  }

  /// [#grew] by the world before the structure alone, for a choice that a later solve has to make
  /// the same way.
  static boolean grewBefore(StructureContext context, Position log) {
    String kind = context.block(log).orElseThrow().block();
    Predicate<Position> same =
        next -> context.block(next).filter(state -> state.block().equals(kind)).isPresent();
    return tree(same, log).stream()
        .flatMap(at -> beside(at).stream())
        .anyMatch(at -> context.block(at).filter(StructureClearing::grownLeaf).isPresent());
  }

  /// Whether a leaf that grew, and that is not among those gone, is against one of the logs.
  private static boolean grown(StructureContext context, Set<Position> logs, Set<Position> gone) {
    return logs.stream()
        .flatMap(log -> beside(log).stream())
        .filter(at -> !gone.contains(at))
        .anyMatch(at -> context.captured(at).filter(StructureClearing::grownLeaf).isPresent());
  }

  private static boolean grownLeaf(BlockState state) {
    return VanillaTraits.leaves().contains(state.block())
        && !state.property("persistent", "false").equals("true");
  }

  private static boolean standsAsWood(
      StructureContext context, StructureRecord record, Position at) {
    return context
            .captured(at)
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

  private static Refusal built(StructureContext context, Position at, String block) {
    String reason =
        context.subject()
            + " would take the "
            + block
            + " at "
            + StructureBlocks.told(at)
            + ", which no grown leaf touches, so it counts as built. Take those logs away or move"
            + " the line.";
    return new Refusal(reason, new Box(at, at)).at(context.design().line().source());
  }

  private static List<VegetationClearing.Clear> plan(
      StructureContext context, StructureRecord record, Set<Position> cells) {
    try {
      // Only the logs and leaves of a kit are the structure's own vegetation. A plant or snow that
      // has come to stand on one of its blocks reads as if it were in the record too.
      return VegetationClearing.plan(
          context.problem(),
          cells,
          at -> wood(block(context, at)) && record.owns(at),
          VegetationClearing.Crowns.CUT);
    } catch (Refusal refused) {
      // The line is what a builder moves to leave a tree alone.
      throw refused.at(context.design().line().source());
    }
  }

  /// Adds a plant, or a leaf or vine, that a removal leaves on nothing. Taking one of those fells
  /// no tree, and nothing else can be taken so.
  ///
  /// @param gone the cells that the clearing empties
  private static void take(
      StructureContext context, Set<Position> cells, List<Position> gone, Position at) {
    String block = block(context, at);
    boolean loose =
        VanillaTraits.foliage().contains(block)
            || VanillaTraits.leaves().contains(block)
            || block.equals("minecraft:vine");
    if (loose && cells.add(at)) {
      return;
    }
    String reason =
        context.subject()
            + " cannot clear its "
            + (heldByTree(context, gone, at) ? "trees" : "plants or snow")
            + ": the "
            // What stands there, which may be a block of a follower that the solve reads as bare.
            + Reread.captured(context.problem())
                .block(Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()))
            + " at "
            + StructureBlocks.told(at)
            + " would be left on nothing.";
    throw new Refusal(reason, new Box(at, at)).at(context.design().line().source());
  }

  /// Whether it is the trees among the cells emptied that would leave a block on nothing.
  private static boolean heldByTree(StructureContext context, List<Position> gone, Position at) {
    List<Position> trees =
        gone.stream()
            .filter(cell -> context.captured(cell).filter(SupportBlocks::tree).isPresent())
            .toList();
    return !trees.isEmpty() && context.problem().stranded(trees).contains(at);
  }

  private static boolean wood(String block) {
    return VanillaTraits.logs().contains(block) || VanillaTraits.leaves().contains(block);
  }

  /// The captured block at a cell, which vegetation is told by.
  private static String block(StructureContext context, Position at) {
    return context
        .problem()
        .world()
        .block(Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()));
  }
}
