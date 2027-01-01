package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.authoring.check.CheckBore;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;
import urban_infrastructure.authoring.check.StructureCheck;

/// Lay and check a tunnel on the survey's straight line. In the trial's own coordinates the line
/// runs east and the offset to the right increases south.
public final class TunnelTrial {
  private TunnelTrial() {}

  /// The proposed type and the settings of the tunnel, including the mouths found in the box.
  public record Proposal(
      Name name,
      Map<String, String> members,
      Kit kit,
      List<Position> corners,
      Optional<Name> section,
      boolean near,
      boolean far,
      Function<Position, String> world,
      Predicate<String> rock,
      Predicate<String> natural,
      Box site) {}

  /// The blocks of the layout or the reason it could not be built.
  public record Result(Map<Position, BlockState> cells, Optional<String> reason) {}

  /// Read the proposed members with the same reader as a solve.
  public static Result run(Proposal proposal) {
    return run(proposal, at -> {});
  }

  /// Report the cells that the drawn lining actually won after the layout settles overlaps.
  /// Fittings and ribs that replace a section cell keep their own orientation.
  public static Result run(Proposal proposal, Consumer<Position> drawnLining) {
    try {
      for (int i = 1; i < proposal.corners().size(); i++) {
        Position from = proposal.corners().get(i - 1);
        Position to = proposal.corners().get(i);
        long rise = Math.abs(to.y() - from.y());
        long run = to.x() - from.x();
        if (rise * 6 > run) {
          return refused(
              "The path climbs or falls "
                  + rise
                  + " in "
                  + run
                  + ", steeper than the default max_grade of 1/6.");
        }
      }
      var fields =
          TypeFields.of(proposal.site(), proposal.name(), ProposedType.of(proposal.members()));
      var type =
          StructureType.of(TypeReader.read(fields, proposal.name(), StructureType.Kind.TUNNEL));
      return build(proposal, type, drawnLining);
    } catch (Refusal refusal) {
      return refused(refusal.stopped().stops().getFirst().reason());
    } catch (LaidLine.Unlayable failure) {
      return refused("The path cannot be laid. " + failure.getMessage());
    }
  }

  private static Result refused(String reason) {
    return new Result(Map.of(), Optional.of(reason));
  }

  /// Use the tunnel's own layout, including the ground a headwall must reach.
  static Result build(Proposal proposal, StructureType type) {
    return build(proposal, type, at -> {});
  }

