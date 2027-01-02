package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.IntToLongFunction;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// Where the supports of a bridge can stand. A solver asks with the line, one row for each support
/// of its type and what is around them, and gets every support with its place, or why there is no
/// layout. It never gets part of an answer. The library builds nothing: [#ground] hands the answer
/// to [TypeLayout], which lays it.
///
/// The ground takes a leg where it reaches the leg's top under all of the leg's own columns. Rock
/// that only the ring of a footing touches does not count, and a leg over a drop is built down to
/// its bearing. A support at a fixed place whose legs are all taken stands there, held by the
/// ground, and sets no block.
///
/// Every station here counts from the start of the line, as in a saved solution, and every height
/// is a world height.
///
/// A bent of two legs under a crosshead every 12 stations, over a road:
///
/// ```java
/// var bent =
///     new Supports.Row(
///         List.of(new Supports.Across(-2, -1), new Supports.Across(1, 2)),
///         1,
///         1,
///         2,
///         new Supports.Every(12, 6),
///         station -> soffit(station) - 3,
///         Optional.of(
///             new Supports.Cap(new Supports.Across(-2, 2), 2, station -> soffit(station) - 1)));
/// var question =
///     new Supports.Question(
///         Supports.walked(line, problem::lower, roles),
///         line.first(),
///         line.last(),
///         List.of(bent),
///         new Supports.Deck(new Supports.Across(-2, 2), station -> surface(station)),
///         OptionalLong.empty(),
///         OptionalLong.empty(),
///         1,
///         1,
///         lowest,
///         highest,
///         4,
///         6,
///         false,
///         List.of(new Supports.Below(new Name("road"), Supports.Below.Kind.ROADWAY, roadway)),
///         KeepOut.read(problem),
///         SupportWorld.of(problem.world(), NaturalGround.read(problem), own::contains, -64));
///
/// switch (Supports.place(question)) {
///   case Supports.Answer.Placed placed -> {
///     Ground ground = Supports.ground(question, placed);
///     // Lay the type over this ground with a TypeRequest.
///   }
///   case Supports.Answer.Unknown unknown -> throw new AssertionError(unknown);
///   case Supports.Answer.Refused refused -> {
///     // Word each of refused.rejections() and stop.
///   }
/// }
/// ```
///
/// ## Reason words
///
/// | Word | Meaning |
/// | --- | --- |
/// | `over_road` | A roadway or the clear height over it |
/// | `over_water` | A cap, or a leg that ends in the air, that does not clear water. With `in_water` it leaves no support out for a cap |
/// | `in_water` | A leg or footing in water, and the bridge does not set `in_water` |
/// | `keep` | A `keep` box |
/// | `protected` | A box the assembly protects |
/// | `built` | Something built that `crosses` names |
/// | `no_bearing` | A column with nothing that bears under it |
/// | `on_ground` | The ground takes every leg of a repeated support, or a cap over them is unheld. It leaves a support out where the deck lies on the ground at its stations |
/// | `loose_cap` | A part of the cap that nothing would hold |
/// | `turns_water` | A block that would turn falling or flowing water onto ground that is dry |
/// | `unnamed` | A block that is neither known natural ground nor named in `crosses`. Under a bridge, natural ground over one keeps it out of the way of whatever does not come down to it |
/// | `spacing` | Moved to keep `least` or to mirror the others, or no layout keeps `least` |
/// | `max_span` | Moved so that no span is longer than `max_span`, or a span no layout closes |
/// | `clearance` | The structure itself does not clear a road or water |
/// | `long` | A support longer than the structure |
/// | `uncaptured` | A cell that a support needs and the snapshot does not hold |
///
/// Known natural ground is what [SupportWorld#natural] says, and for [SupportWorld#of] what
/// Earthworks' tables hold and bedrock. They do not hold every block that a world generates: ice,
/// snow blocks and terracotta are among those that count as `unnamed`. A site lists such a block in
/// `extra_natural`, which also makes it bear.
///
/// ## Limits
///
/// Beside a sharp corner or a curve the Engine's sweep fills columns between two offsets that are
/// in no station's stretch. The library does not read them, so a box, a road or a hole there goes
/// unseen. The independent check stops a support that is built through one.
///
/// A support an even number of stations long that stands at the exact middle counts its earlier
/// station as its middle, so it is one station nearer to the support before it than to the one
/// after. Near `least`, a line and its reverse can then differ in whether there is a layout.
///
/// Three rows that repeat and have to be searched together are slow on a long structure. These
/// times, on a straight line over flat rock, give the order of size. `least` is half of `every`,
/// and a quarter of it in the fifth line:
///
/// | Stations | The three rows | Answer | Time |
/// | --- | --- | --- | --- |
/// | 2,000 | Alike, `every` 40 or less | Refused, a stretch out of reach | under 1 s, 8 s for a stretch of 201 |
/// | 1,000 | Alike, `every` 200 | Refused, a stretch out of reach | 7 s |
/// | 2,000 | `every` about 40, `long` 1 to 3 | Refused, a stretch out of reach | 6 s |
/// | 1,000 | `every` about 200, `long` 1 to 3 | Refused, a stretch out of reach | over 75 s |
/// | 1,000 | `every` about 40, `long` 1 to 3 | Refused, no one stretch at fault | 12 s |
/// | 1,000 | Alike, `every` 200 | Placed | 31 s |
public final class Supports {
  private Supports() {}

