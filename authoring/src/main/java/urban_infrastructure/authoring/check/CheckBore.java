package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// What a tunnel asks of its finished cells. The columns are those of the clear space that the
/// layout made, at the heights that the line has beside each, so that the rows can find the clear
/// space taken and the lining open.
///
/// @param columns the columns of the clear space, one record for each pass of the line beside it
/// @param height how many blocks of each column are clear
/// @param mouths the two ends of the line, where the clear space is open along it
/// @param reach how far from an end a step out of the clear space still counts as out of its mouth
/// @param minCover the least solid blocks over the lining
/// @param planned the blocks of the surface of each crossed roadway, which count as solid whether
///   they are built yet or not
/// @param covered the columns of the covered stations, and those of bored ones that ask for the
///   ground of a road over them
/// @param road the line that the tunnel is on, whose carried deck past an end is the road's
/// @param uncovered the columns, at height 0, that ask for no cover, those of a collar or of the
///   front of a slanted mouth, which may stand out of the ground
/// @param portals the portals of the tunnel, none for one with flush ends
/// @param guard the box of the protection that the solve proposes, empty where it proposes none
public record CheckBore(
    List<Column> columns,
    long height,
    List<Mouth> mouths,
    long reach,
    long minCover,
    Set<Position> planned,
    List<Covered> covered,
    Road road,
    Set<Position> uncovered,
    List<Portal> portals,
    Optional<Box> guard) {
  private static final Pattern FALLING =
      Pattern.compile(
          "minecraft:((red_|suspicious_)?sand|(suspicious_)?gravel|.*_concrete_powder"
              + "|(chipped_|damaged_)?anvil)");

  /// What grows in a cave, fills less than its cell and holds up no ground.
  private static final Pattern GROWTH =
      Pattern.compile(
          "minecraft:(cobweb|vine|pointed_dripstone|(small|medium|large)_amethyst_bud"
              + "|amethyst_cluster|sculk_vein)");

  /// The blocks that somebody put there, which fill less than their cell and hold up no ground.
  private static final Pattern FITTINGS =
      Pattern.compile(
          "minecraft:((.*_)?torch|(soul_)?fire|.*_carpet|(.*_)?rail|.*_sign|.*_banner|ladder"
              + "|lever|.*_button|.*_pressure_plate|redstone_wire)");

  /// Copies the lists and checks the sizes.
  ///
  /// @throws IllegalArgumentException when the height is below 1, which is a fault of the caller
  public CheckBore {
    columns = List.copyOf(columns);
    mouths = List.copyOf(mouths);
    planned = Collections.unmodifiableSet(new LinkedHashSet<>(planned));
    covered = List.copyOf(covered);
    Objects.requireNonNull(road, "a tunnel is on a line");
    uncovered = Collections.unmodifiableSet(new LinkedHashSet<>(uncovered));
    portals = List.copyOf(portals);
    Objects.requireNonNull(guard, "a tunnel without a protection has an empty one");
    if (height < 1) {
      throw new IllegalArgumentException("a clear space is a block high or more, not " + height);
    }
  }

  /// A tunnel with no protection.
  public CheckBore(
      List<Column> columns,
      long height,
      List<Mouth> mouths,
      long reach,
      long minCover,
      Set<Position> planned,
      List<Covered> covered,
      Road road,
      Set<Position> uncovered,
      List<Portal> portals) {
    this(
        columns,
        height,
        mouths,
        reach,
        minCover,
        planned,
        covered,
        road,
        uncovered,
        portals,
        Optional.empty());
  }

  /// A tunnel with flush ends and no protection.
  public CheckBore(
      List<Column> columns,
      long height,
      List<Mouth> mouths,
      long reach,
      long minCover,
      Set<Position> planned,
      List<Covered> covered,
      Road road) {
    this(columns, height, mouths, reach, minCover, planned, covered, road, Set.of(), List.of());
  }

  /// A tunnel that asks for no cover, whose line has nothing past its ends and which has no
  /// protection.
  public CheckBore(
      List<Column> columns,
      long height,
      List<Mouth> mouths,
      long reach,
      long minCover,
      Set<Position> planned) {
    this(columns, height, mouths, reach, minCover, planned, List.of(), Road.NONE);
  }

  /// Whether a block falls where nothing is left under it.
  public static boolean falls(BlockState state) {
    return FALLING.matcher(state.block()).matches();
  }

  /// Whether a block over the lining counts toward `min_cover`: it is solid, natural or built, and
  /// no air, water, lava, leaf or plant.
  public static boolean covers(BlockState state) {
    return !CheckCells.air(state)
        && !CheckCells.holdsWater(state)
        && !state.block().equals("minecraft:lava")
        && !CheckCells.plant(state)
        && !GROWTH.matcher(state.block()).matches()
        && !FITTINGS.matcher(state.block()).matches();
  }

  /// Whether the cover count passes over a block and starts anew above it: air, as in a dry cave,
  /// what grows in one, or a plant such as the crown of a tree that stands there. A block that
  /// holds water is none of these, since the water is what matters over a roof.
  public static boolean loose(BlockState state) {
    return !CheckCells.holdsWater(state)
        && (CheckCells.air(state)
            || CheckCells.plant(state)
            || GROWTH.matcher(state.block()).matches());
  }

  /// One portal of a tunnel.
  ///
  /// @param wall what a headwall is held to as a wall is, its one station being the portal's, empty
  ///   for another portal
  /// @param cover the cells that a headwall or a collar has to fill, none for another portal
  /// @param mouth the cells of the clear space at the portal and one step out of it, none of which
  ///   the portal may take
  /// @param threshold the floor of the opening, where the host's deck may stand
  public record Portal(
      Optional<CheckMembers.Wall> wall,
      Set<Position> cover,
      Set<Position> mouth,
      Set<Position> threshold) {
    /// A portal with no separate threshold to check.
    public Portal(Optional<CheckMembers.Wall> wall, Set<Position> cover, Set<Position> mouth) {
      this(wall, cover, mouth, Set.of());
    }

    /// Copies the sets, in order.
    public Portal {
      Objects.requireNonNull(wall, "a portal has a wall or none");
      cover = Collections.unmodifiableSet(new LinkedHashSet<>(cover));
      mouth = Collections.unmodifiableSet(new LinkedHashSet<>(mouth));
      threshold = Collections.unmodifiableSet(new LinkedHashSet<>(threshold));
    }
  }

  /// One column that asks something of an earthwork or is judged as one that could: every column of
  /// a covered station, and a column of a bored one under a road.
  ///
  /// @param at the column, at height 0
  /// @param top the height of the ground it asks for
  /// @param from the lowest cell of the uppermost room, above `to` where there is none
  /// @param to the highest cell of that room
  /// @param refilled the heights under the ground of the column that the earthwork fills again
  /// @param asks whether it asks for anything. One that does not, such as one whose cover a road
  ///   completes, has no ground cut over it.
  /// @param bored whether the station is bored, so that cover which stands there now counts
  public record Covered(
      Position at, long top, long from, long to, List<Long> refilled, boolean asks, boolean bored) {
    /// Copies the heights and refuses a column without a place.
    public Covered {
      Objects.requireNonNull(at, "a covered column is somewhere");
      refilled = List.copyOf(refilled);
    }

    /// A column of a covered station with nothing to fill again under its ground.
    public Covered(Position at, long top, long from, long to) {
      this(at, top, from, to, List.of(), true, false);
    }
  }

  /// The whole line that a tunnel is on and its stretch of it.
  ///
  /// @param stations the cell of the line at each station
  /// @param first the tunnel's first station
  /// @param last the tunnel's last station
  /// @param reach how many stations past an end the carried deck is the road's alone
  /// @param sides the columns, at height 0, past an end that are the tunnel's sides all the same
  public record Road(
      List<Position> stations, long first, long last, long reach, Set<Position> sides) {
    /// A line without stations, which has nothing past an end.
    static final Road NONE = new Road(List.of(), 0, 0, 0);

    /// Copies the stations and the sides.
    public Road {
      stations = List.copyOf(stations);
      sides = Collections.unmodifiableSet(new LinkedHashSet<>(sides));
    }

    /// A road with nothing past its ends but its own deck.
    public Road(List<Position> stations, long first, long last, long reach) {
      this(stations, first, last, reach, Set.of());
    }
  }

  /// One column of the clear space on one pass of the line.
  ///
  /// @param floor its lowest block
  /// @param lowest the lowest height that the clear space may start at here, where the line steps
  ///   near the column
  /// @param highest the highest such height
  /// @param pass which pass of the line beside this column it is, counted along the line
  public record Column(Position floor, long lowest, long highest, long pass) {
    /// Refuses a column without a floor.
    public Column {
      Objects.requireNonNull(floor, "a column has a floor");
    }
  }

  /// An end of the line.
  ///
  /// @param end the line's cell there
  /// @param dx the way out of the end along x
  /// @param dz the way out of the end along z
  /// @param way the cells of the clear space on the line just past the end, which on a bend do not
  ///   all lie that way from it
  public record Mouth(Position end, long dx, long dz, Set<Position> way) {
    /// Refuses a mouth without a cell, and copies the way in.
    public Mouth {
      Objects.requireNonNull(end, "a mouth is at a cell");
      way = Collections.unmodifiableSet(new LinkedHashSet<>(way));
    }

    /// An end with nothing of its way in that the way out does not tell.
    public Mouth(Position end, long dx, long dz) {
      this(end, dx, dz, Set.of());
    }
  }
}
