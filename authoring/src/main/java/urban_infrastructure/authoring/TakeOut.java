package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.VanillaTraits;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.Conduit;
import urban_infrastructure.Lock;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;
import urban_infrastructure.Wall;
import urban_infrastructure.Weir;

/// A structure that the design [takes out][StructureMembers#REMOVE]. It lays nothing, and its
/// [record][StructureRecord#ofTakeOut] gives back what every cell of the structure held before it,
/// by the rules under which a structure that moves gives back the ground where it stood. Only the
/// element's own members are read, so that one whose type or kit is broken or gone can still be
/// taken out. The solved file has no line, and its cells are all that its lowerer gives.
///
/// The kind still decides what the record may write over and whether the blocks of an element that
/// follows are taken over, as it does for a structure that is laid.
final class TakeOut extends StructureDesign {
  private static final Name FITS = new Name("fits");

  private final Optional<Name> kind;
  private final SolvedInputs inputs;
  private final Problem problem;
  private final KeepOut keepOut;
  private final StopSubject source;
  private WaterAt.@Nullable Body lower;

  /// The take-out of the solve's target.
  ///
  /// @param kind the name of the target's kind, empty where its solver does not name it
  /// @param inputs what the kind's lowerer reads the solved file against
  TakeOut(Optional<Name> kind, SolvedInputs inputs, Problem problem) {
    this.kind = kind;
    this.inputs = inputs;
    this.problem = problem;
    this.keepOut = KeepOut.read(problem);
    this.source = new StopSubject(problem.element().name(), StructureMembers.REMOVE.name());
  }

  /// Whether the target carries an element that the design takes out. An element whose kind
  /// declares no [remove][StructureMembers#REMOVE] stands.
  static boolean carriesRemoved(Problem problem) {
    Element target = problem.element();
    Name carries = StructureMembers.CARRIES.name();
    return target.has(carries) && removed(problem.named(target.element(carries)));
  }

  /// Whether an element that another names is taken out, false where its kind has no such member.
  static boolean removed(Element element) {
    try {
      return StructureMembers.removed(element);
    } catch (IllegalArgumentException undeclared) {
      return false;
    }
  }

  /// Gives the answer of a take-out, as [StructureSolver] gives that of a structure it lays.
  ///
  /// @param followers the elements that follow the target, which the plan takes blocks from
  /// @param reached takes what [StructureSolver] has to know to find those elements
  /// @throws earthworks.authoring.Refusal where the ground cannot be given back
  Solution solve(Followers followers, Followers.Met reached) {
    StructureRecord record =
        StructureRecord.ofTakeOut(problem, replaces(), is(Wall.KIND), is(Weir.KIND));
    if (is(Weir.KIND)) {
      record.checkSpread(Set.of());
    }
    var context = new StructureContext(problem, record.before(), NaturalGround.read(problem), this);
    reached.problem = problem;
    reached.replaces = replaces();
    reached.design = this;
    reached.ground = takesFromFollowers() ? context.ground() : null;

    var nothing = new Lowered(Map.of(), Map.of());
    // Which cells the plan empties does not depend on where its water is, and it has to be known
    // for that. A record of its own takes what this finds.
    StructureChanges dry =
        StructureChanges.of(
            context,
            StructureRecord.ofTakeOut(problem, replaces(), is(Wall.KIND), is(Weir.KIND)),
            nothing,
            Set.of());
    StructureWater.Water water =
        StructureWater.of(context::block, record, nothing, dry.cells(), Map.of(), _ -> false);
    StructureChanges changes = StructureChanges.of(context, record, nothing, water.flooded());
    water.spill().ifPresent(spill -> StructureWater.refuseSpill(context, spill));

    // No rows and no openings: an earthwork that fits the structure finds only the cells that are
    // given back.
    ByteBuffer formation = formation(record);
    List<SolvedCell> cells = changes.cells().stream().map(followers::guarded).toList();
    ByteBuffer file =
        SolvedWriter.write(
            StructureSolver.REVISION,
            inputs,
            formation,
            (SolvedLine) null,
            cells,
            List.of(),
            SolvedDrawing.NONE);
    String summary =
        summary(changes.cells())
            + StructureBlocks.unsupported(Reread.captured(problem), changes.unsupported())
            + StructureBlocks.kept(problem.world(), changes.kept());
    return StructureSolver.solution(summary, file, formation, record.encode(file), edits());
  }

  /// The protection that a tunnel's own solve proposed goes with the tunnel. It names the tunnel,
  /// so the plan would stop at it once the element is deleted.
  @Override
  List<DesignEdit> edits() {
    return is(Tunnel.KIND) && problem.element().has(Tunnel.GUARD.name())
        ? TunnelGuard.edits(problem, Optional.empty())
        : List.of();
  }