  /// Decides where every support can stand. It reads the world and the walked line and changes
  /// nothing, so the same question gives the same answer.
  ///
  /// The structure itself comes first: it has to clear the roads and the water below it and take no
  /// block of one that `crosses` names, and every block under it has to be known natural ground or
  /// named in `crosses`. Either refuses the question at once. A support's place takes nothing built
  /// in its columns, also beside the deck. A bridge's own solve lets be what natural ground lies
  /// over, away from its supports and abutments. A question does not say which columns its
  /// abutments stand in, so here nothing under the deck is let be.
  ///
  /// The wanted places of a row are those of `docs/types.md`: even spacing at `every`, or at `span`
  /// where the structure has one, without the two ends, or the one place of `at`. A repeated
  /// support may stand up to `every - least` stations from its wanted place, and one with `at` up
  /// to `within`.
  ///
  /// A repeated support is left out when every place in its reach is barred by a roadway, a `keep`
  /// box, a protection, water that it may not stand in or something built that `crosses` names. A
  /// support with `at` is never left out. Where a place in reach is free of all of these and fails
  /// for another reason, the question is refused with that reason. The abutments are not judged
  /// here: `TypeLayout` stops where one has nothing to stand on.
  ///
  /// A block that is neither known natural ground nor named in `crosses`, met only by where a
  /// support would stand, bars that place as a fault does: the support moves for it with `unnamed`
  /// as its reason, it is never left out for it, and the question is refused only where no place is
  /// free.
  ///
  /// With `in_water`, water bars no support. A cap that does not clear it is then a fault like any
  /// other: a support with no free place refuses the question with `over_water` and is not left
  /// out.
  ///
  /// The supports that are left stand in the layout that keeps `least` within each row and
  /// `max_span` over all of them with the abutments, has the smallest total move, then the smallest
  /// largest move, then moves toward the middle of the structure, then takes the earlier stations,
  /// those of all rows compared together in order. The order of the rows decides nothing, except
  /// between rows that differ in the heights of their tops alone. Two neighbors of a row never have
  /// to stand farther apart than their wanted places do. Rows do not keep `least` from one another
  /// and may stand in each other, as `TypeLayout` lays them.
  ///
  /// The box of a `max_span` refusal is the first stretch longer than `max_span` that no support
  /// can stand or reach into, which no layout closes. Where no one stretch is like that, and the
  /// supports cannot close them all at once, it is the widest gap of the layout whose longest span
  /// is shortest, and another gap may be just as much at fault.
  ///
  /// Rows bind one another through `max_span` and as mirrored pairs, and in no other way. Rows that
  /// do not bind each other are placed apart, each with its own largest move and its own moves
  /// toward the middle. So where the layouts of the rows by themselves keep `max_span`, those are
  /// the answer.
  ///
  /// A question that is the same seen from either end gets an answer that is too, whenever such a
  /// layout exists, even where another would move less in all. It is the same when its abutments
  /// are as long and each row is its own mirror image or has another row that is, in any order of
  /// the rows. Where there is no such layout, or one row has no image, the order above decides
  /// alone, so of two places as near the one toward the start wins.
  ///
  /// Cost: each support is judged at up to `w = 2 * reach + 1` places. The search of one row of `s`
  /// supports takes `O(s * w^2)` steps, up to `log w` times over. Only where the layouts of the
  /// rows searched apart break `max_span` are all rows searched together. For `n` supports of which
  /// `r` rows repeat, that takes `O(n * w^2 * (least + 1)^(r - 1))` steps, also up to `log w` times
  /// over. Where a support is longer than its row's `least`, that is multiplied by up to the
  /// support's `long`. Rows with one support add nothing where any two of them could change places.
  /// Where rows reach the same stations and their places differ so that they cannot, which takes
  /// rows of different thickness or width beside something that bars them, the steps can double
  /// with each such row. A refusal for `max_span` where no one stretch is at fault searches again
  /// for the smallest span that has a layout, up to `log` of the length times.
  ///
  /// @throws Refusal when the walked line cannot give a column of a support, as `TypeLayout` throws
  public static Answer place(Question question) {
    Objects.requireNonNull(question, "a placement needs a question");
    return new SupportPlacement(question).answer();
  }

