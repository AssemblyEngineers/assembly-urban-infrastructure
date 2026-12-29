package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;

/// What stands at the edge of a step of a bridge's own deck. A kit may give a role of the deck's
/// section a second one, its step role, with `_step` after the name. Where the deck steps, each
/// block of the role whose own deck is higher than a deck beside it takes the step role's block, as
/// the kit writes it. On a bend two stations can share a column, with the lower deck directly under
/// the higher one. `docs/types.md` states the rule.
///
/// The Engine lays a section over a station's whole stretch, and beside a bend also fills the holes
/// between sections, so which block is of which role and which column it is in are read from its
/// lowering. The blocks that change are saved one by one, and the sweep stays as it is.
final class StepBlocks {
  private static final String SUFFIX = "_step";

  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  /// The steps to the four columns that share a side with a column.
  private static final List<Position> SIDES =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  private final Frame frame;
  private final boolean bends;

  /// The stations found for decks so far, each by its column with the deck's height as y. The same
  /// few are asked for again by every role and side, and each is looked for along the whole line.
  private final Map<Position, Integer> found = new TreeMap<>(ORDER);

  private StepBlocks(Frame frame) {
    this.frame = frame;
    List<Position> corners = frame.request.line().corners();
    this.bends = IntStream.range(1, corners.size() - 1).anyMatch(i -> LaidLine.turns(corners, i));
  }

  /// The name of a role's step role.
  static Name step(Name role) {
    return new Name(role.text() + SUFFIX);
  }

  /// Stops on a step role that would never be drawn: nothing draws it as a role of its own, and no
  /// section of the kit draws the role it is the step role of. A section without that role is fine
  /// where another section of the kit has it.
  ///
  /// @param asked the roles that the type names
  static void require(Frame frame, Set<String> asked) {
    Kit kit = frame.request.kit();
    List<Name> steps = kit.roles().stream().filter(role -> role.text().endsWith(SUFFIX)).toList();
    if (steps.isEmpty()) {
      return;
    }

    var sectioned = new TreeSet<String>();
    for (Name section : kit.sections()) {
      east(
          kit,
          section,
          (paint, _) -> {
            if (kit.hasRole(paint)) {
              sectioned.add(paint.text());
            }
            return Optional.empty();
          });
    }

    for (Name step : steps) {
      String role = step.text().substring(0, step.text().length() - SUFFIX.length());
      if (sectioned.contains(role)
          || sectioned.contains(step.text())
          || asked.contains(step.text())
          || inAPart(kit, step)) {
        continue;
      }
      Position at = frame.request.line().stations().get(frame.first);
      throw new Refusal(
              "The "
                  + frame.kit()
                  + " has the role "
                  + step.text()
                  + ", no section of it draws a role "
                  + role
                  + ", and the type of this bridge does not name "
                  + step.text()
                  + ". A role whose name ends in _step is the step role of the role named before"
                  + " it, so a role that other structures use needs another name. Otherwise draw "
                  + role
                  + " in the deck's section, or take "
                  + step.text()
                  + " out of the kit.",
              new Box(at, at))
          .at(DeckLayout.kitSubject(frame.request.line()));
    }
  }

  /// Saves, over a finished bridge with a deck of its own, the block of the step role for each
  /// block of its role at the edge of a step. A level line has no step, and a section without a
  /// role that has a step role leaves the cells as they are.
  ///
  /// @param sweep the finished sweep
  /// @param cells the cells saved so far, in which this replaces and adds
  /// @return the block that each step block stands in place of
  static Map<Position, BlockState> set(
      Frame frame, TypeDeck.Own own, Form.Sweep sweep, List<SolvedCell> cells) {
    List<Position> stations = frame.request.line().stations();
    var replaced = new TreeMap<Position, BlockState>(ORDER);
    if (stations.stream().allMatch(at -> at.y() == stations.getFirst().y())) {
      return replaced;
    }
    var blocks = new StepBlocks(frame);
    Map<String, Long> rows = blocks.rows(own.section());
    if (rows.isEmpty()) {
      return replaced;
    }

    Map<Position, Part> steps = blocks.steps(rows, sweep, cells, replaced);
    cells.removeIf(cell -> steps.containsKey(cell.at()));
    steps.forEach((at, part) -> cells.add(new SolvedCell(at, null, part)));
    return replaced;
  }

