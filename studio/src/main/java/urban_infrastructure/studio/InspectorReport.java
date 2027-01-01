package urban_infrastructure.studio;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assemblyengine.studio.api.Workspace;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.words.ReasonWords;

/// What the Inspector says of the selected structure and its last solve. A kind of structure that
/// solves adds its own case where its supports are told apart from the others.
///
/// @param changed why it needs solving, empty when it does not
/// @param findings every support that was moved or left out or stands on rock, and every place left
///   out
/// @param result what the solve made of it, a sentence each
record InspectorReport(Optional<String> changed, List<Finding> findings, List<Finding> result) {
  private static final String SOMETHING =
      "Something it was solved from changed since, such as its settings, its type or the element it"
          + " carries.";

  /// The stations of a finding that are listed before the rest are folded away.
  private static final int STATIONS = 12;

  /// One sentence of the section.
  ///
  /// @param text the sentence, with a long list of stations cut short
  /// @param whole the sentence with every station
  /// @param place where to look for it, empty where the solved file does not say
  record Finding(String text, String whole, Optional<Place> place) {
    Finding(String sentence, Optional<Place> place) {
      this(sentence, sentence, place);
    }

    /// A short sentence with nothing to look at.
    Finding(String sentence) {
      this(sentence, sentence, Optional.empty());
    }
  }

  /// Where a support is, or would be.
  ///
  /// @param station its station, which the profile marks
  /// @param point the middle of its column, which the camera looks at
  record Place(int station, Workspace.Point point) {}

  /// What the assembly and the last solve say of the selected structure.
  ///
  /// @param kind the structure's element kind
  /// @param carries the element that it carries, as the design writes it
  /// @param readable whether the element's block reads as far as its members, without which it is
  ///   not known whether it carries anything
  /// @param state the state of its solved file, or null while Studio does not know it
  /// @param facts what was read of the last solve, or null
  /// @param kit what was read of the kit that it uses now, or null
  /// @param gates the word that a lock writes for its gates, empty when it writes none
  /// @param dam the wall that a weir names as its dam, empty when it names none
  record Subject(
      String kind,
      Optional<String> carries,
      boolean readable,
      Workspace.@Nullable SolveState state,
      @Nullable SolvedFacts facts,
      @Nullable KitFacts kit,
      Optional<String> gates,
      Optional<String> dam) {
    /// A subject whose design names no dam.
    Subject(
        String kind,
        Optional<String> carries,
        boolean readable,
        Workspace.SolveState state,
        SolvedFacts facts,
        KitFacts kit,
        Optional<String> gates) {
      this(kind, carries, readable, state, facts, kit, gates, Optional.empty());
    }

    /// A subject whose design says nothing of gates.
    Subject(
        String kind,
        Optional<String> carries,
        boolean readable,
        Workspace.SolveState state,
        SolvedFacts facts,
        KitFacts kit) {
      this(kind, carries, readable, state, facts, kit, Optional.empty());
    }
  }

  static InspectorReport of(Subject subject) {
    var findings = new ArrayList<Finding>();
    var result = new ArrayList<Finding>();
    SolvedFacts facts = subject.facts();
    if (subject.kind().equals("lock")) {
      if (subject.readable()) gates(subject.gates(), findings, result);
    } else if (subject.kind().equals("weir")) {
      if (subject.readable()) spillway(subject.dam(), result);
    } else if (facts != null && subject.kind().equals("fixtures")) {
      facts.records().line().ifPresent(line -> fixtures(line, findings, result));
    } else if (facts != null && subject.kind().equals("bridge") && facts.drawing() != null) {
      supports(facts.drawing(), findings, result);
    }
    carries(subject).ifPresent(result::add);
    kitSections(subject).ifPresent(result::add);
    return new InspectorReport(changed(subject), List.copyOf(findings), List.copyOf(result));
  }

  /// Why the structure needs solving. The kit is the one input whose change can be told: the solved
  /// file holds the digest of its bytes, while those of the other inputs are of what the Engine
  /// read of them, which Studio's API does not give.
  private static Optional<String> changed(Subject subject) {
    if (subject.state() == Workspace.SolveState.INVALID) {
      return Optional.of("The saved solve can’t be used.");
    }
    if (subject.state() != Workspace.SolveState.STALE) return Optional.empty();
    SolvedFacts facts = subject.facts();
    KitFacts kit = subject.kit();
    if (facts == null || kit == null) return Optional.of(SOMETHING);
    boolean edited =
        facts.records().kit().filter(solved -> !solved.equals(kit.digest())).isPresent();
    return Optional.of(edited ? "The kit changed since the last solve." : SOMETHING);
  }

  // A structure with a drawing

  /// What the review says of each support that is not simply where the type wants it, once for legs
  /// that it says the same of, and the stations where supports stand.
  private static void supports(Drawing drawing, List<Finding> findings, List<Finding> result) {
    var told = new LinkedHashMap<String, List<Drawing.Mark>>();
    for (Drawing.Mark mark : drawing.marks()) {
      if (mark.told().isEmpty()) continue;
      told.computeIfAbsent(mark.told(), _ -> new ArrayList<>()).add(mark);
    }
    told.forEach((sentence, legs) -> findings.add(support(drawing, sentence, legs)));

    List<Integer> standing =
        drawing.marks().stream()
            .filter(mark -> !mark.skipped())
            .map(Drawing.Mark::station)
            .sorted()
            .distinct()
            .toList();
    if (standing.isEmpty()) {
      result.add(new Finding("No support stands."));
    } else if (standing.size() == 1) {
      result.add(new Finding("A support at station " + standing.getFirst() + "."));
    } else {
      result.add(listed("Supports at stations ", standing.stream().map(String::valueOf), ""));
    }
  }