  /// The ground that answers [TypeLayout] as an answer decided: each support stands, moves or is
  /// left out as the answer says, and bearing is as the library read it, under the abutments too.
  /// An abutment is as long as the question says. It answers for the question's own supports only,
  /// and no wall turns back on it.
  public static Ground ground(Question question, Answer.Placed answer) {
    Objects.requireNonNull(question, "the ground needs the question");
    Objects.requireNonNull(answer, "the ground needs the answer");
    return AnsweredGround.of(question, answer);
  }

  /// The walked line of a structure, laid by the Engine as `TypeLayout` lays it.
  ///
  /// @param lower the Engine's lowering, `problem::lower`
  /// @param roles the roles of the structure, of which only `body` is used
  public static Walked walked(
      StructureLine line, Function<List<Form>, Lowering> lower, TypeRoles roles) {
    return Walk.of(line, lower, roles);
  }

  /// The blocks that each station of a structure's line covers on the lines beside it, and the way
  /// the line faces there.
  public interface Walked {
    /// The columns of one station's stretch on the line of an offset, negative to the left. Only
    /// their x and z are read, and offset 0 gives the line itself.
    List<Position> stretch(long across, int station);

    /// The way the line faces at a station: east, south, west or north, as the Engine gives it for
    /// the station's cell. A leg is turned by it.
    Side facing(int station);
  }

  /// The deck of a structure, as the shape of each leg is chosen by it.
  ///
  /// @param columns the offsets of its columns, without what hangs from it or stands beside it. For
  ///   a structure with no deck, those of its own body
  /// @param surface the world height of the road's surface at a station of the line, or
  ///   `Long.MAX_VALUE` where nothing runs on the structure
  public record Deck(Across columns, IntToLongFunction surface) {
    /// Checks the values.
    public Deck {
      Objects.requireNonNull(columns, "a deck needs its columns");
      Objects.requireNonNull(surface, "a deck needs the height of its surface");
    }
  }

  /// What a support stands on.
  public enum Bearing {
    /// Rock, three blocks deep.
    ROCK,
    /// One block of rock or soil that does not fall.
    GROUND,
    /// Nothing: its legs end `down` blocks under their tops, or sooner on the ground.
    NONE
  }

  /// A run of offsets across the line, negative to the left, both ends included.
  public record Across(long from, long to) {
    /// Checks the order.
    public Across {
      require(from <= to, "the offsets run from the left to the right");
    }
  }

  /// A beam across the top of the legs.
  ///
  /// @param columns the offsets it covers
  /// @param deep how many blocks deep it is
  /// @param top the height of its highest block when the support's middle is at a station, directly
  ///   under the soffit
  public record Cap(Across columns, long deep, IntToLongFunction top) {
    /// Checks the depth.
    public Cap {
      Objects.requireNonNull(columns, "a cap needs its columns");
      require(deep >= 1, "a cap is at least 1 deep");
      Objects.requireNonNull(top, "a cap needs its height");
    }
  }

  /// Where a support of a row is wanted.
  public sealed interface Spacing {}

