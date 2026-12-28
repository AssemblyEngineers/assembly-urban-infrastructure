package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.SurveyOutcome;
import org.assemblyengine.authoring.api.SurveyProblem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.WallTrial;

/// Read a wall into the existing type and kit formats. The survey offers the result only when the
/// wall's own layout and checks accept it on the line that was found.
final class WallProposal {
  private final BoxReader.Read read;
  private final WallLine line;
  private final Box box;
  private final Runnable watch;
  private final Roles roles = new Roles();
  private final KitText kit;
  private final Map<String, String> type = new LinkedHashMap<>();
  private final List<WallProfile> profiles = new ArrayList<>();
  private final Map<Position, BlockState> found = Scene.byPosition();
  private final List<String> notes = new ArrayList<>();
  private boolean coping;
  private int deep;
  private int returns;

  private WallProposal(BoxReader.Read read, WallLine line, Box box, Runnable watch) {
    this.read = read;
    this.line = line;
    this.box = box;
    this.watch = watch;
    this.kit = new KitText(roles, box);
    for (int crown : line.tops()) {
      profiles.add(new WallProfile(line.thick(), crown));
    }
    read.scene()
        .built()
        .forEach((world, state) -> {
          var at = line.local(world);
          if (at.x() >= 0 && at.x() < line.length()) {
            var kept = Turned.of(state, read.scene().usual().apply(state.block()), true);
            found.put(at, kept);
            profiles.get((int) at.x()).add(at, kept);
          }
        });
  }

  /// Write, try and compare a single straight stretch.
  static SurveyOutcome of(
      SurveyProblem problem, BoxReader.Read read, String name, Runnable watch, String other) {
    var box = problem.boxes().getFirst();
    var line = WallLine.find(read, watch);
    if (line == null) {
      throw new Unreadable(
          "The box holds what looks like a wall, but no straight stretch of 12"
              + " stations along x or z can be read."
              + read.floorHint(),
          box);
    }
    var proposal = new WallProposal(read, line, box, watch);
    if (proposal.profiles.stream().anyMatch(profile -> !profile.continuous())) {
      throw new Unreadable(
          "The box holds what looks like a wall, but the body does not stand"
              + " along the whole line. If you meant a bridge, draw the box around it alone, with"
              + " its deck and its supports."
              + read.floorHint(),
          box);
    }
    var chosen = proposal.fit(name, true);
    if (proposal.deep > 0 && proposal.loss(chosen.result) > 0) {
      var plain = new WallProposal(read, line, box, watch);
      var alternative = plain.fit(name, false);
      if (plain.loss(alternative.result) < proposal.loss(chosen.result)) {
        proposal = plain;
        chosen = alternative;
      }
    }
    return proposal.offer(problem, name, other, chosen);
  }

  private record Fit(List<Position> path, WallTrial.Result result) {}

  /// Read each candidate afresh. The footing changes where courses and the batter begin.
  private Fit fit(String name, boolean footing) {
    edges(footing);
    var rows = profiles.stream().map(profile -> profile.rows(profile.top(coping), deep)).toList();
    WallCourses.write(rows, roles, type);
    if (!type.containsKey("part")) {
      throw new Unreadable("The box holds what looks like a wall, but its body is missing.", box);
    }
    type.put("thick", Integer.toString(line.thick()));
    type.put("batter", WallBatter.of(profiles, 1, coping, deep, returns, line.thick(), watch));
    type.put(
        "batter_back", WallBatter.of(profiles, -1, coping, deep, returns, line.thick(), watch));
    type.put("faces", line.faces() ? "back" : "none");
    if (line.holds()) {
      type.put("holds", "water");
    }
    if (java.util.stream.IntStream.range(0, line.length())
                .filter(i -> soil(profiles.get(i), i))
                .count()
            * 2
        > line.length()) {
      type.put("bearing", "ground");
    }
    WallButtresses.write(profiles, line.thick(), coping, deep, returns, roles, type);
    var path = path(false);
    var result = trial(name, path);
    if (returns > 0 && type.get("top").equals("crest") && loss(result) > 0) {
      var crest = new LinkedHashMap<>(type);
      var straight = path(true);
      var alternate = trial(name, straight);
      if (loss(alternate) < loss(result)) {
        path = straight;
        result = alternate;
      } else {
        type.clear();
        type.putAll(crest);
      }
    }
    return new Fit(path, result);
  }

