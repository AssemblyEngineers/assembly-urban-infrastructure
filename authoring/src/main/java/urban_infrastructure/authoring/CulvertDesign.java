package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;
import static urban_infrastructure.StructureMembers.CARRIES;
import static urban_infrastructure.StructureMembers.FROM;
import static urban_infrastructure.StructureMembers.FROM_AT;
import static urban_infrastructure.StructureMembers.MAX_GRADE;
import static urban_infrastructure.StructureMembers.TO;
import static urban_infrastructure.StructureMembers.TO_AT;

import earthworks.authoring.CornerRadii;
import earthworks.authoring.Line;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.Culvert;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;

/// What the design says of a culvert, read before anything is laid: its path, the size that it and
/// its type ask, the blocks of its barrel, the water body of its channel and the world around it.
///
/// @param line the path, its stations at the path's own heights
/// @param size the size that the type gives and the design writes
/// @param wall the walls, the roof and the benches beside a narrow channel
/// @param invert the floor
/// @param channel the water body that the culvert names, if it names one
/// @param course where the barrel is laid
/// @param world the world, with what other elements built over it left out of what is not water
/// @param roads the roadways that the culvert passes under
/// @param onGround the cells of those roadways under which the road asks for ground
record CulvertDesign(
    Problem problem,
    StructureLine line,
    Size size,
    Part wall,
    Part invert,
    Optional<Channel> channel,
    CulvertCourse course,
    SnapshotWorld world,
    NaturalGround natural,
    KeepOut keepOut,
    List<Supports.Below> roads,
    Set<Position> onGround) {
  private static final String TAG = "culvert";
  private static final Name POINTS_WIDTH = new Name("width");
  private static final Name SHAPE = new Name("shape");
  private static final Name POINTS = new Name("points");
  private static final long MOST_WIDE = 64;
  private static final long MOST_HIGH = 32;

  /// The members that only a structure on a carried line has.
  private static final List<Member> OF_A_CARRIED_LINE =
      List.of(CARRIES, FROM, TO, FROM_AT, TO_AT, MAX_GRADE);

  /// The sizes that are asked of the barrel.
  ///
  /// @param typeWidth the least clear width of the type
  /// @param typeHeight the least clear height of the type
  /// @param width the clear width that the culvert writes
  /// @param height the clear height that the culvert writes
  record Size(long typeWidth, long typeHeight, OptionalLong width, OptionalLong height) {
    long leastWidth() {
      return width.orElse(typeWidth);
    }

    long leastHeight() {
      return height.orElse(typeHeight);
    }
  }

  /// The water body of the channel that the culvert serves.
  ///
  /// @param water its level, its bed and the columns it covers
  /// @param width how wide the channel is
  /// @param points the points of its line
  /// @param radii the radius at each of them
  /// @param line the line, as Earthworks lays it
  record Channel(
      WaterAt.Body water, long width, List<Position> points, List<Long> radii, Line line) {}

  static CulvertDesign read(Problem problem, SnapshotWorld before) {
    requireOwnPath(problem);
    StructureLine line = StructureLine.read(problem, false);
    Map<String, Part> blocks = blocks(problem, heading(line));
    Optional<Channel> channel = channel(problem);
    CulvertCourse course =
        channel
            .map(body -> CulvertCourse.alongChannel(problem, line, body))
            .orElseGet(() -> CulvertCourse.alongPath(line));
    // Water beside a crossed road's deck can feed the channel, so it is read before the road is
    // built as it is afterwards.
    SnapshotWorld world =
        StructureCrossings.water(problem, Culvert.CROSSES, CulvertWorld.of(problem, before));
    NaturalGround natural = NaturalGround.read(problem);
    List<Supports.Below> roads = StructureCrossings.read(problem, Culvert.CROSSES, line, "");
    return new CulvertDesign(
        problem,
        line,
        size(problem),
        requireNonNull(blocks.get("wall")),
        requireNonNull(blocks.get("invert")),
        channel,
        course,
        world,
        natural,
        KeepOut.read(problem),
        roads,
        StructureCrossings.onGround(problem, roads));
  }

  String name() {
    return problem.element().name().text();
  }

  /// A stop at a member of the culvert, or at its path where the culvert does not write it.
  Refusal refuse(Name member, String reason) {
    return refuse(problem, member, reason);
  }

  static Refusal refuse(Problem problem, Name member, String reason) {
    Element structure = problem.element();
    Name subject = structure.has(member) ? member : StructureMembers.PATH.name();
    var refusal = new Refusal(reason, problem.bounds());
    return refusal.at(new StopSubject(structure.name(), subject));
  }

  private static void requireOwnPath(Problem problem) {
    Element structure = problem.element();
    for (Member member : OF_A_CARRIED_LINE) {
      if (structure.has(member.name())) {
        throw refuse(
            problem,
            member.name(),
            "The culvert "
                + structure.name().text()
                + " has "
                + member.name().text()
                + ". A culvert lies along the water on a path of its own, so leave "
                + member.name().text()
                + " out.");
      }
    }
    if (!structure.has(StructureMembers.PATH.name())) {
      throw refuse(
          problem,
          StructureMembers.PATH.name(),
          "The culvert "
              + structure.name().text()
              + " has no path. Give it two points or more along the water.");
    }
  }

  /// The way the path first runs, which turns the blocks of the kit.
  private static Side heading(StructureLine line) {
    Position from = line.stations().getFirst();
    Position to = line.stations().getLast();
    long x = to.x() - from.x();
    long z = to.z() - from.z();
    if (Math.abs(x) >= Math.abs(z)) {
      return x >= 0 ? Side.EAST : Side.WEST;
    }
    return z >= 0 ? Side.SOUTH : Side.NORTH;
  }

  private static Size size(Problem problem) {
    Element structure = problem.element();
    Name name = structure.elementOrDefault(StructureMembers.TYPE);
    Element type = problem.named(name);
    if (!declares(type, Culvert.CLEAR_HEIGHT.name())
        || declares(type, new Name("min_cover"))
        || declares(type, new Name("gate_thick"))) {
      throw refuse(
          problem,
          StructureMembers.TYPE.name(),
          "The element " + name.text() + ", named as a type, is not a culvert_type.");
    }
    long width = ofType(problem, type, Culvert.CLEAR_WIDTH, MOST_WIDE);
    long height = ofType(problem, type, Culvert.CLEAR_HEIGHT, MOST_HIGH);
    return new Size(
        width,
        height,
        written(problem, Culvert.CLEAR_WIDTH, MOST_WIDE),
        written(problem, Culvert.CLEAR_HEIGHT, MOST_HIGH));
  }

  private static boolean declares(Element element, Name member) {
    try {
      element.has(member);
      return true;
    } catch (IllegalArgumentException undeclared) {
      return false;
    }
  }

  private static long ofType(Problem problem, Element type, Member member, long most) {
    long value = type.has(member.name()) ? type.integer(member.name()) : 3;
    requireRange(problem, type.name(), StructureMembers.TYPE.name(), member, value, most);
    return value;
  }

  private static OptionalLong written(Problem problem, Member member, long most) {
    Element structure = problem.element();
    if (!structure.has(member.name())) {
      return OptionalLong.empty();
    }
    long value = structure.integer(member.name());
    requireRange(problem, structure.name(), member.name(), member, value, most);
    return OptionalLong.of(value);
  }

  private static void requireRange(
      Problem problem, Name of, Name asked, Member member, long value, long most) {
    if (value < 1 || value > most) {
      throw refuse(
          problem,
          asked,
          "The "
              + member.name().text()
              + " of "
              + of.text()
              + " is "
              + value
              + ", and it is from 1 to "
              + most
              + ".");
    }
  }

  /// The wall and the invert of the kit's section, which have to hold water.
  private static Map<String, Part> blocks(Problem problem, Side heading) {
    Element structure = problem.element();
    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    boolean named = structure.has(StructureMembers.SECTION.name());
    Name section =
        named ? structure.name(StructureMembers.SECTION.name()) : new Name(Culvert.SECTION);
    Name member = named ? StructureMembers.SECTION.name() : StructureMembers.KIT.name();
    String where = "the section " + section.text() + " of the kit " + kit.name().text();
    if (!kit.hasSection(section)) {
      throw refuse(
          problem,
          member,
          "The kit " + kit.name().text() + " has no section " + section.text() + ".");
    }
    var painted = new HashMap<String, Part>();
    try {
      kit.section(
          section,
          heading,
          0,
          1,
          (paint, block) -> {
            Part part = Part.of(StructureRoles.BODY, TAG, block);
            painted.put(paint.text(), part);
            return Optional.of(part);
          });
    } catch (LoweringRefusal unturned) {
      throw refuse(problem, member, "Cannot read " + where + ": " + unturned.getMessage());
    }
    for (String role : List.of("wall", "invert")) {
      Part part = painted.get(role);
      if (part == null) {
        throw refuse(
            problem,
            member,
            "A culvert takes its wall and invert from "
                + where
                + ", which draws no block of the role "
                + role
                + ".");
      }
      requireSealing(problem, part.content(), where);
    }
    return painted;
  }

  private static void requireSealing(Problem problem, BlockState state, String where) {
    if (!WallSealBlocks.full(state) || WallSealBlocks.falls(state)) {
      throw refuse(
          problem,
          StructureMembers.KIT.name(),
          "The culvert "
              + problem.element().name().text()
              + " cannot hold water: "
              + state.block()
              + " of "
              + where
              + " lets water by or falls. Its barrel needs whole blocks that do not fall.");
    }
  }

  private static Optional<Channel> channel(Problem problem) {
    Element structure = problem.element();
    Name member = Culvert.CHANNEL.name();
    if (!structure.has(member)) {
      return Optional.empty();
    }
    WaterAt.Body water = WaterAt.body(problem, member);
    Element body = problem.named(water.name());
    if (body.choice(SHAPE) != 1) {
      throw refuse(
          problem,
          member,
          "The water body "
              + water.name().text()
              + " is a lake. A culvert serves a channel: name one with shape = channel, or leave"
              + " channel out.");
    }
    // The body's footprint was read from these, so they give a line.
    List<Position> points = body.positions(POINTS);
    List<Long> radii = CornerRadii.read(body, points.size(), "Water body points", problem.bounds());
    var line = new Line(points, radii);
    return Optional.of(new Channel(water, body.integer(POINTS_WIDTH), points, radii, line));
  }
}