  private static Result build(
      Proposal proposal, StructureType type, Consumer<Position> drawnLining) {
    var line = TrialLine.of(proposal.name(), proposal.corners());
    var world = new Bare(proposal);
    var check =
        new CheckWorld(
            world,
            proposal.natural(),
            proposal.rock(),
            StructureBlocks.WORLD_BOTTOM,
            SupportWorld.firmBlocksOf(proposal.rock(), NaturalGround.soil()::contains));
    var support =
        new SnapshotSupportWorld(
            world, check.bears(), check.firm(), check.natural(), at -> false, check.bottom());
    var terrain = new WallTerrain(support, world::kind, proposal.site(), 0, false, false, Map.of());
    var roles =
        new TypeRoles(
            StructureRoles.BODY,
            StructureRoles.SURFACE,
            StructureRoles.EDGE,
            StructureRoles.FIXTURE);
    var choices =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            proposal.section());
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
    var layout = TypeLayout.lay(type, request, new TunnelEnds(proposal.near(), proposal.far()));
    var lowered = (Lowered) StraightLowering.lower(layout.forms());
    var bore = bore(type, request, layout, lowered);
    if (bore.covered().stream().anyMatch(column -> column.top() > proposal.site().max().y())) {
      return refused(
          "The tunnel needs ground over its roof above the top of the assembly. Move the "
              + "line deeper.");
    }
    var tests =
        new CheckRequest(
            CheckKind.TUNNEL,
            keepOut,
            lowered.cells(),
            new LinkedHashSet<>(layout.clear()),
            proposal.site(),
            check,
            List.of(),
            List.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Optional.of(bore),
            Set.of());
    return checked(tests, layout, lowered, proposal.section().isPresent(), drawnLining);
  }

  /// Use the same independent rows as a solve and retain the non-air cells of the layout.
  private static Result checked(
      CheckRequest tests,
      TypeLayout layout,
      Lowered lowered,
      boolean section,
      Consumer<Position> drawnLining) {
    var report = StructureCheck.run(tests, layout.members());
    if (!report.failures().isEmpty()) {
      var failure = report.failures().getFirst();
      return refused(
          "The tunnel would fail the check "
              + failure.row()
              + ". "
              + failure.sentence()
              + " First at "
              + failure.cells().getFirst());
    }

    var cells = new LinkedHashMap<Position, BlockState>();
    String lining = PartClasses.tag(PartClasses.LINING);
    String odd = Emitter.odd(lining);
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().isPresent() && !Closing.air(cell.part().orElseThrow())) {
            cells.put(at, cell.state());
            String tag = cell.part().orElseThrow().tag();
            if (section && (tag.equals(lining) || tag.equals(odd))) {
              drawnLining.accept(at);
            }
          }
        });
    return new Result(cells, Optional.empty());
  }

  /// A straight run passes each clear column once. The check gets the actual clear space, the way
  /// out at each end and the same portal cover as the solve.
  private static CheckBore bore(
      StructureType type, TypeRequest request, TypeLayout layout, Lowered lowered) {
    var line = request.line();
    var tunnel = type.spec().requiredTunnel();
    long width = TunnelPortals.width(request, tunnel);
    var taken = new LinkedHashSet<Position>();
    var columns = new ArrayList<CheckBore.Column>();
    for (Position at : layout.clear()) {
      if (taken.add(new Position(at.x(), 0, at.z()))) {
        long floor = line.stations().get(Math.toIntExact(at.x())).y() + 1;
        columns.add(new CheckBore.Column(new Position(at.x(), floor, at.z()), floor, floor, 0));
      }
    }
    var walk = Supports.walked(line, StraightLowering::lower, request.roles());
    var portals =
        layout.mouths().stream()
            .map(mouth -> TunnelPortalCover.of(mouth, tunnel, line, walk, taken, width))
            .toList();
    var mouths = List.of(mouth(layout, line, -1), mouth(layout, line, 1));
    var covered =
        type.method().equals("covered")
            ? covered(lowered, type.minCover())
            : List.<CheckBore.Covered>of();
    var road =
        new CheckBore.Road(
            line.stations(), line.first(), line.last(), Closing.reach(width), layout.sides());
    return new CheckBore(
        columns,
        tunnel.clearHeight(),
        mouths,
        width + 2,
        type.minCover(),
        Set.of(),
        covered,
        road,
        Set.of(),
        portals);
  }

  private static CheckBore.Mouth mouth(TypeLayout layout, StructureLine line, int sign) {
    var end = Closing.end(line, sign < 0 ? line.first() : line.last(), sign);
    var way =
        layout.mouths().stream()
            .filter(mouth -> mouth.sign() == sign)
            .findFirst()
            .map(TunnelMouth::way)
            .orElse(Set.of());
    return new CheckBore.Mouth(end.at(), end.dx(), end.dz(), way);
  }

  /// A covered tunnel asks the earthwork to restore at least the required depth above the roof. A
  /// portal stands outside that cover.
  private static List<CheckBore.Covered> covered(Lowered lowered, long least) {
    var tops = new LinkedHashMap<Position, Long>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (!TunnelPortals.portal(cell)) {
            tops.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max);
          }
        });
    return tops.entrySet().stream()
        .map(entry ->
            new CheckBore.Covered(
                entry.getKey(),
                entry.getValue() + least,
                1,
                0,
                java.util.stream.LongStream.rangeClosed(
                        entry.getValue() + 1, entry.getValue() + least)
                    .boxed()
                    .toList(),
                true,
                false))
        .toList();
  }

  /// A view of the captured ground with the surveyed structure removed.
  private record Bare(Proposal proposal) implements SnapshotWorld {
    private NaturalGround.Kind kind(BlockState state) {
      if (proposal.rock().test(state.block())) {
        return NaturalGround.Kind.ROCK;
      }
      return NaturalGround.soil().contains(state.block())
          ? NaturalGround.Kind.SOIL
          : NaturalGround.Kind.NONE;
    }

    @Override
    public String block(int x, int y, int z) {
      if (y > proposal.site().max().y() || y < proposal.site().min().y()) {
        throw new IllegalStateException("outside the captured height");
      }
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
