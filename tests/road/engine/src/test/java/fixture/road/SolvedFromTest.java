package fixture.road;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What the road's lowerer takes from its `solved` member. A file it cannot lay gives nothing, and
/// no exception, which would stop the plan of the whole site.
final class SolvedFromTest {
  /// One stretch of stations 2 to 4 with two boxes, then one of station 7 with one.
  private static final int[] SPANS = {
    2, 2, 4, 2, 0, 64, -1, 5, 64, 1, 6, 64, 0, 6, 64, 0, 7, 7, 1, 9, 65, -1, 9, 65, 1, 0
  };

  private static byte[] digest(int of) {
    var bytes = new byte[32];
    Arrays.fill(bytes, (byte) of);
    return bytes;
  }

  private static byte[] file(int... numbers) {
    ByteBuffer file = ByteBuffer.allocate(65 + 4 * numbers.length);
    file.put(SolvedFrom.VERSION).put(digest(1)).put(digest(2));
    for (int number : numbers) {
      file.putInt(number);
    }
    return file.array();
  }

  private static List<Form> spans(byte[] file) {
    Element road =
        (Element)
            Proxy.newProxyInstance(
                Element.class.getClassLoader(),
                new Class<?>[] {Element.class},
                (_, method, _) ->
                    ByteBuffer.wrap(digest(method.getName().equals("digest") ? 1 : 2)));
    return SolvedFrom.forms(ByteBuffer.wrap(file).asReadOnlyBuffer(), road);
  }

  private static Form span(String label, long x, long y, long z, long toX, long toZ) {
    return new Form.Span(new Box(new Position(x, y, z), new Position(toX, y, toZ)), label);
  }

  /// The example with another number in one place of the spans.
  private static byte[] changed(int place, int number) {
    byte[] file = file(SPANS);
    ByteBuffer.wrap(file).putInt(65 + 4 * place, number);
    return file;
  }

  @Test
  void readsOneSpanForEachBoxWithTheLabelOfItsStretch() {
    assertEquals(
        List.of(
            span("stations 2 to 4", 0, 64, -1, 5, 1),
            span("stations 2 to 4", 6, 64, 0, 6, 0),
            span("station 7", 9, 65, -1, 9, 1)),
        spans(file(SPANS)));
  }

  @Test
  void aRoadWithNoStretchHasNoSpan() {
    assertEquals(List.of(), spans(file(0, 0)));
  }

  @Test
  void clearsEachCellThatTheFileNames() {
    List<Form> forms = spans(file(0, 1, 3, 65, -2));

    var removal = (Form.Removal) forms.getFirst();
    assertEquals(new Box(new Position(3, 65, -2), new Position(3, 65, -2)), removal.box());
  }

  @Test
  void refusesAFileOfAnotherVersionOrOfOtherInputs() {
    for (int at : new int[] {0, 1, 33}) {
      byte[] file = file(SPANS);
      file[at] = 9;

      assertNull(spans(file), "byte " + at);
    }
  }

  @Test
  void refusesAFileCutShortOrWithDataAfterItsSpans() {
    byte[] file = file(SPANS);
    for (int length = 0; length < file.length; length++) {
      assertNull(spans(Arrays.copyOf(file, length)), "length " + length);
    }
    assertNull(spans(Arrays.copyOf(file, file.length + 1)));
  }

  @Test
  void refusesNumbersThatNoSolveWrites() {
    assertNull(spans(changed(0, -1)), "stretches");
    assertNull(spans(file(-1, 0)), "stretches and nothing");
    assertNull(spans(file(0, -1)), "cells to clear");
    assertNull(spans(file(0, 1)), "cells that are not there");
    assertNull(spans(file(0, 0, 1, 2, 3)), "a cell beyond the count");
    assertNull(spans(changed(1, -1)), "first station");
    assertNull(spans(changed(2, 1)), "last station before the first");
    assertNull(spans(changed(3, 0)), "boxes");
    assertNull(spans(changed(3, Integer.MAX_VALUE)), "boxes");
    assertNull(spans(changed(4, 6)), "x");
    assertNull(spans(changed(5, 65)), "y");
    assertNull(spans(changed(6, 2)), "z");
  }
}
