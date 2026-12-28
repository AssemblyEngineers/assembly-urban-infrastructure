package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.SurveyOutcome;
import org.assemblyengine.authoring.api.SurveyProblem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.TunnelTrial;

/// Read the passage in the coordinates of the line, then compare the actual layout with the box.
final class TunnelProposal {
  private final BoxReader.Read read;
  private final TunnelLine line;
  private final Box box;
  private final List<String> notes = new ArrayList<>();
  private final Map<String, String> type = new LinkedHashMap<>();
  private final Roles roles = new Roles();
  private final KitText kit;
  private final List<Map<Spot, String>> rows = new ArrayList<>();
  private final Map<Position, BlockState> found = Scene.byPosition();
  private final int[] floors;
  private final int width;
  private final int height;
  private final int left;
  private final int right;
  private final int last;
  private boolean near;
  private boolean far;
  private Optional<Name> section = Optional.empty();

  private TunnelProposal(BoxReader.Read read, TunnelLine line, Box box) {
    this.read = read;
    this.line = line;
    this.box = box;
    kit = new KitText(roles, box);
    width = line.opening().width();
    height = line.opening().height();
    left = -(width - 1) / 2;
    right = width / 2;
    last = line.rows().size() - 1;
    floors = line.rows().stream().mapToInt(row -> Math.toIntExact(row.floor())).toArray();
    for (int i = 0; i <= last; i++) {
      rows.add(new TreeMap<>());
    }
    var scene = read.scene();
    scene
        .built()
        .forEach((at, state) -> {
          var local = line.local(at);
          if (local.x() >= 0 && local.x() <= last) {
            int i = (int) local.x();
            var spot = new Spot(Math.toIntExact(local.z()), Math.toIntExact(local.y() - floors[i]));
            var kept = Turned.of(state, scene.usual().apply(state.block()), true);
            found.put(local, kept);
            rows.get(i).put(spot, Turned.written(kept));
          }
        });
  }

  /// Stop before offering anything the layout or the independent check refuses.
  static SurveyOutcome of(
      SurveyProblem problem, BoxReader.Read read, String name, Runnable watch, String other) {
    var box = problem.boxes().getFirst();
    var line = TunnelLine.find(read.scene(), watch);
    if (line == null) {
      throw new Unreadable(
          "The box holds what looks like a tunnel, but no clear straight stretch"
              + " of at least 12 stations along x or z is enclosed by a roof, floor and both walls."
              + read.floorHint(),
          box);
    }
    var proposal = new TunnelProposal(read, line, box);
    return proposal.offer(problem, name, watch, other);
  }

  private SurveyOutcome offer(SurveyProblem problem, String name, Runnable watch, String other) {
    type.put("clear_width", Integer.toString(width));
    type.put("clear_height", Integer.toString(height));
    var path =
        DeckPath.of(
                new Grid(floors),
                watch,
                station ->
                    new Unreadable(
                        "The tunnel floor is uneven at station "
                            + station
                            + ". Draw the box around a level"
                            + " or evenly climbing stretch.",
                        box))
            .stream()
            .map(i -> new Position(i, floors[i], 0))
            .toList();
    readShape();
    roles.all().keySet().forEach(kit::letter);
    var unheld = CopyStyle.unheld(problem, kit.blocks(), read.scene(), read.depthHint());
    if (unheld.isPresent()) {
      return unheld.get();
    }
    watch.run();
    var result =
        TunnelTrial.run(
            new TunnelTrial.Proposal(
                new Name(name),
                type,
                kit.kit(name),
                path,
                section,
                near,
                far,
                this::before,
                read.rock(),
                read.natural(),
                site()));
    if (result.reason().isPresent()) {
      throw new Unreadable(
          "The box holds what looks like a tunnel, but the copy cannot be built"
              + " there. "
              + result.reason().orElseThrow()
              + read.floorHint(),
          box);
    }
    return CopyStyle.offered(
        name, "tunnel_type", type, kit.written(name), summary(name, path, result.cells(), other));
  }

  /// Outside the passage keep the captured ground, including ground over the roof.
  private String before(Position local) {
    return found.containsKey(local) ? "minecraft:air" : read.world().apply(line.world(local));
  }

  private Box site() {
    var p = line.local(read.site().min());
    var q = line.local(read.site().max());
    return new Box(
        new Position(Math.min(p.x(), q.x()), p.y(), Math.min(p.z(), q.z())),
        new Position(Math.max(p.x(), q.x()), q.y(), Math.max(p.z(), q.z())));
  }

  /// The end faces are read separately. A portal takes one station out of the ring spacing.
  private void readShape() {
    var first = portal(0, -1);
    var end = portal(last, 1);
    near = first != null;
    far = end != null;
    int from = near ? 1 : 0;
    int to = far ? last - 1 : last;
    var rings = TunnelParts.rings(rows, from, to, left, right, height, roles, type);
    var lining = new TreeMap<Spot, String>();
    var spots = new TreeSet<Spot>();
    rows.subList(from, to + 1).forEach(row -> spots.addAll(row.keySet()));
    for (Spot spot : spots) {
      var blocks = new ArrayList<String>();
      for (int i = from; i <= to; i++) {
        if (!rings.contains(i) || !ring(spot)) {
          String block = rows.get(i).get(spot);
          if (block != null) {
            blocks.add(block);
          }
        }
      }
      if (!blocks.isEmpty()
          && blocks.size() * 2 > to - from + 1 - (ring(spot) ? rings.size() : 0)) {
        lining.put(spot, Tally.most(blocks));
      }
    }
    if (lining.isEmpty()) {
      throw new Unreadable(
          "The tunnel has no continuous lining to copy along the straight stretch.", box);
    }
    var layers = new TunnelLayers(lining, left, right, height, kit, type);
    section = layers.write();
    portals(first, end, layers);
    TunnelParts.lights(rows, lining, rings, from, to, left, right, height, kit, type);
    method(layers);
  }

