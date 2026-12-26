package urban_infrastructure.authoring;

import earthworks.authoring.VanillaTraits;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureRoles;

/// The snow and plants that a plan has to take along with a block they lean on.
///
/// The Engine refuses a plan that writes a cell which holds up a block the plan does not write,
/// whatever it writes there, ground that would carry the block included, and a solver cannot ask
/// which blocks lean where. So the plants of Earthworks' natural ground are told here. Each leans
/// on the block under it, or on the block over it where it hangs. It goes when that block is taken
/// or replaced, and so does what leaned on it in turn. Glow lichen on one face leans on that face,
/// and so does a vine whose one face is up. A vine on a side, or lichen on several faces, goes only
/// when no face of it has a block left, nor a vine over it that holds it.
///
/// Nothing is asked of the Engine about them, and of a cell that holds none of them this reads no
/// more than the block's name, which the solve does not record. So it gives a solve no reason to be
/// stale where no plant leans.
final class GroundCover {
  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final String VINE = "minecraft:vine";

  private static final String LICHEN = "minecraft:glow_lichen";

  private static final Position DOWN = new Position(0, -1, 0);

  private static final Position UP = new Position(0, 1, 0);

  /// The names that a block's state gives its faces, in the order of [LeftOnNothing#SIDES].
  private static final List<String> FACES = List.of("west", "east", "down", "up", "north", "south");

  /// The plants that are always water, which lean on the block under them.
  private static final Set<String> WATER_PLANTS =
      Set.of(
          "minecraft:kelp",
          "minecraft:kelp_plant",
          "minecraft:seagrass",
          "minecraft:tall_seagrass");

  private static final Set<String> HANGING =
      Set.of(
          "minecraft:cave_vines",
          "minecraft:cave_vines_plant",
          "minecraft:hanging_roots",
          "minecraft:spore_blossom");

  /// The properties that the game sets from what is around a block, so that a part which differs
  /// from what stands there only in these is not written.
  private static final Set<String> SHAPED =
      Set.of("east", "north", "shape", "snowy", "south", "up", "west");

  private final SnapshotWorld world;
  private final Map<Position, BlockState> after;
  private final TreeMap<Position, BlockState> taken = new TreeMap<>(FixtureChanges.ORDER);

  private GroundCover(SnapshotWorld world, Map<Position, BlockState> after) {
    this.world = world;
    this.after = after;
  }

  /// Takes the snow and plants that would be left without the block they lean on. Water is left
  /// where one of them held it.
  ///
  /// @param set the blocks that the plan sets
  /// @param cells what else the plan does to its cells, which gets the plants
  /// @param water the cells that hold water once the plan has taken their block
  /// @param others whether a cell's block is somebody else's to see to, as a carried deck is
  /// @param cleared gets the cells of the plants
  /// @param flooded gets those of them that are left with water
  static void take(
      Problem problem,
      Map<Position, BlockState> set,
      Map<Position, SolvedCell> cells,
      Set<Position> water,
      Predicate<Position> others,
      Set<Position> cleared,
      Set<Position> flooded) {
    var after = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
    after.putAll(set);
    cells.forEach((at, cell) -> {
      BlockState empty = water.contains(at) ? LeftOnNothing.WATER : AIR;
      after.put(at, cell.part() == null ? empty : cell.part().content());
    });

    Predicate<Position> judged = others.negate().and(at -> !set.containsKey(at));
    of(problem.world(), problem.bounds(), after, judged)
        .forEach((at, there) -> {
          Part filling =
              SupportBlocks.holdsWater(there)
                  ? Part.earth(
                      StructureRoles.GROUND, "ground", LeftOnNothing.WATER, Firmness.YIELDING)
                  : null;
          cells.put(at, new SolvedCell(at, there, filling));
          cleared.add(at);
          if (filling != null) {
            flooded.add(at);
          }
        });
  }

  /// The snow and plants that a plan would leave without the block they lean on, by their cells.
  ///
  /// @param site the box the plan may write in
  /// @param after the block the plan puts in each cell it writes, air where it empties one
  /// @param judged whether a cell's block is one to take
  static SortedMap<Position, BlockState> of(
      SnapshotWorld world, Box site, Map<Position, BlockState> after, Predicate<Position> judged) {
    var cover = new GroundCover(world, after);
    cover.gather(site, judged);
    return cover.taken;
  }