  private SurveyOutcome offer(SurveyProblem problem, String name, String other, Fit fit) {
    var result = fit.result;
    var path = fit.path;
    roles.all().keySet().forEach(kit::letter);
    var unheld = CopyStyle.unheld(problem, kit.blocks(), read.scene(), read.depthHint());
    if (unheld.isPresent()) {
      return unheld.get();
    }

    if (result.reason().isPresent()) {
      throw new Unreadable(
          "The box holds what looks like a wall, but the copy cannot be built there. "
              + result.reason().orElseThrow()
              + read.floorHint(),
          box);
    }
    return CopyStyle.offered(
        name, "wall_type", type, kit.written(name), summary(name, path, result.cells(), other));
  }

  /// Compare possible layouts on the same ground, including blocks in a different state.
  private long loss(WallTrial.Result result) {
    if (result.reason().isPresent()) {
      return Long.MAX_VALUE;
    }
    return result.cells().keySet().stream().filter(at -> !found.containsKey(at)).count()
        + found.entrySet().stream()
            .filter(entry -> !entry.getValue().equals(result.cells().get(entry.getKey())))
            .count();
  }

  private WallTrial.Result trial(String name, List<Position> path) {
    watch.run();
    return WallTrial.run(
        new WallTrial.Proposal(
            new Name(name),
            type,
            kit.kit(name),
            path,
            this::before,
            read.rock(),
            read.natural(),
            site()));
  }

  /// Transform the site's opposite corners, accounting for a line that runs in reverse.
  private Box site() {
    Position p = line.local(read.site().min());
    Position q = line.local(read.site().max());
    return new Box(
        new Position(Math.min(p.x(), q.x()), p.y(), Math.min(p.z(), q.z())),
        new Position(Math.max(p.x(), q.x()), q.y(), Math.max(p.z(), q.z())));
  }

  /// Read the parts that bracket the body before counting its rows.
  private void edges(boolean footingAllowed) {
    var crowns = new ArrayList<String>();
    var feet = new ArrayList<String>();
    var overhangs = new ArrayList<Integer>();
    for (var profile : profiles) {
      String crown = profile.crown();
      int out = profile.overhang();
      if (crown != null && (out > 0 || !crown.equals(profile.at(0, profile.top(true))))) {
        crowns.add(crown);
        overhangs.add(out);
      }
      if (profile.footing() != null) {
        feet.add(profile.footing());
      }
    }
    coping = crowns.size() * 2 > line.length();
    if (coping) {
      type.put("coping", roles.of("coping", Turned.read(Tally.most(crowns))));
      type.put("coping_out", Integer.toString(Tally.most(overhangs)));
    }
    if (footingAllowed && feet.size() * 2 > line.length()) {
      String footing = Tally.most(feet);
      deep =
          Tally.most(
              profiles.stream()
                  .map(profile -> profile.outerDepth(footing, profile.top(coping)))
                  .toList());
      int out =
          Tally.most(profiles.stream().map(profile -> profile.widening(footing, deep)).toList());
      type.put("footing", roles.of("footing", Turned.read(footing)));
      type.put("footing_deep", Integer.toString(deep));
      type.put("footing_out", Integer.toString(out));
    }
    var first = profiles.getFirst();
    var last = profiles.getLast();
    int start = first.returns(first.top(coping));
    int end = last.returns(last.top(coping));
    var middle = profiles.get(line.length() / 2);
    if (middle.returns(middle.top(coping)) > 0) {
      start = 0;
    }
    returns = Math.min(64, Math.min(start, end));
    type.put("returns", Integer.toString(returns));
  }

  private boolean soil(WallProfile profile, int station) {
    var under = line.world(new Position(station, profile.bottom(0) - 1, 0));
    return read.scene().world().apply(under) == Ground.SOIL;
  }