  /// Repeated at about `every` stations, spread evenly, or at exactly `every` from a `start`.
  ///
  /// @param least the closest two of them may come
  /// @param start the station of the first one's middle, counted from the structure's first, for an
  ///   even length the earlier of its two middle stations. Empty for supports spread evenly
  public record Every(long every, long least, OptionalLong start) implements Spacing {
    /// Checks the values.
    public Every {
      require(least >= 1 && least <= every, "least is from 1 to every");
      Objects.requireNonNull(start, "a repeated support has a start or none");
      require(start.orElse(0) >= 0, "start is 0 or more");
    }

    /// Supports spread evenly.
    public Every(long every, long least) {
      this(every, least, OptionalLong.empty());
    }
  }

  /// Once, at a fraction of the structure.
  ///
  /// @param at the fraction, from 0 to 1
  /// @param within how many stations it may move either way
  public record At(Rational at, long within) implements Spacing {
    /// Checks the values.
    public At {
      Objects.requireNonNull(at, "a fixed support needs its place");
      require(within >= 0, "within is 0 or more");
    }
  }

  /// One step of the top of a leg. It takes the place of the column at its heights, and reaches
  /// past the column by whole blocks around the leg's rectangle.
  ///
  /// @param deep how many blocks deep it is
  /// @param along how far it reaches past the column along the line
  /// @param left how far it reaches past the column to the left of the line
  /// @param right the same to the right
  public record Step(long deep, long along, long left, long right) {
    /// Checks the sizes.
    public Step {
      require(deep >= 1, "a step is at least 1 deep");
      require(along >= 0 && left >= 0 && right >= 0, "a step's reach is 0 or more");
    }
  }

