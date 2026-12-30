package urban_infrastructure.authoring;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.CheckBore;
import urban_infrastructure.authoring.check.CheckClearance;
import urban_infrastructure.authoring.check.CheckConduit;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckMembers;
import urban_infrastructure.authoring.check.CheckReport;

/// One element of a kind of structure, read and ready for the shared solve of [StructureSolver]. A
/// kind writes one subclass, which holds what its design asks and says where it differs from the
/// other kinds. It reads the ground from the world that the solve hands it, which is the world as
/// it was before the structure. Where the element carries another, each cell of that element's deck
/// that it holds in its formation reads there as its block and as no ground.
///
/// Every method but [#lay], [#require], [#claim] and [#summary] only answers, and may be asked more
/// than once.
///
/// The methods that are neither public nor protected are asked of the kinds of this component only.
/// A method of another component with the name and parameters of one of them is never called.
public abstract class StructureDesign {
  /// Starts a design.
  protected StructureDesign() {}

  /// The word for the kind in a reason, such as `wall` in "The wall dyke cannot be planned".
  protected abstract String word();

  /// What the solved file is bound to, which the kind's lowerer computes in the same way.
  protected abstract SolvedInputs inputs();

  /// The line the structure follows.
  protected abstract StructureLine line();

  /// The boxes the structure may not touch.
  protected abstract KeepOut keepOut();

  /// The box the structure stays inside, which comes from the design and not from the cells laid,
  /// so that the check can find a layout wrong. Every cell that the structure sets is in it.
  protected abstract Box declared();

  /// Lays the type out over the ground. The solve asks once, before anything that takes the layout.
  ///
  /// @throws earthworks.authoring.Refusal when it cannot be built as it is written
  protected abstract TypeLayout lay();

  /// Makes [#lay] drop the joints with the structures that this one meets, and says whether there
  /// are any. A solve that stops is made again without them, which tells whether they are why.
  boolean setApart() {
    return false;
  }

  /// The stop of a solve that only the joints brought about, with where they are and what helps.
  Stopped atJoint(Stopped stopped) {
    return stopped;
  }

  /// What the kind says of a solve that passed, for review. The solve adds after it the stations
  /// that ends given as positions resolved to, and then what [#checked] gives.
  ///
  /// @param felled the lowest log of each tree that the solve fells
  protected abstract String summary(TypeLayout layout, List<Position> felled);

  /// What the summary ends with: nothing, unless the kind lists the rows of the check that ran. A
  /// sentence here starts with a space.
  ///
  /// @param report what the check found, with the rows that ran
  protected String checked(CheckReport report) {
    return "";
  }

  /// The kind's own refusals, asked of the cells that the Engine lowers the layout to, after the
  /// keep boxes and before anything of the world is changed.
  ///
  /// @throws earthworks.authoring.Refusal when the layout may not be built
  protected void require(TypeLayout layout, Lowered lowered) {}

  /// Asks of an earthwork that fits the structure what the kind wants of it. The solve then adds a
  /// claim on every cell that the structure holds or gives back.
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {}

  /// What Studio draws of the structure, asked of a solve that passed. The solved file carries it
  /// and nothing is built from it. [SolvedDrawing#NONE] draws nothing.
  protected SolvedDrawing drawing(TypeLayout layout, Lowered lowered) {
    return SolvedDrawing.NONE;
  }

  /// [#drawing(TypeLayout,Lowered)] for a kind that also draws what it asks of an earthwork.
  ///
  /// @param formation the formation that the solve saves
  SolvedDrawing drawing(TypeLayout layout, Lowered lowered, ByteBuffer formation) {
    return drawing(layout, lowered);
  }

  // The rest no kind of another component can say yet.

  /// The world to survey, including anything the kind reads as already built.
  SnapshotWorld survey(SnapshotWorld before) {
    return before;
  }

  /// The cells that other elements built, which the check takes for no ground.
  Set<Position> builtByOthers() {
    return Set.of();
  }

  /// What the kind finds out about the ground before anything is laid, where that changes what it
  /// covers. The solve asks once, and a kind that answers true has its deck worked out again.
  ///
  /// @throws earthworks.authoring.Refusal when it cannot be found out
  boolean prepare(StructureContext context) {
    return false;
  }

  /// The edits of the design that the solution offers with its files. The solve asks once, of a
  /// design that passed.
  ///
  /// @throws earthworks.authoring.Refusal when an edit that the kind wants cannot be offered
  List<DesignEdit> edits() {
    return List.of();
  }

  /// The boxes in which the structure holds up the element it carries, to be saved.
  List<Box> carried(TypeLayout layout) {
    return layout.carried();
  }

