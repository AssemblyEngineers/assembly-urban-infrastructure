package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.DesignLink;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;
import urban_infrastructure.Wall;

/// Checks a new carried tunnel for the solver of its host.
public final class TypeTunnel {
  private TypeTunnel() {}

  /// An element overhead and the columns where it asks for its own ground. A column at height 0
  /// counts for every surface of this element there, including where it crosses itself.
  ///
  /// @param below a [Supports.Below.Kind#ROADWAY] element and its surface cells at their actual
  ///   heights. A tunnel can cross only an element with a line
  /// @param onGround the columns on the element's own ground. An empty set means nowhere, as for a
  ///   deck carried throughout or an element with no readable formation. An empty optional means
  ///   the caller does not know. The check then refuses only where the element is overhead of the
  ///   tunnel or a way in
  public record Crossing(Supports.Below below, Optional<Set<Position>> onGround) {
    /// Copies the columns in position order and checks that each is a column of this element.
    ///
    /// @throws IllegalArgumentException if the crossing is not a roadway or a standing column is
    ///   not at height 0 under a surface cell
    public Crossing {
      Objects.requireNonNull(below);
      if (below.kind() != Supports.Below.Kind.ROADWAY) {
        throw new IllegalArgumentException(
            "A tunnel can cross only an element with a line, and "
                + below.name().text()
                + " was given as "
                + below.kind()
                + ".");
      }
      onGround =
          onGround.map(columns -> {
            var surfaces = new TreeSet<Position>();
            for (Position cell : below.cells()) {
              surfaces.add(StructureCrossings.column(cell));
            }
            var ordered = new TreeSet<>(columns);
            if (!surfaces.containsAll(ordered)) {
              throw new IllegalArgumentException(
                  "Each column on ground must be at height 0 under a cell of "
                      + below.name().text()
                      + ".");
            }
            return Collections.unmodifiableSortedSet(ordered);
          });
    }
  }

  /// The proposed tunnel has no keeps, clear width or cover overrides. The caller reads the type,
  /// kit, host and crossings through its own problem, including any proposed edits to the host.
  ///
  /// Use the eight-argument constructor and [#guardingBore()] or [#withMaxGrade(Rational)] for the
  /// choices the tunnel writes. The full constructor changes as choices are added.
  ///
  /// @param type the tunnel type
  /// @param stretch the whole host line with the inclusive stations requested for the tunnel
  /// @param kit the kit that the tunnel will use
  /// @param before the recorded world before this tunnel. Show the blocks that crossed elements
  ///   write off their surfaces as far as the caller knows them. The tunnel's own solve reads those
  ///   blocks as standing even before they are built. Without them the trial answer is provisional
  ///   for unbuilt elements
  /// @param carriedCells all cells held by the proposed host, including walks and steps
  /// @param crossings the elements overhead, with the columns where each stands on its own ground
  /// @param width the actual odd width of the proposed host, even when it is unchanged
  /// @param roles the caller's roles for the Engine's lowering. These label trial cells only. The
  ///   spatial classes are those of the tunnel, and the names never decide whether it fits
  /// @param guardBore whether the tunnel explicitly asks for `guard = bore`
  /// @param maxGrade the proposed limit on each written leg, 0 for a level line
  public record Question(
      StructureType type,
      StructureLine stretch,
      Kit kit,
      SnapshotWorld before,
      Set<Position> carriedCells,
      List<Crossing> crossings,
      long width,
      TypeRoles roles,
      boolean guardBore,
      Rational maxGrade) {
    /// Copies the proposed cells in natural position order and the crossings in written order.
    public Question {
      Objects.requireNonNull(type);
      Objects.requireNonNull(stretch);
      Objects.requireNonNull(kit);
      Objects.requireNonNull(before);
      Objects.requireNonNull(roles);
      Objects.requireNonNull(maxGrade);
      if (width < 1 || width % 2 == 0) {
        throw new IllegalArgumentException("A tunnel needs an odd, positive host width.");
      }
      carriedCells = Collections.unmodifiableSortedSet(new TreeSet<>(carriedCells));
      crossings = List.copyOf(crossings);
      if (type.kind() != StructureType.Kind.TUNNEL) {
        throw new IllegalArgumentException("A tunnel check needs a tunnel type.");
      }
    }

    /// Asks about a tunnel without a bore guard.
    public Question(
        StructureType type,
        StructureLine stretch,
        Kit kit,
        SnapshotWorld before,
        Set<Position> carriedCells,
        List<Crossing> crossings,
        long width,
        TypeRoles roles) {
      this(
          type,
          stretch,
          kit,
          before,
          carriedCells,
          crossings,
          width,
          roles,
          false,
          StructureMembers.DEFAULT_MAX_GRADE);
    }

    /// Uses the grade written on the proposed tunnel. A negative limit refuses the trial.
    public Question withMaxGrade(Rational limit) {
      return new Question(
          type, stretch, kit, before, carriedCells, crossings, width, roles, guardBore, limit);
    }

    /// Asks for the bore guard as well.
    public Question guardingBore() {
      return new Question(
          type, stretch, kit, before, carriedCells, crossings, width, roles, true, maxGrade);
    }
  }