  /// One support of the type. Its place in the question's list is its row.
  ///
  /// @param legs the offsets of each leg, the left one first, as the type writes them
  /// @param footingOut how far a footing reaches past a leg all round, 0 with no footing
  /// @param footingDeep how deep a footing is, 0 with no footing
  /// @param thick how many stations it covers
  /// @param spacing where it is wanted
  /// @param top the height of the highest block of its legs when its middle is at a station
  /// @param cap the beam on the legs
  /// @param bearing what its legs stand on
  /// @param down with no bearing, how many blocks a leg reaches from its top, and 0 otherwise
  /// @param standing the row of a support whose first station is a number of stations from the
  ///   structure's first, for one under a guide that points move: its legs and their height then
  ///   depend on how far it has moved. Empty for a row that is the same wherever it stands
  /// @param holds for each leg, in the order of `legs`, the offset at which it holds up a guide,
  ///   empty for legs that hold up none. A leg whose rectangle would miss the guide follows the
  ///   line
  /// @param heads for each leg, in the order of `legs`, the steps of its top from the top down, or
  ///   nothing for legs that end as their columns do
  public record Row(
      List<Across> legs,
      long footingOut,
      long footingDeep,
      int thick,
      Spacing spacing,
      IntToLongFunction top,
      Optional<Cap> cap,
      Bearing bearing,
      long down,
      Optional<IntFunction<Row>> standing,
      List<Long> holds,
      List<List<Step>> heads) {
    /// A support whose legs end as their columns do.
    public Row(
        List<Across> legs,
        long footingOut,
        long footingDeep,
        int thick,
        Spacing spacing,
        IntToLongFunction top,
        Optional<Cap> cap,
        Bearing bearing,
        long down,
        Optional<IntFunction<Row>> standing,
        List<Long> holds) {
      this(
          legs,
          footingOut,
          footingDeep,
          thick,
          spacing,
          top,
          cap,
          bearing,
          down,
          standing,
          holds,
          List.of());
    }

    /// A support that holds up no guide.
    public Row(
        List<Across> legs,
        long footingOut,
        long footingDeep,
        int thick,
        Spacing spacing,
        IntToLongFunction top,
        Optional<Cap> cap,
        Bearing bearing,
        long down,
        Optional<IntFunction<Row>> standing) {
      this(
          legs,
          footingOut,
          footingDeep,
          thick,
          spacing,
          top,
          cap,
          bearing,
          down,
          standing,
          List.of());
    }

    /// A support that is the same wherever it stands.
    public Row(
        List<Across> legs,
        long footingOut,
        long footingDeep,
        int thick,
        Spacing spacing,
        IntToLongFunction top,
        Optional<Cap> cap,
        Bearing bearing,
        long down) {
      this(
          legs, footingOut, footingDeep, thick, spacing, top, cap, bearing, down, Optional.empty());
    }

    /// Checks the values and copies the legs.
    public Row {
      legs = List.copyOf(legs);
      require(!legs.isEmpty(), "a support has a leg");
      require(footingOut >= 0 && footingDeep >= 0, "a footing's sizes are 0 or more");
      require(thick >= 1, "a support covers at least 1 station");
      Objects.requireNonNull(spacing, "a support needs its wanted places");
      Objects.requireNonNull(top, "a support needs the height of its legs");
      Objects.requireNonNull(cap, "a support has a cap or none");
      Objects.requireNonNull(bearing, "a support stands on something or on nothing");
      require(
          bearing == Bearing.NONE ? down >= 1 : down == 0,
          "down is at least 1 with no bearing, and 0 otherwise");
      Objects.requireNonNull(standing, "a support is the same wherever it stands or says how");
      holds = List.copyOf(holds);
      require(
          holds.isEmpty() || holds.size() == legs.size(), "each leg holds up a guide or none does");
      heads = heads.stream().map(List::copyOf).toList();
      require(heads.isEmpty() || heads.size() == legs.size(), "each leg has its steps or none has");
    }

    /// How far the footing or a step of a head reaches past a leg.
    long spread() {
      return heads.stream()
          .flatMap(List::stream)
          .mapToLong(step -> Math.max(step.along(), Math.max(step.left(), step.right())))
          .reduce(footingOut, Math::max);
    }

    /// This support with the steps of the top of each leg.
    public Row headed(List<List<Step>> steps) {
      return new Row(
          legs,
          footingOut,
          footingDeep,
          thick,
          spacing,
          top,
          cap,
          bearing,
          down,
          standing,
          holds,
          steps);
    }

    /// This support with the offset at which each leg holds up a guide.
    public Row holding(List<Long> offsets) {
      return new Row(
          legs,
          footingOut,
          footingDeep,
          thick,
          spacing,
          top,
          cap,
          bearing,
          down,
          standing,
          offsets,
          heads);
    }

    /// The row of a support whose first station is `from` stations from the structure's first.
    Row at(int from) {
      return standing.map(row -> row.apply(from)).orElse(this);
    }

    /// A support on rock.
    public Row(
        List<Across> legs,
        long footingOut,
        long footingDeep,
        int thick,
        Spacing spacing,
        IntToLongFunction top,
        Optional<Cap> cap) {
      this(legs, footingOut, footingDeep, thick, spacing, top, cap, Bearing.ROCK, 0);
    }
  }

  /// Something below the structure that `crosses` names.
  ///
  /// @param name its element
  /// @param kind what it is
  /// @param cells for a roadway, the blocks of its surface. A column where the road passes over
  ///   itself has a surface at each of its heights, and every one has to be given. For water, its
  ///   surface blocks; for anything built, its blocks. A built block in a column that has one of
  ///   these is taken to be its own. For a bridge beside, every cell that it writes, and for
  ///   blocks, their cells, neither of which says anything of the rest of the column
  public record Below(Name name, Kind kind, List<Position> cells) {
    /// Copies the cells.
    public Below {
      Objects.requireNonNull(name, "a crossed thing needs its name");
      Objects.requireNonNull(kind, "a crossed thing needs its kind");
      cells = List.copyOf(cells);
    }

    /// What a crossed thing is.
    public enum Kind {
      /// A road, which needs `clear_over_road` above it.
      ROADWAY,
      /// Water, which needs `clear_over_water` above it.
      WATER,
      /// Something built that is no road.
      BUILT,
      /// Another bridge that stands beside this one. Its cells are not crossed: a support, its cap
      /// and its footing keep clear of them and may stand in the same column.
      BESIDE,
      /// Blocks that a crossed element writes off its roadway. A support, its cap and its footing
      /// keep clear of them and may stand in the same column.
      BLOCKS
    }
  }

