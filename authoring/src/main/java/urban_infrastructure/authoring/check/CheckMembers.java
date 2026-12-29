package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// What a layout says it built and joined, which the rows hold against the finished cells. Every
/// position is a block of the world. `TypeLayout.members` gives them for a structure type.
///
/// @param guides each unbroken run of a guide that is built
/// @param braces each straight line of a brace
/// @param supports each leg of each support
/// @param asked what the type and the structure ask of the cells where they are free to ask
/// @param wall what the type and the structure ask of a wall, empty for any other structure
/// @param shared the blocks of the ends that a structure beside fills, which the ends leave to it
public record CheckMembers(
    List<Guide> guides,
    List<Brace> braces,
    List<Support> supports,
    Asked asked,
    Optional<Wall> wall,
    Optional<CheckLock> lock,
    Optional<CheckCulvert> culvert,
    Optional<CheckWeir> weir,
    Set<Position> shared) {
  /// Copies the lists.
  public CheckMembers {
    guides = List.copyOf(guides);
    braces = List.copyOf(braces);
    supports = List.copyOf(supports);
    Objects.requireNonNull(asked, "a check needs what is asked");
    Objects.requireNonNull(wall, "a check needs a wall or none");
    Objects.requireNonNull(lock, "a check needs a lock or none");
    Objects.requireNonNull(culvert, "a check needs a culvert or none");
    Objects.requireNonNull(weir, "a check needs a weir or none");
    shared = Collections.unmodifiableSet(shared);
  }

  /// What the check is told of a structure whose ends leave nothing to a structure beside.
  public CheckMembers(
      List<Guide> guides,
      List<Brace> braces,
      List<Support> supports,
      Asked asked,
      Optional<Wall> wall,
      Optional<CheckLock> lock,
      Optional<CheckCulvert> culvert,
      Optional<CheckWeir> weir) {
    this(guides, braces, supports, asked, wall, lock, culvert, weir, Set.of());
  }

  /// This for one whose ends leave some blocks to a structure beside.
  public CheckMembers sharing(Set<Position> blocks) {
    return new CheckMembers(guides, braces, supports, asked, wall, lock, culvert, weir, blocks);
  }

  /// What the check is told of a weir, which has none of the rest.
  public static CheckMembers of(CheckWeir weir) {
    return new CheckMembers(
        List.of(),
        List.of(),
        List.of(),
        Asked.DEFAULT,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.of(weir));
  }

  /// What the check is told of a structure that is no lock, culvert or weir.
  public CheckMembers(
      List<Guide> guides,
      List<Brace> braces,
      List<Support> supports,
      Asked asked,
      Optional<Wall> wall) {
    this(
        guides,
        braces,
        supports,
        asked,
        wall,
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  /// What the check is told of a lock, which has none of the rest.
  public static CheckMembers of(CheckLock lock) {
    return new CheckMembers(
        List.of(),
        List.of(),
        List.of(),
        Asked.DEFAULT,
        Optional.empty(),
        Optional.of(lock),
        Optional.empty(),
        Optional.empty());
  }

  /// What the check is told of a culvert, which has none of the rest.
  public static CheckMembers of(CheckCulvert culvert) {
    return new CheckMembers(
        List.of(),
        List.of(),
        List.of(),
        Asked.DEFAULT,
        Optional.empty(),
        Optional.empty(),
        Optional.of(culvert),
        Optional.empty());
  }

  /// The members of a structure that is no wall.
  public CheckMembers(List<Guide> guides, List<Brace> braces, List<Support> supports, Asked asked) {
    this(guides, braces, supports, asked, Optional.empty());
  }

  /// The same held to what a type asks when it writes nothing.
  public CheckMembers(List<Guide> guides, List<Brace> braces, List<Support> supports) {
    this(guides, braces, supports, Asked.DEFAULT);
  }

  /// Nothing to hold the cells to.
  public static CheckMembers none() {
    return new CheckMembers(List.of(), List.of(), List.of());
  }

  /// What a wall's type and the structure ask of its cells.
  ///
  /// @param stations the top at each station, from the first to the last
  /// @param ends each end at which the wall turns back where the ground behind it is low, none for
  ///   a wall that never does
  /// @param bearing what the wall stands on
  /// @param leastCourses the fewest courses at a station, its coping not counted
  /// @param maxStep the largest step of the top between two neighboring stations
  /// @param coping whether the wall has a coping
  /// @param copingOut how far the coping reaches past the wall
  /// @param seal what holds the water of a wall that holds water, empty for any other
  public record Wall(
      List<Station> stations,
      List<End> ends,
      Bearing bearing,
      long leastCourses,
      long maxStep,
      boolean coping,
      long copingOut,
      Optional<Seal> seal) {
    /// Copies the lists.
    public Wall {
      stations = List.copyOf(stations);
      ends = List.copyOf(ends);
      Objects.requireNonNull(bearing, "a wall stands on something");
      Objects.requireNonNull(seal, "a wall needs a seal or none");
    }

    /// A wall that holds no water.
    public Wall(
        List<Station> stations,
        List<End> ends,
        Bearing bearing,
        long leastCourses,
        long maxStep,
        boolean coping,
        long copingOut) {
      this(stations, ends, bearing, leastCourses, maxStep, coping, copingOut, Optional.empty());
    }

    /// This wall as one that holds water.
    public Wall sealed(Seal by) {
      return new Wall(
          stations, ends, bearing, leastCourses, maxStep, coping, copingOut, Optional.of(by));
    }
  }

  /// What a wall that holds water is held to. Its sealed layer is every column under its top, up to
  /// the level.
  ///
  /// @param level the height of the highest block of water that the wall holds
  /// @param ends what lies past each end of the wall, its start first
  /// @param followed the cells past the ends that an element following the wall wrote, which do not
  ///   open an end
  /// @param seals whether a block of the wall holds water back
  /// @param tight whether water gets no further at a cell past the wall or under it
  /// @param open the columns, at height 0, of the wall's spillways, which are open at the level
  public record Seal(
      long level,
      List<EndWater.End> ends,
      Set<Position> followed,
      Predicate<BlockState> seals,
      Tight tight,
      Set<Position> open) {
    /// Copies the list and the sets.
    public Seal {
      ends = List.copyOf(ends);
      followed = Collections.unmodifiableSet(new TreeSet<>(followed));
      Objects.requireNonNull(seals, "a seal needs its blocks");
      Objects.requireNonNull(tight, "a seal needs what is tight");
      open = Collections.unmodifiableSet(new TreeSet<>(open));
    }

    /// The seal of a wall with no spillway.
    public Seal(
        long level,
        List<EndWater.End> ends,
        Set<Position> followed,
        Predicate<BlockState> seals,
        Tight tight) {
      this(level, ends, followed, seals, tight, Set.of());
    }
  }

  /// The top of a wall at one station.
  ///
  /// @param columns the columns under the top, each at height 0
  /// @param top the height of its highest block there, its coping not counted
  /// @param coped the columns that its coping can be in, each at height 0
  /// @param held the columns of either whose highest block is at another height, under the deck of
  ///   what the wall carries
  public record Station(
      Set<Position> columns, long top, Set<Position> coped, Map<Position, Long> held) {
    /// Copies the sets, in order.
    public Station {
      columns = Collections.unmodifiableSet(new TreeSet<>(columns));
      coped = Collections.unmodifiableSet(new TreeSet<>(coped));
      held = Collections.unmodifiableMap(new TreeMap<>(held));
    }

    /// The height of the highest block in one of the columns, its coping not counted.
    long top(Position column) {
      return held.getOrDefault(column, top);
    }
  }

  /// One end of a wall that turns back.
  ///
  /// @param behind the cell behind the end at the height that the ground there has to reach, or the
  ///   wall turns back
  /// @param returns the highest block of each column of the return, its coping not counted
  public record End(Position behind, Set<Position> returns) {
    /// Copies the set, in order.
    public End {
      Objects.requireNonNull(behind, "an end has a cell behind it");
      returns = Collections.unmodifiableSet(new TreeSet<>(returns));
    }
  }

  /// What a column stands on to be held.
  public enum Bearing {
    /// Rock, three blocks deep.
    ROCK,
    /// One block of rock or soil that does not fall.
    GROUND,
    /// Nothing: the column may end in the air.
    NONE
  }

  /// What a type and a structure ask of the finished cells where a person can change it.
  ///
  /// @param clearOverDeck the blocks over the deck that no guide or support beside it, and no brace
  ///   from them, may take, 0 for none
  /// @param floating whether cells need no path to the ground
  /// @param abutments what the abutments stand on
  /// @param maxStep the largest step between two columns of the deck that share a side
  public record Asked(long clearOverDeck, boolean floating, Bearing abutments, long maxStep) {
    /// What holds where nothing is written.
    public static final Asked DEFAULT = new Asked(4, false, Bearing.ROCK, 1);

    /// Refuses a record without a bearing.
    public Asked {
      Objects.requireNonNull(abutments, "an abutment stands on something");
    }
  }

  /// One run of a built guide, such as a rib, a cable or a chord.
  ///
  /// @param cells its blocks
  /// @param meets the blocks of each thing it has to share a block or a face with
  /// @param partners the blocks of each guide that it carries on into, or that carries on into it
  /// @param beside whether it stands beside the deck, so that none of it may stand over it
  /// @param crossings where it is over the deck all the same, as a guide that changes across can be
  public record Guide(
      Set<Position> cells,
      List<Set<Position>> meets,
      List<Set<Position>> partners,
      boolean beside,
      List<Crossing> crossings) {
    /// Copies the collections.
    public Guide {
      cells = Collections.unmodifiableSet(new TreeSet<>(cells));
      meets = meets.stream().map(CheckMembers::ordered).toList();
      partners = partners.stream().map(CheckMembers::ordered).toList();
      crossings = List.copyOf(crossings);
    }

    /// A run that is beside the deck along its whole length, or nowhere.
    ///
    /// @param cells its blocks
    /// @param meets as the record has them
    /// @param partners as the record has them
    /// @param beside whether it stands beside the deck
    public Guide(
        Set<Position> cells,
        List<Set<Position>> meets,
        List<Set<Position>> partners,
        boolean beside) {
      this(cells, meets, partners, beside, List.of());
    }
  }

  /// A station at which a guide that is beside the deck elsewhere is over it.
  ///
  /// @param stands the blocks of the guide itself at that station
  /// @param cells those, with the blocks around it that join it to the stations on either side. One
  ///   of these may stand over the deck only when it is no lower than the lowest of `stands`
  public record Crossing(Set<Position> stands, Set<Position> cells) {
    /// Copies the collections.
    public Crossing {
      stands = Collections.unmodifiableSet(new TreeSet<>(stands));
      cells = Collections.unmodifiableSet(new TreeSet<>(cells));
    }
  }

  /// One line of a brace, such as a hanger, a post or a diagonal.
  ///
  /// @param blocks its blocks from one end to the other, at least one
  /// @param first the blocks of what the first block has to be of or share a face with. None for an
  ///   end on a line that is not built, where any other block of the structure or of the carried
  ///   deck will do, and where both ends are such, one for any block of the line
  /// @param last the same for the last block
  /// @param joints the blocks of its joints, none for a line without them
  /// @param beside whether both the things it is on stand beside the deck, on one side, so that
  ///   none of it may stand over the deck. A beam across and a rafter are not beside it
  /// @param clearOverDeck the clear height that its record writes, or empty for the type's
  public record Brace(
      List<Position> blocks,
      Set<Position> first,
      Set<Position> last,
      Set<Position> joints,
      boolean beside,
      OptionalLong clearOverDeck) {
    /// Checks the line and copies the collections.
    public Brace {
      blocks = List.copyOf(blocks);
      if (blocks.isEmpty()) {
        throw new IllegalArgumentException("a brace line has a block");
      }
      first = Collections.unmodifiableSet(new TreeSet<>(first));
      last = Collections.unmodifiableSet(new TreeSet<>(last));
      joints = Collections.unmodifiableSet(new TreeSet<>(joints));
      Objects.requireNonNull(clearOverDeck, "a line has a clear height or none of its own");
    }

    /// A line whose record writes no clear height.
    public Brace(
        List<Position> blocks,
        Set<Position> first,
        Set<Position> last,
        Set<Position> joints,
        boolean beside) {
      this(blocks, first, last, joints, beside, OptionalLong.empty());
    }
  }

  /// The rectangle of a leg that stands as its type writes it: `wide` by `thick` columns along x
  /// and z, either way round.
  ///
  /// @param wide the offsets that its type gives it
  /// @param thick the stations that it covers
  /// @param columns its columns, each at height 0
  /// @param top the height of the highest block of each
  public record Rectangle(int wide, int thick, Set<Position> columns, long top) {
    /// Copies the set, in order.
    public Rectangle {
      columns = Collections.unmodifiableSet(new TreeSet<>(columns));
    }
  }

  /// One leg of a support.
  ///
  /// @param cells the blocks of its column and footing, none for a leg that sets no block
  /// @param column those of its column alone, without the footing
  /// @param heads where the top of a column would be that sets nothing for the rock there. Each of
  ///   these of a leg with no block has to be bearing rock, and a guide may lie on one that is
  ///   instead of on the support. None for a leg that was left out
  /// @param at a block to name the leg by when it has neither
  /// @param firstStation the first station of the line that it covers
  /// @param lastStation the last one
  /// @param fixed whether it stands at a fixed place, `at`, so that it has to be on bearing
  /// @param beside whether it stands beside the deck, so that none of it may stand over it
  /// @param part the role its column is built of, empty when not said. Two supports of one part
  ///   merge where they meet
  /// @param entry the place of its record in the type's supports, from 0
  /// @param bearing what it stands on
  /// @param foot the height that its column reaches down to where no ground ends it sooner, for a
  ///   leg that ends in the air, or empty
  /// @param rectangle where its column has to be whole, or empty for a leg that follows the line,
  ///   where no rectangle of its size fits
  public record Support(
      Set<Position> cells,
      Set<Position> column,
      List<Position> heads,
      Position at,
      int firstStation,
      int lastStation,
      boolean fixed,
      boolean beside,
      String part,
      int entry,
      Bearing bearing,
      OptionalLong foot,
      Optional<Rectangle> rectangle) {
    /// Copies the collections.
    public Support {
      cells = Collections.unmodifiableSet(new TreeSet<>(cells));
      column = Collections.unmodifiableSet(new TreeSet<>(column));
      heads = List.copyOf(heads);
      Objects.requireNonNull(part, "a part may be empty, not null");
      Objects.requireNonNull(bearing, "a support stands on something");
      Objects.requireNonNull(foot, "a foot may be empty, not null");
      Objects.requireNonNull(rectangle, "a rectangle may be empty, not null");
    }

    /// A leg that is not held to a size.
    public Support(
        Set<Position> cells,
        Set<Position> column,
        List<Position> heads,
        Position at,
        int firstStation,
        int lastStation,
        boolean fixed,
        boolean beside,
        String part,
        int entry,
        Bearing bearing,
        OptionalLong foot) {
      this(
          cells,
          column,
          heads,
          at,
          firstStation,
          lastStation,
          fixed,
          beside,
          part,
          entry,
          bearing,
          foot,
          Optional.empty());
    }

    /// A support that does not end in the air.
    public Support(
        Set<Position> cells,
        Set<Position> column,
        List<Position> heads,
        Position at,
        int firstStation,
        int lastStation,
        boolean fixed,
        boolean beside,
        String part,
        int entry,
        Bearing bearing) {
      this(
          cells,
          column,
          heads,
          at,
          firstStation,
          lastStation,
          fixed,
          beside,
          part,
          entry,
          bearing,
          OptionalLong.empty());
    }

    /// A leg on rock, of a part that is not said.
    public Support(
        Set<Position> cells,
        Set<Position> column,
        List<Position> heads,
        Position at,
        int firstStation,
        int lastStation,
        boolean fixed,
        boolean beside) {
      this(cells, column, heads, at, firstStation, lastStation, fixed, beside, "", 0, Bearing.ROCK);
    }
  }

  /// The blocks of a set in the order of their positions. A check stops at the first block that
  /// answers, and reads the world up to there, so its sets must not differ in order from one start
  /// of the JVM to the next, as those of `Set.copyOf` do.
  private static Set<Position> ordered(Set<Position> blocks) {
    return Collections.unmodifiableSet(new TreeSet<>(blocks));
  }
}
