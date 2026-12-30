package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.authoring.check.CheckBore;

/// The shafts of a conduit, from its roof to the ground as it was before the conduit, each with its
/// cover level with the ground and, where the type names one, a ladder.
final class ConduitShafts {
  /// The blocks over a cover that have to be free to stand on it.
  private static final int HEADROOM = 2;

  private static final String PART_TAG = "conduit";

  private static final Position ORIGIN = new Position(0, 0, 0);

  private final Problem problem;
  private final SnapshotWorld before;

  /// The blocks of the crossed elements that are not ground, with whose each is.
  private final Map<Position, Name> theirs;

  private final Predicate<String> natural;
  private final Kit kit;
  private final ConduitDesign design;

  /// The blocks of the shafts' clear spaces, their walls, the parts set in them and the blocks over
  /// their covers.
  private final List<Position> clear = new ArrayList<>();

  /// The blocks of the walls, and of the floor under what reaches past the passage.
  private final List<Position> walls = new ArrayList<>();

  private final Map<Position, Part> parts = new LinkedHashMap<>();
  private final List<Position> over = new ArrayList<>();
  private final List<Built> built = new ArrayList<>();

  /// What one shaft has of the conduit's own.
  ///
  /// @param clear its clear space
  /// @param cover its cover
  /// @param ladder the blocks from the floor to the cover that its ladder takes, none without one
  record Built(List<Position> clear, List<Position> cover, List<Position> ladder) {}

  ConduitShafts(
      Problem problem,
      StructureCrossings.Crossed crossed,
      Predicate<String> natural,
      Kit kit,
      ConduitDesign design) {
    this.problem = problem;
    this.before = crossed.world();
    this.theirs = crossed.theirs();
    this.natural = natural;
    this.kit = kit;
    this.design = design;
  }

  List<Position> clear() {
    return clear;
  }

  List<Position> walls() {
    return walls;
  }

  Map<Position, Part> parts() {
    return parts;
  }

  List<Position> over() {
    return over;
  }

  List<Built> built() {
    return built;
  }

  /// Works out one shaft: the blocks of it that are the conduit's and no other's.
  ///
  /// @param network who owns each block
  /// @param lining the blocks that the conduit lines, to hang a ladder on
  /// @throws Refusal when the shaft cannot come up there
  void add(ConduitShape.Shaft shaft, ConduitNetwork network, Predicate<Position> lining) {
    long top = surface(shaft);
    int cleared = clear.size();
    Name name = design.name();
    for (Position at : shaft.inside(top - 1)) {
      if (network.clearOwner(at).filter(name::equals).isPresent()) {
        clear.add(at);
      }
    }
    for (Position at : shaft.around(top - 1)) {
      if (network.liningOwner(at).filter(name::equals).isPresent()) {
        walls.add(at);
      }
    }
    for (Position at : shaft.under()) {
      if (network.shaftFloor(at).filter(name::equals).isPresent()) {
        walls.add(at);
      }
    }
    cover(shaft, top);
    var cover = parts.keySet().stream().filter(at -> at.y() == top && shaft.over(at)).toList();
    var rungs =
        design.type().ladder().map(ladder -> ladder(shaft, ladder, top, lining)).orElse(List.of());
    built.add(new Built(List.copyOf(clear.subList(cleared, clear.size())), cover, rungs));
  }

  /// The height of the ground over a shaft, which its cover lies level with: that of the highest
  /// natural rock or soil of the column the ladder stands in, among the blocks that are no crossed
  /// element's.
  private long surface(ConduitShape.Shaft shaft) {
    long x = shaft.ladder().x();
    long z = shaft.ladder().z();
    for (long y = problem.bounds().max().y(); y >= shaft.bottom(); y--) {
      var at = new Position(x, y, z);
      if (!theirs.containsKey(at)
          && StructureBlocks.block(before, at).filter(this::ground).isPresent()) {
        return y;
      }
    }
    var top = new Position(x, shaft.bottom(), z);
    throw refuse(
        "has no ground over its roof to come up in, at "
            + StructureBlocks.told(top)
            + ". Move the shaft to another station or the line deeper.",
        top);
  }

  private boolean ground(BlockState state) {
    return CheckBore.covers(state)
        && natural.test(state.block())
        && !VanillaTraits.logs().contains(state.block())
        && !VanillaTraits.leaves().contains(state.block());
  }

