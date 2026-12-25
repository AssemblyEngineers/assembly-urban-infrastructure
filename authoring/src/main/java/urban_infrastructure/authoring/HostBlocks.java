package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// What the element that a structure carries says in its formation of the cells it builds over.
final class HostBlocks {
  private HostBlocks() {}

  /// The formation of the element that a structure carries. None where it carries nothing, or the
  /// element keeps no formation.
  static Optional<Formation.Decoded> formation(Problem problem) {
    Element structure = problem.element();
    Name carries = StructureMembers.CARRIES.name();
    if (!structure.has(carries)) {
      return Optional.empty();
    }
    Element host = problem.named(structure.element(carries));
    try {
      return Optional.of(Formation.decode(host.dataFile(StructureMembers.FORMATION.name())));
    } catch (IllegalArgumentException | IllegalStateException none) {
      // The element's kind declares no formation, or nothing is saved for it.
      return Optional.empty();
    }
  }

  /// The cells of a carried deck that the host holds. A cell where somebody had built when the host
  /// was solved is not claimed, so it is not among them.
  static Set<Position> held(Problem problem, Set<Position> deck) {
    Set<Position> held = claimed(problem);
    held.retainAll(deck);
    return held;
  }

  /// Every cell that the host's formation claims as held, of its deck or not.
  private static Set<Position> claimed(Problem problem) {
    var cells = new HashSet<Position>();
    List<Formation.Claim> claims =
        formation(problem).map(Formation.Decoded::claims).orElse(List.of());
    for (Formation.Claim claim : claims) {
      if (claim.holding() != Formation.Holding.HELD) {
        continue;
      }
      for (long y = claim.fromY(); y <= claim.toY(); y++) {
        cells.add(new Position(claim.x(), y, claim.z()));
      }
    }
    return cells;
  }
}
