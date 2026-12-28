package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;
import urban_infrastructure.authoring.check.StructureCheck;

/// Builds a proposed bridge type on the line where its bridge was found, before anybody is offered
/// it: the type is read by [TypeReader], its supports are placed, [TypeLayout] lays it and the
/// check of a bridge runs over the cells, as a solve does. A survey has no `Problem`, so the
/// Engine's lowering is stood in for by [StraightLowering], which is exact for a straight line.
///
/// Everything is in the coordinates of the line: x is the station, z the offset to the right of the
/// line and y the height of the world, so that the line runs toward the east.
public final class BridgeTrial {
  /// The most that a support reaches down and a structure reaches beside its line in the trial.
  private static final long ROOM = 512;

  private static final long LOWEST = -64;

  private static final long HIGHEST = 383 + ROOM;

  private BridgeTrial() {}

  /// The ground of the world as it was before the bridge: without anything that was built.
  public interface Terrain {
    /// The natural rock or soil at a place, by its id.
    Optional<String> ground(Position at);

    /// Whether a block of the ground is rock.
    boolean rock(String block);
  }

  /// What is tried.
  ///
  /// @param name the name of the type and the kit
  /// @param members the members of the type as the design writes them
  /// @param kit the kit, holding its blocks as for a line running east
  /// @param deck the section of the kit that draws the deck
  /// @param corners the points of the line in trial coordinates, with x counting stations
  /// @param surface the heights to check against the stepped line, empty for a trial of a given
  ///   path
  public record Proposal(
      Name name,
      Map<String, String> members,
      Kit kit,
      Name deck,
      List<Position> corners,
      List<Integer> surface,
      Terrain terrain) {
    public Proposal {
      corners = List.copyOf(corners);
      surface = List.copyOf(surface);
    }

    /// A trial between two ends on one grade.
    public Proposal(
        Name name,
        Map<String, String> members,
        Kit kit,
        Name deck,
        int last,
        long startHeight,
        long endHeight,
        Terrain terrain) {
      this(
          name,
          members,
          kit,
          deck,
          List.of(new Position(0, startHeight, 0), new Position(last, endHeight, 0)),
          List.of(),
          terrain);
    }

    /// The last station counts the blocks along the line, irrespective of the grades.
    public int last() {
      return Math.toIntExact(corners.getLast().x());
    }

    /// The height at the first station.
    public long startHeight() {
      return corners.getFirst().y();
    }

    /// The height at the last station.
    public long endHeight() {
      return corners.getLast().y();
    }
  }

  /// How the blocks of a part are turned to the way a line runs.
  public enum Way {
    /// Drawn from a section of the kit, which is turned to the line.
    SECTION,
    /// Laid along a brace, which is turned to the line.
    BRACE,
    /// A guide, a support, a cap or an abutment, which is laid as the kit writes it.
    WRITTEN
  }

  /// A block that the proposal draws.
  ///
  /// @param column whether it is of a leg, a footing or an abutment, which may stand in water
  public record Laid(BlockState state, Way way, boolean column) {}

  /// Whether a block of a world is water, or holds it as kelp does.
  public static boolean water(String block) {
    return SupportBlocks.WATER.contains(block);
  }

  /// What came of a trial: the blocks drawn, or why nothing can be.
  ///
  /// @param cells the blocks by their place in the coordinates of the line, none when it stopped
  /// @param reason why the bridge cannot be built, as the reader, the solver or the check says it
  /// @param at the places that the reason is about, where it has any
  /// @param member the member of the type that the reason is about, where it is one
  /// @param record the record of that member, or -1
  public record Result(
      Map<Position, Laid> cells,
      Optional<String> reason,
      List<Position> at,
      Optional<String> member,
      int record) {}

  /// Tries a proposal.
  public static Result run(Proposal proposal) {
    try {
      return built(proposal);
    } catch (Refusal refused) {
      var stopped = refused.stopped();
      Optional<StopSubject> subject = stopped.stops().getFirst().subject();
      return new Result(
          Map.of(),
          Optional.of(stopped.stops().getFirst().reason()),
          List.of(),
          subject.map(of -> of.member().text()),
          subject.map(of -> of.row().orElse(-1)).orElse(-1));
    }
  }

  private static Result refused(String reason, List<Position> at) {
    return new Result(Map.of(), Optional.of(reason), at, Optional.empty(), -1);
  }