  /// The roles of a section that have a step role, each with the lowest row it is drawn in.
  private Map<String, Long> rows(Name section) {
    Kit kit = frame.request.kit();
    var roles = new TreeSet<String>();
    for (Name role : kit.roles()) {
      roles.add(role.text());
    }

    var rows = new TreeMap<String, Long>();
    var stone = new BlockState("minecraft:stone", Map.of());
    // The part of each cell is tagged with what paints it, so that the sections say where.
    KitPainter named =
        (paint, _) -> Optional.of(Part.of(frame.request.roles().body(), paint.text(), stone));
    for (Section cell : east(kit, section, named)) {
      String paint = cell.part().tag();
      if (roles.contains(paint) && roles.contains(paint + SUFFIX)) {
        rows.merge(paint, cell.up(), Math::min);
      }
    }
    return rows;
  }

  /// A section as the kit writes it, for a line running east, which turns no block.
  private static List<Section> east(Kit kit, Name section, KitPainter painter) {
    try {
      return kit.section(section, Side.EAST, 0, 1, painter);
    } catch (LoweringRefusal refused) {
      throw new IllegalStateException("a section is turned for a line running east", refused);
    }
  }

  private static boolean inAPart(Kit kit, Name role) {
    var painted = new TreeSet<String>();
    for (Name part : kit.parts()) {
      kit.part(
          part,
          (paint, _) -> {
            painted.add(paint.text());
            return Optional.empty();
          });
    }
    return painted.contains(role.text());
  }

  /// The blocks that stand at a step, each with its part as it is to be. A role's blocks are those
  /// that the sweep sets otherwise when the role is drawn with its step role's block.
  private Map<Position, Part> steps(
      Map<String, Long> rows,
      Form.Sweep sweep,
      List<SolvedCell> cells,
      Map<Position, BlockState> replaced) {
    var steps = new TreeMap<Position, Part>(ORDER);
    // The plan of a bridge that the Engine does not lower is refused, so nothing is changed.
    Lowering lowering =
        frame.request.lower().apply(StructureForms.forms(Closing.bare(sweep), cells));
    if (!(lowering instanceof Lowered finished)) {
      return steps;
    }
    Map<Position, LoweredCell> built = finished.cells();
    Map<Position, TreeSet<Long>> surfaces = surfaces(finished);
    Form.Sweep bare = Closing.bare(sweep);
    Map<Position, LoweredCell> plain = lowered(bare);

    rows.forEach((role, row) -> {
      BlockState block = frame.request.kit().role(step(new Name(role)));
      lowered(painted(bare, new Name(role)))
          .forEach((at, stepped) -> {
            LoweredCell before = plain.get(at);
            LoweredCell now = built.get(at);
            // What is saved over the sweep stays, as beside a gap of a bridge that cannot be laid
            // out without its gaps.
            if (before == null
                || before.state().equals(stepped.state())
                || now == null
                || !now.state().equals(before.state())) {
              return;
            }

            if (bends && overLowerSurface(at, surfaces) || stepsDownBeside(at, row, surfaces)) {
              Part part = now.part().orElseThrow();
              steps.put(at, Part.of(part.role(), part.tag(), block));
              replaced.put(at, now.state());
            }
          });
    });
    return steps;
  }

  /// The blocks of a sweep by themselves.
  private Map<Position, LoweredCell> lowered(Form.Sweep sweep) {
    Lowering lowering = frame.request.lower().apply(StructureForms.forms(sweep, List.of()));
    return lowering instanceof Lowered lowered ? lowered.cells() : Map.of();
  }

  /// The sweep with each block of a role in its deck set to the block of the step role. Which those
  /// are comes from the deck drawn again with the role painted so. Only what the deck's sections
  /// hold changes, at every station alike, so the Engine lays each block where it laid it before.
  private Form.Sweep painted(Form.Sweep sweep, Name role) {
    Columns deck = DeckLayout.painted(frame.spec, frame.request.withoutGaps(), role);
    var keys = new ArrayList<Key>();
    for (Key key : sweep.keys()) {
      int station = Math.toIntExact(((Place.Station) key.at()).index());
      var sections = new ArrayList<Section>();
      for (Section section : key.sections()) {
        if (TypeLayout.ownDeckTags().contains(section.part().tag())) {
          sections.addAll(painted(section, deck.at(section.across(), station)));
        } else {
          sections.add(section);
        }
      }
      keys.add(new Key(key.at(), sections));
    }
    return new Form.Sweep(
        sweep.path(),
        sweep.radii(),
        sweep.laying(),
        sweep.profile(),
        sweep.slots(),
        keys,
        sweep.braces());
  }

