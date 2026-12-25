package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What the shared solve hands a kind as the world before it, over a road that is 5 wide at height
/// 64 with stone up to its deck. A kind of another component reads it as the built-in ones do.
final class HostBlocksTest {
  private static final Position HELD = new Position(10, 64, 0);
  private static final Position NOT_HELD = new Position(11, 64, 0);
  private static final Position UNDER = new Position(10, 63, 0);
  private static final Position BESIDE = new Position(10, 64, 3);
  private static final Position GIVING_BACK = new Position(12, 64, 0);
  private static final Position OWED = new Position(13, 64, 0);

  private static BridgeSite site() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (_, _) -> 64;
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    return site;
  }

  private static void claim(BridgeSite site, Consumer<Formation.Builder> claims) {
    var formation = Formation.builder();
    claims.accept(formation);
    var bytes = new ByteArrayOutputStream();
    try {
      formation.writeTo(bytes);
    } catch (IOException impossible) {
      throw new UncheckedIOException(impossible);
    }
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));
  }

  /// The blocks at some cells of the world that a kind is given to read.
  private static List<String> read(BridgeSite site, Position... cells) {
    var read = new ArrayList<String>();
    var solver =
        new StructureSolver((_, before) -> {
          for (Position at : cells) {
            read.add(block(before, at));
          }
          throw new Refusal("Read.", new Box(HELD, HELD));
        });
    assertInstanceOf(Stopped.class, solver.solve(site.problem(), null));
    return read;
  }

  private static String block(SnapshotWorld world, Position at) {
    return world.block((int) at.x(), (int) at.y(), (int) at.z());
  }

  @Test
  void readsTheCellsOfTheDeckThatTheHostHoldsAsItsBlockAndNoOther() {
    BridgeSite site = site();
    var stone = new BlockState("minecraft:stone", Map.of());
    // The claim of the first column runs on under the deck, and one claim lies beside the deck.
    claim(
        site,
        formation -> {
          formation.hold(10, 0, 63, 64, stone);
          formation.hold(10, 3, 64, 64, stone);
          formation.giveBack(12, 0, 64, 64, stone);
          formation.owe(13, 0, 64, 64, stone);
        });

    assertEquals(
        List.of(
            "minecraft:barrier",
            "minecraft:stone",
            "minecraft:stone",
            "minecraft:stone",
            "minecraft:stone",
            "minecraft:stone"),
        read(site, HELD, NOT_HELD, UNDER, BESIDE, GIVING_BACK, OWED));
  }

  @Test
  void readsTheWorldUnderAHostThatKeepsNoFormation() {
    assertEquals(List.of("minecraft:stone"), read(site(), HELD));
  }

  /// The host need not be built over the cell: it may hold stone, air or what the host has laid.
  @Test
  void readsAHeldCellAlikeWhateverIsThere() {
    BridgeSite site = site();
    var air = new BlockState("minecraft:air", Map.of());
    claim(site, formation -> formation.hold(10, 0, 64, 64, air));
    List<String> over = new ArrayList<>();

    for (String there : List.of("minecraft:stone", "minecraft:air", "minecraft:gray_concrete")) {
      site.blocks.put(HELD, there);
      over.addAll(read(site, HELD));
    }

    assertEquals(List.of("minecraft:barrier", "minecraft:barrier", "minecraft:barrier"), over);
  }

  /// A chest or a sign that stands where the host is to lay its deck goes with the block.
  @Test
  void aHeldCellHasNoBlockEntity() {
    BridgeSite site = site();
    var air = new BlockState("minecraft:air", Map.of());
    claim(site, formation -> formation.hold(10, 0, 64, 64, air));

    SnapshotWorld over = HostBlocks.over(site.problem(), new Chests());

    assertEquals(
        List.of(false, true),
        List.of(over.hasBlockEntity(10, 64, 0), over.hasBlockEntity(11, 64, 0)));
  }

  /// A world with a chest in every cell.
  private static final class Chests implements SnapshotWorld {
    @Override
    public String block(int x, int y, int z) {
      return "minecraft:chest";
    }

    @Override
    public BlockState blockState(int x, int y, int z) {
      return new BlockState("minecraft:chest", Map.of());
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
      return true;
    }

    @Override
    public String biome(int x, int y, int z) {
      return "minecraft:plains";
    }
  }
}
