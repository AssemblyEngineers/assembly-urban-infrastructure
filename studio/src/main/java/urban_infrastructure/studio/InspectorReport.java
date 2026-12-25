package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.assemblyengine.studio.api.Workspace;
import urban_infrastructure.words.ReasonWords;

/// What the Inspector says of the selected structure and its last solve. A kind of structure that
/// solves adds its own case where its supports are told apart from the others.
///
/// @param changed why it needs solving, empty when it does not
/// @param findings every support that was moved or left out, and every place left out
/// @param result what the solve made of it, a sentence each
record InspectorReport(Optional<String> changed, List<Finding> findings, List<String> result) {
  private static final String SOMETHING =
      "Something it was solved from changed since, such as its settings, its type or the element it"
          + " carries.";

  /// The stations of a finding that are listed before the rest are folded away.
  private static final int STATIONS = 12;

  /// One thing that was moved or left out.
  ///
  /// @param text the sentence, with a long list of stations cut short
  /// @param whole the sentence with every station
  /// @param place where to look for it, empty where the solved file does not say
  record Finding(String text, String whole, Optional<Place> place) {
    Finding(String sentence, Optional<Place> place) {
      this(sentence, sentence, place);
    }
  }

  /// Where a support is, or would be.
  ///
  /// @param station its station, which the profile marks
  /// @param point the middle of its column, which the camera looks at
  record Place(int station, Workspace.Point point) {}

  /// What the site and the last solve say of the selected structure.
  ///
  /// @param kind the structure's element kind
  /// @param carries the element that it carries, as the design writes it
  /// @param state the state of its solved file, or null while Studio does not know it
  /// @param facts what was read of the last solve, or null
  /// @param kit what was read of the kit that it uses now, or null
  record Subject(
      String kind,
      Optional<String> carries,
      Workspace.SolveState state,
      SolvedFacts facts,
      KitFacts kit) {}

  static InspectorReport of(Subject subject) {
    var findings = new ArrayList<Finding>();
    var result = new ArrayList<String>();
    SolvedFacts facts = subject.facts();
    if (facts != null && subject.kind().equals("fixtures")) {
      facts.records().line().ifPresent(line -> fixtures(line, findings, result));
    } else if (facts != null && facts.drawing() != null) {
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

  /// A sentence for each support that was moved or left out, one for both legs where they fared
  /// alike, and the stations where supports stand.
  private static void supports(Drawing drawing, List<Finding> findings, List<String> result) {
    var alike = new LinkedHashMap<String, List<Drawing.Mark>>();
    for (Drawing.Mark mark : drawing.marks()) {
      if (!mark.moved() && !mark.skipped()) continue;
      String fate =
          mark.planned() + ":" + mark.station() + ":" + mark.outcome() + ":" + mark.reason();
      alike.computeIfAbsent(fate, _ -> new ArrayList<>()).add(mark);
    }
    alike.values().forEach(legs -> findings.add(support(drawing, legs)));

    List<Integer> standing =
        drawing.marks().stream()
            .filter(mark -> !mark.skipped())
            .map(Drawing.Mark::station)
            .sorted()
            .distinct()
            .toList();
    result.add(
        standing.isEmpty()
            ? "No support stands."
            : (standing.size() == 1 ? "A support at station " : "Supports at stations ")
                + listed(standing)
                + ".");
  }

  private static Finding support(Drawing drawing, List<Drawing.Mark> legs) {
    Drawing.Mark first = legs.getFirst();
    String what =
        legs.size() > 1
            ? "Support"
            : switch (first.side()) {
              case Drawing.Mark.LEFT -> "Left leg";
              case Drawing.Mark.RIGHT -> "Right leg";
              default -> "Support";
            };
    String fate =
        first.skipped()
            ? " left out at station " + first.station()
            : " moved from station " + first.planned() + " to station " + first.station();
    double x = legs.stream().mapToDouble(Drawing.Mark::x).average().orElseThrow() + 0.5;
    double z = legs.stream().mapToDouble(Drawing.Mark::z).average().orElseThrow() + 0.5;
    double y = (StructureLayers.bottom(drawing, first) + StructureLayers.top(drawing, first)) / 2.0;
    return new Finding(
        what + fate + ": " + ReasonWords.support(first.reason()) + ".",
        Optional.of(new Place(first.station(), new Workspace.Point(x, y, z))));
  }

  // Fixtures

  /// The places that take no part and the runs that are left out, those of a reason together.
  private static void fixtures(
      SolvedRecords.Line line, List<Finding> findings, List<String> result) {
    List<SolvedRecords.Support> places =
        line.supports().stream().filter(support -> support.entry() == 0).toList();
    left(places)
        .forEach((reason, stations) ->
            findings.add(
                placed(
                    stations.size() == 1
                        ? "Place left out at station "
                        : "Places left out at stations ",
                    stations,
                    ReasonWords.place(reason))));
    left(line.supports().stream().filter(support -> support.entry() != 0).toList())
        .forEach((reason, stations) ->
            findings.add(
                placed(
                    stations.size() == 1
                        ? "Run left out from station "
                        : "Runs left out from stations ",
                    stations,
                    ReasonWords.place(reason))));

    long taken = places.stream().filter(place -> place.outcome() != SolvedRecords.LEFT_OUT).count();
    result.add(
        taken
            + " of "
            + places.size()
            + (places.size() == 1 ? " place takes" : " places take")
            + " a part.");
  }

  private static Map<String, List<Integer>> left(List<SolvedRecords.Support> records) {
    return records.stream()
        .filter(record -> record.outcome() == SolvedRecords.LEFT_OUT)
        .collect(
            Collectors.groupingBy(
                SolvedRecords.Support::reason,
                LinkedHashMap::new,
                Collectors.mapping(SolvedRecords.Support::station, Collectors.toList())));
  }

  /// The solved file says at which stations places are, and not where those are in the world.
  private static Finding placed(String what, List<Integer> stations, String why) {
    String whole = what + listed(stations) + ": " + why + ".";
    if (stations.size() <= STATIONS) return new Finding(whole, Optional.empty());
    String cut =
        stations.subList(0, STATIONS).stream()
            .map(String::valueOf)
            .collect(Collectors.joining(", "));
    int rest = stations.size() - STATIONS;
    return new Finding(
        what + cut + " and " + rest + " more: " + why + ".", whole, Optional.empty());
  }

  // Of every kind

  private static Optional<String> carries(Subject subject) {
    return subject
        .carries()
        .map(carried -> {
          var line = Optional.ofNullable(subject.facts()).flatMap(facts -> facts.records().line());
          return "Carries "
              + carried
              + line.map(found -> " from station " + found.first() + " to station " + found.last())
                  .orElse("")
              + ".";
        });
  }

  /// The sections that a bridge on a path of its own can name as its deck.
  private static Optional<String> kitSections(Subject subject) {
    if (subject.kit() == null || subject.carries().isPresent()) return Optional.empty();
    if (!subject.kind().equals("bridge") || subject.kit().sections().isEmpty()) {
      return Optional.empty();
    }
    return Optional.of("Sections in its kit: " + listed(subject.kit().sections()) + ".");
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
