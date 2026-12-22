package urban_infrastructure.authoring;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.SolvedSupport;

/// The solution in `tests/formats/aeui-v1.hex`: a ten-block bridge under a road, with a pier that
/// was moved, one that was left out, a lamp slot, and a former pier's cell that is given back. It
/// uses every section of the format and stands for no real design.
final class SolvedExample {
  static final int REVISION = 3;

  static final Role[] ROLES = {
    role("body", SpatialClass.BODY),
    role("surface", SpatialClass.SURFACE),
    role("edge", SpatialClass.EDGE),
    role("overlay", SpatialClass.OVERLAY),
    role("fixture", SpatialClass.FIXTURE),
    role("ground", SpatialClass.EARTH)
  };

  static final BlockState STONE = new BlockState("minecraft:stone", Map.of());
  static final BlockState BRICKS = new BlockState("minecraft:stone_bricks", Map.of());
  static final BlockState STAIRS =
      new BlockState("minecraft:stone_brick_stairs", Map.of("half", "top", "facing", "north"));

  static final Part BEAM = Part.of(ROLES[0], "b0", BRICKS);
  static final Part RAIL = Part.of(ROLES[2], "c0", STAIRS);
  static final Part GROUND = Part.earth(ROLES[5], "a0", STONE, Firmness.YIELDING);

  private static final Name CHORD = new Name("chord");
  private static final Name RAILING = new Name("railing");

  private SolvedExample() {}

  static Role role(String name, SpatialClass spatialClass) {
    return new Role(new RoleName("urban_infrastructure:" + name), spatialClass, Scope.UNSCOPED);
  }

  static ByteBuffer digest(int octet) {
    var bytes = new byte[32];
    Arrays.fill(bytes, (byte) octet);
    return ByteBuffer.wrap(bytes).asReadOnlyBuffer();
  }

  static SolvedInputs inputs() {
    return new SolvedInputs(new Name("bridge"), digest(0x11))
        .with(new Name("type"), digest(0x22))
        .with(new Name("carries"), digest(0x33))
        .with(new Name("crosses"), 0, digest(0x44))
        .with(new Name("crosses"), 1, digest(0x55))
        .with(new Name("kit"), digest(0x66));
  }

  static ByteBuffer formation() {
    return ByteBuffer.wrap(new byte[] {'A', 'E', 'F', 'M', 1, 0, 0, 0, 0}).asReadOnlyBuffer();
  }

  static SolvedLine line() {
    List<Anchor> path = List.of(at(new Position(100, 70, -20)), at(new Position(109, 70, -20)));
    var chord = new Section(0, -2, -1, BEAM, Optional.of(CHORD));
    var left = new Section(-2, 1, 1, RAIL, Optional.of(RAILING));
    var right = new Section(2, 1, 1, RAIL, Optional.empty());
    var keys =
        List.of(
            new Key(new Place.Station(0), List.of(chord, left, right)),
            new Key(new Place.Station(9), List.of(chord)));
    var slot = new Slot(new Name("lamps"), 0, 1, 4, Optional.of(RAILING));
    var points =
        List.of(
            new SolvedSlotPoint(new Position(100, 72, -22), Side.EAST),
            new SolvedSlotPoint(new Position(104, 72, -22), Side.EAST));
    var brace =
        new Brace(
            new Brace.End(CHORD),
            new Brace.End(RAILING, 0, -1),
            3,
            4,
            1,
            new Brace.Parts(BEAM, RAIL, RAIL, BEAM));
    var sweep =
        new Form.Sweep(
            path,
            List.of(0L, 0L),
            Path.Laying.WALKED,
            List.of(),
            List.of(slot),
            keys,
            List.of(brace));

    var supports =
        List.of(
            SolvedSupport.standing(
                0, "pier", 2, "", new int[] {2, 3}, new int[] {-1, 0}, new int[] {60, 67}),
            SolvedSupport.standing(
                0,
                "pier",
                5,
                "no_bearing",
                new int[] {6, 7},
                new int[] {-1, 0},
                new int[] {58, 67}),
            SolvedSupport.skipped(0, "pier", 8, "over_road"));
    return new SolvedLine(12, 10, sweep, List.of(points), supports);
  }

  /// A line of its own that turns once, in an arc.
  static SolvedLine curvedLine() {
    List<Position> corners =
        List.of(new Position(0, 70, 0), new Position(30, 70, 0), new Position(30, 70, 30));
    List<Anchor> path = List.of(at(corners.get(0)), at(corners.get(1)), at(corners.get(2)));
    List<Long> radii = List.of(0L, 12L, 0L);
    var key = new Key(new Place.Station(0), List.of(new Section(0, 0, BEAM)));
    var sweep =
        new Form.Sweep(
            path, radii, Path.Laying.WALKED, List.of(), List.of(), List.of(key), List.of());
    int stations = new Path(corners, radii).cells(0).size();
    return new SolvedLine(SolvedLine.NO_HOST, stations, sweep, List.of(), List.of());
  }

  private static Anchor at(Position position) {
    return new Anchor.At(position);
  }

  static List<SolvedCell> cells() {
    return List.of(
        new SolvedCell(
            new Position(103, 66, -20),
            new BlockState("minecraft:oak_leaves", Map.of("persistent", "false")),
            null),
        new SolvedCell(new Position(103, 61, -20), BRICKS, GROUND),
        new SolvedCell(new Position(101, 69, -23), null, BEAM));
  }

  static ByteBuffer write() {
    return SolvedWriter.write(REVISION, inputs(), formation(), line(), cells());
  }
}
