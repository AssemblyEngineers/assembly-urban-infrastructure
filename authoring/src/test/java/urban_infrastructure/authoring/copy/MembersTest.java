package urban_infrastructure.authoring.copy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class MembersTest {
  private static List<Member> read(Scenes scenes) {
    return Members.read(DeckReader.read(scenes.scene()).grid());
  }

  private static Scenes bridge() {
    return new Scenes(0).deck(0, 40, 20, 10, 2);
  }

  @Test
  void findsALevelChordOverTheDeck() {
    var scenes = bridge().fill(0, 40, 27, 27, 7, 7, Scenes.DARK);

    Member chord = read(scenes).getFirst();

    assertEquals(-3, chord.o());
    assertEquals(0, chord.first());
    assertEquals(40, chord.last());
    assertTrue(chord.level());
    assertEquals(7, chord.topAt(20));
  }

  @Test
  void takesAGirderTwoColumnsWideAsOne() {
    var scenes = bridge().fill(0, 40, 18, 19, 10, 11, Scenes.DARK);

    var members = read(scenes);

    assertEquals(1, members.size());
    assertEquals(2, members.getFirst().wide());
    assertEquals(2, members.getFirst().deep());
    assertEquals(-1, members.getFirst().topAt(3));
  }

  @Test
  void followsARibAsItClimbs() {
    var scenes = bridge();
    for (long x = 0; x <= 40; x++) {
      long top = 30 - (x - 20) * (x - 20) / 40;
      scenes.fill(x, x, top - 1, top, 7, 7, Scenes.DARK);
    }

    var members = read(scenes);

    assertEquals(1, members.size());
    Member rib = members.getFirst();
    assertEquals(0, rib.topAt(0));
    assertEquals(10, rib.topAt(20));
    assertEquals(2, rib.deep());
  }

  @Test
  void cutsACableWhereItTurnsOverATower() {
    var scenes = bridge();
    for (long x = 0; x <= 40; x++) {
      // Up to a tower, down in a flat curve to the next and down again.
      long top = x <= 10 ? 20 + x : x >= 30 ? 60 - x : 25 + (x - 20) * (x - 20) * 5 / 100;
      scenes.set(x, top, 7, Scenes.DARK);
    }

    var members = read(scenes);

    assertEquals(List.of(0, 10, 30), members.stream().map(Member::first).toList());
  }

  @Test
  void leavesAZigzagToTheBraces() {
    var scenes = bridge();
    for (long x = 0; x <= 40; x++) {
      long over = x % 8 < 4 ? x % 8 : 8 - x % 8;
      scenes.set(x, 22 + over, 7, Scenes.DARK);
    }

    assertTrue(read(scenes).isEmpty());
  }
}