  private boolean ring(Spot spot) {
    return spot.o() >= left - 1
        && spot.o() <= right + 1
        && spot.dy() >= 0
        && spot.dy() <= height + 1
        && (spot.o() == left - 1
            || spot.o() == right + 1
            || spot.dy() == 0
            || spot.dy() == height + 1);
  }

  private record Face(String block, int size, int reach, int top) {}

  /// A mouth has an opening to the outside and a face of one material around its rim.
  private Face portal(int station, int sign) {
    var beyond = line.world(new Position(station + sign, floors[station] + 1, 0));
    if (read.scene().world().apply(beyond) != Ground.OPEN) {
      return null;
    }
    var row = rows.get(station);
    var rim = row.keySet().stream().filter(this::ring).toList();
    if (rim.isEmpty()) {
      return null;
    }
    String block = Tally.most(rim.stream().map(row::get).toList());
    var cells = row.keySet().stream().filter(at -> block.equals(row.get(at))).toList();
    int reach =
        cells.stream().mapToInt(at -> Math.max(left - at.o(), at.o() - right)).max().orElse(0);
    int top = cells.stream().mapToInt(Spot::dy).max().orElse(0);
    if (reach <= 1 && top <= height + 1) {
      return null;
    }
    return new Face(block, cells.size(), reach, top);
  }

  private void portals(Face first, Face end, TunnelLayers layers) {
    if (first == null && end == null) {
      type.put("portal_form", "flush");
      return;
    }
    var chosen = first == null || end != null && end.size > first.size ? end : first;
    if (first != null && end != null && !first.equals(end)) {
      var other = chosen == first ? end : first;
      notes.add(
          "The other portal has "
              + other.size
              + " blocks of "
              + other.block
              + ". The copy uses the larger portal at both mouths.");
    }
    type.put("portal", roles.of("portal", Turned.read(chosen.block)));
    type.put("portal_out", Integer.toString(Math.max(0, chosen.reach - layers.reach())));
    type.put("portal_up", Integer.toString(Math.max(0, chosen.top - layers.top())));
  }

  /// Count stations with less than the default two blocks of solid ground above the roof.
  private void method(TunnelLayers layers) {
    int thin = 0;
    for (int i = 0; i <= last; i++) {
      for (int z = left; z <= right; z++) {
        var at = new Position(i, floors[i] + layers.top() + 1, z);
        if (!ground(at) || !ground(new Position(i, at.y() + 1, z))) {
          thin++;
          break;
        }
      }
    }
    String method = thin * 2 > last + 1 ? "covered" : "bored";
    type.put("method", method);
    notes.add("The copy uses method = " + method + ". You can change it to suit the ground.");
  }

  private boolean ground(Position local) {
    var value = read.scene().world().apply(line.world(local));
    return value == Ground.ROCK || value == Ground.SOIL;
  }

  /// Count every difference on the found line, including extra blocks in side rooms.
  private Summary.Written summary(
      String name, List<Position> path, Map<Position, BlockState> drawn, String other) {
    var lines = new ArrayList<String>();
    lines.add("The box holds a tunnel. The copy gives the kit and tunnel type " + name + ".");
    if (!other.isEmpty()) {
      lines.add(other);
    }
    String points =
        String.join(
            ", ",
            path.stream()
                .map(line::world)
                .map(at -> "[" + at.x() + ", " + at.y() + ", " + at.z() + "]")
                .toList());
    lines.add("The straight stretch read is path = [" + points + "].");
    if (section.isPresent()) {
      lines.add(
          "Set section = "
              + section.orElseThrow().text()
              + " on the tunnel to draw the"
              + " lining from the kit.");
    }
    if (line.rows().stream().anyMatch(row -> row.width() > width || row.height() > height)) {
      lines.add("Niches and side rooms are left out.");
    }
    var missing = Scene.<String>byPosition();
    var changed = Scene.<String>byPosition();
    found.forEach((at, state) -> {
      if (!drawn.containsKey(at)) {
        missing.put(line.world(at), state.block());
      } else if (!drawn.get(at).equals(state)) {
        changed.put(line.world(at), Turned.written(state));
      }
    });
    long added = drawn.keySet().stream().filter(at -> !found.containsKey(at)).count();
    lines.add(
        "Of "
            + found.size()
            + " blocks found, the copy leaves out "
            + missing.size()
            + ", draws "
            + added
            + " more and draws "
            + changed.size()
            + " in another state.");
    if (!missing.isEmpty()) {
      lines.add("Left out are " + BoxReader.Read.named(missing) + ".");
    }
    if (!changed.isEmpty()) {
      lines.add("Changed blocks include " + BoxReader.Read.named(changed) + ".");
    }
    if (!read.data().isEmpty()) {
      lines.add(
          "Blocks that can hold data are left out, " + BoxReader.Read.named(read.data()) + ".");
    }
    lines.addAll(notes);
    read.notes().stream()
        .map(note -> note.replace(BoxReader.BRIDGE_WATER_HINT, ""))
        .forEach(lines::add);
    return new Summary.Written(String.join("\n", lines), List.of());
  }
}
