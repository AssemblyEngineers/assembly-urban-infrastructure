package urban_infrastructure.authoring;

import java.util.List;
import java.util.Optional;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;
import urban_infrastructure.authoring.check.CheckBore;

/// Where the portals of a tunnel stand. A bored end is left out from the end of the line to the
/// first station that has the cover the tunnel asks for, and the portal stands there. Every other
/// end is the end of the line. An end gets its portal where it is open: onto the stations that were
/// left out, where the carried road runs on into the open, or where a person could walk out of it.
///
/// The station and the last of these are read from the world as it was before the tunnel, which
/// holds the ground in the tunnel's own cells. A later solve finds the same station: a cut approach
/// only lowers the ground that was too thin already, and [TunnelApproach] holds the ground over
/// what is built.
final class TunnelPortals {
  private TunnelPortals() {}

  /// The stations that a tunnel is built over, and what stands at its ends.
  ///
  /// @param first the first station that is built
  /// @param last the last one
  /// @param ends the ends that get the type's portal
  /// @param nearCollar whether the first station is a collar's, which stands a block out of the
  ///   ground and has no cover
  /// @param farCollar the same for the last
  record Stretch(int first, int last, TunnelEnds ends, boolean nearCollar, boolean farCollar) {
    /// The stretch as the design writes it, before the ground is looked at.
    static Stretch written(StructureLine line) {
      return new Stretch(line.first(), line.last(), TunnelEnds.NEITHER, false, false);
    }

    /// Whether a station, counted from the first that is built, is a collar's.
    boolean collar(int station) {
      return nearCollar && station == 0 || farCollar && station == last - first;
    }
  }

  /// Whether a cell is of a portal and nothing else of the tunnel.
  static boolean portal(LoweredCell cell) {
    String tag = PartClasses.tag(PartClasses.PORTAL);
    return cell.part()
        .filter(part -> part.tag().equals(tag) || part.tag().equals(Emitter.odd(tag)))
        .isPresent();
  }

  /// The same line with another stretch.
  static StructureLine along(StructureLine line, int first, int last) {
    return new StructureLine(
        line.corners(), line.radii(), line.line(), line.stations(), first, last, line.source());
  }

  /// Finds the stations that are built and the ends that get a portal.
  ///
  /// @param written the line with the stretch that the design gives
  /// @param type the type as the tunnel lays it
  /// @param crossed the roadways that the tunnel passes under
  /// @throws earthworks.authoring.Refusal when the type cannot be laid along the line at all
  static Stretch of(
      StructureContext context,
      StructureLine written,
      TypeRequest request,
      StructureType type,
      long minCover,
      List<Supports.Below> crossed) {
    TypeSpec.Tunnel tunnel = type.spec().tunnel();
    int first = written.first();
    int last = written.last();
    var covered = new Span(first, last);
    // A covered end is the end of the line, since its earthwork gives the cover, and a type that
    // is either covers each station without it.
    if (type.method().equals("bored")) {
      var probe = new Probe(context, written, request, type.flush(), minCover, crossed);
      // A cross-section of a slanted or curved line spans about this many stations, so the edge of
      // the cover is ragged over them.
      covered = covered(probe, covered, width(request, tunnel) + 2);
    }
    int near = covered.near();
    int far = covered.far();
    StructureLine found = along(written, near, far);
    var ends =
        new TunnelEnds(
            near > first || open(context, found, tunnel, near, -1),
            far < last || open(context, found, tunnel, far, 1));
    boolean nearCollar = tunnel.collar() && near > first;
    boolean farCollar = tunnel.collar() && far < last;
    return new Stretch(
        nearCollar ? near - 1 : near, farCollar ? far + 1 : far, ends, nearCollar, farCollar);
  }

  /// The part of a bored line that is built: from the first station at each end from which the
  /// cover is there. What is left is laid by itself and looked at again, since its ribs and its
  /// ends stand elsewhere than the whole line's. A line that never has the cover is built whole,
  /// and stops as it did.
  ///
  /// @param ragged how many stations past one with the cover a thin one still belongs to the
  ///   approach, and past which thin cover stops the tunnel
  private static Span covered(Probe probe, Span line, long ragged) {
    Span span = line;
    while (true) {
      Optional<long[]> cover = probe.cover(span.near(), span.far());
      if (cover.isEmpty()) {
        return span;
      }
      Span left = inner(cover.get(), span, probe.minCover(), ragged);
      if (left.equals(span) || left.near() > left.far()) {
        return span;
      }
      span = left;
    }
  }