  /// The sentence that names the stations of ends that the design gives as positions, as
  /// [StructureLine#positionsTold] words it, empty where neither is.
  String positionsTold(Element structure) {
    return line().positionsTold(structure);
  }

  /// The ids of blocks that a structure of this kind takes as it takes natural ground, beyond what
  /// Earthworks and the site's `extra_natural` list. They do not bear a support.
  List<String> alsoNatural() {
    return List.of();
  }

  /// The ids of blocks, beyond natural ground, that the ground history of this kind lets it write
  /// over: those of [#alsoNatural], and the plants it gives back.
  List<String> replaces() {
    return alsoNatural();
  }

  /// Whether the plan takes a two-block plant, which the structure covers one half of, without
  /// keeping it, told by the other half. Such a plant stands where an earthwork is asked to put
  /// ground, or to keep part of it clear.
  boolean givesUp(Position half) {
    return false;
  }

  /// Whose rows the check runs. The others ask for what only a kind of this component can give.
  CheckKind check() {
    return CheckKind.STRUCTURE;
  }

  /// The roadways that the structure passes over, each with the height that stays clear over it.
  List<CheckClearance> roads() {
    return List.of();
  }

  /// What tells the first block that each claim of the formation names, from those that the record
  /// would name, for a kind that knows better at some cells. A claim says what an earthwork puts
  /// back.
  Optional<UnaryOperator<Map<Position, BlockState>>> firstBlocks() {
    return Optional.empty();
  }

  /// Marks what the structure keeps empty as kept open, for a kind that may claim such a cell as
  /// owed. It is asked after the claims, since only a held cell can be kept open.
  void keepOpen(StructureFormation formation, Lowered lowered) {}

  /// Whether to claim a cell as owed, which gives way to any other structure that holds the cell or
  /// gives it back. It is asked after [#firstBlocks] has told the blocks.
  boolean owes(Position at) {
    return false;
  }

  /// The blocks of other elements of the site that the structure may write over as its own, such as
  /// those of a conduit that it joins.
  Set<Position> shared() {
    return Set.of();
  }

  /// Cells that the plan takes beside what the record knows of: blocks of another element that the
  /// structure clears, with no ground to give back there later.
  List<SolvedCell> taken(StructureContext context) {
    return List.of();
  }

  /// Why there is no layout to lay, where the kind knows before [#lay], with every cause at once.
  Optional<Stopped> stopped() {
    return Optional.empty();
  }

  /// The refusals that come before the keep boxes.
  void requireLaid(TypeLayout layout, Lowered lowered) {}

  /// Why the laid structure may not be built, where the kind knows only once it sees all the cells.
  Optional<Stopped> stoppedAsLaid(Lowered lowered) {
    return Optional.empty();
  }

  /// The layout with what the kind adds once it sees what the Engine lowers the layout to, or the
  /// same layout.
  ///
  /// @param clearing the blocks of the world that the plan of that layout takes
  /// @throws earthworks.authoring.Refusal when nothing that it could add would do
  TypeLayout closed(TypeLayout layout, Lowered lowered, Supplier<Set<Position>> clearing) {
    return layout;
  }

  /// The blocks of the carried deck that the element it carries stands on the ground, for the
  /// check.
  Set<Position> carriedGrounded() {
    return Set.of();
  }

  /// The kind's own rule on water.
  ///
  /// @param filled the cells of parts that the game would fill with water
  void requireWater(Lowered lowered, Set<Position> filled) {}

  /// The member that a refusal about the whole structure points at.
  StopSubject source() {
    return line().source();
  }

  /// Whether a block that another element's plan built stays when what it stands on goes, though it
  /// is natural ground by its name. A structure that keeps a carried road off itself needs no such
  /// rule.
  boolean sparesOthers() {
    return false;
  }

  /// What a person can do about a water source that the structure would let pour out.
  ///
  /// @param part whether a part of the structure makes it, not the clearing of a block
  String spillAdvice(boolean part) {
    return "Move the " + word() + (part ? ", or use a kit of full blocks." : ".");
  }

  /// Whether an element that is applied with the structure fills a cell, as a dam fills the cells
  /// beside its spillway.
  boolean filledByAnother(Position at) {
    return false;
  }

  /// Whether a channel takes over an old waterway cell in this plan.
  boolean takenByChannel(Position at) {
    return false;
  }

  /// Whether a source under a released waterway was built by a fitting earthwork.
  boolean dugChannelSource(Position at) {
    return false;
  }

  /// Whether the lower channel has moved away from a former source and its bank.
  boolean beyondChannelBank(Position at) {
    return false;
  }

  /// Whether game water is meant to run through the structure once it is built. A source that stood
  /// before it in a cell where water now flows is then given back.
  boolean hasWaterway() {
    return false;
  }

