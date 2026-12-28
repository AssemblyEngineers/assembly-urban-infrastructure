package urban_infrastructure.authoring;

import java.util.List;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;

/// The stations of a road that its other tunnels are to take. The design says which, so the answer
/// is the same before and after they are built.
///
/// A solve cannot read the type of another tunnel. So a bored one counts from where its design
/// starts it, though it may leave the first stations to its approach. Its own summary says so.
record TunnelNeighbors(List<StretchEnds.Stations> stretches) {
  TunnelNeighbors {
    stretches = List.copyOf(stretches);
  }

  /// @param line the line of the solved tunnel, over all of its road
  static TunnelNeighbors of(Problem problem, StructureLine line) {
    Name carries = StructureMembers.CARRIES.name();
    Element tunnel = problem.element();
    if (!tunnel.has(carries)) {
      return new TunnelNeighbors(List.of());
    }
    Name road = tunnel.element(carries);
    return new TunnelNeighbors(
        problem.peers(Tunnel.KIND).stream()
            .filter(other -> other.has(carries) && other.element(carries).equals(road))
            .filter(other -> !TakeOut.removed(other))
            .flatMap(other -> StretchEnds.asked(other, line.stations()).stream())
            .toList());
  }

  /// Whether another tunnel is to take a station. One whose own solve refuses its ends is not, nor
  /// is one that the design takes out.
  boolean cover(int station) {
    return stretches.stream().anyMatch(stretch -> stretch.cover(station));
  }
}