  /// A section of the deck as runs of one block each, the blocks being those of the column as it is
  /// painted.
  private static List<Section> painted(Section section, List<Columns.Span> column) {
    var runs = new ArrayList<Section>();
    Part part = section.part();
    for (long up = section.up(); up <= section.toUp(); up++) {
      long height = up;
      BlockState block =
          column.stream()
              .filter(span -> span.bottom() <= height && height <= span.top())
              .map(span -> span.part().content())
              .findFirst()
              .orElse(part.content());
      Section last = runs.isEmpty() ? null : runs.getLast();
      if (last != null && last.part().content().equals(block)) {
        runs.set(
            runs.size() - 1,
            new Section(section.across(), last.up(), up, last.part(), section.name()));
      } else {
        Part repainted = Part.of(part.role(), part.tag(), block);
        runs.add(new Section(section.across(), up, up, repainted, section.name()));
      }
    }
    return runs;
  }

  /// The heights of the deck's surface blocks in each column that has one, by the column at height
  /// 0. That is not the line's height everywhere: where two stations share a column, the edge of
  /// the lower one takes the block of the higher one's surface.
  private static Map<Position, TreeSet<Long>> surfaces(Lowered finished) {
    var surfaces = new TreeMap<Position, TreeSet<Long>>(ORDER);
    for (Position at : TypeLayout.surface(finished, TypeLayout.ownDeckTags())) {
      surfaces.computeIfAbsent(column(at), _ -> new TreeSet<>()).add(at.y());
    }
    return surfaces;
  }

  /// Two surfaces in the same column can meet on a bend. Read only the walked surface, so a course
  /// drawn under it by the section cannot make a step.
  private boolean overLowerSurface(Position at, Map<Position, TreeSet<Long>> surfaces) {
    Position column = column(at);
    TreeSet<Long> heights = surfaces.get(column);
    return heights != null
        && heights.contains(at.y())
        && heights.contains(at.y() - 1)
        && samePass(column, at.y(), column, at.y() - 1);
  }

  /// Whether a deck beside the deck of a block is lower than it. The block's own deck is the
  /// highest surface of its column that the block can stand in a row of, which for a course under
  /// the surface is over the block. The deck beside is the highest surface block that the column
  /// beside has of the same pass.
  ///
  /// @param row the lowest row that the block's role is drawn in
  private boolean stepsDownBeside(Position at, long row, Map<Position, TreeSet<Long>> surfaces) {
    Position column = column(at);
    Long level = ownDeck(surfaces.get(column), at.y() - row);
    if (level == null) {
      return false;
    }
    // A deck beside is a step down where the block also stands over its row of the role.
    long below = Math.min(level, at.y() - row);
    return SIDES.stream()
        .map(side -> new Position(at.x() + side.x(), 0, at.z() + side.z()))
        .anyMatch(beside -> {
          TreeSet<Long> heights = surfaces.get(beside);
          // With no block that low there is no step, whatever pass the blocks are of.
          if (heights == null || heights.first() >= below) {
            return false;
          }
          OptionalLong deck =
              heights.stream()
                  .mapToLong(Long::longValue)
                  .filter(height -> samePass(column, level, beside, height))
                  .max();
          return deck.isPresent() && deck.getAsLong() < below;
        });
  }

  /// The height of the surface that a block belongs to, or null where its column has none. It is
  /// the highest one at or under `highest`, where the block is in a row of its role. A cell that
  /// joins a climb of two blocks or more can hang further under its deck, and then it is the next
  /// one over.
  private @Nullable Long ownDeck(@Nullable TreeSet<Long> heights, long highest) {
    if (heights == null) {
      return null;
    }
    Long at = heights.floor(highest);
    if (at != null) {
      return at;
    }
    Long over = heights.higher(highest);
    return over != null && over < highest + frame.request.choices().maxStep() ? over : null;
  }

  /// Whether two decks are of one pass of the line, and not of passes over or beside each other:
  /// whether their stations are near each other along it. Across a deck and around a bend, the
  /// stations of columns side by side are apart by less than twice its width and a few more.
  private boolean samePass(Position one, long level, Position other, long height) {
    long near = 2 * (frame.right - frame.left + 1) + 16;
    return Math.abs(station(one, level) - station(other, height)) <= near;
  }

  /// The station of a deck at a height in a column: the nearest one, with a block of height counted
  /// as eight in plan, so that a pass further down is not taken for it.
  private int station(Position column, long level) {
    return found.computeIfAbsent(new Position(column.x(), level, column.z()), this::nearest);
  }

  private int nearest(Position deck) {
    List<Position> stations = frame.request.line().stations();
    return IntStream.rangeClosed(frame.first, frame.last())
        .boxed()
        .min(
            Comparator.comparingLong(station -> {
              Position at = stations.get(station);
              long x = at.x() - deck.x();
              long y = 8 * (at.y() - deck.y());
              long z = at.z() - deck.z();
              return x * x + y * y + z * z;
            }))
        .orElseThrow();
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }
}