  /// Whether water is meant to run into a cell once the structure is built, so that a new source
  /// beside it is no spill.
  boolean waterway(Position at) {
    return false;
  }

  /// Whether game water is meant to run through a cell of [#emptied] once the structure is built.
  /// The solved file sets such a cell as air of the waterway role, which water may be in.
  boolean runsThrough(Position at) {
    return waterway(at);
  }

  /// Whether water that falls or flows is meant to get to a cell once the structure is built with
  /// what is applied with it, so that a block may turn it that way.
  boolean carriesWater(Position at) {
    return runsThrough(at);
  }

  /// What the check is told of the laid structure.
  CheckMembers members(TypeLayout layout) {
    return layout.members();
  }

  /// The deck of the element the structure carries. The shared solve works it out for every kind,
  /// so that none can leave it out. A kind of this package that has read it for its own design
  /// hands that over.
  ///
  /// @throws earthworks.authoring.Refusal when the host or the stretch of it cannot be read
  CarriedDeck.Cells carriedDeck(Problem problem) {
    return problem.element().has(StructureMembers.CARRIES.name())
        ? CarriedDeck.cells(problem, StructureLine.read(problem))
        : CarriedDeck.Cells.NONE;
  }

  /// The columns that a deck has to cover and those that no deck may be in, for a kind of check
  /// that asks about a deck.
  DeckColumns deckColumns(TypeLayout layout, Lowered lowered) {
    return DeckColumns.NONE;
  }

  /// The cells among [#emptied] that the record claims though they are empty already, so that what
  /// comes to stand there is read as the structure's.
  List<Position> heldEmpty() {
    return List.of();
  }

  /// The cells of water that stand where the structure lets water through. The record claims each
  /// with the block that is in it, so the plan writes nothing there.
  List<Position> keptWater() {
    return List.of();
  }

  /// Whether a water plant that loses its bed is water that the structure holds from then on, and
  /// comes back when the structure lets the cell go.
  boolean floodsPlants() {
    return false;
  }

  /// Whether water may run through the structure's cells once it is built.
  boolean runsWater() {
    return false;
  }

  /// The forms that the Engine lays for the layout with these cells: its one sweep and the cells,
  /// or whatever else the kind's lowerer gives for the same solved file.
  List<Form> forms(TypeLayout layout, List<SolvedCell> cells) {
    return StructureForms.forms(layout.line().sweep(), cells);
  }

  /// The cells beyond those it sets that the structure needs free of trees and plants.
  List<Position> headroom() {
    return List.of();
  }

  /// The cells beyond those it sets that the structure keeps empty once it is laid, such as the
  /// bore of a tunnel. The solve clears the natural ground in them, and gives it back once the
  /// structure no longer keeps them empty.
  List<Position> emptied() {
    return List.of();
  }

  /// The refusals that need more than the layout and its cells: what the structure's own history
  /// and the carried deck say. They come after [#require].
  void requireSite(
      StructureContext context, StructureRecord record, TypeLayout layout, Lowered lowered) {}

  /// The blocks that the structure gives way to, each with what the solve reads there. The solve is
  /// made again with them shown so, the same before and after their element is built.
  Map<Position, BlockState> givesWayTo() {
    return Map.of();
  }

  /// The elements that stand within the structure, in an order that does not change. Where a block
  /// of theirs stops the solve, the structure may take their blocks back, see [Followers#passes].
  Set<Name> standingWithin() {
    return Set.of();
  }

  /// Those of [#standingWithin] that the design takes out.
  Set<Name> leaving() {
    return Set.of();
  }

  /// Blocks of elements that follow the structure which its layout looked at, though no stop tells
  /// of them. The solve is made again without them.
  List<Position> followerBlocksMet() {
    return List.of();
  }

  /// Whether the solve may take over the cells that an element that follows the structure built in.
  boolean takesFromFollowers() {
    return true;
  }

  /// Settles the protection that the kind proposes, from the finished blocks. The solve calls it
  /// before [#bore] and [#edits], which tell of it.
  void protect(Lowered lowered) {}

  /// What a tunnel asks of its clear space, for a check of its kind.
  Optional<CheckBore> bore() {
    return Optional.empty();
  }

  /// What the structure asks of its cells beside its clear space, which only a conduit does.
  Optional<CheckConduit> conduit() {
    return Optional.empty();
  }

  /// The waters below the structure, each with the height that stays clear over it.
  List<CheckClearance> water(Lowered lowered) {
    return List.of();
  }

  /// The columns that a deck has to cover, and those that no deck may be in.
  record DeckColumns(Set<Position> covered, Set<Position> open) {
    static final DeckColumns NONE = new DeckColumns(Set.of(), Set.of());
  }
}