  private static Finding support(Drawing drawing, String sentence, List<Drawing.Mark> legs) {
    Drawing.Mark first = legs.getFirst();
    double x = legs.stream().mapToDouble(Drawing.Mark::x).average().orElseThrow() + 0.5;
    double z = legs.stream().mapToDouble(Drawing.Mark::z).average().orElseThrow() + 0.5;
    double y = (StructureLayers.bottom(drawing, first) + StructureLayers.top(drawing, first)) / 2.0;
    return new Finding(
        sentence, Optional.of(new Place(first.station(), new Workspace.Point(x, y, z))));
  }

  // Locks

  /// Whether the lock has gates of its own, as its design says, solved or not. A lock has no
  /// supports to tell of.
  private static void gates(Optional<String> gates, List<Finding> findings, List<Finding> result) {
    if (gates.equals(Optional.of("none"))) {
      findings.add(
          new Finding(
              "The lock has no gates of its own. The upper water runs toward the lower unless parts"
                  + " in its gate slots close them."));
    } else {
      result.add(new Finding("A solid gate at each end."));
    }
  }

  // Weirs

  /// Which dam a weir is the spillway of, as its design says, solved or not. A weir has no supports
  /// to tell of.
  private static void spillway(Optional<String> dam, List<Finding> result) {
    result.add(
        new Finding(
            dam.map(name -> "The spillway of " + name + ". Apply the two together.")
                .orElse("Water falls from one water to the next.")));
  }

  // Fixtures

  /// The places that take no part and the runs that are left out, those of a reason together.
  private static void fixtures(
      SolvedRecords.Line line, List<Finding> findings, List<Finding> result) {
    List<SolvedRecords.Support> places =
        line.supports().stream().filter(support -> support.entry() == 0).toList();
    left(places, "Place left out at station ", "Places left out at stations ", findings);
    left(
        line.supports().stream().filter(support -> support.entry() != 0).toList(),
        "Run left out from station ",
        "Runs left out from stations ",
        findings);

    long taken = places.stream().filter(place -> place.outcome() != SolvedRecords.LEFT_OUT).count();
    result.add(
        new Finding(
            taken
                + " of "
                + places.size()
                + (places.size() == 1 ? " place takes" : " places take")
                + " a part."));
  }

  /// A finding for each reason. Its stations come once each, with the side named where the other
  /// side of a station with two did not fare the same. The solved file says at which stations
  /// places are, and not where those are in the world.
  private static void left(
      List<SolvedRecords.Support> records, String one, String more, List<Finding> findings) {
    Map<Integer, Long> sides =
        records.stream()
            .collect(Collectors.groupingBy(SolvedRecords.Support::station, Collectors.counting()));
    Map<String, Map<Integer, List<Integer>>> left =
        records.stream()
            .filter(record -> record.outcome() == SolvedRecords.LEFT_OUT)
            .collect(
                Collectors.groupingBy(
                    SolvedRecords.Support::reason,
                    LinkedHashMap::new,
                    Collectors.groupingBy(
                        SolvedRecords.Support::station,
                        TreeMap::new,
                        Collectors.mapping(SolvedRecords.Support::side, Collectors.toList()))));
    left.forEach((reason, stations) -> {
      var named =
          stations.entrySet().stream()
              .map(at ->
                  // The stations with places left out are among those of the records.
                  at.getValue().size() < requireNonNull(sides.get(at.getKey()))
                      ? at.getKey() + side(at.getValue().getFirst())
                      : String.valueOf(at.getKey()));
      findings.add(
          listed(stations.size() == 1 ? one : more, named, ": " + ReasonWords.place(reason)));
    });
  }

  private static String side(int side) {
    return side == Drawing.Mark.LEFT ? " on the left" : " on the right";
  }

  /// A sentence with a list, such as of stations, which is cut short when it is long.
  private static Finding listed(String what, Stream<String> items, String rest) {
    List<String> all = items.toList();
    String whole = what + listed(all) + rest + ".";
    if (all.size() <= STATIONS) return new Finding(whole);
    String cut = String.join(", ", all.subList(0, STATIONS));
    return new Finding(
        what + cut + " and " + (all.size() - STATIONS) + " more" + rest + ".",
        whole,
        Optional.empty());
  }

  // Of every kind

  /// What the design says that it carries, and where the last solve laid it. The solved file does
  /// not name the element that was carried, so the stations are told only while the solve is of the
  /// design as it is.
  private static Optional<Finding> carries(Subject subject) {
    return subject
        .carries()
        .map(carried -> {
          var line =
              Optional.ofNullable(subject.facts())
                  .filter(_ -> subject.state() == Workspace.SolveState.CURRENT)
                  .flatMap(facts -> facts.records().line());
          return new Finding(
              "Carries "
                  + carried
                  + line.map(
                          found -> " from station " + found.first() + " to station " + found.last())
                      .orElse("")
                  + ".");
        });
  }

  /// The sections that a bridge on a path of its own can name as its deck.
  private static Optional<Finding> kitSections(Subject subject) {
    if (subject.kit() == null || !subject.readable() || subject.carries().isPresent()) {
      return Optional.empty();
    }
    if (!subject.kind().equals("bridge") || subject.kit().sections().isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new Finding("Sections in its kit: " + listed(subject.kit().sections()) + "."));
  }

  /// `4`, `4 and 9` or `4, 9 and 12`.
  private static String listed(List<?> values) {
    var text = new StringBuilder();
    for (int i = 0; i < values.size(); i++) {
      if (i > 0) text.append(i == values.size() - 1 ? " and " : ", ");
      text.append(values.get(i));
    }
    return text.toString();
  }
}
