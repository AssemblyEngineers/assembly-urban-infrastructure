package fixture.structure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import fixture.structure.Engine;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.Ground;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.SolvedWriter;
import urban_infrastructure.authoring.StructureLine;
import urban_infrastructure.authoring.StructureType;
import urban_infrastructure.authoring.TypeDeck;
import urban_infrastructure.authoring.TypeLayout;
import urban_infrastructure.authoring.TypeRequest;
import urban_infrastructure.authoring.TypeRoles;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;
import urban_infrastructure.authoring.check.StructureCheck;

/// Lays the structure's type along its line, or stops with the reason. A structure on its own path
/// draws its deck from the kit's section that `section` names, or `deck_` and its width. One that
/// carries another element has that element's deck, as wide as the element. The ground is a level
/// bed at the bottom of the site. One solve answers for both solved members: the structure's file
/// and the formation that an earthwork which fits the structure meets.
final class DeckSolver implements Solver {
  private static final Name DECK = new Name("deck");
  private static final Name HOST_WIDTH = new Name("width");
  private static final int REVISION = 1;

  /// The check for steps takes longer with the cube of the width, so the width is bounded.
  private static final long MAX_WIDTH = 9;

  /// The lowest height of an overworld, which the test sites are in.
  private static final long OVERWORLD_BOTTOM = -64;

  /// The rock and the other natural blocks of the test worlds, standing in for Earthworks' tables.
  private static final Set<String> ROCK =
      Set.of("minecraft:stone", "minecraft:andesite", "minecraft:deepslate");