  /// A span without the thin stations at its ends.
  private static Span inner(long[] cover, Span span, long minCover, long ragged) {
    int near = span.near();
    int far = span.far();
    for (int station = near; station <= far && station <= near + ragged; station++) {
      if (cover[station - span.near()] < minCover) {
        near = station + 1;
      }
    }
    for (int station = far; station >= near && station >= far - ragged; station--) {
      if (cover[station - span.near()] < minCover) {
        far = station - 1;
      }
    }
    return new Span(near, far);
  }

  /// The clear width of a tunnel, as its layout takes it.
  static long width(TypeRequest request, TypeSpec.Tunnel tunnel) {
    return tunnel
        .clearWidth()
        .orElse(request.deck() instanceof TypeDeck.Carried carried ? carried.width() : 1);
  }

  /// The way out of an end, a block along x, z or both.
  static Position out(StructureLine line, int station, int sign) {
    Closing.End end = Closing.end(line, station, sign);
    long x = Math.abs(end.dx());
    long z = Math.abs(end.dz());
    return new Position(
        x * 2 > z ? Long.signum(end.dx()) : 0, 0, z * 2 > x ? Long.signum(end.dz()) : 0);
  }

  /// Whether a tunnel can be walked out of at an end: the road that it carries runs on there and no
  /// other tunnel takes it from there, or neither of the two blocks straight ahead of the line,
  /// from the floor up, is solid natural ground. An end that faces ground is buried, and a portal
  /// there would be of no use. A fence or a post before a mouth is not ground.
  ///
  /// Where the road runs on the ground is not looked at. It is rock before the road's cutting is
  /// built and air after it, so a portal that went by it would come with the second solve and
  /// rebuild what stands.
  private static boolean open(
      StructureContext context, StructureLine line, TypeSpec.Tunnel tunnel, int station, int sign) {
    int next = station + sign;
    if (next >= 0 && next < line.stations().size()) {
      return !goesOn(context.problem(), line, next);
    }
    Position out = out(line, station, sign);
    Position end = line.stations().get(station);
    for (long up = 1; up <= Math.min(2, tunnel.clearHeight()); up++) {
      var at = new Position(end.x() + out.x(), end.y() + up, end.z() + out.z());
      Optional<BlockState> there = context.block(at);
      if (there.isEmpty()
          || CheckBore.covers(there.get()) && context.natural().test(there.get().block())) {
        return false;
      }
    }
    return true;
  }

  /// Whether another tunnel carries the same road over a station. The design answers it, so it
  /// holds before either tunnel is built.
  private static boolean goesOn(Problem problem, StructureLine line, int station) {
    Name carries = StructureMembers.CARRIES.name();
    Name road = problem.element().element(carries);
    return problem.peers(Tunnel.KIND).stream()
        .filter(other -> other.has(carries) && other.element(carries).equals(road))
        .anyMatch(other -> StretchEnds.covers(other, line.stations(), station));
  }

  private record Span(int near, int far) {}

  /// The cover of a stretch of the line, laid with flush ends.
  private record Probe(
      StructureContext context,
      StructureLine written,
      TypeRequest request,
      StructureType flush,
      long minCover,
      List<Supports.Below> crossed) {
    /// The cover at each station from the first, empty where the Engine does not lower the layout.
    Optional<long[]> cover(int first, int last) {
      StructureLine stretch = along(written, first, last);
      TypeLayout layout = TypeLayout.lay(flush, request.along(stretch), TunnelEnds.NEITHER);
      if (!(context.problem().lower(layout.forms()) instanceof Lowered lowered)) {
        return Optional.empty();
      }
      var survey = new TunnelSurvey(context, stretch, null, crossed, layout.clear(), lowered);
      return Optional.of(survey.profile(minCover).cover());
    }
  }
}
