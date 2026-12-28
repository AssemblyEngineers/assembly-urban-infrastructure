package urban_infrastructure.authoring;

import earthworks.authoring.VanillaTraits;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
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
/// which blocks lean where. So the plants of Earthworks' natural ground, and what else grows by
/// itself, are told here. Each leans on the block under it, or on the block over it where it hangs.
/// It goes when that block is taken or replaced, and so does what leaned on it in turn. Glow lichen
/// or a sculk vein on one face leans on that face, and so does a vine whose one face is up. A vine
/// on a side, or lichen or a vein on several faces, goes only when no face of it has a block left,
/// nor a vine over it that holds it.
///
/// Nothing is asked of the Engine about them, and of a cell that holds none of them this reads no
/// more than the block's name, which the solve does not record. So it gives a solve no reason to be
/// stale where no plant leans.
final class GroundCover {
  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final String VINE = "minecraft:vine";

  /// The blocks that lie on faces as a vine does, but never hang from one another.
  private static final Set<String> FLAT = Set.of("minecraft:glow_lichen", "minecraft:sculk_vein");

  /// It hangs from the leaves over it or stands on the block under it, as its state says.
  private static final String PROPAGULE = "minecraft:mangrove_propagule";

  /// What else grows or spawns by itself in a vanilla world, is nobody's building material and
  /// leans on the block under it, beside Earthworks' foliage. Pointed dripstone, amethyst buds and
  /// the torchflower and pitcher crops are left out, since people place them.
  private static final Set<String> GROWTH =
      Set.of(
          "minecraft:crimson_fungus",
          "minecraft:crimson_roots",
          "minecraft:frogspawn",
          "minecraft:nether_sprouts",
          "minecraft:warped_fungus",
          "minecraft:warped_roots",
          "minecraft:wither_rose");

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

  /// The plants that stand in water or on land and lean on the block under them.
  private static final Set<String> SHORE_PLANTS =
      Set.of("minecraft:big_dripleaf", "minecraft:big_dripleaf_stem", "minecraft:small_dripleaf");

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
  /// where one of them held it. One in a protection stays. One in a keep box goes only where what
  /// it leans on is a block of the element's own that the plan takes away, or cover that goes with
  /// such a block, since a box over parts is how they are taken away.
  ///
  /// @param set the blocks that the plan sets
  /// @param cells what else the plan does to its cells, which gets the plants
  /// @param water the cells that hold water once the plan has taken their block
  /// @param others whether a cell's block is somebody else's to see to, as a carried deck is
  /// @param keepOut the boxes that the element may not touch
  /// @param own whether the block at a cell that the plan writes is the element's own
  /// @param covered gets the cells of the plants
  /// @param flooded gets those of them that are left with water
  static void take(
      Problem problem,
      Map<Position, BlockState> set,
      Map<Position, SolvedCell> cells,
      Set<Position> water,
      Predicate<Position> others,
      KeepOut keepOut,
      Predicate<Position> own,
      Set<Position> covered,
      Set<Position> flooded) {
    var after = new TreeMap<Position, BlockState>(FixtureChanges.ORDER);
    after.putAll(set);
    cells.forEach((at, cell) -> {
      BlockState empty = water.contains(at) ? LeftOnNothing.WATER : AIR;
      after.put(at, cell.part() == null ? empty : cell.part().content());
    });

    Predicate<Position> judged =
        others.negate().and(at -> !set.containsKey(at) && !keepOut.protects(at));
    Predicate<Position> takenAway = at -> !set.containsKey(at) && own.test(at);
    of(problem.world(), problem.bounds(), after, judged, keepOut::keeps, takenAway)
        .forEach((at, there) -> {
          Part filling =
              SupportBlocks.holdsWater(there)
                  ? Part.earth(
                      StructureRoles.GROUND, "ground", LeftOnNothing.WATER, Firmness.YIELDING)
                  : null;
          cells.put(at, new SolvedCell(at, there, filling));
          covered.add(at);
          if (filling != null) {
            flooded.add(at);
          }
        });
  }

  /// The water plants that lose their bed: those over a cell in which the plan puts another block
  /// than stood there before the structure, and on up as a kelp stem grows. All of it is told by
  /// the world before the structure, so that a later solve finds the same ones.
  ///
  /// @param before the block at a cell before the structure, empty where it was not captured
  /// @param written the block the plan puts in each cell it writes, air where it empties one
  /// @param stays whether a cell's plant is not the structure's to take
  static SortedSet<Position> losingTheirBed(
      Function<Position, Optional<BlockState>> before,
      Map<Position, BlockState> written,
      Predicate<Position> stays) {
    Predicate<Position> plant =
        at -> before.apply(at).filter(GroundCover::growsInWater).isPresent();
    var losing = new TreeSet<Position>(FixtureChanges.ORDER);
    written.forEach((bed, put) -> {
      if (before.apply(bed).filter(there -> !there.block().equals(put.block())).isEmpty()) {
        return;
      }
      for (Position at = LeftOnNothing.beside(bed, UP);
          plant.test(at) && !stays.test(at);
          at = LeftOnNothing.beside(at, UP)) {
        losing.add(at);
      }
    });
    return losing;
  }

  private static boolean growsInWater(BlockState there) {
    return WATER_PLANTS.contains(there.block())
        || SHORE_PLANTS.contains(there.block()) && SupportBlocks.holdsWater(there);
  }

  /// The snow and plants that a plan would leave without the block they lean on, by their cells.
  ///
  /// @param site the box the plan may write in
  /// @param after the block the plan puts in each cell it writes, air where it empties one
  /// @param judged whether a cell's block is one to take
  /// @param kept whether a cell is in a keep box
  /// @param takenAway whether the plan takes the element's own block from a cell it writes
  static SortedMap<Position, BlockState> of(
      SnapshotWorld world,
      Box site,
      Map<Position, BlockState> after,
      Predicate<Position> judged,
      Predicate<Position> kept,
      Predicate<Position> takenAway) {
    var cover = new GroundCover(world, after);
    // What leans on a block of the element's own that goes comes first: a keep box does not hold
    // it.
    cover.gather(site, after.keySet().stream().filter(takenAway).toList(), judged);
    cover.gather(
        site,
        after.keySet().stream().filter(takenAway.negate()).toList(),
        judged.and(kept.negate()));
    return cover.taken;
  }

  /// Goes from each of some cells the plan writes to what leans on it, and on from what that takes.
  private void gather(Box site, List<Position> written, Predicate<Position> judged) {
    var changed = new ArrayList<>(written);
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
    if (block.equals(VINE) || FLAT.contains(block)) {
      return true;
    }
    if (HANGING.contains(block)) {
      return toSupport.equals(UP);
    }
    if (block.equals(PROPAGULE)) {
      return toSupport.equals(UP) || toSupport.equals(DOWN);
    }
    return toSupport.equals(DOWN)
        && (VanillaTraits.foliage().contains(block)
            || WATER_PLANTS.contains(block)
            || GROWTH.contains(block));
  }

  private boolean loses(Position at, BlockState plant, Position support, Position toSupport) {
    String block = plant.block();
    if (block.equals(PROPAGULE)) {
      return toSupport.equals(plant.property("hanging", "false").equals("true") ? UP : DOWN);
    }
    if (!block.equals(VINE) && !FLAT.contains(block)) {
      return true;
    }
    List<Position> faces = faces(plant);
    boolean onOneFace = faces.size() == 1 && (FLAT.contains(block) || faces.getFirst().equals(UP));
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