  /// Goes from each cell the plan writes to what leans on it, and on from what that takes.
  private void gather(Box site, Predicate<Position> judged) {
    var changed = new ArrayList<>(after.keySet());
    for (int next = 0; next < changed.size(); next++) {
      Position support = changed.get(next);
      for (Position side : LeftOnNothing.SIDES) {
        Position at = LeftOnNothing.beside(support, side);
        if (taken.containsKey(at) || !judged.test(at) || !HostLine.contains(site, at)) {
          continue;
        }
        var toSupport = new Position(-side.x(), -side.y(), -side.z());
        leaning(at, support, toSupport)
            .ifPresent(plant -> {
              taken.put(at, plant);
              changed.add(at);
            });
      }
    }
  }

  /// The plant at a cell, if the plan takes what it leans on in the cell beside it.
  private Optional<BlockState> leaning(Position at, Position support, Position toSupport) {
    Optional<String> name = name(at);
    if (name.isEmpty() || !mayLean(name.get(), toSupport) || !changes(support) || written(at)) {
      return Optional.empty();
    }
    return StructureBlocks.block(world, at).filter(plant -> loses(at, plant, support, toSupport));
  }

  /// Whether a block of this name can lean that way, as far as its name says.
  private static boolean mayLean(String block, Position toSupport) {
    if (block.equals(VINE) || block.equals(LICHEN)) {
      return true;
    }
    if (HANGING.contains(block)) {
      return toSupport.equals(UP);
    }
    return toSupport.equals(DOWN)
        && (VanillaTraits.foliage().contains(block) || WATER_PLANTS.contains(block));
  }

  private boolean loses(Position at, BlockState plant, Position support, Position toSupport) {
    String block = plant.block();
    if (!block.equals(VINE) && !block.equals(LICHEN)) {
      return true;
    }
    List<Position> faces = faces(plant);
    boolean onOneFace = faces.size() == 1 && (block.equals(LICHEN) || faces.getFirst().equals(UP));
    if (onOneFace) {
      return faces.getFirst().equals(toSupport);
    }
    boolean fromOverIt =
        block.equals(VINE)
            && toSupport.equals(UP)
            && name(support).filter(VINE::equals).isPresent();
    if (!faces.contains(toSupport) && !fromOverIt) {
      return false;
    }
    return faces.stream().noneMatch(face -> holds(at, plant, face));
  }

  /// Whether a vine or lichen still has something on a face: a block, or for a vine's side, a vine
  /// over it on the same side.
  private boolean holds(Position at, BlockState plant, Position face) {
    Optional<BlockState> there = after(LeftOnNothing.beside(at, face));
    boolean backed =
        there.isEmpty()
            || !SupportBlocks.AIR.contains(there.get().block())
                && !there.get().block().equals("minecraft:water")
                && !there.get().block().equals(VINE);
    if (backed || !plant.block().equals(VINE) || face.y() != 0) {
      return backed;
    }
    return after(LeftOnNothing.beside(at, UP))
        .filter(over -> over.block().equals(VINE) && faces(over).contains(face))
        .isPresent();
  }

  private static List<Position> faces(BlockState plant) {
    var faces = new ArrayList<Position>();
    for (int face = 0; face < FACES.size(); face++) {
      if (plant.property(FACES.get(face), "false").equals("true")) {
        faces.add(LeftOnNothing.SIDES.get(face));
      }
    }
    return faces;
  }

  /// What a cell holds after the plan, empty where it was not captured.
  private Optional<BlockState> after(Position at) {
    if (taken.containsKey(at)) {
      return Optional.of(AIR);
    }
    return Optional.ofNullable(after.get(at)).or(() -> StructureBlocks.block(world, at));
  }

  /// Whether the plan takes the block at a cell, or puts another one there.
  private boolean changes(Position at) {
    return taken.containsKey(at) || written(at);
  }

  /// Whether the plan writes a cell: it sets something there that is not there already.
  private boolean written(Position at) {
    BlockState put = after.get(at);
    return put != null
        && StructureBlocks.block(world, at).filter(there -> !same(there, put)).isPresent();
  }

  private static boolean same(BlockState there, BlockState put) {
    if (SupportBlocks.AIR.contains(put.block())) {
      return SupportBlocks.AIR.contains(there.block());
    }
    return there.block().equals(put.block()) && unshaped(there).equals(unshaped(put));
  }

  private static Map<String, String> unshaped(BlockState state) {
    var properties = new TreeMap<>(state.properties());
    properties.keySet().removeAll(SHAPED);
    return properties;
  }

  /// The id of the block at a cell, empty where it was not captured. The solve does not record it.
  private Optional<String> name(Position at) {
    try {
      return Optional.of(
          world.block(Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z())));
    } catch (IllegalStateException uncaptured) {
      return Optional.empty();
    }
  }
}
