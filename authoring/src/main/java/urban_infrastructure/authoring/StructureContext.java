package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// One solve of a structure, as the classes that every kind shares ask of it.
///
/// @param problem the solve
/// @param before the world as it was before the structure, which every read of the ground goes to,
///   with the carried element's block in each cell of its deck that it holds
/// @param ground which blocks are natural ground
/// @param design what the structure's kind gives
/// @param deck the deck of the element the structure carries, worked out once for the solve
record StructureContext(
    Problem problem,
    SnapshotWorld before,
    NaturalGround ground,
    StructureDesign design,
    CarriedDeck.Cells deck) {
  /// @throws earthworks.authoring.Refusal when the carried deck cannot be worked out
  StructureContext(
      Problem problem, SnapshotWorld before, NaturalGround ground, StructureDesign design) {
    this(problem, before, ground, design, design.carriedDeck(problem));
  }

  /// The blocks that the structure takes as natural ground or what grows on it: Earthworks', with
  /// what the site and the kind add.
  Predicate<String> natural() {
    Predicate<String> listed = SupportWorld.naturalBlocks(ground);
    Set<String> also = new LinkedHashSet<>(design.alsoNatural());
    return block -> listed.test(block) || also.contains(block);
  }

  /// The blocks of the whole carried deck, which the structure leaves alone.
  Set<Position> carried() {
    return deck.whole();
  }

  /// Once the opening is laid, leave the host its blocks above the deck there too. They count as
  /// the host's in the survey and clearing, but add no spans to the stretch it carries.
  StructureContext withHostBlocks(TypeLayout layout) {
    Set<Position> above = HostBlocks.above(this, layout.clear());
    if (above.isEmpty()) {
      return this;
    }
    var whole = new LinkedHashSet<>(carried());
    whole.addAll(above);
    return new StructureContext(
        problem,
        HostBlocks.over(before, above),
        ground,
        design,
        new CarriedDeck.Cells(whole, deck.stretch()));
  }

  /// The block that was at a cell before the structure, empty when the snapshot does not hold it.
  Optional<BlockState> block(Position at) {
    return StructureBlocks.block(before, at);
  }

  /// The block that is at a cell now, empty when the snapshot does not hold it.
  Optional<BlockState> captured(Position at) {
    return StructureBlocks.block(problem.world(), at);
  }

  /// The structure as a reason names it first, such as "The wall dyke".
  String subject() {
    return "The " + design.word() + " " + problem.element().name().text();
  }
}