  /// The first refusal or the passage that fits.
  public sealed interface Answer permits Fits, Refused {}

  /// The effective ends in whole-line station numbers, the cells kept clear including the
  /// entrances, and the existing elements that the guard must allow, including the host. Without a
  /// bore guard `allows` is empty. The caller adds any new earthwork that must build with the
  /// tunnel, or names the tunnel in that earthwork's `fits`.
  public record Fits(int first, int last, Set<Position> clear, Set<Name> allows) implements Answer {
    /// Copies the cells in natural position order and the names in text order.
    public Fits {
      clear = Collections.unmodifiableSortedSet(new TreeSet<>(clear));
      var names = new TreeSet<Name>(Comparator.comparing(Name::text));
      names.addAll(allows);
      allows = Collections.unmodifiableSortedSet(names);
    }
  }

  /// The tunnel's first stop, as a builder would read it, and its station on the whole line. The
  /// first requested station stands for a refusal of the stretch as a whole.
  public record Refused(String reason, int station) implements Answer {}

  /// The exact incoming questions about structures that carry this host. A caller that adds
  /// matching structures predicts once per question with all the new matches, including those whose
  /// own trial did not ask it. A question with no new matches needs no prediction. The tunnel trial
  /// asks these questions. Two new structures that meet each other are judged together only in
  /// their own solves.
  public static List<DesignLink> neighbors(Element host) {
    var ends =
        List.of(
            StructureMembers.FROM.name(),
            StructureMembers.TO.name(),
            StructureMembers.FROM_AT.name(),
            StructureMembers.TO_AT.name());
    return List.of(Bridge.KIND, Tunnel.KIND, Wall.KIND).stream()
        .map(kind ->
            new DesignLink(
                host, "urban_infrastructure", kind, StructureMembers.CARRIES.name(), ends))
        .toList();
  }

  /// Checks the proposed tunnel on the ground in `before`. A cut or fill at an end can change the
  /// cover there. The full solve checks it again, and the plan checks the fitted ground and other
  /// elements. Keep the requested range for `from_at` and `to_at` when the tunnel must answer for
  /// the approach as well as the built stretch.
  ///
  /// The caller's problem records the reads, including those of a refusal. The check uses the
  /// protections for a new element and asks [#neighbors] about existing structures. It makes no
  /// predictions, edits or writes. No name is reserved for the prospective tunnel. The caller
  /// supplies its own roles for the Engine's lowering. They only label the trial cells and never
  /// decide whether a tunnel fits. The caller also binds the type, kit and crossing digests in its
  /// solved file so that the Engine can detect changes to them. The caller must also record what
  /// establishes the standing columns. The trial reads no files of the elements overhead.
  public static Answer check(Problem problem, Question question) {
    var trial = TunnelProblem.of(problem, question);
    try {
      var before = trial.before(question.stretch());
      var tunnel = TunnelStructure.trial(trial, question, before);
      var context = new StructureContext(trial, before, NaturalGround.read(trial), tunnel);
      if (tunnel.prepare(context)) {
        context = new StructureContext(trial, context.before(), context.ground(), tunnel);
      }
      var stopped = StructureSolver.trial(context);
      if (stopped.isPresent()) {
        return refused(trial, question.stretch(), stopped.get().stops().getFirst());
      }
      return tunnel.fits();
    } catch (Refusal refused) {
      return refused(trial, question.stretch(), refused.stopped().stops().getFirst());
    }
  }

  /// Prefer the station that the check found. Only a stop without one needs the region.
  private static Refused refused(TunnelProblem trial, StructureLine line, Stop stop) {
    var station = trial.stations().get(stop);
    return new Refused(stop.reason(), station == null ? nearest(line, stop) : station);
  }

  /// The first station nearest to the stopped region, in line order. The box of a run may start at
  /// its last station on a returning line, so compare the whole region, not a corner. A stop
  /// outside the deck is measured in plan, as for a roof column.
  private static int nearest(StructureLine line, Stop stop) {
    var box = stop.box();
    int first = Math.clamp(line.first(), 0, line.stations().size() - 1);
    int last = Math.min(line.last(), line.stations().size() - 1);
    double nearest = Double.POSITIVE_INFINITY;
    for (int station = first; station <= last; station++) {
      var at = line.stations().get(station);
      double dx = (double) at.x() - Math.clamp(at.x(), box.min().x(), box.max().x());
      double dz = (double) at.z() - Math.clamp(at.z(), box.min().z(), box.max().z());
      double distance = dx * dx + dz * dz;
      if (distance < nearest) {
        nearest = distance;
        first = station;
      }
    }
    return first;
  }
}
