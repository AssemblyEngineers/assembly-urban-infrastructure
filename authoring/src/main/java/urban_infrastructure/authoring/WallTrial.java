package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Wall;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;
import urban_infrastructure.authoring.check.StructureCheck;

/// Tries a wall on the found line. Here x counts stations and z measures distance to the right. The
/// wall's own layout and water rules run before the independent check.
public final class WallTrial {
  private WallTrial() {}

  /// The proposed type, kit, path and the world without the wall, in trial coordinates.
  public record Proposal(
      Name name,
      Map<String, String> members,
      Kit kit,
      List<Position> corners,
      Function<Position, String> world,
      Predicate<String> rock,
      Predicate<String> natural,
      Box site) {
    /// A trial on an open site around a synthetic wall.
    public Proposal(
        Name name,
        Map<String, String> members,
        Kit kit,
        List<Position> corners,
        Function<Position, String> world,
        Predicate<String> rock,
        Predicate<String> natural) {
      this(
          name,
          members,
          kit,
          corners,
          world,
          rock,
          natural,
          new Box(
              new Position(-512, StructureBlocks.WORLD_BOTTOM, -512),
              new Position(corners.getLast().x() + 512, 383, 512)));
    }
  }

  /// The cells of the wall, or the first reason the wall cannot be built.
  public record Result(Map<Position, BlockState> cells, Optional<String> reason) {}

  /// Tries the proposal, with the defaults of a wall that carries nothing.
  public static Result run(Proposal proposal) {
    try {
      return build(proposal);
    } catch (Refusal refusal) {
      return refused(refusal.stopped().stops().getFirst().reason());
    }
  }

  private static Result refused(String reason) {
    return new Result(Map.of(), Optional.of(reason));
  }

  /// Read the same members as a solve and use the wall's own step placement for a line top.
  private static Result build(Proposal proposal) {
    var fields =
        TypeFields.of(proposal.site(), proposal.name(), ProposedType.of(proposal.members()));
    var type = StructureType.of(TypeReader.read(fields, proposal.name(), StructureType.Kind.WALL));
    return build(proposal, type);
  }

  /// The same trial with a type already read from the site's library.
  static Result build(Proposal proposal, StructureType type) {
    var line = TrialLine.of(proposal.name(), proposal.corners());
    var site = proposal.site();
    var wall = type.spec().requiredWall();
    var roles = new TypeRoles(Wall.BODY, Wall.SURFACE, Wall.EDGE, Wall.FIXTURE);
    var choices = TypeRequest.Choices.none();
    if (wall.topLine()) {
      var walk = Supports.walked(line, StraightLowering::lower, roles);
      line = WallDesign.stepped(line, wall, choices.maxStep(), walk);
      line.requireTopSteps(WallDesign.top(line, wall, walk), choices.maxStep());
    }

    var world = new Bare(proposal);
    var check = world.check();
    var support =
        new SnapshotSupportWorld(
            world, check.bears(), check.firm(), check.natural(), at -> false, check.bottom());
    var terrain =
        new WallTerrain(
            support,
            world::kind,
            site,
            WallLayout.above(wall, choices),
            wall.holdsWater(),
            wall.facesBack(),
            Map.of());
    var keepOut = new KeepOut(proposal.name(), List.of(), List.of());
    var request =
        new TypeRequest(
                line,
                StraightLowering::lower,
                proposal.kit(),
                terrain,
                roles,
                TypeDeck.none(),
                choices,
                Optional.empty())
            .keeping(keepOut);
    var layout = TypeLayout.lay(type, request);
    var lowered = (Lowered) StraightLowering.lower(layout.forms());
    var wallSite =
        new WallSite(
            proposal.name(),
            type,
            request,
            world,
            OptionalLong.empty(),
            world::kind,
            open -> List.of());
    return checked(wallSite, site, layout, lowered, check);
  }

  /// A wall holding water has to seal under its top and at its ends. A dry wall must not dam it.
  private static Result checked(
      WallSite wall, Box site, TypeLayout layout, Lowered lowered, CheckWorld world) {
    var members = layout.members();
    var kind = CheckKind.WALL;
    if (wall.type().spec().requiredWall().holdsWater()) {
      var seal =
          WallSeal.of(
              wall,
              layout,
              lowered,
              () -> {
                try {
                  dry(wall, layout, lowered);
                  return true;
                } catch (Refusal refusal) {
                  return false;
                }
              },
              Set.of());
      members = seal.checked(members);
      kind = CheckKind.HOLDING_WALL;
    } else {
      dry(wall, layout, lowered);
    }

    var request =
        new CheckRequest(
            kind,
            wall.request().keepOut().orElseThrow(),
            lowered.cells(),
            Set.of(),
            site,
            world,
            List.of(),
            List.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of());
    var report = StructureCheck.run(request, members);
    if (!report.failures().isEmpty()) {
      var failure = report.failures().getFirst();
      return refused("The wall would fail the check " + failure.row() + ". " + failure.sentence());
    }

    var cells = new LinkedHashMap<Position, BlockState>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().isPresent() && !Closing.air(cell.part().orElseThrow())) {
            cells.put(at, cell.state());
          }
        });
    return new Result(cells, Optional.empty());
  }

  private static void dry(WallSite wall, TypeLayout layout, Lowered lowered) {
    WallWater.requireNoDam(wall, layout.wallReturns(), lowered, 2 * layout.wallWidth());
  }

  /// The survey has the site's ground tables and the water beside the wall.
  private record Bare(Proposal proposal) implements SnapshotWorld {
    private CheckWorld check() {
      return new CheckWorld(
          this,
          proposal.natural(),
          proposal.rock(),
          StructureBlocks.WORLD_BOTTOM,
          SupportWorld.firmBlocksOf(proposal.rock(), NaturalGround.soil()::contains));
    }

    private NaturalGround.Kind kind(BlockState state) {
      var block = state.block();
      if (proposal.rock().test(block)) {
        return NaturalGround.Kind.ROCK;
      }
      if (NaturalGround.soil().contains(block)) {
        return NaturalGround.Kind.SOIL;
      }
      return NaturalGround.vegetation().contains(block)
          ? NaturalGround.Kind.VEGETATION
          : NaturalGround.Kind.NONE;
    }

    @Override
    public String block(int x, int y, int z) {
      return proposal.world().apply(new Position(x, y, z));
    }

    @Override
    public BlockState blockState(int x, int y, int z) {
      return new BlockState(block(x, y, z), Map.of());
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
      return false;
    }

    @Override
    public String biome(int x, int y, int z) {
      return "minecraft:plains";
    }
  }
}