  private void cover(ConduitShape.Shaft shaft, long top) {
    Part part = part(design.type().cover(), shaft.facing(), "shaft_cover");
    for (long z = shaft.minZ(); z < shaft.minZ() + shaft.size(); z++) {
      for (long x = shaft.minX(); x < shaft.minX() + shaft.size(); x++) {
        var at = new Position(x, top, z);
        parts.put(at, part);
        requireNobodys(at);
        for (long up = 1; up <= HEADROOM; up++) {
          var above = new Position(x, top + up, z);
          requireNobodys(above);
          requireFree(above);
          over.add(above);
        }
      }
    }
  }

  /// Stops where a crossed element has a block of its own at a cover or over it, built or not.
  private void requireNobodys(Position at) {
    Name whose = theirs.get(at);
    if (whose != null) {
      String block = StructureBlocks.block(before, at).map(BlockState::block).orElseThrow();
      throw comesUpIn(block + " of " + whose.text(), at);
    }
  }

  private Refusal comesUpIn(String what, Position at) {
    return refuse(
        "would come up in the "
            + what
            + " at "
            + StructureBlocks.told(at)
            + ". Move the shaft to another station.",
        at);
  }

  /// Stops where something that nobody may take stands over a cover.
  private void requireFree(Position at) {
    Optional<BlockState> there = StructureBlocks.block(before, at);
    Optional<String> block = there.map(BlockState::block);
    boolean built =
        there.filter(CheckBore::covers).isPresent() && !natural.test(block.orElseThrow());
    boolean wet = block.filter(SupportBlocks.WATER::contains).isPresent();
    if (built || wet) {
      throw comesUpIn(block.orElseThrow(), at);
    }
  }

  /// The ladder, from the floor to the cover, on each block whose wall is lined. Gives the blocks
  /// that it has to take to reach.
  private List<Position> ladder(
      ConduitShape.Shaft shaft, Name name, long top, Predicate<Position> lining) {
    Part part = part(name, shaft.facing(), "ladder");
    var rungs = new ArrayList<Position>();
    for (long y = shaft.floor(); y < top; y++) {
      Position at = shaft.rung(y);
      rungs.add(at);
      Position behind = shaft.behind(y);
      if (walls.contains(behind) || lining.test(behind)) {
        parts.put(at, part);
      }
    }
    return rungs;
  }

  /// The block at the origin of a part of the kit, turned to face the way of the shaft.
  private Part part(Name name, Side facing, String member) {
    if (!kit.hasPart(name)) {
      throw new Refusal(missing(name, member), StructureBlocks.around(design.line().stations()))
          .at(new StopSubject(design.typeName(), new Name(member)));
    }
    Map<Position, Part> cells =
        kit.part(name, (_, state) -> Optional.of(Part.of(StructureRoles.FIXTURE, PART_TAG, state)));
    Box site = problem.bounds();
    var middle =
        new Position(
            Math.floorDiv(site.min().x() + site.max().x(), 2),
            Math.floorDiv(site.min().y() + site.max().y(), 2),
            Math.floorDiv(site.min().z() + site.max().z(), 2));
    var stamp =
        new Form.Stamp(new Anchor.At(middle), Kit.turns(facing), Map.of(ORIGIN, cells.get(ORIGIN)));
    if (problem.lower(List.of(stamp)) instanceof Lowered lowered
        && lowered.cells().containsKey(middle)) {
      return lowered.cells().get(middle).part().orElseThrow();
    }
    throw refuse(
        "cannot set the part " + name.text() + " of the kit: the Engine does not turn it.",
        design.line().stations().getFirst());
  }

  /// What a kit without a part of a shaft is told. A kit without the cover of the types was made
  /// before there were conduits.
  private String missing(Name part, String member) {
    String said = "The kit " + kit.name().text();
    String type = design.typeName().text();
    if (ConduitType.older(kit)) {
      return said
          + " is older than the conduit kind and has no part "
          + part.text()
          + ", which "
          + type
          + " takes for "
          + member
          + " of a conduit's shaft. Copy that part, and the other parts of a shaft, from a shipped"
          + " kit of this version.";
    }
    return said
        + " has no part "
        + part.text()
        + ", which the type "
        + type
        + " names for a conduit's shaft.";
  }

  private Refusal refuse(String what, Position at) {
    return new Refusal(
            "A shaft of the conduit " + design.name().text() + " " + what, new Box(at, at))
        .at(new StopSubject(design.name(), urban_infrastructure.Conduit.SHAFTS.name()));
  }
}
