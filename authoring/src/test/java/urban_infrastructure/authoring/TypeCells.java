package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.LongBinaryOperator;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;

/// A type laid on a level line toward +x at height 64, over flat ground 10 blocks below unless a
/// test says otherwise. Its cells are read a column at a time: a station, then an offset to the
/// right of the line.
final class TypeCells {
  static final long LINE = 64;
  static final Ground BED = Ground.level(LINE - 10);

  private final Map<Position, String> cells;

  /// The cells of the sweep and those that are laid one by one.
  private final Map<Position, String> built;

  final TypeLayout layout;

  private TypeCells(Map<Position, String> cells, TypeLayout layout) {
    this.cells = cells;
    this.layout = layout;
    this.built = new HashMap<>(cells);
    layout.cells().stream()
        .filter(cell -> cell.part() != null)
        .forEach(cell -> built.put(cell.at(), LaidCells.told(cell.part())));
  }

  /// A bridge with a deck 5 wide, or a wall or a tunnel with no deck.
  static TypeCells of(StructureType.Kind kind, String members, long length) {
    TypeDeck deck =
        kind == StructureType.Kind.BRIDGE ? TypeDeck.section(new Name("deck_5")) : TypeDeck.none();
    return of(kind, members, length, deck, BED, TypeRequest.Choices.none());
  }

  static TypeCells of(
      StructureType.Kind kind,
      String members,
      long length,
      TypeDeck deck,
      Ground ground,
      TypeRequest.Choices choices) {
    return on(TypeSite.straight(length), kind, members, deck, ground, choices);
  }

  /// A type laid along a line or a stretch of one.
  static TypeCells on(
      StructureLine line,
      StructureType.Kind kind,
      String members,
      TypeDeck deck,
      Ground ground,
      TypeRequest.Choices choices) {
    String word =
        switch (kind) {
          case BRIDGE -> "bridge_type";
          case WALL -> "wall_type";
          case TUNNEL -> "tunnel_type";
        };
    var types = TypeText.read(word + " t {\n" + members + "\n}");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), kind);
    TypeLayout layout =
        TypeLayout.lay(
            type,
            new TypeRequest(
                line, TypeSite.engine(), TypeSite.kit(), ground, TypeSite.ROLES, deck, choices));
    return new TypeCells(LaidCells.of(layout.line().sweep(), line.stations().size()), layout);
  }

  /// Ground whose bearing and surface are given by column, where supports move by `move` and the
  /// ground behind a wall's ends falls away or not.
  record Uneven(LongBinaryOperator bed, LongBinaryOperator crest, int move, boolean falls)
      implements Ground {
    /// Ground whose surface is at one height everywhere.
    Uneven(LongBinaryOperator bed, long top, int move, boolean falls) {
      this(bed, (_, _) -> top, move, falls);
    }

    @Override
    public OptionalLong bearing(long x, long z) {
      return OptionalLong.of(bed.applyAsLong(x, z));
    }

    @Override
    public long surface(long x, long z) {
      return crest.applyAsLong(x, z);
    }

    @Override
    public Stand stand(SupportPlace place) {
      return move == 0 ? Stand.here() : Stand.moved(move, "moved");
    }

    @Override
    public int abutment(boolean atStart) {
      return 1;
    }

    @Override
    public boolean fallsAway(long x, long z, long height) {
      return falls;
    }
  }

  /// The runs of one column from the lowest up, as heights from the line's and the kit's name for
  /// the block, such as `-9..-1 pier, 0 deck`.
  String column(long station, long across) {
    return runs(cells, station, across);
  }

  /// As [#column], with the blocks that are laid one by one, which is all the column holds.
  String whole(long station, long across) {
    return runs(built, station, across);
  }

  /// The runs of one column of a line of any shape, by the column's x and z, with the sweep lowered
  /// as the Engine lays it.
  static String lowered(TypeLayout layout, long x, long z) {
    var cells = new HashMap<Position, String>();
    Lowered swept = (Lowered) TypeSite.engine().apply(List.of(layout.forms().getFirst()));
    swept.cells().forEach((at, cell) -> cells.put(at, LaidCells.told(cell.part().orElseThrow())));
    layout.cells().stream()
        .filter(cell -> cell.part() != null)
        .forEach(cell -> cells.put(cell.at(), LaidCells.told(cell.part())));
    return runs(cells, x, z);
  }

  private static String runs(Map<Position, String> cells, long station, long across) {
    var runs = new ArrayList<String>();
    Optional<String> held = Optional.empty();
    long from = 0;
    for (long height = -64; height <= 65; height++) {
      Optional<String> here =
          Optional.ofNullable(cells.get(new Position(station, LINE + height, across)))
              .map(cell -> cell.substring(cell.indexOf(':') + 1));
      if (!here.equals(held)) {
        if (held.isPresent()) {
          long to = height - 1;
          runs.add((from == to ? "" + from : from + ".." + to) + " " + held.get());
        }
        held = here;
        from = height;
      }
    }
    return String.join(", ", runs);
  }

  /// The class and block of one cell.
  String cell(long station, long height, long across) {
    return cells.get(new Position(station, LINE + height, across));
  }

  /// The stations from 0 to `length` that hold a block of a name at a height and offset.
  List<Long> stations(long length, long height, long across, String block) {
    return java.util.stream.LongStream.rangeClosed(0, length)
        .filter(station -> {
          String held = cell(station, height, across);
          return held != null && held.endsWith(":" + block);
        })
        .boxed()
        .toList();
  }
}