  /// What [#place] is asked.
  ///
  /// @param walk the walked line
  /// @param first the structure's first station
  /// @param last the structure's last station
  /// @param rows one for each support of the type, in the type's order
  /// @param deck the structure's deck
  /// @param maxSpan the type's `max_span`
  /// @param span the structure's own `span`, which replaces the `every` of repeated supports
  /// @param startAbutment how many stations long the abutment at the first station is, 0 where that
  ///   end has none
  /// @param endAbutment how many stations long the one at the last station is, 0 where that end has
  ///   none
  /// @param lowest the height of the lowest block of the deck, and of what hangs from it, or of the
  ///   deck it carries, in each column under it, by the column at height 0. Supports, caps and
  ///   abutments are not counted
  /// @param highest the height of the highest block of the structure, or of the deck it carries, in
  ///   each column of `lowest`. A road or named water from `lowest` to here is one that the
  ///   structure takes, and one above passes over the bridge
  /// @param clearOverRoad the blocks that stay clear over a road, `clear_over_road`
  /// @param clearOverWater the blocks that stay clear over water, `clear_over_water`
  /// @param inWater whether the bridge sets `in_water`
  /// @param below the roadways, waters and built things that `crosses` names
  /// @param keepOut the boxes the structure may not touch
  /// @param world the blocks around it
  /// @param grounded the stations, counted from `first`, at which the deck lies directly on natural
  ///   ground. The ground bears it there as a support does: `max_span` counts it as one, and a
  ///   repeated support wanted there that cannot stand is left out
  /// @param resting the columns, at height 0, in which natural ground is directly under the lowest
  ///   block of the deck and of what hangs from it. A repeated support whose own legs all stand in
  ///   such columns counts as on the ground there too
  public record Question(
      Walked walk,
      int first,
      int last,
      List<Row> rows,
      Deck deck,
      OptionalLong maxSpan,
      OptionalLong span,
      int startAbutment,
      int endAbutment,
      Map<Position, Long> lowest,
      Map<Position, Long> highest,
      long clearOverRoad,
      long clearOverWater,
      boolean inWater,
      List<Below> below,
      KeepOut keepOut,
      SupportWorld world,
      Set<Integer> grounded,
      Set<Position> resting) {
    /// Checks the values and copies the collections.
    public Question {
      Objects.requireNonNull(walk, "a question needs the walked line");
      require(first >= 0 && first < last, "a structure has at least two stations");
      rows = List.copyOf(rows);
      Objects.requireNonNull(deck, "a question needs the structure's deck");
      Objects.requireNonNull(maxSpan, "a question has max_span or none");
      require(span.isEmpty() || span.getAsLong() >= 1, "span is at least 1");
      require(startAbutment >= 0 && endAbutment >= 0, "an abutment's length is 0 or more");
      lowest = Collections.unmodifiableMap(new TreeMap<>(lowest));
      require(!lowest.isEmpty(), "a structure has columns");
      highest = Collections.unmodifiableMap(new TreeMap<>(highest));
      require(
          highest.keySet().equals(lowest.keySet()), "each column has a lowest and a highest block");
      for (Map.Entry<Position, Long> column : lowest.entrySet()) {
        require(
            Objects.requireNonNull(highest.get(column.getKey())) >= column.getValue(),
            "the highest block of a column is not below its lowest");
      }
      require(clearOverRoad >= 0 && clearOverWater >= 0, "a clear height is 0 or more");
      below = List.copyOf(below);
      Objects.requireNonNull(keepOut, "a question needs the boxes to keep off");
      Objects.requireNonNull(world, "a question needs the world");
      grounded = Collections.unmodifiableSet(new TreeSet<>(grounded));
      resting = Collections.unmodifiableSet(new TreeSet<>(resting));
    }

    /// A question of a structure that does not lie on the ground.
    public Question(
        Walked walk,
        int first,
        int last,
        List<Row> rows,
        Deck deck,
        OptionalLong maxSpan,
        OptionalLong span,
        int startAbutment,
        int endAbutment,
        Map<Position, Long> lowest,
        Map<Position, Long> highest,
        long clearOverRoad,
        long clearOverWater,
        boolean inWater,
        List<Below> below,
        KeepOut keepOut,
        SupportWorld world) {
      this(
          walk,
          first,
          last,
          rows,
          deck,
          maxSpan,
          span,
          startAbutment,
          endAbutment,
          lowest,
          highest,
          clearOverRoad,
          clearOverWater,
          inWater,
          below,
          keepOut,
          world,
          Set.of(),
          Set.of());
    }
  }

