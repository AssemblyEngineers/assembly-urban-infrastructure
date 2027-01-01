package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;

/// The protection that a tunnel's solve proposes around its bore: a box named after the tunnel, and
/// the elements that it lets through.
final class TunnelGuard {
  private static final Name FITS = new Name("fits");

  private static final Name ON = new Name("on");

  /// The tag of a part of a lining or a rib, whose ranks are above a portal's and up to a rib's.
  private static final Pattern RANK = Pattern.compile("t(\\d{1,9})c?x?");

  private TunnelGuard() {}

  /// The box around the clear space and every block of the lining and its ribs, with nothing added
  /// to any side and cut to the site. It is straight, so around a slanted or curved line it also
  /// takes in blocks that are no part of the tunnel.
  ///
  /// @param clear the clear space that the layout made
  /// @param laid the blocks that the Engine lowers the tunnel to
  static Box box(Collection<Position> clear, Map<Position, LoweredCell> laid, Box site) {
    var held = new ArrayList<>(clear);
    laid.forEach((at, cell) -> {
      if (lining(cell)) {
        held.add(at);
      }
    });
    long x0 = Long.MAX_VALUE;
    long y0 = Long.MAX_VALUE;
    long z0 = Long.MAX_VALUE;
    long x1 = Long.MIN_VALUE;
    long y1 = Long.MIN_VALUE;
    long z1 = Long.MIN_VALUE;
    for (Position at : held) {
      x0 = Math.min(x0, at.x());
      y0 = Math.min(y0, at.y());
      z0 = Math.min(z0, at.z());
      x1 = Math.max(x1, at.x());
      y1 = Math.max(y1, at.y());
      z1 = Math.max(z1, at.z());
    }
    return new Box(
        new Position(
            Math.max(site.min().x(), x0),
            Math.max(site.min().y(), y0),
            Math.max(site.min().z(), z0)),
        new Position(
            Math.min(site.max().x(), x1),
            Math.min(site.max().y(), y1),
            Math.min(site.max().z(), z1)));
  }

  private static boolean lining(LoweredCell cell) {
    var part = cell.part();
    if (part.isEmpty() || part.get().role().spatialClass() != SpatialClass.BODY) {
      return false;
    }
    var tag = RANK.matcher(part.get().tag());
    if (!tag.matches()) {
      return false;
    }
    int rank = Integer.parseInt(tag.group(1));
    return rank > PartClasses.PORTAL && rank <= PartClasses.RIB;
  }

  /// The names that the protection of a tunnel lets through besides the tunnel's own, which the
  /// Engine lists first by itself. A protection holds every other element out of the plan, so the
  /// list has the elements that build with the tunnel, which the tunnel names or which name it, and
  /// the elements that already have blocks in the box, so that accepting a tunnel never stops what
  /// stands there.
  ///
  /// @param tunnel the tunnel's name, which is left out
  /// @param with the elements that the tunnel names and those that name it
  /// @param standing the elements that built a block that stands in the box
  /// @return each once, in the order of the names
  static List<Name> allowed(Name tunnel, Collection<Name> with, Collection<Name> standing) {
    return allowed(Optional.of(tunnel), with, standing);
  }

  private static List<Name> allowed(
      Optional<Name> tunnel, Collection<Name> with, Collection<Name> standing) {
    var allowed = new TreeSet<Name>(Comparator.comparing(Name::text));
    allowed.addAll(with);
    allowed.addAll(standing);
    tunnel.ifPresent(allowed::remove);
    return List.copyOf(allowed);
  }

  /// The same allowance for an unnamed tunnel. No new element can yet name it.
  static Set<Name> allowedForNew(Problem problem, Box box, List<Supports.Below> crossed) {
    var with = new ArrayList<Name>();
    with.add(problem.element().element(StructureMembers.CARRIES.name()));
    crossed.forEach(road -> with.add(road.name()));
    return new LinkedHashSet<>(allowed(Optional.empty(), with, standing(problem, box)));
  }

  private static List<Name> standing(Problem problem, Box box) {
    return problem.builders(cells(box)).values().stream().map(Builder::element).toList();
  }

  /// The edit that the solution of a tunnel with `guard` offers: its protection brought up to date,
  /// or taken out where the tunnel says `none`. A tunnel without `guard` offers none and is not
  /// asked about here.
  ///
  /// @param box the box to protect, empty where the tunnel says `none`
  /// @throws Refusal when the protection's name is that of an element that the solve knows of
  static List<DesignEdit> edits(Problem problem, Optional<Box> box) {
    Name tunnel = problem.element().name();
    Name name = name(tunnel);
    if (box.isEmpty()) {
      return List.of(new DesignEdit.RemoveGuard(name));
    }
    List<Name> allows = allowed(tunnel, building(problem), standing(problem, box.get()));
    if (allows.contains(name)) {
      throw new Refusal(
              "The tunnel "
                  + tunnel.text()
                  + " cannot propose its protection, since "
                  + name.text()
                  + " is the name of an element of the assembly. Rename that element, or "
                  + "take guard out"
                  + " of the tunnel.",
              box.get())
          .at(new StopSubject(tunnel, Tunnel.GUARD.name()));
    }
    return List.of(new DesignEdit.GuardBox(name, box.get(), Optional.empty(), allows));
  }

  /// What the review says of the protection, a sentence that starts with a space.
  static String told(Name tunnel, Box box) {
    Position min = box.min();
    Position max = box.max();
    return " The protection "
        + name(tunnel).text()
        + " covers the bore and its lining, a box of "
        + (max.x() - min.x() + 1)
        + " by "
        + (max.y() - min.y() + 1)
        + " by "
        + (max.z() - min.z() + 1)
        + " blocks from "
        + StructureBlocks.told(min)
        + " to "
        + StructureBlocks.told(max)
        + ". It stays when the tunnel is deleted, and a plan then stops until it is deleted too or"
        + " no longer allows "
        + tunnel.text()
        + ".";
  }

  private static Name name(Name tunnel) {
    return new Name(tunnel.text() + "_guard");
  }

  /// The elements that the tunnel names and those that name it. The solve is stale once another
  /// element comes to name it.
  private static List<Name> building(Problem problem) {
    Element structure = problem.element();
    var with = new ArrayList<Name>();
    Name carries = StructureMembers.CARRIES.name();
    if (structure.has(carries)) {
      with.add(structure.element(carries));
    }
    Name crosses = Tunnel.CROSSES.name();
    if (structure.has(crosses)) {
      for (int i = 0; i < structure.count(crosses); i++) {
        with.add(structure.element(crosses, i));
      }
    }
    for (Name member : List.of(FITS, ON, carries, crosses)) {
      with.addAll(problem.namedBy(member));
    }
    return with;
  }

  private static List<Position> cells(Box box) {
    var cells = new ArrayList<Position>();
    for (long y = box.min().y(); y <= box.max().y(); y++) {
      for (long z = box.min().z(); z <= box.max().z(); z++) {
        for (long x = box.min().x(); x <= box.max().x(); x++) {
          cells.add(new Position(x, y, z));
        }
      }
    }
    return cells;
  }
}
