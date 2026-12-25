package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckMembers;

/// What a bridge's layout tells the check it joined, as the records of its type say: each built
/// guide with the supports that name it in `to` and the guides that end where it begins, each line
/// of a brace with what its two ends are on, and each leg of each support.
final class Members {
  private final Frame frame;

  /// The blocks of each built run.
  private final Map<GuideRun, Set<Position>> drawn;

  private final List<Leg> legs;

  private Members(Frame frame, Map<GuideRun, Set<Position>> drawn, List<Leg> legs) {
    this.frame = frame;
    this.drawn = drawn;
    this.legs = legs;
  }

  static CheckMembers of(
      Frame frame, Map<GuideRun, Set<Position>> drawn, SupportLayout supports, BraceLayout braces) {
    var members = new Members(frame, drawn, supports.legs());
    return new CheckMembers(members.guides(), members.braces(braces), supports.members());
  }

  private List<CheckMembers.Guide> guides() {
    var meets = new LinkedHashMap<GuideRun, List<Set<Position>>>();
    drawn.keySet().forEach(run -> meets.put(run, new ArrayList<>()));
    for (Leg leg : legs) {
      // A guide can lie on the rock that takes some of the columns of the leg it is on.
      var thing = new LinkedHashSet<>(leg.blocks());
      thing.addAll(leg.inRock());
      held(leg).ifPresent(run -> meets.get(run).add(thing));
    }
    for (GuideRun run : drawn.keySet()) {
      for (GuideRun before : drawn.keySet()) {
        if (follows(before, run)) {
          meets.get(run).add(drawn.get(before));
        }
      }
    }
    return drawn.entrySet().stream()
        .map(run -> {
          TypeSpec.Guide guide = run.getKey().spec();
          boolean beside = run.getKey().sign() != 0 && guide.across() - guide.wide() + 1 >= 1;
          return new CheckMembers.Guide(run.getValue(), meets.get(run.getKey()), beside);
        })
        .toList();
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
          on.first().sign() == on.last().sign() && beside(on.first()) && beside(on.last());
      lines.add(
          new CheckMembers.Brace(
              line.blocks(),
              blocks(on.first()),
              blocks(on.last()),
              Set.copyOf(line.jointBlocks()),
              beside));
    }
    return lines;
  }

  /// Whether what an end is on stands beside the deck.
  private boolean beside(BraceLayout.Tie on) {
    Optional<TypeSpec.Guide> guide = frame.spec.guide(on.on());
    if (guide.isPresent()) {
      return on.sign() != 0 && guide.get().across() - guide.get().wide() + 1 >= 1;
    }
    TypeSpec.Support support = frame.spec.support(on.on()).orElseThrow();
    return on.sign() != 0 && support.across() - support.wide() + 1 >= 1;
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
          .map(Map.Entry::getValue)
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