  /// What [#place] or [TypeSupports#settle] answers. Only a trial can give [Unknown].
  public sealed interface Answer {
    /// A layout.
    ///
    /// @param places every support of every row, by row and then along the line
    /// @param longestSpan the most stations between two neighboring supports or abutments
    /// @param bearings the height of the highest rock that bears in each column under the
    ///   structure, a support or a cap, by the column at height 0
    /// @param ground the height of the highest firm ground in each column of a support that does
    ///   not ask for rock, and has some within its reach
    /// @param rested the stations, counted from the first, of the places where a repeated support
    ///   that is left out would have the ground under every column of its legs, which holds the
    ///   deck there in its place
    record Placed(
        List<Place> places,
        long longestSpan,
        Map<Position, Long> bearings,
        Map<Position, Long> ground,
        Set<Integer> rested)
        implements Answer {
      /// Copies the collections.
      public Placed {
        places = List.copyOf(places);
        bearings = Collections.unmodifiableMap(new TreeMap<>(bearings));
        ground = Collections.unmodifiableMap(new TreeMap<>(ground));
        rested = Collections.unmodifiableSet(new TreeSet<>(rested));
      }
    }

    /// The caller cannot account for an element. Give its blocks or name it in the design before
    /// trying again. An unexplained cell cannot be assumed free. The same answer comes for a given
    /// bridge that the design does not name, where its blocks are under the deck and the one asked
    /// about crosses or carries a road: whether they bar a support depends on what the two cross.
    ///
    /// @param element the missing crossing, neighbor, source or builder, or that unnamed bridge
    /// @param at the cell a builder left, empty when the trial could not read an element
    record Unknown(Name element, Optional<Position> at) implements Answer {
      /// Requires the element, even without a particular cell.
      public Unknown {
        Objects.requireNonNull(element, "element");
        Objects.requireNonNull(at, "at");
      }

      /// The element built a block at this cell.
      public Unknown(Name element, Position at) {
        this(element, Optional.of(at));
      }
    }

    /// No layout.
    ///
    /// @param rejections why, one or more
    record Refused(List<Rejection> rejections) implements Answer {
      /// Copies the list.
      public Refused {
        rejections = List.copyOf(rejections);
      }
    }
  }

  /// One support of a layout.
  ///
  /// @param row its row in the question
  /// @param wanted the station its middle is wanted at
  /// @param station the station its middle is at, `wanted` when it is left out. A support an even
  ///   number of stations long has two middle stations, and this is the one nearer the middle of
  ///   the structure, the earlier where both are as near. `TypeLayout` takes the same one, and the
  ///   row's tops are asked for there
  /// @param move how many stations its first station is from the wanted one, toward the end of the
  ///   line when above 0. It is how far the support moved, which `station` less `wanted` is not:
  ///   the two differ by 1 where a support an even number long moves past the middle. To name both
  ///   places of a move, give `wanted` and `wanted` plus `move`
  /// @param footings for each leg of its row, the height of its lowest level block, which is
  ///   directly above the highest bearing under it that is below its top, or empty for a leg that
  ///   the ground takes. None for a support that is left out
  /// @param reason why it moved or was left out, one of the reason words, empty when neither
  /// @param crossed the named thing behind the reason
  /// @param leftOut whether it is left out
  /// @param trees the logs, leaves and vines where it stands, which have to be cleared
  public record Place(
      int row,
      int wanted,
      int station,
      int move,
      List<OptionalLong> footings,
      String reason,
      Optional<Name> crossed,
      boolean leftOut,
      List<Position> trees) {
    /// Copies the lists.
    public Place {
      footings = List.copyOf(footings);
      trees = List.copyOf(trees);
    }
  }

  /// One reason for no layout.
  ///
  /// @param reason one of the reason words
  /// @param box the blocks concerned
  /// @param station the station concerned
  /// @param crossed the named thing behind the reason
  public record Rejection(String reason, Box box, int station, Optional<Name> crossed) {}

  private static void require(boolean holds, String rule) {
    if (!holds) {
      throw new IllegalArgumentException(rule);
    }
  }
}