  private String summary(List<SolvedCell> cells) {
    String taken = "Takes out the " + word() + " " + source.element().text() + ": ";
    List<String> dependents = is(Conduit.KIND) ? ConduitDesign.dependents(problem) : List.of();
    long blocks = goingBack(cells);
    if (!dependents.isEmpty()) {
      String change =
          blocks == 0
              ? "there is nothing to give back."
              : blocksGoing(blocks) + " back to what was there before it.";
      return taken
          + change
          + " Keep "
          + source.element().text()
          + " with remove = yes, its solved files and its store while "
          + String.join(", ", dependents)
          + (dependents.size() == 1 ? " stands. It may" : " stand. They may")
          + " still need the blocks this conduit built.";
    }
    if (blocks == 0) {
      return taken + "there is nothing to give back, and the element can be deleted.";
    }
    return taken
        + blocksGoing(blocks)
        + " back to what was there before it. Once the plan is applied and one more solve writes"
        + " nothing, the element can be deleted.";
  }

  /// The number of cells of a solved file that change the block that they expect.
  static long goingBack(List<SolvedCell> cells) {
    return cells.stream().filter(TakeOut::changes).count();
  }

  static String blocksGoing(long blocks) {
    return blocks == 1 ? "1 block goes" : blocks + " blocks go";
  }

  /// Whether a cell of the solved file changes the block that it expects.
  private static boolean changes(SolvedCell cell) {
    return cell.part() == null
        ? !SupportBlocks.AIR.contains(requireNonNull(cell.expected()).block())
        : !cell.part().content().equals(cell.expected());
  }

  /// The formation of what is taken out: the cells of the record, without rows or openings.
  static ByteBuffer formation(StructureRecord record) {
    var formation = Formation.builder();
    record.claim(formation);
    var payload = new ByteArrayOutputStream();
    try {
      formation.writeTo(payload);
    } catch (IOException impossible) {
      throw new UncheckedIOException("Unable to encode the structure's formation", impossible);
    }
    return ByteBuffer.wrap(payload.toByteArray());
  }

  /// As the structure that it takes out, of which only its own members are read.
  @Override
  boolean hasWaterway() {
    Element taken = problem.element();
    return is(Weir.KIND)
        || is(Lock.KIND) && taken.has(Lock.GATES.name()) && taken.choice(Lock.GATES.name()) == 1;
  }

  /// A dam that is taken out may still hold cells that an unapplied take-out of its weir claimed.
  @Override
  Set<Name> standingWithin() {
    return is(Wall.KIND) ? Spillway.naming(problem, problem.element().name()) : Set.of();
  }

  private boolean is(Name other) {
    return kind.filter(other::equals).isPresent();
  }

  /// The lower channel may have moved in this solve. The applied receipt says who built the source
  /// beneath the old fall, even where the new channel no longer reaches.
  @Override
  boolean dugChannelSource(Position at) {
    if (!is(Weir.KIND) || !problem.element().has(Weir.LOWER.name())) {
      return false;
    }
    Builder builder = problem.builders(List.of(at)).get(at);
    return builder != null && problem.namedBy(FITS).contains(builder.element());
  }

  /// Earthworks lines the four sides of each column in the new footprint. At its bank the old fall
  /// can give ground back at once. Beyond it the earthwork also restores the old bed.
  @Override
  boolean beyondChannelBank(Position at) {
    if (lower == null) {
      lower = WaterAt.body(problem, Weir.LOWER.name());
    }
    long x = at.x();
    long z = at.z();
    return !lower.covers(at)
        && !lower.covers(new Position(x - 1, 0, z))
        && !lower.covers(new Position(x + 1, 0, z))
        && !lower.covers(new Position(x, 0, z - 1))
        && !lower.covers(new Position(x, 0, z + 1));
  }

  @Override
  protected String word() {
    return kind.map(Name::text).orElse("structure");
  }

  @Override
  protected SolvedInputs inputs() {
    return inputs;
  }

  @Override
  protected KeepOut keepOut() {
    return keepOut;
  }

  @Override
  protected StructureLine line() {
    throw new IllegalStateException("A structure that is taken out has no line");
  }

  @Override
  protected Box declared() {
    throw new IllegalStateException("A structure that is taken out lays nothing");
  }

  @Override
  protected TypeLayout lay() {
    throw new IllegalStateException("A structure that is taken out lays nothing");
  }

  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    throw new IllegalStateException("A structure that is taken out lays nothing");
  }

  @Override
  StopSubject source() {
    return source;
  }

  @Override
  CarriedDeck.Cells carriedDeck(Problem problem) {
    return CarriedDeck.Cells.NONE;
  }

  @Override
  boolean sparesOthers() {
    return true;
  }

  @Override
  List<String> alsoNatural() {
    return is(Tunnel.KIND) || is(Conduit.KIND) ? TunnelStructure.ALSO_NATURAL : List.of();
  }

  @Override
  List<String> replaces() {
    return is(Tunnel.KIND) || is(Lock.KIND) || is(Conduit.KIND)
        ? Stream.concat(alsoNatural().stream(), VanillaTraits.foliage().stream().sorted()).toList()
        : List.of();
  }

  @Override
  boolean takesFromFollowers() {
    return !is(Lock.KIND);
  }

  @Override
  String spillAdvice(boolean part) {
    return "Put a block where it would pour out, then solve again.";
  }
}
