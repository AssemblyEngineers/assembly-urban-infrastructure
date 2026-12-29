package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;

/// The members of a type as a survey writes them into its proposal, read back so that [TypeReader]
/// can hold them to the same rules as an element of the design. A survey writes only records of
/// words and numbers, so this reads no other form of the design's syntax.
final class ProposedType {
  private static final Pattern RECORD = Pattern.compile("\\{([^{}]*)\\}");

  private static final Pattern FIELD = Pattern.compile("(\\w+)\\s*=\\s*(\\S+)");

  /// The words of each choice that a survey writes, in the order a type declares them.
  private static final Map<String, List<String>> WORDS =
      Map.ofEntries(
          Map.entry("side", List.of("center", "left", "right", "both")),
          Map.entry("base", List.of("deck", "soffit")),
          Map.entry("from", List.of("top", "foot")),
          Map.entry("top", List.of("crest", "line")),
          Map.entry("faces", List.of("none", "back")),
          Map.entry("holds", List.of("nothing", "water")),
          Map.entry("bearing", List.of("rock", "ground", "none")),
          Map.entry("to_side", List.of("same", "opposite")),
          Map.entry("spacing", List.of("even", "fixed")),
          Map.entry("into_deck", List.of("no", "yes")),
          Map.entry("where", List.of("any", "above", "below")),
          Map.entry("abutments", List.of("both", "start", "end", "none")),
          Map.entry("abutment_bearing", List.of("rock", "ground")));

  private static final Map<String, List<String>> TUNNEL_WORDS =
      Map.of(
          "base", List.of("floor", "crown"),
          "where", List.of("all", "roof", "walls", "floor"),
          "method", List.of("bored", "covered", "either"),
          "portal_form", List.of("headwall", "collar", "flush"));

  private ProposedType() {}

  /// @param members each member of the type with its value as the design writes it
  static TypeSource of(Map<String, String> members) {
    var records = new LinkedHashMap<String, List<Map<String, String>>>();
    var values = new LinkedHashMap<String, String>();
    members.forEach((member, written) -> {
      if (written.startsWith("[")) {
        records.put(member, records(written));
      } else {
        values.put(member, written);
      }
    });
    return source(values, records, records.containsKey("lining"));
  }

  private static List<Map<String, String>> records(String written) {
    var records = new ArrayList<Map<String, String>>();
    var record = RECORD.matcher(written);
    while (record.find()) {
      var fields = new LinkedHashMap<String, String>();
      var field = FIELD.matcher(record.group(1));
      while (field.find()) {
        fields.put(field.group(1), field.group(2));
      }
      records.add(fields);
    }
    return records;
  }

  private static TypeSource source(
      Map<String, String> values, Map<String, List<Map<String, String>>> records, boolean tunnel) {
    return new TypeSource() {
      @Override
      public boolean has(Name name) {
        return values.containsKey(name.text()) || records.containsKey(name.text());
      }

      @Override
      public long integer(Name name) {
        return Long.parseLong(value(name));
      }

      @Override
      public Rational number(Name name) {
        String[] parts = value(name).split("/", 2);
        long denominator = parts.length == 2 ? Long.parseLong(parts[1]) : 1;
        return new Rational(Long.parseLong(parts[0]), denominator);
      }

      @Override
      public int choice(Name name) {
        var words = WORDS.getOrDefault(name.text(), List.of());
        int word =
            (tunnel ? TUNNEL_WORDS.getOrDefault(name.text(), words) : words).indexOf(value(name));
        if (word < 0) {
          throw new IllegalStateException("a survey writes no " + name.text() + " " + value(name));
        }
        return word;
      }

      @Override
      public Name name(Name name) {
        return new Name(value(name));
      }

      @Override
      public int count(Name member) {
        return records.getOrDefault(member.text(), List.of()).size();
      }

      @Override
      public TypeSource record(Name member, int index) {
        return source(requireNonNull(records.get(member.text())).get(index), Map.of(), tunnel);
      }

      private String value(Name name) {
        return requireNonNull(values.get(name.text()), name.text());
      }
    };
  }
}
