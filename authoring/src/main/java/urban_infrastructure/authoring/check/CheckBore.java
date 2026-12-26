package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.assemblyengine.extension.api.space.BlockState;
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
public record CheckBore(
    List<Column> columns,
    long height,
    List<Mouth> mouths,
    long reach,
    long minCover,
    Set<Position> planned) {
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
    if (height < 1) {
      throw new IllegalArgumentException("a clear space is a block high or more, not " + height);
    }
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
  public record Mouth(Position end, long dx, long dz) {
    /// Refuses a mouth without a cell.
    public Mouth {
      Objects.requireNonNull(end, "a mouth is at a cell");
    }
  }
}
