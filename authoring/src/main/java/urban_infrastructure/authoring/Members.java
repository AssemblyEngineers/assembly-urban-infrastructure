package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckMembers;

/// What a bridge's layout tells the check it joined, as the records of its type say: each built
/// guide with the supports that name it in `to` and the guides that end where it begins, each line
/// of a brace with what its two ends are on, and each leg of each support.
final class Members {
  private final Frame frame;

  /// The blocks of each built run.
  private final Map<GuideRun, GuideLayout.Built> drawn;

  private final List<Leg> legs;

  private Members(Frame frame, Map<GuideRun, GuideLayout.Built> drawn, List<Leg> legs) {
    this.frame = frame;
    this.drawn = drawn;
    this.legs = legs;
  }

  static CheckMembers of(
      Frame frame,
      Map<GuideRun, GuideLayout.Built> drawn,
      SupportLayout supports,
      BraceLayout braces) {
    var members = new Members(frame, drawn, supports.legs());
    return new CheckMembers(
            members.guides(), members.braces(braces), supports.members(), members.asked())
        .sharing(frame.shared);
  }

  /// What the type and the structure ask of the cells.
  private CheckMembers.Asked asked() {
    return new CheckMembers.Asked(
        frame.spec.clearOverDeck(),
        frame.spec.floating(),
        CheckMembers.Bearing.valueOf(frame.spec.abutmentBearing().name()),
        frame.request.choices().maxStep());
  }

  private List<CheckMembers.Guide> guides() {
    var meets = new LinkedHashMap<GuideRun, List<Set<Position>>>();
    var partners = new LinkedHashMap<GuideRun, List<Set<Position>>>();
    for (GuideRun run : drawn.keySet()) {
      meets.put(run, new ArrayList<>());
      partners.put(run, new ArrayList<>());
    }
    for (Leg leg : legs) {
      held(leg)
          .ifPresent(run -> {
            // A guide can lie on or against the rock that takes cells of the columns of its leg.
            var thing = new LinkedHashSet<>(leg.blocks());
            thing.addAll(leg.inRock());
            thing.addAll(inRock(leg, blocks(run)));
            requireNonNull(meets.get(run)).add(thing);
          });
    }
    for (GuideRun run : drawn.keySet()) {
      for (GuideRun before : drawn.keySet()) {
        if (follows(before, run)) {
          requireNonNull(meets.get(run)).add(blocks(before));
          requireNonNull(partners.get(run)).add(blocks(before));
          requireNonNull(partners.get(before)).add(blocks(run));
        }
      }
    }
    return drawn.entrySet().stream()
        .map(run ->
            new CheckMembers.Guide(
                own(run.getValue().cells()),
                reached(requireNonNull(meets.get(run.getKey()))),
                requireNonNull(partners.get(run.getKey())).stream().map(this::own).toList(),
                run.getKey().everBeside(),
                crossings(run.getValue())))
        .toList();
  }

  /// The blocks that are not in the columns of a structure that this one meets, where a guide ends.
  private Set<Position> own(Set<Position> blocks) {
    if (frame.joined.isEmpty()) {
      return blocks;
    }
    var own = new LinkedHashSet<>(blocks);
    own.removeIf(frame.joined::theirs);
    return own;
  }

  /// What a guide still has to reach, its own blocks of each thing.
  private List<Set<Position>> reached(List<Set<Position>> things) {
    return things.stream().map(this::own).filter(thing -> !thing.isEmpty()).toList();
  }

  private List<CheckMembers.Crossing> crossings(GuideLayout.Built built) {
    return built.crossings().stream()
        .map(crossing -> new CheckMembers.Crossing(crossing.stands(), own(crossing.cells())))
        .toList();
  }

  private Set<Position> blocks(GuideRun run) {
    return requireNonNull(drawn.get(run)).cells();
  }

  /// The blocks of a leg's columns, at the heights of the guide on it, that bearing rock has taken.
  private List<Position> inRock(Leg leg, Set<Position> guide) {
    TypeSpec.Support support = frame.spec.supports().get(leg.place().entry());
    long low = guide.stream().mapToLong(Position::y).min().orElseThrow();
    long high =
        Math.min(frame.world(leg.top()), guide.stream().mapToLong(Position::y).max().orElseThrow());
    var taken = new ArrayList<Position>();
    for (Position at : leg.columns()) {
      OptionalLong rock = frame.request.ground().bearing(at.x(), at.z(), support.bearing());
      for (long y = low; rock.isPresent() && y <= Math.min(high, rock.getAsLong()); y++) {
        taken.add(new Position(at.x(), y, at.z()));
      }
    }
    return taken;
  }

