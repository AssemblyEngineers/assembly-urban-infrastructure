package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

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
import org.jspecify.annotations.Nullable;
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
  private final java.util.Set<Position> liningSection = Scene.positions();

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
    var mouths = line.face(scene, 0);
    mouths.addAll(line.face(scene, last));
    scene
        .built()
        .forEach((at, state) -> {
          var local = line.local(at);
          if (local.x() >= 0
              && local.x() <= last
              && (local.x() != 0 && local.x() != last || mouths.contains(at))) {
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
    var line = TunnelLine.find(read, watch);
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
    carriageway();
    try {
      readShape();
      roles.all().keySet().forEach(kit::letter);
    } catch (Unreadable failure) {
      throw new Unreadable(failure.getMessage() + read.hints(), failure.box());
    }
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
                site()),
            liningSection::add);
    if (result.reason().isPresent()) {
      throw new Unreadable(
          "The box holds what looks like a tunnel, but the copy cannot be built"
              + " there. "
              + result.reason().orElseThrow()
              + read.floorHint(),
          box);
    }
    long holes = openings();
    if (holes > 0) {
      throw new Unreadable(
          "The lining has "
              + holes
              + (holes == 1 ? " opening" : " openings")
              + " to rock. The tunnel layout closes the opening, so the copy cannot leave it open."
              + read.hints(),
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

  /// A raised strip of paving differs from the floor at its edges and leaves the same material
  /// under it. Keep the floor cells in the layout and count the road as a change.
  private void carriageway() {
    int paved = 0;
    for (var row : rows) {
      String floor = row.get(new Spot(left - 1, 0));
      if (floor == null || !floor.equals(row.get(new Spot(right + 1, 0)))) {
        continue;
      }
      String middle = row.get(new Spot(0, 0));
      if (middle == null || middle.equals(floor) || !floor.equals(row.get(new Spot(0, -1)))) {
        continue;
      }
      paved++;
    }
    if (paved * 2 <= rows.size()) {
      return;
    }
    notes.add("The copy draws the floor alone. A road goes through the tunnel with carries.");
    for (var row : rows) {
      for (int z = left; z <= right; z++) {
        var at = new Spot(z, 0);
        var below = row.get(new Spot(z, -1));
        if (below != null) {
          row.put(at, below);
        }
      }
    }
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
        if (!rings.stations().contains(i) || !ring(spot)) {
          String block = rows.get(i).get(spot);
          if (block != null) {
            blocks.add(block);
          }
        }
      }
      if (!blocks.isEmpty()
          && blocks.size() * 2 > to - from + 1 - (ring(spot) ? rings.stations().size() : 0)) {
        lining.put(spot, Tally.most(blocks));
      }
    }
    if (lining.isEmpty()) {
      throw new Unreadable(
          "The tunnel has no continuous lining to copy along the straight stretch.", box);
    }
    var layers = new TunnelLayers(lining, left, right, height, kit, type);
    section = layers.write(read.scene(), line.east());
    portals(first, end, layers);
    if (TunnelParts.lights(rows, lining, rings, from, to, left, right, this::ring, kit, type)) {
      notes.add(
          "The copy uses sections for the rings. Rings may sit elsewhere on a different stretch.");
    }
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
  private @Nullable Face portal(int station, int sign) {
    var beyond = line.world(new Position(station + sign, floors[station] + 1, 0));
    var above = new Position(beyond.x(), beyond.y() + 1, beyond.z());
    if (read.scene().world().apply(beyond) != Ground.OPEN
        || read.scene().world().apply(above) != Ground.OPEN
        || read.scene().world().apply(line.beyondRoof(station, sign)) != Ground.OPEN) {
      return null;
    }
    var row = rows.get(station);
    var rim = row.keySet().stream().filter(this::ring).toList();
    if (rim.isEmpty()) {
      return null;
    }
    var face =
        row.keySet().stream()
            .filter(at -> at.o() < left - 1 || at.o() > right + 1 || at.dy() > height + 1)
            .toList();
    String block = Tally.most((face.isEmpty() ? rim : face).stream().map(row::get).toList());
    var cells = row.keySet().stream().filter(at -> block.equals(row.get(at))).toList();
    int reach =
        cells.stream().mapToInt(at -> Math.max(left - at.o(), at.o() - right)).max().orElse(0);
    int top = cells.stream().mapToInt(Spot::dy).max().orElse(0);
    if (reach <= 1 && top <= height + 1) {
      return null;
    }
    return new Face(block, cells.size(), reach, top);
  }

  private void portals(@Nullable Face first, @Nullable Face end, TunnelLayers layers) {
    if (first == null && end == null) {
      type.put("portal_form", "flush");
      return;
    }
    // One of the two is a portal, or the method has returned.
    var chosen =
        requireNonNull(first == null || end != null && end.size > first.size ? end : first);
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
        if (!covered(at)) {
          thin++;
          break;
        }
      }
    }
    String method = thin * 2 > last + 1 ? "covered" : "bored";
    type.put("method", method);
    notes.add("The copy uses method = " + method + ". You can change it to suit the ground.");
  }

  /// A dry gap over the roof is passed over, as in the bore survey. Water ends the search.
  private boolean covered(Position local) {
    int depth = 0;
    for (long y = local.y(); y <= read.site().max().y(); y++) {
      var at = line.world(new Position(local.x(), y, local.z()));
      String block = read.world().apply(at);
      if (read.rock().test(block) || earthworks.authoring.NaturalGround.soil().contains(block)) {
        if (++depth >= 2) {
          return true;
        }
      } else if (block.equals("minecraft:air")
          || block.equals("minecraft:cave_air")
          || read.scene().world().apply(at) == Ground.PLANT) {
        depth = 0;
      } else {
        return false;
      }
    }
    return false;
  }

  /// A hole in a face that otherwise lines the opening exposes rock. A bore whose wall or roof is
  /// rock throughout has no hole on that side.
  private long openings() {
    long total = 0;
    for (int z : List.of(left - 1, right + 1)) {
      for (int y = 1; y <= height; y++) {
        total += openings(new Spot(z, y));
      }
    }
    for (int z = left; z <= right; z++) {
      total += openings(new Spot(z, 0));
      total += openings(new Spot(z, height + 1));
    }
    return total;
  }

  private long openings(Spot spot) {
    int built = 0;
    int rock = 0;
    for (int i = 0; i <= last; i++) {
      if (rows.get(i).containsKey(spot)) {
        built++;
      } else {
        var at = line.world(new Position(i, floors[i] + spot.dy(), spot.o()));
        if (read.scene().world().apply(at) == Ground.ROCK) {
          rock++;
        }
      }
    }
    return built > 0 ? rock : 0;
  }

  /// A drawn lining rotates with the line. Roles of layers, portals and fittings are laid as
  /// written. Compare a drawn section in its own coordinates.
  private boolean same(Position at, BlockState state, BlockState drawn) {
    if (line.east() || !liningSection.contains(at)) {
      return drawn.equals(state);
    }
    return drawn.equals(Turned.of(state, read.scene().usual().apply(state.block()), false));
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
      } else if (!same(at, state, drawn.get(at))) {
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
    if (added > 0) {
      var extra = Scene.<String>byPosition();
      drawn.forEach((at, state) -> {
        if (!found.containsKey(at)) {
          extra.put(line.world(at), state.block());
        }
      });
      lines.add("Added are " + BoxReader.Read.named(extra) + ".");
    }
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
    if (kit.blocks().stream()
        .anyMatch(state -> Turned.directed(state, read.scene().usual().apply(state.block())))) {
      lines.add("Blocks of the lining keep their direction. Use a line that runs the same way.");
    }
    lines.addAll(notes);
    read.notes().stream()
        .map(note -> note.replace(BoxReader.BRIDGE_WATER_HINT, ""))
        .forEach(lines::add);
    return new Summary.Written(String.join("\n", lines), List.of());
  }
}
