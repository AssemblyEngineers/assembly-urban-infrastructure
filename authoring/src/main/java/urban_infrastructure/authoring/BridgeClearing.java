package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import earthworks.authoring.VegetationClearing;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// The trees and plants that a bridge clears, by Earthworks' tree rules with the crowns cut: a tree
/// with a log where the bridge needs room is felled whole, and one whose leaves only reach in loses
/// those leaves and stays.
///
/// The room is the bridge's own cells and, on its own path, its deck and [BridgeFormation#HEADROOM]
/// blocks over it, outside the keep boxes and the protections. Over a carried deck the room is the
/// host's.
final class BridgeClearing {
  private BridgeClearing() {}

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
      BridgeDesign design, BridgeRecord record, Set<Position> room, Set<Position> set) {
    var cells = new HashSet<>(room);
    while (true) {
      List<VegetationClearing.Clear> clears = plan(design, record, cells);
      List<Position> gone =
          clears.stream()
              .map(VegetationClearing.Clear::cell)
              .filter(at -> !set.contains(at))
              .toList();
      List<Position> left =
          gone.isEmpty()
              ? List.of()
              : design.problem().stranded(gone).stream().filter(at -> !set.contains(at)).toList();
      if (left.isEmpty()) {
        return clears;
      }
      for (Position at : left) {
        take(design, cells, at);
      }
    }
  }

  private static List<VegetationClearing.Clear> plan(
      BridgeDesign design, BridgeRecord record, Set<Position> cells) {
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