  private static Result built(Proposal proposal) {
    Box site =
        new Box(
            new Position(-ROOM, LOWEST, -ROOM),
            new Position(proposal.last() + ROOM, HIGHEST, ROOM));
    var fields = TypeFields.of(site, proposal.name(), ProposedType.of(proposal.members()));
    var type =
        StructureType.of(TypeReader.read(fields, proposal.name(), StructureType.Kind.BRIDGE));
    var keepOut = new KeepOut(proposal.name(), List.of(), List.of());
    var request =
        new TypeRequest(
                line(proposal),
                StraightLowering::lower,
                proposal.kit(),
                Ground.level(LOWEST),
                new TypeRoles(Bridge.BODY, Bridge.SURFACE, Bridge.EDGE, Bridge.FIXTURE),
                TypeDeck.section(proposal.deck()),
                TypeRequest.Choices.none(),
                Optional.empty())
            .keeping(keepOut);
    request = request.along(DeckLayout.stepped(type.spec(), request));
    for (int station = 0; station < proposal.surface().size(); station++) {
      Position placed = request.line().stations().get(station);
      if (placed.y() != proposal.surface().get(station)) {
        return refused(uneven(station), List.of(placed));
      }
    }
    SupportRows asked = SupportRows.of(type, request);
    long width = asked.right() - asked.left() + 1;
    if (width > Bridge.WIDEST) {
      return refused(
          "The deck is " + width + " blocks wide, and a deck is at most " + Bridge.WIDEST + ".",
          List.of());
    }

    var world = new Bare(proposal.terrain());
    Supports.Walked walk = Supports.walked(request.line(), request.lower(), request.roles());
    TypeRequest over = request;
    SupportRounds.Outcome placed =
        SupportRounds.place(moves -> question(type, over, asked, moves, walk, world), asked::felt);
    if (!placed.stops().isEmpty()) {
      Supports.Rejection rejection = placed.stops().getFirst().rejection();
      return refused(
          "The supports cannot all stand: "
              + rejection.reason()
              + " at station "
              + rejection.station()
              + ".",
          List.of());
    }
    Ground ground = Supports.ground(placed.question(), (Supports.Answer.Placed) placed.answer());
    TypeRequest last =
        new TypeRequest(
                request.line(),
                request.lower(),
                request.kit(),
                ground,
                request.roles(),
                request.deck(),
                request.choices(),
                request.kitPath())
            .keeping(keepOut);
    TypeLayout layout = TypeLayout.lay(type, last);
    Lowered lowered = (Lowered) StraightLowering.lower(layout.forms());
    request.line().requireDeckSteps(layout.deck(lowered), request.choices().maxStep());
    return checked(site, keepOut, request.line(), layout, lowered, world);
  }

  /// The advice for a deck that the bridge's own steps cannot follow.
  public static String uneven(int station) {
    return "The deck is uneven from station "
        + station
        + ". Draw the box around a stretch that is level or climbs evenly.";
  }

  /// Lay all the grades on one line so every part counts stations from the same end.
  private static StructureLine line(Proposal proposal) {
    return line(proposal.name(), proposal.corners());
  }

  /// The straight line of a trial, with its points in the coordinates of the trial.
  static StructureLine line(Name name, List<Position> corners) {
    List<Long> radii = java.util.Collections.nCopies(corners.size(), 0L);
    LaidLine laid = LaidLine.of(corners, radii);
    return new StructureLine(
        corners,
        radii,
        laid.line(),
        laid.stations(),
        0,
        laid.stations().size() - 1,
        new StopSubject(name, new Name("path")));
  }