  /// A crest must agree at every station. Otherwise draw the line at the top of the body.
  private List<Position> path(boolean forceLine) {
    var heights = new int[line.length()];
    var offsets = new ArrayList<Long>();
    for (int i = 0; i < line.length(); i++) {
      watch.run();
      int top = profiles.get(i).top(coping);
      heights[i] = top;
      long back = surface(i, -line.thick());
      long front = surface(i, 1);
      long crest = line.holds() && line.faces() ? back : Math.max(back, front);
      offsets.add(top - crest);
    }
    long up = offsets.getFirst();
    if (!forceLine && up >= 0 && up <= 384 && offsets.stream().allMatch(offset -> offset == up)) {
      type.put("top", "crest");
      type.put("top_up", Long.toString(up));
      return List.of(
          new Position(0, heights[0], 0), new Position(line.length() - 1, heights[0], 0));
    }
    type.remove("top_up");
    type.put("top", "line");
    var grid = new Grid(heights);
    return DeckPath.of(
            grid,
            watch,
            station ->
                new Unreadable(
                    "The wall's top is uneven at station "
                        + station
                        + ". Draw the box around a straight stretch"
                        + " that is level or climbs evenly.",
                    box))
        .stream()
        .map(station -> new Position(station, heights[station], 0))
        .toList();
  }

  /// Use the same ground that the trial sees, including the ground taken by the foot of a dam.
  private long surface(int station, int across) {
    for (long y = read.site().max().y(); y >= read.site().min().y(); y--) {
      String block = before(new Position(station, y, across));
      if (read.rock().test(block) || earthworks.authoring.NaturalGround.soil().contains(block)) {
        return y;
      }
    }
    return read.site().min().y() - 1;
  }

  /// Remove the wall from the snapshot. A wall holding water goes into the ground by at least one
  /// block. Its lowest block took the place of the ground directly below its body.
  private String before(Position at) {
    if (found.containsKey(at)) {
      var below = new Position(at.x(), at.y() - 1, at.z());
      if (line.holds() && at.y() < line.tops().get((int) at.x()) && !found.containsKey(below)) {
        var block = read.world().apply(line.world(below));
        if (read.rock().test(block) || earthworks.authoring.NaturalGround.soil().contains(block)) {
          return block;
        }
      }
      return "minecraft:air";
    }
    return read.world().apply(line.world(at));
  }

  /// Compare states as written by a kit, after dropping the properties that follow neighbors.
  private Summary.Written summary(
      String name, List<Position> path, Map<Position, BlockState> drawn, String other) {
    var missing = Scene.<String>byPosition();
    var changed = Scene.<String>byPosition();
    for (var entry : found.entrySet()) {
      var laid = drawn.get(entry.getKey());
      if (laid == null) {
        missing.put(line.world(entry.getKey()), entry.getValue().block());
      } else if (!Turned.written(laid).equals(Turned.written(entry.getValue()))) {
        changed.put(line.world(entry.getKey()), Turned.written(entry.getValue()));
      }
    }
    int added = (int) drawn.keySet().stream().filter(at -> !found.containsKey(at)).count();
    notes.add("The box holds a wall. The copy gives the kit and wall type " + name + ".");
    if (!other.isEmpty()) {
      notes.add(other);
    }
    String points =
        String.join(
            ", ",
            path.stream()
                .map(line::world)
                .map(at -> "[" + at.x() + ", " + at.y() + ", " + at.z() + "]")
                .toList());
    notes.add(
        (line.curved() ? "Only the straight stretch is read. " : "")
            + "Draw the path = ["
            + points
            + "] with top = "
            + type.get("top")
            + ".");
    notes.add(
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
      notes.add("Left out are " + BoxReader.Read.named(missing) + ".");
    }
    if (!changed.isEmpty()) {
      notes.add("Changed blocks include " + BoxReader.Read.named(changed) + ".");
    }
    if (!read.data().isEmpty()) {
      notes.add(
          "Blocks that can hold data are left out, " + BoxReader.Read.named(read.data()) + ".");
    }
    if (kit.blocks().stream()
        .anyMatch(state -> Turned.directed(state, read.scene().usual().apply(state.block())))) {
      notes.add("Blocks of the wall keep their direction. Use a line that runs the same way.");
    }
    read.notes().stream()
        .map(note -> note.replace(BoxReader.BRIDGE_WATER_HINT, ""))
        .forEach(notes::add);
    return new Summary.Written(String.join("\n", notes), List.of());
  }
}
