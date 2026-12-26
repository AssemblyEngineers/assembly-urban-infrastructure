package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.space.Position;

/// An element that a structure can carry or cross, such as a road, as the structures of this
/// component read it. It has the members of a host, which the README lists: `line`, `radius` and an
/// odd `width`. A solver of another component reads one to work with its line, its own element
/// included:
///
/// ```java
/// Host road = Host.read(problem, problem.named(problem.element().element(OVER)));
/// Position at = road.line().stations().get(12);
/// ```
///
/// Stations count from the start of the line, and each has the height of the deck's surface there,
/// with the steps of a climbing line placed as the structures that carry or cross the element place
/// them.
public final class Host {
  private final Element element;
  private final StructureLine line;
  private final long width;
  private final List<Position> surface;

  private Host(Element element, StructureLine line, long width, List<Position> surface) {
    this.element = element;
    this.line = line;
    this.width = width;
    this.surface = surface;
  }

  /// Reads an element of a solve as a host.
  ///
  /// @param problem the solve
  /// @param element the solve's target, or an element that the target names, which `problem.named`
  ///   gives
  /// @throws Refusal when the element cannot be read as a host of this site. The stop names no
  ///   member, so a caller that took the element's name from a member adds it with `Refusal.at`
  public static Host read(Problem problem, Element element) {
    Objects.requireNonNull(problem, "a host is read for a solve");
    Objects.requireNonNull(element, "a host is read from an element");
    HostLine read;
    try {
      read = HostLine.read(problem.bounds(), element);
    } catch (HostLine.Refusal refused) {
      throw new Refusal(refused.getMessage(), problem.bounds());
    }

    List<Position> stations = read.stations();
    var line =
        new StructureLine(
            read.corners(),
            read.radii(),
            read.line(),
            stations,
            0,
            stations.size() - 1,
            new StopSubject(element.name(), HostLine.LINE));
    return new Host(element, line, element.integer(HostLine.WIDTH), read.roadway());
  }

  /// The whole line, from station 0 to the last. Its `source` is the element's member `line`. A
  /// structure that covers a stretch of it has the same parts with its own first and last station.
  /// The heights are the host's, so it is not passed to [StructureLine#stepped], which places the
  /// steps of a deck of one's own.
  public StructureLine line() {
    return line;
  }

  /// The width of the deck in blocks, an odd number.
  public long width() {
    return width;
  }

  /// The blocks of the deck's surface in order of x, then z, then y, as
  /// [Supports.Below.Kind#ROADWAY] takes them. A column under one pass of the line has one block,
  /// at the height of the station nearest to it. A column under several, where the line passes over
  /// itself or bends sharply, has a block at the height of each.
  public List<Position> surface() {
    return surface;
  }

  /// The blocks of the deck that the element claims as held in its formation, in order. They are
  /// its own, whatever stands there before and after it is built, so a solver counts them among
  /// what the site owns, as in `SupportWorld.of(problem.world(), ground, claimed::contains,
  /// bottom)`. It is empty for an element that keeps no formation or that was never solved.
  ///
  /// The deck is one block thick, as a structure that carries the element takes it.
  public Set<Position> claimed() {
    Set<Position> held = HostBlocks.held(element, CarriedDeck.whole(line, width));
    return Collections.unmodifiableSet(new TreeSet<>(held));
  }
}