  private static final Set<String> NATURAL =
      Set.of(
          "minecraft:stone",
          "minecraft:andesite",
          "minecraft:deepslate",
          "minecraft:dirt",
          "minecraft:grass_block",
          "minecraft:gravel",
          "minecraft:sand");

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      return solve(problem);
    } catch (Refusal refused) {
      return refused.stopped();
    } catch (SolvedWriter.TooLarge | SolvedWriter.Unlayable unwritable) {
      // Neither is a Refusal. The stop is at the member that gives the line.
      boolean carries = problem.element().has(StructureMembers.CARRIES.name());
      Member line = carries ? StructureMembers.CARRIES : StructureMembers.PATH;
      return stopped(problem, unwritable.getMessage(), line);
    }
  }

  private static Outcome solve(Problem problem) {
    Element structure = problem.element();
    String name = structure.name().text();
    long width = structure.integer(Engine.WIDTH.name());
    if (width < 1 || width > MAX_WIDTH || width % 2 == 0) {
      return stopped(
          problem,
          "The width of " + name + " is " + width + ". Use an odd width from 1 to 9.",
          Engine.WIDTH);
    }

    StructureLine line = StructureLine.read(problem);
    long half = width / 2;
    line.requireSteps(-half, half);

    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    // A stop can name the file of a default kit only: the Engine does not give the path a design
    // wrote.
    Optional<String> kitPath =
        structure.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of(Engine.DEFAULT_KIT);
    boolean carried = structure.has(StructureMembers.CARRIES.name());
    if (!carried && !kit.hasRole(DECK)) {
      return stopped(
          problem,
          "The kit "
              + kit.name().text()
              + " ("
              + kitPath.orElse("the file that kit of " + name + " names")
              + ") has no role deck, which "
              + name
              + " is built of.",
          StructureMembers.KIT);
    }

    StructureType type =
        StructureType.read(
            problem, structure.elementOrDefault(StructureMembers.TYPE), StructureType.Kind.BRIDGE);
    var request =
        new TypeRequest(
            line,
            problem::lower,
            kit,
            Ground.level(problem.bounds().min().y()),
            new TypeRoles(Engine.BODY, Engine.DECK, Engine.EDGE, Engine.LAMP),
            deck(problem, width, carried),
            TypeRequest.Choices.none(),
            kitPath);
    KeepOut keepOut = KeepOut.read(problem);
    TypeLayout layout = TypeLayout.lay(type, request.keeping(keepOut));

    // The Engine's own lowering gives the cells the plan will have, curves and climbs included.
    var lowering = problem.lower(layout.forms());
    if (lowering instanceof LoweringRefused refused) {
      String causes = String.join(", ", refused.causes());
      return stopped(
          problem, "The deck of " + name + " cannot be planned: " + causes + ".", Engine.WIDTH);
    }
    var lowered = (Lowered) lowering;
    line.requireDeckSteps(layout.deck(lowered));
    Optional<Refusal> met = keepOut.met(lowered.cells().keySet());
    if (met.isPresent()) {
      return met.get().stopped();
    }

    // The finished cells are checked without the layout's working, and only a structure that passes
    // is written.
    CheckReport report =
        StructureCheck.run(request(problem, keepOut, lowered, layout, line), layout.members());
    Optional<Stopped> failed = report.stopped();
    if (failed.isPresent()) {
      return failed.get();
    }
    return solution(structure, line, layout, report);
  }

  /// The two solved files of a structure that passed the check, as one answer.
  private static Solution solution(
      Element structure, StructureLine line, TypeLayout layout, CheckReport report) {
    ByteBuffer formation = formation(line);
    ByteBuffer file =
        SolvedWriter.write(
            REVISION,
            StructureMembers.inputs(Engine.KIND, structure),
            formation,
            layout.line(),
            layout.cells(),
            layout.carried());
    int stations = line.last() - line.first() + 1;
    String summary =
        stations
            + " stations of deck."
            + line.positionsTold(structure)
            + " Checked: "
            + String.join(", ", report.ran())
            + ".";
    return new Solution(
        StructureMembers.SOLVED.name(),
        file,
        summary,
        List.of(),
        List.of(),
        List.of(),
        List.of(new SolvedMember(Engine.FORMATION.name(), formation)));
  }

  /// The ground at the structure's two ends: the block under the line at its first and its last
  /// station, for the ground there to reach up to.
  private static ByteBuffer formation(StructureLine line) {
    var formation = Formation.builder();
    for (int station : new int[] {line.first(), line.last()}) {
      Position at = line.stations().get(station);
      formation.column(
          Math.toIntExact(at.x()), Math.toIntExact(at.z()), Math.toIntExact(at.y() - 1), 0);
    }

    var payload = new ByteArrayOutputStream();
    try {
      formation.writeTo(payload);
    } catch (IOException impossible) {
      throw new UncheckedIOException("Unable to encode the structure's formation", impossible);
    }
    return ByteBuffer.wrap(payload.toByteArray());
  }

  /// What the check reads. The site is the box the solver declares. This structure crosses nothing.
  private static CheckRequest request(
      Problem problem, KeepOut keepOut, Lowered lowered, TypeLayout layout, StructureLine line) {
    Element structure = problem.element();
    Set<Position> carried = Set.of();
    Set<Position> stretch = Set.of();
    if (structure.has(StructureMembers.CARRIES.name())) {
      Element host = problem.named(structure.element(StructureMembers.CARRIES.name()));
      long width = host.integer(HOST_WIDTH);
      carried = hostDeck(line, width, 0, line.stations().size() - 1);
      stretch = hostDeck(line, width, line.first(), line.last());
    }
    var stations = Set.copyOf(line.stations().subList(line.first(), line.last() + 1));
    var removed = new HashSet<Position>();
    for (SolvedCell cell : layout.cells()) {
      if (cell.part() == null) {
        removed.add(cell.at());
      }
    }
    var world =
        new CheckWorld(problem.world(), NATURAL::contains, ROCK::contains, OVERWORLD_BOTTOM);
    return new CheckRequest(
        CheckKind.BRIDGE,
        keepOut,
        lowered.cells(),
        removed,
        problem.bounds(),
        world,
        List.of(),
        List.of(),
        stations,
        carried,
        stretch,
        built(problem.world(), lowered),
        Set.of(),
        Set.of());
  }

  /// The cells that already hold the block the structure would set there, in whatever shape, since
  /// a plan joins bars and walls to their neighbors. The test structure keeps no record of what it
  /// built, so it takes these for its own and can be solved over itself. A real kind gives the
  /// cells of its record.
  private static Set<Position> built(SnapshotWorld world, Lowered lowered) {
    var built = new HashSet<Position>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().isPresent() && holds(world, at, cell.state())) {
            built.add(at);
          }
        });
    return built;
  }

  private static boolean holds(SnapshotWorld world, Position at, BlockState state) {
    try {
      int x = Math.toIntExact(at.x());
      int y = Math.toIntExact(at.y());
      return world.blockState(x, y, Math.toIntExact(at.z())).block().equals(state.block());
    } catch (IllegalStateException uncaptured) {
      return false;
    }
  }

  /// The blocks of the host's deck along some of its stations: each column of the host's band whose
  /// nearest station in plan, the earlier one when two are as near, is one of them, at the height
  /// of that station. The stand-in road never passes over itself.
  private static Set<Position> hostDeck(StructureLine line, long width, int first, int last) {
    var corners = new ArrayList<Position>();
    for (Position corner : line.corners()) {
      corners.add(new Position(corner.x(), 0, corner.z()));
    }
    var path = new Path(corners, line.radii(), Path.Laying.WALKED);
    var deck = new HashSet<Position>();
    for (Path.BandCell cell : path.band(-(width / 2), width / 2)) {
      Position column = cell.at();
      int nearest = 0;
      for (int i = 1; i < line.stations().size(); i++) {
        if (squared(column, line.stations().get(i))
            < squared(column, line.stations().get(nearest))) {
          nearest = i;
        }
      }
      if (nearest >= first && nearest <= last) {
        deck.add(new Position(column.x(), line.stations().get(nearest).y(), column.z()));
      }
    }
    return deck;
  }

  private static long squared(Position from, Position to) {
    long x = from.x() - to.x();
    long z = from.z() - to.z();
    return x * x + z * z;
  }

  private static TypeDeck deck(Problem problem, long width, boolean carried) {
    Element structure = problem.element();
    if (carried) {
      Element host = problem.named(structure.element(StructureMembers.CARRIES.name()));
      return TypeDeck.carried(host.integer(HOST_WIDTH), 1);
    }
    Name section =
        structure.has(StructureMembers.SECTION.name())
            ? structure.name(StructureMembers.SECTION.name())
            : new Name("deck_" + width);
    return TypeDeck.section(section);
  }

  private static Stopped stopped(Problem problem, String reason, Member member) {
    Box site = problem.bounds();
    var subject = new StopSubject(problem.element().name(), member.name());
    return new Stopped(reason, List.of(new Stop(reason, site, subject)));
  }
}
