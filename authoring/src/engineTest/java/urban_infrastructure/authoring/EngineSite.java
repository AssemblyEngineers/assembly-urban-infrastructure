package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// Lays types out over the Engine's own lowering.
final class EngineSite {
  static final Box BOX = new Box(new Position(-512, -64, -512), new Position(511, 319, 511));

  private static final List<Position> FACES =
      List.of(
          new Position(1, 0, 0),
          new Position(-1, 0, 0),
          new Position(0, 1, 0),
          new Position(0, -1, 0),
          new Position(0, 0, 1),
          new Position(0, 0, -1));

  private EngineSite() {}

  /// A whole line at height 100 and above.
  static StructureLine line(List<Position> corners, List<Long> radii) {
    LaidLine laid = LaidLine.of(corners, radii);
    return part(corners, radii, 0, laid.stations().size() - 1);
  }

  static StructureLine part(List<Position> corners, List<Long> radii, int first, int last) {
    LaidLine laid = LaidLine.of(corners, radii);
    return new StructureLine(
        corners, radii, laid.line(), laid.stations(), first, last, TestStructure.subject("path"));
  }

  static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  /// A straight line from the origin.
  static StructureLine straight(long x, long rise, long z) {
    return line(List.of(at(0, 100, 0), at(x, 100 + rise, z)), List.of(0L, 0L));
  }

  /// A level line that turns a quarter, to the right for a turn of 1 and to the left for -1.
  static StructureLine turn(long radius, int turn) {
    long leg = radius + 10;
    return line(
        List.of(at(0, 100, 0), at(leg, 100, 0), at(leg, 100, turn * leg)), List.of(0L, radius, 0L));
  }

  /// The source of one built-in type.
  static String builtIn(String name) {
    try {
      var found =
          Pattern.compile("(?ms)^(bridge|wall|tunnel)_type " + name + " .*?^}")
              .matcher(Files.readString(Path.of("fixture/types.ae")));
      if (!found.find()) {
        throw new AssertionError("no built-in type " + name);
      }
      return found.group();
    } catch (IOException unreadable) {
      throw new AssertionError(unreadable);
    }
  }

  static TypeLayout lay(
      String source, StructureType.Kind kind, StructureLine line, TypeDeck deck, Ground ground) {
    return lay(BOX, source, kind, line, deck, ground);
  }

  /// Lays a type on a site of the given bounds.
  static TypeLayout lay(
      Box site,
      String source,
      StructureType.Kind kind,
      StructureLine line,
      TypeDeck deck,
      Ground ground) {
    var types = TypeText.read(source);
    var name = new Name(types.keySet().iterator().next());
    var type = StructureType.read(TypeSite.problem(types), name, kind);
    return TypeLayout.lay(
        type,
        new TypeRequest(
            line,
            forms -> EngineLowering.lower(site, forms),
            TypeSite.kit(),
            ground,
            TypeSite.ROLES,
            deck));
  }

  static Lowered lowered(List<Form> forms) {
    return assertInstanceOf(Lowered.class, EngineLowering.lower(BOX, forms));
  }

  /// The blocks of a carried deck: the host's band, each cell at the height of its nearest station
  /// and as deep as the deck.
  static Set<Position> hostDeck(StructureLine line, long width, long deep) {
    var blocks = new HashSet<Position>();
    var first = HostLine.firstStations(line.stations(), 0, line.stations().size() - 1);
    for (var cell : line.line().cells(width)) {
      long surface = line.stations().get(HostLine.nearest(cell.at(), first)).y();
      for (long down = 0; down < deep; down++) {
        blocks.add(at(cell.at().x(), surface - down, cell.at().z()));
      }
    }
    return blocks;
  }

  static List<Position> beside(Position block) {
    var neighbors = new ArrayList<Position>(FACES.size());
    for (Position face : FACES) {
      neighbors.add(at(block.x() + face.x(), block.y() + face.y(), block.z() + face.z()));
    }
    return neighbors;
  }
}
