package urban_infrastructure.authoring;

import earthworks.authoring.GroundHistory;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import earthworks.authoring.VegetationClearing;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;

/// What a structure changes beside setting its parts: the trees and plants it clears, and the
/// ground it gives back where it stood before and no longer does. Each is a cell of the solved file
/// that expects the block it takes, so a plan over a block that changed since the solve takes
/// nothing.
///
/// @param cells the cells to clear and to give back, ordered by x, then z, then y
/// @param cleared the cells that the plan clears of trees and plants, and of what would be left on
///   nothing
/// @param flooded the cells where water takes the place of half a plant, and those that the plan
///   would empty and the game would fill
/// @param trees the lowest log of each tree that is felled
/// @param unsupported the blocks that are not the structure's and that would lose what holds them,
///   the first of them by x, then z, then y in front. They stay, and the plan judges them
/// @param cover the cells of the [snow and plants][GroundCover] that go with what the plan writes
/// @param kept the logs of the structure's own that stay, where an earthwork may put a tree back
record StructureChanges(
    List<SolvedCell> cells,
    Set<Position> cleared,
    Set<Position> flooded,
    List<Position> trees,
    List<Position> unsupported,
    Set<Position> cover,
    List<Position> kept) {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  /// The member in which an earthwork names the structures that it fits.
  private static final Name FITS = new Name("fits");

  /// What stands for a block that the host of a carried deck is still to lay: any whole block.
  private static final BlockState LAID = new BlockState("minecraft:stone", Map.of());

  private static final BlockState WATER = new BlockState("minecraft:water", Map.of("level", "0"));

  /// Plans the clearing, and tells the record every cell that this solve writes.
  ///
  /// @param water the cells that the plan would empty and has to write as water
  /// @throws earthworks.authoring.Refusal when a tree cannot be taken or a cell may not be changed
  static StructureChanges of(
      StructureContext context, StructureRecord record, Lowered lowered, Set<Position> water) {
    var set = new TreeMap<Position, BlockState>(ORDER);
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().isPresent()) {
            set.put(at, cell.state());
          }
        });
    Set<Position> room = StructureClearing.room(context, lowered);
    List<VegetationClearing.Clear> clears =
        StructureClearing.clears(context, record, room, set.keySet());
    List<Position> trees = StructureClearing.felled(context, record, clears);
    set.forEach((at, state) -> {
      // What may not be replaced is left out, for the check to refuse in its own words.
      if (replaceable(context, at)) {
        record.write(at, state);
      }
    });
    Set<Position> halves = TwoBlockPlants.otherHalves(context, set.keySet());
    Map<Position, SolvedCell> cells = takeClears(context, record, clears, set.keySet(), halves);
    var cleared = new TreeSet<Position>(ORDER);
    cleared.addAll(cells.keySet());

    // What the record writes beside the structure's parts: air where ground given back into the
    // room
    // would bring vegetation back with it, and what takes the place of the other half of a plant.
    var emptied = new TreeMap<Position, BlockState>(ORDER);
    room.stream()
        .filter(at -> !set.containsKey(at) && !cells.containsKey(at))
        .filter(at -> hidVegetation(context, record, at))
        .forEach(at -> emptied.put(at, water.contains(at) ? WATER : AIR));
    halves.forEach(at -> emptied.put(at, wet(context, water, at) ? WATER : AIR));
    TwoBlockPlants.wholePlants(
            context,
            halves.stream()
                .filter(at -> context.design().givesUp(at) && !wet(context, water, at))
                .toList())
        .forEach(record::giveUp);
    keepEmpty(context, set, cells.keySet(), water, emptied);
    emptied.forEach(record::write);

    StructureDesign design = context.design();
    GroundHistory.Changes changes =
        record.finish(design::takenByChannel, design::dugChannelSource, design::beyondChannelBank);
    var flooded = new TreeSet<Position>(ORDER);
    for (GroundHistory.SourceGuard guard : changes.sourceGuards()) {
      BlockState left = emptied.get(guard.cell());
      if (left != null && !alreadyThere(left, guard.predecessor())) {
        Part filling = air(left) ? null : ground(left);
        cells.put(guard.cell(), new SolvedCell(guard.cell(), guard.predecessor(), filling));
        if (filling != null) {
          flooded.add(guard.cell());
        }
      }
    }
    requireOwnBlocksOffTheCarriedDeck(context, changes.restorations());
    var trunk = new TreeMap<Position, BlockState>(ORDER);
    giveBack(record, cells, changes.restorations());
    takeItsOwnLogs(context, record, cells, set.keySet(), trunk);
    List<Position> kept = leftInTrunks(context, record, cells, trunk);
    // Plants go before the Engine is asked, so that it sees them gone, and again after for those on
    // what rested on nothing.
    var cover = new TreeSet<Position>(ORDER);
    takeCover(context, record, cells, cover, flooded, set, water);
    List<Position> unsupported =
        takeWhatIsLeftOnNothing(context, record, cells, cleared, set, water);
    takeCover(context, record, cells, cover, flooded, set, water);
    cleared.addAll(cover);
    flood(cells, flooded, water);
    return new StructureChanges(
        List.copyOf(cells.values()), cleared, flooded, trees, unsupported, cover, kept);
  }

  /// Takes the [plants][GroundCover] on what the plan takes or replaces, but for those on the
  /// carried deck and in the boxes that the structure may not touch.
  private static void takeCover(
      StructureContext context,
      StructureRecord record,
      Map<Position, SolvedCell> cells,
      Set<Position> cover,
      Set<Position> flooded,
      Map<Position, BlockState> set,
      Set<Position> water) {
    GroundCover.take(
        context.problem(),
        set,
        cells,
        water,
        context.carried()::contains,
        context.design().keepOut(),
        record::owns,
        cover,
        flooded);
  }

  /// The cells that the clearing empties beside what the structure sets, as the plan writes them. A
  /// plant in a cell that the structure keeps empty comes back with the ground around it, so the
  /// record takes it as written over. Anything else is gone for good.
  private static Map<Position, SolvedCell> takeClears(
      StructureContext context,
      StructureRecord record,
      List<VegetationClearing.Clear> clears,
      Set<Position> set,
      Set<Position> halves) {
    Set<Position> keptEmpty = new LinkedHashSet<>(context.design().emptied());
    var cells = new TreeMap<Position, SolvedCell>(ORDER);
    for (VegetationClearing.Clear clear : clears) {
      Position at = clear.cell();
      // A block of the carried deck is the host's, which builds over what stands there.
      if (set.contains(at) || context.carried().contains(at)) {
        continue;
      }
      cells.put(at, new SolvedCell(at, clear.predecessor(), null));
      if (halves.contains(at)) {
        continue;
      }
      if (keptEmpty.contains(at) && VanillaTraits.foliage().contains(clear.predecessor().block())) {
        record.write(at, AIR);
      } else {
        record.remove(at);
      }
    }
    return cells;
  }

  /// Whether water takes the place of half a plant: it stood in water, or the game would fill it.
  private static boolean wet(StructureContext context, Set<Position> water, Position at) {
    return water.contains(at) || TwoBlockPlants.holdsWater(context, at);
  }

  /// Writes water in the cells that the plan would empty and the game would fill, so that it does
  /// not have to.
  static void flood(Map<Position, SolvedCell> cells, Set<Position> flooded, Set<Position> water) {
    cells.replaceAll((at, cell) -> {
      if (cell.part() != null || !water.contains(at)) {
        return cell;
      }
      flooded.add(at);
      return new SolvedCell(at, cell.expected(), ground(WATER));
    });
  }

  private static Part ground(BlockState state) {
    return Part.earth(StructureRoles.GROUND, "ground", state, Firmness.YIELDING);
  }

  /// Adds what the plan does to each cell whose ground the record gives back.
  private static void giveBack(
      StructureRecord record,
      Map<Position, SolvedCell> cells,
      List<GroundHistory.Restoration> restorations) {
    for (GroundHistory.Restoration back : restorations) {
      if (record.emptyAlready(back)) {
        continue;
      }
      // Nothing of a tree comes back where the structure built on it, since it felled the whole of
      // it, though its own block there may be a log of the same kind. A tree that stands in the
      // cell itself is left standing. The cell is still owed, so an earthwork that felled the
      // same tree puts all of it back.
      boolean felled = record.felled(back.cell(), back.original());
      if (felled) {
        record.owe(back.cell(), back.original());
      }
      Part given = air(back.original()) || felled ? null : ground(back.original());
      cells.put(back.cell(), new SolvedCell(back.cell(), back.predecessor(), given));
    }
  }

  /// Takes the logs of the structure's own that the history lets go, as part of a felled tree,
  /// which does not come back. An earthwork that felled the same tree puts them back with the rest.
  ///
  /// @param trunk takes the cells that hold the very block of their trunk, for [#leftInTrunks]
  private static void takeItsOwnLogs(
      StructureContext context,
      StructureRecord record,
      Map<Position, SolvedCell> cells,
      Set<Position> set,
      Map<Position, BlockState> trunk) {
    for (Position at : record.leftOfItsOwn(set)) {
      if (cells.containsKey(at) || context.carried().contains(at)) {
        continue;
      }
      BlockState log =
          context
              .problem()
              .world()
              .blockState(
                  Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()));
      if (record.heldBefore(at, log)) {
        trunk.put(at, log);
      } else {
        record.owe(at, log);
        cells.put(at, new SolvedCell(at, log, null));
      }
    }
  }

  /// Empties the felled cells that still hold the very block of their trunk, unless an earthwork
  /// fits the structure. Such an earthwork takes the block for the trunk and writes nothing there,
  /// so to take it would leave the tree that comes back with a gap, which stops the earthwork's
  /// solve for good. A cell that stays is owed to nobody, since it holds what it first held.
  ///
  /// @return the cells of the logs that stay
  private static List<Position> leftInTrunks(
      StructureContext context,
      StructureRecord record,
      Map<Position, SolvedCell> cells,
      Map<Position, BlockState> trunk) {
    // Asked only where the answer counts, since an element that comes to fit makes the file stale.
    if (!trunk.isEmpty() && !context.problem().namedBy(FITS).isEmpty()) {
      return List.copyOf(trunk.keySet());
    }
    trunk.forEach((at, log) -> {
      record.owe(at, log);
      cells.put(at, new SolvedCell(at, log, null));
    });
    return List.of();
  }

  /// Refuses a carried deck that lies on blocks of the structure's own, as when a structure on its
  /// own path comes to carry a road on the same line. The cells of a carried deck are the host's,
  /// so the structure can neither give them back nor hand them over.
  ///
  /// @throws earthworks.authoring.Refusal at the first such cell that the record would give back
  private static void requireOwnBlocksOffTheCarriedDeck(
      StructureContext context, List<GroundHistory.Restoration> restorations) {
    Optional<Position> own =
        restorations.stream()
            .filter(back -> !air(back.predecessor()) && context.carried().contains(back.cell()))
            .map(GroundHistory.Restoration::cell)
            .findFirst();
    if (own.isEmpty()) {
      return;
    }
    Element structure = context.problem().element();
    Position at = own.get();
    String reason =
        context.subject()
            + " cannot carry "
            + structure.element(StructureMembers.CARRIES.name()).text()
            + " over its own blocks at "
            + StructureBlocks.told(at)
            + ". Roll back or move the "
            + context.design().word()
            + " first, then let it carry the road.";
    throw new Refusal(reason, new Box(at, at))
        .at(new StopSubject(structure.name(), StructureMembers.CARRIES.name()));
  }

  /// Sees to what the plan would leave on nothing, with all that it puts in place: the structure's
  /// parts, the ground given back and the water. Ground that could not stand, such as snow from the
  /// crown of a felled tree, stays away and is still owed. What else is left goes with its support
  /// by the rule of its [piece][LeftOnNothing]. Logs that no grown leaf touches count as built. The
  /// cells of a carried deck are the host's.
  ///
  /// A block somebody built, such as a torch or a lamp, stays, and so does the rest of its piece
  /// but for snow and plants that lose the block under them. It may be one that goes with another
  /// element's solve, which the structure cannot tell, so the plan judges it.
  ///
  /// @return the cells of the blocks that stay
  private static List<Position> takeWhatIsLeftOnNothing(
      StructureContext context,
      StructureRecord record,
      Map<Position, SolvedCell> cells,
      Set<Position> cleared,
      Map<Position, BlockState> set,
      Set<Position> water) {
    var gone = new ArrayList<Position>();
    var put = new HashMap<Position, BlockState>(set);
    cells.forEach((at, cell) -> {
      if (cell.part() == null) {
        gone.add(at);
      } else {
        put.put(at, cell.part().content());
      }
    });
    layTheHostsDeck(context, put);
    List<LeftOnNothing.Piece> pieces =
        LeftOnNothing.pieces(
            context.problem(),
            gone,
            put,
            water,
            at -> !set.containsKey(at) && !context.carried().contains(at),
            at -> LeftOnNothing.writeOff(record, cells, at),
            at -> goingWithItsSupport(context, record, at));

    var staying = new ArrayList<Position>();
    for (LeftOnNothing.Piece piece : pieces) {
      piece
          .taken()
          .forEach((at, there) -> {
            cells.put(at, new SolvedCell(at, there, null));
            cleared.add(at);
          });
      staying.addAll(piece.kept());
    }
    staying.sort(ORDER);
    return staying;
  }

  /// Counts each cell of the carried deck that its host holds as a block that stands, though the
  /// host is not built yet, so that what will touch the deck is not taken for a block on nothing.
  private static void layTheHostsDeck(StructureContext context, Map<Position, BlockState> put) {
    for (Position at : HostBlocks.held(context.problem(), context.carried())) {
      if (empty(context.problem().world(), at)) {
        put.put(at, LAID);
      }
    }
  }

  /// Whether a cell is captured and holds air or water. The solve does not record the read.
  static boolean empty(SnapshotWorld world, Position at) {
    try {
      String block =
          world.block(Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()));
      return SupportBlocks.AIR.contains(block) || block.equals(WATER.block());
    } catch (IllegalStateException uncaptured) {
      return false;
    }
  }

  /// The block at a cell that the plan leaves on nothing, to take with it, or none where somebody
  /// built it, since the structure takes no block that is not its own. A structure that
  /// [spares][StructureDesign#sparesOthers] the blocks of other elements takes none of those
  /// either. Where water is meant to run through the structure, a source is one that somebody
  /// placed, and stays as a block that they built does. Only water that flows ran there.
  private static Optional<BlockState> goingWithItsSupport(
      StructureContext context, StructureRecord record, Position at) {
    BlockState there = context.captured(at).orElseThrow();
    boolean placed =
        context.design().hasWaterway()
            && there.block().equals(WATER.block())
            && there.property("level", "0").equals("0");
    boolean natural =
        !placed
            && context.natural().test(there.block())
            && (!VanillaTraits.logs().contains(there.block())
                || StructureClearing.grew(context, record, at));
    boolean spared =
        natural
            && context.design().sparesOthers()
            && !context.problem().builders(List.of(at)).isEmpty();
    return natural && !spared ? Optional.of(there) : Optional.empty();
  }

  /// The cells that the plan takes a block from and sets no part of the structure in: those it
  /// empties, and those it leaves water in.
  Set<Position> removed() {
    var removed =
        cells.stream()
            .filter(cell -> cell.part() == null)
            .map(SolvedCell::at)
            .collect(Collectors.toSet());
    removed.addAll(flooded);
    return removed;
  }

  static boolean air(BlockState state) {
    return SupportBlocks.AIR.contains(state.block());
  }

  /// Whether the block that is there before the structure is one that it may replace.
  private static boolean replaceable(StructureContext context, Position at) {
    return context
        .block(at)
        .filter(state -> air(state) || context.natural().test(state.block()))
        .isPresent();
  }

  /// Adds what the structure keeps empty, such as the bore of a tunnel, and nothing else writes. It
  /// is written as air, so that the record gives its ground back once the structure no longer keeps
  /// it.
  private static void keepEmpty(
      StructureContext context,
      Map<Position, BlockState> parts,
      Set<Position> cleared,
      Set<Position> water,
      Map<Position, BlockState> emptied) {
    context.design().emptied().stream()
        .filter(at -> !parts.containsKey(at) && !cleared.contains(at))
        .filter(at -> !context.carried().contains(at) && holdsGround(context, at))
        .forEach(at -> emptied.put(at, water.contains(at) ? WATER : AIR));
    context.design().heldEmpty().stream()
        .filter(at -> !parts.containsKey(at) && !cleared.contains(at) && !emptied.containsKey(at))
        .filter(at -> context.block(at).filter(StructureChanges::air).isPresent())
        .forEach(at -> emptied.put(at, water.contains(at) ? WATER : AIR));
    if (context.design().floodsPlants()) {
      floodPlants(context, parts, cleared, emptied);
    }
    context.design().keptWater().stream()
        .filter(at -> !parts.containsKey(at) && !cleared.contains(at) && !emptied.containsKey(at))
        .forEach(at -> emptied.put(at, context.block(at).orElseThrow()));
  }

  /// Claims as water the plants that lose their bed to what the plan writes.
  private static void floodPlants(
      StructureContext context,
      Map<Position, BlockState> set,
      Set<Position> cleared,
      Map<Position, BlockState> emptied) {
    var written = new TreeMap<Position, BlockState>(ORDER);
    cleared.forEach(at -> written.put(at, AIR));
    written.putAll(emptied);
    written.putAll(set);
    KeepOut keepOut = context.design().keepOut();
    Predicate<Position> stays = at -> set.containsKey(at) || context.carried().contains(at);
    GroundCover.losingTheirBed(context::block, written, stays.or(keepOut::keeps))
        .forEach(at -> emptied.put(at, WATER));
  }

  /// Whether a cell held something before the structure that it may clear.
  private static boolean holdsGround(StructureContext context, Position at) {
    return replaceable(context, at) && !air(context.block(at).orElseThrow());
  }

  private static boolean alreadyThere(BlockState left, BlockState now) {
    return air(left)
        ? air(now)
        : now.block().equals(left.block()) && now.property("level", "0").equals("0");
  }

  private static boolean hidVegetation(
      StructureContext context, StructureRecord record, Position at) {
    return record.owns(at)
        && context
            .block(at)
            .filter(state -> NaturalGround.vegetation().contains(state.block()))
            .isPresent();
  }
}