  /// What the supports of a bridge are asked for, on a line with nothing to cross.
  private static Supports.Question question(
      StructureType type,
      TypeRequest request,
      SupportRows asked,
      Map<Integer, Integer> moves,
      Supports.Walked walk,
      Bare world) {
    StructureLine line = request.line();
    Map<Position, Long> ungapped = asked.ungapped();
    Set<Position> resting =
        ungapped.entrySet().stream()
            .filter(column ->
                world.firm(
                    new Position(column.getKey().x(), column.getValue() - 1, column.getKey().z())))
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());
    var lying = new HashSet<Integer>();
    for (int station = line.first(); station <= line.last(); station++) {
      boolean all = true;
      for (long across = asked.left(); across <= asked.right(); across++) {
        for (Position column : walk.stretch(across, station)) {
          var key = new Position(column.x(), 0, column.z());
          all &= resting.contains(key) || !ungapped.containsKey(key);
        }
      }
      if (all) {
        lying.add(station);
      }
    }
    TypeSpec spec = type.spec();
    return new Supports.Question(
        walk,
        line.first(),
        line.last(),
        asked.rows(moves),
        asked.deck(),
        spec.maxSpan(),
        OptionalLong.empty(),
        spec.abutments().atStart() ? 1 : 0,
        spec.abutments().atEnd() ? 1 : 0,
        asked.lowest(),
        asked.highest(),
        0,
        0,
        true,
        List.of(),
        request.keepOut().orElseThrow(),
        world,
        lying,
        resting);
  }

  /// The check of a solve over the cells, which has no road or water under them.
  private static Result checked(
      Box site,
      KeepOut keepOut,
      StructureLine line,
      TypeLayout layout,
      Lowered lowered,
      Bare world) {
    var request =
        new CheckRequest(
            CheckKind.BRIDGE,
            keepOut,
            lowered.cells(),
            Set.of(),
            site,
            new CheckWorld(world, world::natural, world::bearing, LOWEST, world::firm),
            List.of(),
            List.of(),
            new TreeSet<>(line.stations()),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Optional.empty(),
            Set.of());
    CheckReport report = StructureCheck.run(request, layout.members());
    if (!report.failures().isEmpty()) {
      var failure = report.failures().getFirst();
      return refused(
          "The bridge would fail the check " + failure.row() + ". " + failure.sentence(),
          failure.cells());
    }

    var cells = new LinkedHashMap<Position, Laid>();
    lowered.cells().entrySet().stream()
        .sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
        .filter(cell -> !Closing.air(cell.getValue().part().orElseThrow()))
        .forEach(cell -> cells.put(cell.getKey(), laid(cell.getValue())));
    return new Result(cells, Optional.empty(), List.of(), Optional.empty(), -1);
  }

  private static Laid laid(LoweredCell cell) {
    String tag = cell.part().orElseThrow().tag().replaceAll("[cx]+$", "");
    int rank = Integer.parseInt(tag.substring(1));
    Way way;
    if (rank == PartClasses.DECK
        || rank > PartClasses.SECTION - 100 && rank <= PartClasses.SECTION) {
      way = Way.SECTION;
    } else if (rank == PartClasses.JOINT || rank <= PartClasses.BRACE) {
      way = Way.BRACE;
    } else {
      way = Way.WRITTEN;
    }
    return new Laid(cell.state(), way, BridgeCheck.column(cell.part().orElseThrow()));
  }

  /// The world without the bridge, as the supports and the check read it: the natural rock and
  /// soil, and air for everything else. What bears and what is firm in it are the solver's rules.
  private record Bare(Terrain terrain) implements SupportWorld, SnapshotWorld {
    private static final BlockState BEDROCK = new BlockState("minecraft:bedrock", Map.of());
    private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

    private BlockState state(Position at) {
      if (at.y() < LOWEST) {
        return BEDROCK;
      }
      return terrain.ground(at).map(block -> new BlockState(block, Map.of())).orElse(AIR);
    }

    private boolean natural(String block) {
      return !block.equals(AIR.block());
    }

    private boolean bearing(String block) {
      return block.equals(BEDROCK.block()) || natural(block) && terrain.rock(block);
    }

    private boolean firm(String block) {
      return SupportWorld.firmBlocksOf(this::bearing, this::natural).test(block);
    }

    @Override
    public Optional<BlockState> block(Position at) {
      return Optional.of(state(at));
    }

    @Override
    public boolean bears(Position at) {
      return bearing(state(at).block());
    }

    @Override
    public boolean firm(Position at) {
      return firm(state(at).block());
    }

    @Override
    public boolean natural(Position at) {
      return !state(at).equals(AIR);
    }

    @Override
    public boolean owned(Position at) {
      return false;
    }

    @Override
    public String block(int x, int y, int z) {
      return state(new Position(x, y, z)).block();
    }

    @Override
    public BlockState blockState(int x, int y, int z) {
      return state(new Position(x, y, z));
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
      return false;
    }

    @Override
    public String biome(int x, int y, int z) {
      return "minecraft:plains";
    }
  }

  /// The blocks that the Engine lays for a straight brace from one block to another, both included.
  public static List<Position> segment(Position from, Position to) {
    return BraceLayout.segment(from, to);
  }

  /// The blocks in which the Engine lays the joints of such a brace.
  public static List<Position> joints(Position from, Position to) {
    return BraceLayout.joints(from, to);
  }
}