  /// The built run that a leg holds up, as [SupportLayout#top] picks it.
  private Optional<GuideRun> held(Leg leg) {
    TypeSpec.Support support = frame.spec.supports().get(leg.place().entry());
    if (support.to().isEmpty()) {
      return Optional.empty();
    }
    int middle = frame.first + Places.middle(leg.place().from(), leg.place().thick(), frame.length);
    List<GuideRun> there =
        drawn.keySet().stream()
            .filter(run -> run.spec().name().equals(support.to().get()) && run.runsAt(middle))
            .toList();
    return there.stream()
        .filter(run -> run.sign() == leg.sign() || run.spec().side() != TypeSpec.Aside.BOTH)
        .findFirst()
        .or(() -> there.stream().findFirst());
  }

  /// Whether one run is written to be joined by another: it is of another guide, on the same side,
  /// begins at the fraction where the other ends and has its height there.
  private boolean follows(GuideRun before, GuideRun after) {
    TypeSpec.Guide one = before.spec();
    TypeSpec.Guide other = after.spec();
    boolean written =
        one != other
            && !one.overSpan()
            && !other.overSpan()
            && before.sign() == after.sign()
            && one.to().compareTo(other.from()) == 0;
    // At the middle of an odd length one ends a station before the other begins.
    int apart = after.from() - before.to();
    return written
        && apart >= 0
        && apart <= 1
        && before.height(before.to()) == after.height(after.from());
  }

  private List<CheckMembers.Brace> braces(BraceLayout braces) {
    var lines = new ArrayList<CheckMembers.Brace>();
    for (int i = 0; i < braces.lines().size(); i++) {
      BraceLayout.Ties on = braces.ties().get(i);
      BraceLine line = braces.lines().get(i);
      // A line from one side to the other, or to the middle, crosses the deck as it is meant to.
      boolean beside =
          on.first().sign() == on.last().sign()
              && beside(braces, on.first())
              && beside(braces, on.last());
      lines.add(
          new CheckMembers.Brace(
              line.blocks(),
              blocks(on.first()),
              blocks(on.last()),
              new TreeSet<>(line.jointBlocks()),
              beside,
              on.clearOverDeck()));
    }
    return lines;
  }

  /// Whether what an end is on stands beside the deck there.
  private boolean beside(BraceLayout braces, BraceLayout.Tie on) {
    if (frame.spec.guide(on.on()).isPresent()) {
      return braces.run(on).orElseThrow().beside(frame.first + on.station());
    }
    TypeSpec.Support support = frame.spec.support(on.on()).orElseThrow();
    // A leg that a guide moves stands where it was moved to.
    long across =
        legs.stream()
            .filter(leg ->
                frame.spec.supports().get(leg.place().entry()) == support
                    && leg.sign() == on.sign()
                    && leg.runsAt(on.station()))
            .mapToLong(leg -> (leg.column() - frame.outward(on.sign(), 0)) * on.sign())
            .max()
            .orElse(support.across());
    return on.sign() != 0 && across - support.wide() + 1 >= 1;
  }

  /// The blocks of what an end is on, none for a guide that is not built.
  private Set<Position> blocks(BraceLayout.Tie on) {
    int station = frame.first + on.station();
    if (frame.spec.guide(on.on()).isPresent()) {
      return drawn.entrySet().stream()
          .filter(run ->
              run.getKey().spec().name().equals(on.on())
                  && run.getKey().sign() == on.sign()
                  && run.getKey().runsAt(station))
          .findFirst()
          .map(run -> run.getValue().cells())
          .orElse(Set.of());
    }
    TypeSpec.Support support = frame.spec.support(on.on()).orElseThrow();
    return legs.stream()
        .filter(leg ->
            frame.spec.supports().get(leg.place().entry()) == support
                && leg.sign() == on.sign()
                && leg.runsAt(on.station()))
        .findFirst()
        .map(Leg::blocks)
        .orElse(Set.of());
  }
}
